package com.ambroise.plan3d.inspi

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.ambroise.plan3d.gl.SceneBuilder
import com.ambroise.plan3d.gl.ScenePreviewView
import com.ambroise.plan3d.gl.TextureLib
import com.ambroise.plan3d.model.Bounds
import com.ambroise.plan3d.model.ColorTools
import com.ambroise.plan3d.model.Furniture
import com.ambroise.plan3d.model.FurnitureCatalog
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.LibItem
import com.ambroise.plan3d.model.Look
import com.ambroise.plan3d.model.PieceSpec
import com.ambroise.plan3d.model.Project
import com.ambroise.plan3d.model.ProjectJson
import com.ambroise.plan3d.model.ProjectStore
import com.ambroise.plan3d.model.RoomDetector
import com.ambroise.plan3d.model.RoomLooks
import com.ambroise.plan3d.model.RoomPlanner
import com.ambroise.plan3d.model.RoomStyle
import com.ambroise.plan3d.model.StylePresets
import com.ambroise.plan3d.model.UserLibrary
import com.ambroise.plan3d.model3d.Img
import com.ambroise.plan3d.model3d.ModelStore
import com.ambroise.plan3d.model3d.PhotoModeler
import com.ambroise.plan3d.ui.Palette
import com.ambroise.plan3d.ui.Ui
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.max
import kotlin.math.min

/**
 * Inspiration pour une pièce : on choisit une inspiration (ou un style), la pièce prend ses couleurs
 * (murs côté pièce, sol), l'appli propose les meubles qui vont avec, cherche pour chacun des photos
 * produit sur internet et en fait des modèles 3D à la bonne taille, placés dans la pièce.
 */
class RoomInspirationActivity : Activity() {

    companion object {
        const val EXTRA_PROJECT = "project"
        const val EXTRA_ROOM = "room"
        const val EXTRA_SOURCE = "source"
        private const val REQ_GALLERY = 1
        private const val REQ_PIECE_GALLERY = 2
        private val NOT_MODEL = setOf(
            "cuisine", "meubles_hauts", "hotte", "ilot", "escalier_droit", "escalier_quart", "escalier_helico",
            "douche_italienne", "douche", "seche_serviettes", "tete_lit", "wc", "baignoire"
        )
        private val ASYM = setOf("canape_angle", "bureau_angle", "lampadaire_arc")
        private val RUGS = setOf("tapis", "tapis_rond")
    }

    private class Candidate(val web: WebImage) {
        @Volatile var thumb: Bitmap? = null
        @Volatile var score = -1f
        @Volatile var failed = false
    }

    private class Piece(val type: String, var count: Int, val existing: Long?) {
        var include = true
        var manual = false
        var w = 0f
        var d = 0f
        var h = 0f
        var color = 0
        var color2 = 0
        var model: String? = null
        var texture: String? = null
        var texScale = 0.8f
        var texColor = 0
        var photo: Bitmap? = null
        var page: String? = null
        var site: String? = null
        var status = ""
        var query = ""
        val candidates = ArrayList<Candidate>()
        @Volatile var searched = false
        @Volatile var working = false
        val label: String get() = FurnitureCatalog.byId(type).label
        val modelable: Boolean get() = type !in NOT_MODEL
    }

    private lateinit var store: ProjectStore
    private lateinit var project: Project
    private var li = 0
    private var roomKey = ""
    private var roomName = "Pièce"
    private var category = "salon"
    private var source: String? = null
    private var look: Look? = null
    private var applyWalls = true
    private var applyFloor = true
    private var recolor = true
    private var wallColor: Int? = null
    private var floorColor: Int? = null
    private var floorTex: String? = null
    private val pieces = ArrayList<Piece>()
    private val newModels = ArrayList<String>()

    private lateinit var panel: LinearLayout
    private lateinit var preview: ScenePreviewView
    private lateinit var summary: TextView
    private lateinit var status: TextView
    private lateinit var picker: LinearLayout
    private lateinit var pickerGrid: LinearLayout
    private lateinit var pickerInfo: TextView
    private lateinit var pickerQuery: EditText
    private lateinit var nightBtn: Button
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(4)
    @Volatile private var closed = false
    @Volatile private var autoRunning = false
    private var pickerPiece: Piece? = null
    private var pickerInspiration = false
    private val inspResults = ArrayList<Candidate>()
    private val inspThumbs = HashMap<String, Bitmap?>()
    private var galleryPiece: Piece? = null
    private val previewTask = Runnable { rebuildPreview() }

    private fun dp(v: Int) = Ui.dp(this, v)

    // ================================================================== cycle de vie

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ProjectStore(this)
        val p = store.load(intent.getStringExtra(EXTRA_PROJECT) ?: "")
        if (p == null) { finish(); return }
        project = p
        li = project.activeLevel
        roomKey = intent.getStringExtra(EXTRA_ROOM) ?: ""
        val f = face()
        if (f == null) { Ui.toast(this, "Pièce introuvable"); finish(); return }
        roomName = project.roomName(f)
        category = RoomPlanner.category(roomName, f.area, RoomPlanner.furnitureIn(f.points, project.furniture).map { it.type })
        buildUi()
        val start = intent.getStringExtra(EXTRA_SOURCE)
            ?: project.styleOf(f, li)?.source
            ?: if (project.inspirations.any { it.analyzed }) "all" else null
        selectSource(start)
        frame()
    }

    override fun onResume() { super.onResume(); if (::preview.isInitialized) preview.onResume() }
    override fun onPause() { if (::preview.isInitialized) preview.onPause(); super.onPause() }

    override fun onDestroy() {
        closed = true
        pool.shutdownNow()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::picker.isInitialized && picker.visibility == View.VISIBLE) { closePicker(); return }
        cancel()
    }

    private fun face(): RoomDetector.Face? = project.roomsOf(li).firstOrNull { it.key == roomKey }

    // ================================================================== interface

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Palette.BG) }
        val bar = Ui.row(this).apply { setBackgroundColor(Palette.BAR); setPadding(dp(8), 0, dp(10), 0) }
        bar.addView(Ui.button(this, "‹  Annuler", Ui.Style.DARK) { cancel() }, Ui.lp(-2, dp(44)).apply { leftMargin = dp(6) })
        bar.addView(Ui.text(this, "✨  Inspiration · $roomName", 18f, Color.WHITE, true).apply { setPadding(dp(14), 0, dp(8), 0); setSingleLine(true) }, Ui.lp(0, -2, 1f))
        bar.addView(Ui.button(this, "✔  Appliquer à la pièce", Ui.Style.PRIMARY) { applyAndClose() }, Ui.lp(-2, dp(44)))
        root.addView(bar, Ui.lp(-1, dp(60)))

        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val scroll = ScrollView(this).apply { setBackgroundColor(Palette.PANEL) }
        panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(10), dp(18), dp(30)) }
        scroll.addView(panel)
        body.addView(scroll, Ui.lp(dp(450), -1))

        val stage = FrameLayout(this)
        preview = ScenePreviewView(this)
        stage.addView(preview, FrameLayout.LayoutParams(-1, -1))
        val ctrl = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = Ui.rounded(Palette.withAlpha(Palette.PANEL, 225), dp(14).toFloat())
        }
        nightBtn = Ui.button(this, "🌙  Nuit", Ui.Style.CHIP) {
            preview.night = !preview.night
            nightBtn.text = if (preview.night) "☀️  Jour" else "🌙  Nuit"
            Ui.styleButton(nightBtn, if (preview.night) Ui.Style.CHIP_ON else Ui.Style.CHIP)
        }
        val fit = Ui.button(this, "⤢  Recentrer", Ui.Style.CHIP) { frame() }
        for (b in listOf(nightBtn, fit)) { b.textSize = 13.5f; ctrl.addView(b, Ui.lp(-1, dp(40)).apply { bottomMargin = dp(6) }) }
        stage.addView(ctrl, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(dp(12), dp(12), dp(12), dp(12)) })
        summary = Ui.text(this, "", 13.5f, Color.WHITE).apply {
            background = Ui.rounded(Color.argb(175, 20, 28, 30), dp(12).toFloat())
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        stage.addView(summary, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(12), dp(12), dp(12), dp(12)) })
        status = Ui.text(this, "", 14f, Color.WHITE).apply {
            background = Ui.rounded(Color.argb(200, 31, 111, 120), dp(12).toFloat())
            setPadding(dp(14), dp(9), dp(14), dp(9))
            visibility = View.GONE
        }
        stage.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(12), dp(12), dp(12), dp(12)) })

        picker = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Palette.BG); visibility = View.GONE; setPadding(dp(16), dp(12), dp(16), dp(8)) }
        val head = Ui.row(this)
        pickerQuery = Ui.edit(this).apply {
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { v, _, _ -> Ui.hideKeyboard(v); pickerSearch(); true }
        }
        head.addView(pickerQuery, Ui.lp(0, -2, 1f))
        head.addView(Ui.button(this, "🔎  Chercher", Ui.Style.PRIMARY) { Ui.hideKeyboard(pickerQuery); pickerSearch() }, Ui.lp(-2, dp(46)).apply { leftMargin = dp(8) })
        head.addView(Ui.button(this, "🖼️  Galerie") { pickerGallery() }, Ui.lp(-2, dp(46)).apply { leftMargin = dp(8) })
        head.addView(Ui.button(this, "✕") { closePicker() }, Ui.lp(dp(52), dp(46)).apply { leftMargin = dp(8) })
        picker.addView(head, Ui.lp(-1, -2))
        pickerInfo = Ui.text(this, "", 13.5f, Palette.TEXT_SOFT).apply { setPadding(dp(2), dp(8), dp(2), dp(8)) }
        picker.addView(pickerInfo, Ui.lp(-1, -2))
        val gridScroll = ScrollView(this)
        pickerGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        gridScroll.addView(pickerGrid)
        picker.addView(gridScroll, Ui.lp(-1, 0, 1f))
        stage.addView(picker, FrameLayout.LayoutParams(-1, -1))

        body.addView(stage, Ui.lp(0, -1, 1f))
        root.addView(body, Ui.lp(-1, 0, 1f))
        setContentView(root)
    }

    private fun setStatus(s: String?) {
        status.text = s ?: ""
        status.visibility = if (s == null) View.GONE else View.VISIBLE
    }

    private fun frame() {
        val f = face() ?: return
        val b = Bounds.of(f.points) ?: return
        val c = Geo.centroid(f.points)
        preview.cam.tx = c.x
        preview.cam.tz = c.y
        preview.cam.ty = project.level(li).elevation + 0.4f
        preview.cam.pitch = 52f
        preview.cam.dist = (max(b.width, b.height) * 1.55f).coerceIn(4f, 30f)
        preview.requestRender()
    }

    // ================================================================== source d'inspiration

    private fun lookFor(src: String?): Look? = when {
        src == null -> null
        src == "all" -> RoomLooks.fromInspirations(project.inspirations, project.palette)
        src.startsWith("insp:") -> project.inspirations.firstOrNull { it.id == src.removePrefix("insp:") }?.let { RoomLooks.fromInspirations(listOf(it), emptyList()) }
        src.startsWith("preset:") -> StylePresets.byId(src.removePrefix("preset:"))?.let { RoomLooks.fromPreset(it) }
        else -> null
    }

    private fun selectSource(src: String?) {
        source = src
        look = lookFor(src)
        if (src != null && look == null) source = null
        wallColor = look?.wall
        floorColor = look?.floor
        floorTex = look?.floorTexture
        // pièce sans nom : le type de pièce reconnu par l'IA sur l'inspiration guide les meubles proposés
        val f = face()
        if (f != null && roomName == "Pièce" && RoomPlanner.furnitureIn(f.points, project.furniture).isEmpty()) {
            val insps = when {
                src == "all" -> project.inspirations.filter { it.analyzed }
                src != null && src.startsWith("insp:") -> project.inspirations.filter { it.id == src.removePrefix("insp:") }
                else -> emptyList()
            }
            com.ambroise.plan3d.model.AiStyle.roomRanking(com.ambroise.plan3d.model.AiStyle.mean(insps)).firstOrNull()?.takeIf { it.second >= 0.5f }?.let {
                category = com.ambroise.plan3d.model.AiStyle.categoryOf[it.first] ?: category
            }
        }
        rebuildPieces()
        buildPanel()
        refreshPreview()
    }

    private fun queryFor(p: Piece): String {
        val noun = when (p.type) {
            "lit" -> "lit double"
            "table" -> "table à manger"
            "meuble_tv" -> "meuble tv"
            "plante" -> "plante d'intérieur en pot"
            "grande_plante" -> "grande plante d'intérieur en pot"
            "suspension" -> "suspension luminaire"
            "chevet" -> "table de chevet"
            "chaise_bureau" -> "chaise de bureau"
            "bureau_enfant" -> "bureau enfant"
            "lit_enfant" -> "lit enfant"
            else -> p.label.lowercase(Locale.FRANCE)
        }
        val style = look?.label?.lowercase(Locale.FRANCE)?.takeIf { it != "inspiration" } ?: ""
        val color = if (p.color != 0) ColorTools.name(p.color) else ""
        val end = if (p.type in RUGS) "vue de dessus" else "fond blanc"
        return listOf(noun, style, color, end).filter { it.isNotBlank() }.joinToString(" ")
    }

    private fun rebuildPieces() {
        val f = face() ?: return
        val old = pieces.associateBy { it.type + "|" + it.existing }
        val manual = pieces.filter { it.manual }
        pieces.clear()
        val inRoom = RoomPlanner.furnitureIn(f.points, project.furniture)
        for (fu in inRoom) {
            if (fu.type in NOT_MODEL) continue
            val p = old[fu.type + "|" + fu.id] ?: Piece(fu.type, 1, fu.id).apply {
                w = fu.w; d = fu.d; h = fu.h; color = fu.color; color2 = fu.color2
                include = fu.model == null
                status = if (fu.model != null) "Déjà un modèle 3D" else "Déjà dans la pièce"
            }
            pieces.add(p)
        }
        val lk = look
        val items = lk?.items?.map { it.type } ?: emptyList()
        val sug = RoomPlanner.suggest(category, f.area, items, inRoom.map { it.type }.toSet())
        var k = 0
        for ((t, n) in sug) {
            val prev = old[t + "|null"]
            val p = prev ?: Piece(t, n, null).apply {
                val s = RoomPlanner.sizeFor(t, f.points)
                w = s[0]; d = s[1]; h = s[2]
                status = "Nouveau · forme du catalogue"
            }
            if (p.model == null && p.texture == null) {
                val det = lk?.items?.firstOrNull { it.type == t }
                val cat = FurnitureCatalog.byId(t)
                val (c1, c2) = when {
                    det != null -> det.color to ColorTools.mix(det.color, 0xFFFFFFFF.toInt(), 0.2f)
                    lk != null -> RoomLooks.colorFor(t, lk, k++)
                    else -> cat.color to cat.color2
                }
                p.color = c1; p.color2 = c2
                p.query = ""
            }
            pieces.add(p)
        }
        for (m in manual) if (pieces.none { it === m }) pieces.add(m)
        for (p in pieces) if (p.query.isEmpty()) p.query = queryFor(p)
    }

    // ================================================================== panneau

    private fun add(v: View, top: Int = 8) = panel.addView(v, Ui.lp(-1, -2).apply { topMargin = dp(top) })
    private fun addButtons(vararg b: Button) = panel.addView(Ui.buttonRow(this, *b), Ui.lp(-1, -2).apply { topMargin = dp(8) })
    private fun small(label: String, style: Ui.Style = Ui.Style.SECONDARY, onClick: () -> Unit): Button =
        Ui.button(this, label, style, onClick).apply { textSize = 13f; setPadding(dp(8), dp(4), dp(8), dp(4)) }

    private fun buildPanel() {
        panel.removeAllViews()
        val f = face() ?: return
        add(Ui.section(this, "1 · Inspiration"), 0)
        add(Ui.text(this, "$roomName · ${Geo.area(f.area)} · ${RoomPlanner.categoryLabel(category)}", 14f, Palette.TEXT_SOFT), 2)

        // choix de la source
        val strip = Ui.row(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(strip) }
        fun chip(label: String, on: Boolean, onClick: () -> Unit) =
            strip.addView(Ui.button(this, label, if (on) Ui.Style.CHIP_ON else Ui.Style.CHIP, onClick).apply { textSize = 13f }, Ui.lp(-2, dp(42)).apply { rightMargin = dp(6) })
        val analyzed = project.inspirations.filter { it.analyzed }
        if (analyzed.isNotEmpty()) chip("Toutes mes inspirations (${analyzed.size})", source == "all") { selectSource("all") }
        for (insp in project.inspirations.sortedByDescending { it.added }.take(12)) {
            val on = source == "insp:${insp.id}"
            val iv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                background = Ui.rounded(Palette.PLAN_BG, dp(8).toFloat(), if (on) Palette.ACCENT else Palette.LINE, dp(if (on) 3 else 1))
                setPadding(dp(if (on) 3 else 1), dp(if (on) 3 else 1), dp(if (on) 3 else 1), dp(if (on) 3 else 1))
                setOnClickListener { if (insp.analyzed) selectSource("insp:${insp.id}") else Ui.toast(this@RoomInspirationActivity, "Analyse de cette image en cours…") }
            }
            val cached = inspThumbs[insp.id]
            if (cached != null) iv.setImageBitmap(cached) else Thread {
                val b = InspirationImporter.loadBitmap(this, insp, 180)
                main.post { inspThumbs[insp.id] = b; if (b != null) iv.setImageBitmap(b) }
            }.start()
            strip.addView(iv, Ui.lp(dp(64), dp(64)).apply { rightMargin = dp(6) })
        }
        for (ps in StylePresets.all) chip(ps.label, source == "preset:${ps.id}") { selectSource("preset:${ps.id}") }
        add(hs, 8)
        addButtons(
            small("🔎  Chercher une inspi sur internet", Ui.Style.PRIMARY) { openInspirationSearch() },
            small("🖼️  Galerie") { pickInspirationGallery() }
        )

        // ambiance
        val lk = look
        add(Ui.section(this, "2 · Ambiance de la pièce"))
        if (lk == null) {
            add(Ui.tip(this, "Choisis une inspiration, un style, ou cherche une photo de pièce qui te plaît : la pièce prendra ses couleurs et ses meubles."), 0)
        } else {
            add(Ui.text(this, "Style : ${lk.label}", 15f, Palette.TEXT, true), 0)
            val pal = Ui.row(this).apply { clipToOutline = true; background = Ui.rounded(Palette.PANEL, dp(6).toFloat()) }
            for (c in lk.palette.take(8)) pal.addView(View(this).apply { setBackgroundColor(c) }, Ui.lp(0, dp(18), 1f))
            add(pal, 6)
            val wc = wallColor
            add(finishRow(wc ?: project.wallColor, "Murs (côté pièce) : " + (wc?.let { ColorTools.name(it) } ?: "inchangés"), applyWalls, { applyWalls = !applyWalls; buildPanel(); refreshPreview() }) { pickWallColor() }, 10)
            val fl = (floorTex?.let { TextureLib.label(it) } ?: floorColor?.let { "couleur ${ColorTools.name(it)}" } ?: "inchangé")
            add(finishRow(floorColor ?: project.floorColor, "Sol : $fl", applyFloor, { applyFloor = !applyFloor; buildPanel(); refreshPreview() }) { pickFloor() }, 8)
            addButtons(Ui.button(this, if (recolor) "🎨  Recolorer les meubles déjà là : oui" else "🎨  Recolorer les meubles déjà là : non", if (recolor) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
                recolor = !recolor; buildPanel(); refreshPreview()
            }.apply { textSize = 13.5f })
        }

        // meubles
        add(Ui.section(this, "3 · Meubles et modèles 3D"))
        if (pieces.isEmpty()) add(Ui.tip(this, "Aucun meuble proposé pour cette pièce. Ajoute-en avec le bouton ci-dessous."), 0)
        for (p in pieces) add(pieceCard(p), 8)
        addButtons(small("➕  Ajouter un meuble") { addPieceDialog() })
        val todo = pieces.count { it.include && it.modelable && it.model == null && it.texture == null }
        addButtons(Ui.button(this, if (autoRunning) "⏳  Création en cours…" else "✨  Créer les modèles 3D d'après des photos ($todo)", Ui.Style.PRIMARY) {
            if (!autoRunning) generateAll()
        }.apply { isEnabled = !autoRunning && todo > 0 })
        add(Ui.text(this,
            "Pour chaque meuble, l'appli cherche des photos produit sur internet (fond uni), garde celle qui ressemble le plus " +
                "à la forme et aux couleurs voulues, retrouve l'angle de prise de vue et en tire un modèle 3D à la bonne taille. " +
                "« 📷 Photos » permet de choisir toi-même. Les photos restent sur ta tablette, pour ton usage personnel ; « 🔗 » ouvre la page du produit.",
            12.5f, Palette.TEXT_SOFT), 10)
        add(Ui.button(this, "✔  Appliquer à la pièce", Ui.Style.PRIMARY) { applyAndClose() }, 16)
    }

    private fun finishRow(color: Int, label: String, on: Boolean, toggle: () -> Unit, change: () -> Unit): View {
        val r = Ui.row(this).apply { gravity = Gravity.CENTER_VERTICAL }
        r.addView(View(this).apply {
            background = Ui.rounded(color, dp(8).toFloat(), Palette.LINE, dp(1))
            setOnClickListener { change() }
        }, Ui.lp(dp(38), dp(38)))
        r.addView(Ui.text(this, label, 14f).apply { setPadding(dp(10), 0, dp(6), 0); setOnClickListener { change() } }, Ui.lp(0, -2, 1f))
        r.addView(small(if (on) "✓ Appliquer" else "Garder", if (on) Ui.Style.CHIP_ON else Ui.Style.CHIP) { toggle() }, Ui.lp(-2, dp(40)))
        return r
    }

    private fun pieceCard(p: Piece): View {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(Palette.BG, dp(12).toFloat(), if (p.include) Palette.ACCENT else Palette.LINE, dp(1))
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val r = Ui.row(this).apply { gravity = Gravity.CENTER_VERTICAL }
        if (p.photo != null) r.addView(ImageView(this).apply {
            setImageBitmap(p.photo); scaleType = ImageView.ScaleType.FIT_CENTER
            background = Ui.rounded(Color.WHITE, dp(6).toFloat())
        }, Ui.lp(dp(52), dp(52)).apply { rightMargin = dp(8) })
        else r.addView(View(this).apply { background = Ui.rounded(p.color, dp(8).toFloat(), Palette.LINE, dp(1)) }, Ui.lp(dp(30), dp(30)).apply { rightMargin = dp(8) })
        val t = FurnitureCatalog.byId(p.type)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.text(this, "${t.emoji}  ${t.label}" + (if (p.count > 1) " × ${p.count}" else "") + (if (p.existing != null) "  ·  déjà là" else ""), 14.5f, Palette.TEXT, true))
        val dims = "${Geo.cm(p.w)} × ${Geo.cm(p.d)} × ${Geo.cm(p.h)} cm"
        col.addView(Ui.text(this, (if (p.working) "⏳ " else "") + p.status + "\n" + dims, 12.5f, Palette.TEXT_SOFT))
        r.addView(col, Ui.lp(0, -2, 1f))
        r.addView(small(if (p.include) "✓" else "—", if (p.include) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
            p.include = !p.include; buildPanel(); refreshPreview()
        }, Ui.lp(dp(48), dp(40)))
        c.addView(r, Ui.lp(-1, -2))
        val bs = ArrayList<Button>()
        if (p.modelable) bs.add(small(if (p.model != null || p.texture != null) "📷  Autre photo" else "📷  Photos") { openPicker(p) })
        if (p.page != null) bs.add(small("🔗  Produit") { openUrl(p.page!!) })
        if (p.model != null || p.texture != null) bs.add(small("↺  Forme simple") {
            dropModel(p); p.status = if (p.existing != null) "Déjà dans la pièce" else "Nouveau · forme du catalogue"; buildPanel(); refreshPreview()
        })
        if (p.existing == null) bs.add(small("✕") { pieces.remove(p); dropModel(p); buildPanel(); refreshPreview() })
        if (bs.isNotEmpty()) c.addView(Ui.buttonRow(this, *bs.toTypedArray()), Ui.lp(-1, -2).apply { topMargin = dp(6) })
        return c
    }

    private fun dropModel(p: Piece) {
        p.model?.let { m -> if (m in newModels) { ModelStore.delete(m); newModels.remove(m) } }
        p.model = null
        p.texture = null
        p.photo = null
        p.page = null
        p.site = null
        val f = face()
        val fu = p.existing?.let { project.furn(it) }
        if (fu != null) { p.w = fu.w; p.d = fu.d; p.h = fu.h }
        else if (f != null) { val s = RoomPlanner.sizeFor(p.type, f.points); p.w = s[0]; p.d = s[1]; p.h = s[2] }
    }

    private fun pickWallColor() {
        val lk = look ?: return
        val choices = (lk.palette.toList() + listOfNotNull(lk.wall) + listOf(0xFFFFFFFF.toInt(), 0xFFF2EEE8.toInt(), project.wallColor)).distinct().toIntArray()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(12), dp(20), dp(4)) }
        lateinit var dlg: android.app.AlertDialog
        box.addView(Ui.swatches(this, choices, wallColor ?: 0) { c -> wallColor = c; applyWalls = true; dlg.dismiss(); buildPanel(); refreshPreview() })
        dlg = Ui.dialog(this).setTitle("Couleur des murs de la pièce").setView(box).setNegativeButton("Fermer", null).show()
    }

    private fun pickFloor() {
        val floors = TextureLib.builtins.filter { it.uses and TextureLib.FLOOR != 0 }
        val labels = floors.map { it.label } + listOf("Couleur unie (${floorColor?.let { ColorTools.name(it) } ?: "bois"})")
        Ui.dialog(this).setTitle("Sol de la pièce").setItems(labels.toTypedArray()) { _, i ->
            floorTex = if (i < floors.size) floors[i].key else null
            if (i >= floors.size && floorColor == null) floorColor = look?.wood ?: project.floorColor
            applyFloor = true
            buildPanel(); refreshPreview()
        }.show()
    }

    private fun addPieceDialog() {
        val list = FurnitureCatalog.types.filter { !FurnitureCatalog.isOutdoor(it.id) && it.id !in NOT_MODEL }
        Ui.dialog(this).setTitle("Ajouter un meuble").setItems(list.map { "${it.emoji}  ${it.label}  ·  ${it.category}" }.toTypedArray()) { _, i ->
            val f = face() ?: return@setItems
            val t = list[i]
            val p = Piece(t.id, if (t.id == "chaise") 2 else 1, null)
            val s = RoomPlanner.sizeFor(t.id, f.points)
            p.w = s[0]; p.d = s[1]; p.h = s[2]
            val lk = look
            val (c1, c2) = if (lk != null) RoomLooks.colorFor(t.id, lk, pieces.size) else (t.color to t.color2)
            p.color = c1; p.color2 = c2
            p.manual = true
            p.status = "Nouveau · forme du catalogue"
            p.query = queryFor(p)
            pieces.add(p)
            buildPanel(); refreshPreview()
        }.show()
    }

    private fun openUrl(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) { Ui.toast(this, "Impossible d'ouvrir le lien") }
    }

    // ================================================================== aperçu

    private fun refreshPreview() {
        main.removeCallbacks(previewTask)
        main.postDelayed(previewTask, 90)
    }

    private fun rebuildPreview() {
        if (closed) return
        val copy = try { ProjectJson.fromJson(ProjectJson.toJson(project)) } catch (e: Exception) { return }
        val added = applyTo(copy)
        preview.show(SceneBuilder.build(copy, true, false, -1L, true, -1L, false))
        val models = pieces.count { it.include && (it.model != null || it.texture != null) }
        summary.text = "$roomName · ${look?.label ?: "sans inspiration"}\n" +
            "$added meuble(s) ajouté(s) · $models d'après une photo"
    }

    /** Applique l'inspiration à [t] (le projet, ou sa copie pour l'aperçu). Renvoie le nombre de meubles ajoutés. */
    private fun applyTo(t: Project): Int {
        val f = t.roomsOf(li).firstOrNull { it.key == roomKey } ?: return 0
        val lk = look
        if (lk != null && (applyWalls || applyFloor)) {
            val ft = if (applyFloor) floorTex else null
            t.setStyle(f, li, RoomStyle(
                "", li, 0f, 0f, lk.label, source,
                if (applyWalls) (wallColor ?: lk.wall) else null, null, 0.5f,
                if (applyFloor) (floorColor ?: lk.floor ?: t.floorColor) else null, ft, TextureLib.builtin(ft)?.scale ?: 1.2f
            ))
        }
        val inRoom = RoomPlanner.furnitureIn(f.points, t.furniture)
        if (recolor && lk != null) RoomLooks.recolor(inRoom.filter { fu -> pieces.none { it.existing == fu.id && it.include && (it.model != null || it.texture != null) } }, lk)
        for (p in pieces) {
            if (!p.include || p.existing == null) continue
            val fu = t.furn(p.existing) ?: continue
            dress(fu, p)
        }
        val news = pieces.filter { it.include && it.existing == null }
        var added = 0
        if (news.isNotEmpty()) {
            val specs = news.map { PieceSpec(it.type, it.w, it.d, it.h, it.count) }
            val keep = RoomPlanner.furnitureIn(f.points, t.furniture)
            for (q in RoomPlanner.layout(f.points, t.walls, t.openings, keep, specs)) {
                val p = news[q.spec]
                val cat = FurnitureCatalog.byId(p.type)
                val fu = Furniture(t.newId(), p.type, q.x, q.y, q.rotation, q.w, q.d, p.h, p.color, p.color2, false, cat.elevation)
                dress(fu, p)
                fu.w = q.w
                fu.d = q.d
                t.furniture.add(fu)
                added++
            }
        }
        t.revision++
        return added
    }

    private fun dress(fu: Furniture, p: Piece) {
        if (p.model != null || p.texture != null || p.existing == null) { fu.color = p.color; fu.color2 = p.color2 }
        if (p.model != null) {
            fu.model = p.model
            fu.w = p.w; fu.d = p.d; fu.h = p.h
            fu.name = p.label + (p.site?.let { " · $it" } ?: "")
        }
        if (p.texture != null) {
            fu.texture = p.texture
            fu.texScale = p.texScale
            fu.texColor = p.texColor
        }
    }

    // ================================================================== recherche de photos

    private fun toImg(src: Bitmap, maxSide: Int): Img {
        val k = min(1f, maxSide.toFloat() / max(src.width, src.height))
        val b = if (k < 1f) Bitmap.createScaledBitmap(src, max(1, (src.width * k).toInt()), max(1, (src.height * k).toInt()), true) else src
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return Img(b.width, b.height, px)
    }

    private fun partsFor(p: Piece, w: Float) =
        FurnitureCatalog.parts(Furniture(0, p.type, 0f, 0f, 0f, w, p.d, p.h, p.color, p.color2))

    /** Note d'une photo pour ce meuble (0 à 1). */
    private fun rateFor(p: Piece, bmp: Bitmap): Float {
        val img = toImg(bmp, 220)
        if (p.type in RUGS) {
            val cut = PhotoModeler.cutout(img)
            val colorScore = if (cut == null) 0.4f else (1f - ColorTools.dist(cut.main, p.color) / 240f).coerceIn(0f, 1f)
            return 0.5f + 0.5f * colorScore
        }
        return PhotoModeler.rate(img, partsFor(p, p.w), p.w, p.d, p.h, p.color)
    }

    /** Cherche des photos et les note (bloquant). [onEach] est appelé sur le fil principal à chaque vignette prête. */
    private fun loadCandidates(p: Piece, query: String, onEach: (() -> Unit)?) {
        val found = WebImageSearch.search(query, 24)
        val list = found.map { Candidate(it) }
        synchronized(p.candidates) { p.candidates.clear(); p.candidates.addAll(list) }
        p.searched = true
        if (onEach != null) main.post { onEach() }
        val jobs = ArrayList<Future<*>>()
        for (c in list) jobs.add(pool.submit(Runnable {
            try {
                val bytes = WebImageSearch.download(c.web.thumb, 3_000_000)
                val bmp = InspirationImporter.decode(bytes, 360)
                if (bmp == null) c.failed = true else {
                    c.thumb = bmp
                    c.score = rateFor(p, bmp)
                }
            } catch (e: Exception) {
                c.failed = true
            }
            if (onEach != null && !closed) main.post { onEach() }
        }))
        for (j in jobs) try { j.get() } catch (_: Exception) {}
    }

    /** Fabrique le modèle d'un meuble d'après une photo (bloquant). Renvoie un message d'erreur ou null. */
    private fun modelFrom(p: Piece, full: Bitmap, web: WebImage?): String? {
        val img = toImg(full, 640)
        val cut = PhotoModeler.cutout(img) ?: return "meuble introuvable sur la photo"
        val thumb = try {
            val sx = full.width.toFloat() / img.w
            val r = Rect((cut.x0 * sx).toInt(), (cut.y0 * sx).toInt(), ((cut.x1 + 1) * sx).toInt().coerceAtMost(full.width), ((cut.y1 + 1) * sx).toInt().coerceAtMost(full.height))
            val sub = Bitmap.createBitmap(full, r.left, r.top, max(1, r.width()), max(1, r.height()))
            val k = 200f / max(sub.width, sub.height)
            if (k < 1f) Bitmap.createScaledBitmap(sub, max(1, (sub.width * k).toInt()), max(1, (sub.height * k).toInt()), true) else sub
        } catch (e: Exception) { null }
        if (p.type in RUGS) {
            // tapis : le motif de la photo devient sa matière
            val sx = full.width.toFloat() / img.w
            val side = (min(cut.bw, cut.bh) * 0.6f * sx).toInt().coerceAtLeast(16)
            val cx = ((cut.x0 + cut.x1) / 2f * sx).toInt()
            val cy = ((cut.y0 + cut.y1) / 2f * sx).toInt()
            val r = Rect((cx - side / 2).coerceAtLeast(0), (cy - side / 2).coerceAtLeast(0), (cx + side / 2).coerceAtMost(full.width), (cy + side / 2).coerceAtMost(full.height))
            val key = try { TextureLib.importPhoto(this, full, r, true) } catch (e: Exception) { null } ?: return "motif impossible à extraire"
            val avg = TextureLib.load(this, key)?.let { b -> TextureLib.average(b).also { b.recycle() } } ?: cut.main
            main.post {
                dropModel(p)
                p.texture = key; p.texScale = max(0.6f, min(p.w, p.d) * 0.7f); p.texColor = avg
                p.color = cut.main; p.color2 = cut.second
                p.photo = thumb; p.page = web?.page ?: web?.full; p.site = web?.site
                p.status = "Motif d'après une photo" + (p.site?.let { " · $it" } ?: "")
            }
            return null
        }
        val fu = p.existing?.let { project.furn(it) }
        val t = FurnitureCatalog.byId(p.type)
        val maxW = if (fu != null) fu.w * 1.3f else max(p.w * 1.3f, t.w)
        val res = PhotoModeler.model(img, cut, { w -> partsFor(p, w) }, p.w, p.d, p.h, p.type !in ASYM, true, maxW)
        if (!res.carved && cut.quality < 0.45f) return "photo trop chargée (fond non uni)"
        val id = "m_" + UserLibrary.newId() + (System.nanoTime() % 100000)
        ModelStore.save(id, res.mesh)
        main.post {
            dropModel(p)
            newModels.add(id)
            p.model = id
            p.w = res.w; p.d = res.d; p.h = res.h
            p.color = res.color; p.color2 = res.color2
            p.photo = thumb
            p.page = web?.page ?: web?.full
            p.site = web?.site
            p.include = true
            p.status = "Modèle 3D d'après une photo" + (p.site?.let { " · $it" } ?: "") +
                if (res.carved) "" else " (forme type, couleurs de la photo)"
        }
        return null
    }

    private fun fetchFull(c: Candidate): Bitmap? {
        try {
            val b = InspirationImporter.decode(WebImageSearch.download(c.web.full, 10_000_000), 900)
            if (b != null) return b
        } catch (_: Exception) {
        }
        return c.thumb ?: try { InspirationImporter.decode(WebImageSearch.download(c.web.thumb, 3_000_000), 600) } catch (e: Exception) { null }
    }

    /** Tous les meubles : recherche, choix de la meilleure photo, modèle 3D. */
    private fun generateAll() {
        val todo = pieces.filter { it.include && it.modelable && it.model == null && it.texture == null }
        if (todo.isEmpty()) return
        autoRunning = true
        buildPanel()
        Thread {
            var ok = 0
            var errors = 0
            for ((i, p) in todo.withIndex()) {
                if (closed) break
                p.working = true
                say("${i + 1}/${todo.size} · ${p.label} : recherche de photos…")
                try {
                    if (!p.searched || p.candidates.isEmpty()) loadCandidates(p, p.query, null)
                    val best = synchronized(p.candidates) { p.candidates.filter { !it.failed && it.score > 0.2f }.sortedByDescending { it.score } }
                    var done = false
                    for (c in best.take(3)) {
                        if (closed) break
                        say("${i + 1}/${todo.size} · ${p.label} : modèle 3D d'après ${c.web.site.ifEmpty { "une photo" }}…")
                        val full = fetchFull(c) ?: continue
                        if (modelFrom(p, full, c.web) == null) { done = true; break }
                    }
                    if (done) ok++ else { errors++; main.post { p.status = "Aucune photo exploitable · essaie « 📷 Photos »" } }
                } catch (e: Exception) {
                    errors++
                    main.post { p.status = e.message ?: "Recherche impossible" }
                }
                p.working = false
                main.post { if (!closed) { buildPanel(); refreshPreview() } }
            }
            main.post {
                autoRunning = false
                setStatus(null)
                if (!closed) {
                    buildPanel(); refreshPreview()
                    Ui.toast(this, if (errors == 0) "$ok modèle(s) 3D créé(s) ✓" else "$ok modèle(s) créé(s), $errors sans photo exploitable")
                }
            }
        }.start()
    }

    private fun say(s: String) { main.post { if (!closed) setStatus(s) } }

    // ================================================================== choix manuel d'une photo

    private fun openPicker(p: Piece) {
        pickerPiece = p
        pickerInspiration = false
        picker.visibility = View.VISIBLE
        pickerQuery.setText(p.query)
        if (!p.searched || p.candidates.isEmpty()) pickerSearch() else fillGrid()
    }

    private fun openInspirationSearch() {
        pickerPiece = null
        pickerInspiration = true
        picker.visibility = View.VISIBLE
        val style = look?.label?.lowercase(Locale.FRANCE)?.takeIf { it != "inspiration" } ?: ""
        pickerQuery.setText(listOf(roomName.lowercase(Locale.FRANCE).takeIf { it != "pièce" } ?: RoomPlanner.categoryLabel(category), style, "décoration intérieure")
            .filter { it.isNotBlank() }.joinToString(" "))
        pickerSearch()
    }

    private fun closePicker() {
        picker.visibility = View.GONE
        pickerPiece = null
        pickerInspiration = false
        Ui.hideKeyboard(pickerQuery)
    }

    private fun pickerSearch() {
        val q = pickerQuery.text.toString().trim()
        if (q.isEmpty()) return
        pickerGrid.removeAllViews()
        pickerInfo.text = "Recherche de « $q »…"
        val p = pickerPiece
        if (p != null) {
            p.query = q
            Thread {
                try {
                    loadCandidates(p, q) { if (pickerPiece === p) fillGrid() }
                    main.post { if (pickerPiece === p) fillGrid() }
                } catch (e: Exception) {
                    main.post { pickerInfo.text = (e.message ?: "Recherche impossible") + "\nVérifie la connexion, ou choisis une photo dans la galerie." }
                }
            }.start()
        } else if (pickerInspiration) {
            Thread {
                try {
                    val found = WebImageSearch.search(q, 30).map { Candidate(it) }
                    main.post { inspResults.clear(); inspResults.addAll(found); fillGrid() }
                    for (c in found) pool.submit(Runnable {
                        try { c.thumb = InspirationImporter.decode(WebImageSearch.download(c.web.thumb, 3_000_000), 360) } catch (e: Exception) { c.failed = true }
                        if (!closed) main.post { if (pickerInspiration) fillGrid() }
                    })
                } catch (e: Exception) {
                    main.post { pickerInfo.text = (e.message ?: "Recherche impossible") + "\nVérifie la connexion, ou choisis une image dans la galerie." }
                }
            }.start()
        }
    }

    private fun fillGrid() {
        val p = pickerPiece
        val list: List<Candidate> = if (p != null) synchronized(p.candidates) { p.candidates.toList() } else inspResults.toList()
        val ready = list.filter { it.thumb != null }
        val sorted = if (p != null) ready.sortedByDescending { it.score } else ready
        val pending = list.count { it.thumb == null && !it.failed }
        pickerInfo.text = when {
            list.isEmpty() -> "Aucun résultat pour l'instant."
            p != null -> "Touche la photo à transformer en modèle 3D pour « ${p.label} ». ⭐ = fond uni et forme proche (conseillée)." +
                if (pending > 0) "  ·  $pending vignette(s) en chargement…" else ""
            else -> "Touche une image : elle devient l'inspiration de la pièce (couleurs, style, meubles repérés)." +
                if (pending > 0) "  ·  $pending en chargement…" else ""
        }
        pickerGrid.removeAllViews()
        val perRow = 4
        var row: LinearLayout? = null
        val bestScore = sorted.firstOrNull()?.score ?: 0f
        sorted.forEachIndexed { i, c ->
            if (i % perRow == 0) {
                val r = Ui.row(this).apply { gravity = Gravity.TOP }
                row = r
                pickerGrid.addView(r, Ui.lp(-1, -2).apply { bottomMargin = dp(10) })
            }
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.rounded(Palette.PANEL, dp(12).toFloat(), Palette.LINE, dp(1))
                setPadding(dp(6), dp(6), dp(6), dp(6))
                setOnClickListener { choose(c) }
            }
            card.addView(ImageView(this).apply {
                setImageBitmap(c.thumb); scaleType = ImageView.ScaleType.FIT_CENTER
                background = Ui.rounded(Color.WHITE, dp(8).toFloat())
            }, Ui.lp(-1, dp(170)))
            val star = p != null && c.score >= bestScore - 0.02f && c.score > 0.5f
            val label = (if (star) "⭐ " else "") + c.web.site.ifEmpty { "photo" } + if (p != null && c.score >= 0f) "  ·  ${(c.score * 100).toInt()} %" else ""
            card.addView(Ui.text(this, label, 12f, Palette.TEXT_SOFT).apply { setSingleLine(true); setPadding(dp(2), dp(4), dp(2), 0) })
            row?.addView(card, Ui.lp(0, -2, 1f).apply { if (i % perRow != 0) leftMargin = dp(10) })
        }
        val rest = sorted.size % perRow
        if (rest != 0) for (k in rest until perRow) row?.addView(View(this), Ui.lp(0, 1, 1f).apply { leftMargin = dp(10) })
    }

    private fun choose(c: Candidate) {
        val p = pickerPiece
        if (p != null) {
            closePicker()
            p.working = true
            buildPanel()
            setStatus("${p.label} : modèle 3D d'après ${c.web.site.ifEmpty { "la photo" }}…")
            Thread {
                val full = fetchFull(c)
                val err = if (full == null) "photo impossible à télécharger" else modelFrom(p, full, c.web)
                main.post {
                    p.working = false
                    setStatus(null)
                    if (err != null) Ui.toast(this, "${p.label} : $err")
                    buildPanel(); refreshPreview()
                }
            }.start()
        } else if (pickerInspiration) {
            closePicker()
            setStatus("Analyse de l'inspiration…")
            Thread {
                var insp: com.ambroise.plan3d.model.Inspiration? = null
                try {
                    val bytes = try { WebImageSearch.download(c.web.full, 10_000_000) } catch (e: Exception) { WebImageSearch.download(c.web.thumb, 3_000_000) }
                    insp = InspirationImporter.fromBytes(this, bytes, c.web.page ?: c.web.full)
                    insp?.let { InspirationAnalyzer.analyze(this, it) }
                } catch (_: Exception) {
                }
                main.post { addInspiration(insp) }
            }.start()
        }
    }

    private fun addInspiration(insp: com.ambroise.plan3d.model.Inspiration?) {
        setStatus(null)
        if (insp == null || !insp.analyzed) { Ui.toast(this, "Impossible d'utiliser cette image"); return }
        project.inspirations.add(insp)
        store.save(project)
        selectSource("insp:${insp.id}")
        Ui.toast(this, "Inspiration ajoutée ✓")
    }

    // ================================================================== galerie

    private fun pickInspirationGallery() {
        galleryPiece = null
        gallery(REQ_GALLERY)
    }

    private fun pickerGallery() {
        val p = pickerPiece
        if (p == null) { pickInspirationGallery(); return }
        galleryPiece = p
        gallery(REQ_PIECE_GALLERY)
    }

    private fun gallery(req: Int) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "image/*" }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, req)
        } catch (e: Exception) {
            Ui.toast(this, "Aucune galerie disponible")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        if (requestCode == REQ_GALLERY) {
            setStatus("Analyse de l'inspiration…")
            Thread {
                val insp = try { InspirationImporter.fromUri(this, uri, "galerie")?.also { InspirationAnalyzer.analyze(this, it) } } catch (e: Exception) { null }
                main.post { addInspiration(insp) }
            }.start()
        } else if (requestCode == REQ_PIECE_GALLERY) {
            val p = galleryPiece ?: return
            closePicker()
            p.working = true
            buildPanel()
            setStatus("${p.label} : modèle 3D d'après ta photo…")
            Thread {
                val bmp = try { contentResolver.openInputStream(uri)?.use { InspirationImporter.decode(it.readBytes(), 900) } } catch (e: Exception) { null }
                val err = if (bmp == null) "photo illisible" else modelFrom(p, bmp, null)
                main.post {
                    p.working = false
                    setStatus(null)
                    if (err != null) Ui.toast(this, "${p.label} : $err")
                    buildPanel(); refreshPreview()
                }
            }.start()
        }
    }

    // ================================================================== fin

    private fun applyAndClose() {
        if (pieces.any { it.working } || autoRunning) {
            Ui.toast(this, "Attends la fin de la création des modèles…")
            return
        }
        val f = face() ?: return
        // version « avant », pour comparer dans le mode cinéma
        try { store.saveSnapshot(project) } catch (_: Exception) {}
        store.save(project.also { applyTo(it) })
        // les modèles faits d'après une photo rejoignent « Mes meubles »
        for (p in pieces) {
            val m = p.model ?: continue
            if (!p.include) continue
            val id = UserLibrary.newId() + (pieces.indexOf(p))
            val thumb = p.photo?.let { b ->
                try {
                    val n = "thumb_$id.jpg"
                    FileOutputStream(File(UserLibrary.dir(this), n)).use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                    n
                } catch (e: Exception) { null }
            }
            val t = FurnitureCatalog.byId(p.type)
            UserLibrary.add(this, LibItem(id, p.label + (p.site?.let { " · $it" } ?: ""), p.type, t.category, p.w, p.d, p.h, p.color, p.color2,
                null, 0.5f, 0, thumb, "Photo internet", "usage personnel", p.site, m))
        }
        // modèles essayés mais pas gardés
        val used = pieces.filter { it.include }.mapNotNull { it.model }.toSet()
        for (m in newModels) if (m !in used) ModelStore.delete(m)
        newModels.clear()
        Ui.toast(this, "Inspiration appliquée à « ${project.roomName(f)} » ✓")
        setResult(RESULT_OK)
        finish()
    }

    private fun cancel() {
        val made = newModels.isNotEmpty()
        val quit = {
            for (m in newModels) ModelStore.delete(m)
            newModels.clear()
            setResult(RESULT_CANCELED)
            finish()
        }
        if (!made) { quit(); return }
        Ui.dialog(this)
            .setTitle("Quitter sans appliquer ?")
            .setMessage("Les modèles 3D créés ici seront perdus.")
            .setPositiveButton("Quitter") { _, _ -> quit() }
            .setNegativeButton("Rester", null)
            .show()
    }
}
