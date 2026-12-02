package com.ambroise.plan3d.inspi

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.text.TextUtils
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.ambroise.plan3d.editor.EditorState
import com.ambroise.plan3d.model.Bounds
import com.ambroise.plan3d.model.AiStyle
import com.ambroise.plan3d.model.ColorTools
import com.ambroise.plan3d.model.DetectedItem
import com.ambroise.plan3d.model.FurnitureCatalog
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.Inspiration
import com.ambroise.plan3d.model.Project
import com.ambroise.plan3d.model.ProjectStore
import com.ambroise.plan3d.model.StylePreset
import com.ambroise.plan3d.model.StylePresets
import com.ambroise.plan3d.model.Vec2
import com.ambroise.plan3d.ui.Exporter
import com.ambroise.plan3d.ui.Palette
import com.ambroise.plan3d.ui.Ui
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Inspirations d'un projet : images importées (Pinterest, galerie, liens, photos),
 * ambiance détectée, palette, meubles et peintures à acheter, styles prêts à l'emploi,
 * pipette couleur, planche d'ambiance à exporter, et application du style au projet.
 */
class InspirationActivity : Activity() {

    companion object {
        const val EXTRA_ID = "projectId"
        private const val REQ_GALLERY = 41
        private const val REQ_PHOTO = 42
        private const val REQ_PERM_CAMERA = 43
        private const val REQ_ROOM = 44
    }

    private lateinit var store: ProjectStore
    private lateinit var project: Project
    private lateinit var grid: LinearLayout
    private lateinit var panel: LinearLayout
    private lateinit var status: TextView
    private val thumbs = HashMap<String, Bitmap>()
    private var cameraUri: Uri? = null
    @Volatile private var busy = false

    private fun dp(v: Int) = Ui.dp(this, v)

    // ================================================================== construction

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ProjectStore(this)
        val id = intent.getStringExtra(EXTRA_ID)
        val p = if (id != null) store.load(id) else null
        if (p == null) {
            finish()
            return
        }
        project = p

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }
        root.addView(buildTopBar(), Ui.lp(-1, dp(60)))

        val body = Ui.row(this).apply { gravity = Gravity.NO_GRAVITY }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        status = Ui.text(this, "", 14f, Palette.ACCENT, true).apply {
            setPadding(dp(24), dp(10), dp(24), 0)
            visibility = View.GONE
        }
        left.addView(status)
        val scroll = ScrollView(this)
        grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(24))
        }
        scroll.addView(grid, FrameLayout.LayoutParams(-1, -2))
        left.addView(scroll, Ui.lp(-1, 0, 1f))
        body.addView(left, Ui.lp(0, -1, 1f))

        val pscroll = ScrollView(this).apply { setBackgroundColor(Palette.PANEL) }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(6), dp(18), dp(28))
        }
        pscroll.addView(panel, FrameLayout.LayoutParams(-1, -2))
        body.addView(pscroll, Ui.lp(dp(420), -1))
        root.addView(body, Ui.lp(-1, 0, 1f))
        setContentView(root)

        refresh()
        analyzePending()
    }

    private fun buildTopBar(): View {
        val bar = Ui.row(this).apply {
            setBackgroundColor(Palette.BAR)
            setPadding(dp(8), 0, dp(10), 0)
        }
        bar.addView(Ui.button(this, "‹  Plan", Ui.Style.DARK) { done() }, Ui.lp(-2, dp(44)).apply { leftMargin = dp(6) })
        bar.addView(Ui.text(this, "✨  Inspirations · ${project.name}", 18f, Color.WHITE, true).apply {
            setPadding(dp(14), 0, dp(8), 0)
            gravity = Gravity.CENTER_VERTICAL
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            minWidth = dp(90)
        }, Ui.lp(0, -1, 1f))
        val actions = Ui.row(this)
        bar.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(actions) }, Ui.lp(-2, -1))
        fun add(v: View) = actions.addView(v, Ui.lp(-2, dp(44)).apply { leftMargin = dp(6) })
        add(Ui.button(this, "📌  Pinterest", Ui.Style.DARK) { openPinterest() })
        add(Ui.button(this, "🖼️  Galerie", Ui.Style.PRIMARY) { pickGallery() })
        add(Ui.button(this, "🔗  Lien", Ui.Style.DARK) { askLink() })
        add(Ui.button(this, "📷  Photo", Ui.Style.DARK) { takePhoto() })
        add(Ui.button(this, "⤓  Planche", Ui.Style.DARK) { exportMoodboard() })
        return bar
    }

    private fun done() {
        store.save(project)
        setResult(RESULT_OK)
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        done()
    }

    override fun onPause() {
        super.onPause()
        if (::project.isInitialized) store.save(project)
    }

    private fun setStatus(s: String?) {
        status.text = s ?: ""
        status.visibility = if (s == null) View.GONE else View.VISIBLE
    }

    // ================================================================== agrégats

    private fun aggregatePalette(): Pair<IntArray, FloatArray> {
        val cols = ArrayList<Int>()
        val ws = ArrayList<Float>()
        fun addC(c: Int, w: Float) {
            val i = cols.indexOfFirst { ColorTools.dist(it, c) < 40f }
            if (i >= 0) ws[i] += w else { cols.add(c); ws.add(w) }
        }
        val analyzed = project.inspirations.filter { it.analyzed }
        val n = maxOf(1, analyzed.size)
        for (insp in analyzed) insp.palette.forEachIndexed { i, c -> addC(c, insp.weights.getOrElse(i) { 0f } / n) }
        for (c in project.palette) addC(c, 0.12f)
        val order = cols.indices.sortedByDescending { ws[it] }.take(8)
        return Pair(IntArray(order.size) { cols[order[it]] }, FloatArray(order.size) { ws[order[it]] })
    }

    private fun aggregateTags(): List<String> {
        val count = HashMap<String, Int>()
        for (i in project.inspirations) for (t in i.tags) count[t] = (count[t] ?: 0) + 1
        return count.entries.sortedByDescending { it.value }.map { it.key }.take(12)
    }

    private fun aggregateItems(): List<DetectedItem> {
        val m = LinkedHashMap<String, DetectedItem>()
        for (i in project.inspirations) for (item in i.items) {
            val prev = m[item.type]
            if (prev == null || prev.confidence < item.confidence) m[item.type] = item
        }
        return m.values.sortedByDescending { it.confidence }
    }

    private fun topStyle(): ColorTools.StyleScore? {
        val (cols, ws) = aggregatePalette()
        if (cols.isEmpty()) return null
        return ColorTools.styles(cols, ws, aggregateTags()).firstOrNull()
    }

    // ================================================================== affichage

    private fun refresh() {
        buildGrid()
        buildPanel()
    }

    private fun thumb(insp: Inspiration): Bitmap? =
        thumbs[insp.id] ?: InspirationImporter.loadBitmap(this, insp, 520)?.also { thumbs[insp.id] = it }

    private fun buildGrid() {
        grid.removeAllViews()
        val list = project.inspirations.sortedByDescending { it.added }
        if (list.isEmpty()) {
            grid.addView(Ui.tip(this,
                "Aucune inspiration pour l'instant.\n\n" +
                    "• Depuis Pinterest : ouvre une épingle › Partager › « Inspiration Plan 3D ». Ça marche aussi depuis Instagram, Chrome ou la galerie.\n" +
                    "• Ou utilise les boutons en haut : Galerie, Lien (colle l'adresse d'une épingle ou d'une page), Photo.\n\n" +
                    "L'appli analyse chaque image sans connexion : couleurs, style, matières et meubles reconnus."
            ).apply { textSize = 15.5f }, Ui.lp(-1, -2))
            return
        }
        val perRow = 3
        var row: LinearLayout? = null
        list.forEachIndexed { i, insp ->
            if (i % perRow == 0) {
                val r = Ui.row(this).apply { gravity = Gravity.TOP }
                row = r
                grid.addView(r, Ui.lp(-1, -2).apply { bottomMargin = dp(14) })
            }
            row?.addView(card(insp), Ui.lp(0, -2, 1f).apply { if (i % perRow != 0) leftMargin = dp(14) })
        }
        val rest = list.size % perRow
        if (rest != 0) for (k in rest until perRow) row?.addView(View(this), Ui.lp(0, 1, 1f).apply { leftMargin = dp(14) })
    }

    private fun card(insp: Inspiration): View {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(Palette.PANEL, dp(14).toFloat(), Palette.LINE, dp(1))
            setPadding(dp(8), dp(8), dp(8), dp(10))
            isClickable = true
            setOnClickListener { showDetail(insp) }
            setOnLongClickListener { confirmDelete(insp); true }
        }
        val iv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            background = Ui.rounded(Palette.PLAN_BG, dp(10).toFloat())
            thumb(insp)?.let { setImageBitmap(it) }
        }
        c.addView(iv, Ui.lp(-1, dp(200)))
        if (insp.analyzed && insp.palette.isNotEmpty()) {
            val strip = Ui.row(this).apply { clipToOutline = true; background = Ui.rounded(Palette.PANEL, dp(6).toFloat()) }
            insp.palette.forEachIndexed { i, col ->
                strip.addView(View(this).apply { setBackgroundColor(col) }, Ui.lp(0, dp(16), maxOf(0.04f, insp.weights.getOrElse(i) { 0.1f })))
            }
            c.addView(strip, Ui.lp(-1, dp(16)).apply { topMargin = dp(8) })
            val aiTop = AiStyle.styleRanking(insp.ai).firstOrNull()
            val styleLabel = if (aiTop != null) "🤖 ${AiStyle.styleLabel(aiTop.first)} ${(aiTop.second * 100).toInt()} %" else ColorTools.styles(insp.palette, insp.weights, insp.tags).first().label
            val room = AiStyle.roomRanking(insp.ai).firstOrNull()?.takeIf { it.second >= 0.5f }?.let { " · ${AiStyle.roomLabel(it.first)}" } ?: ""
            val emojis = insp.items.take(6).joinToString(" ") { FurnitureCatalog.byId(it.type).emoji }
            c.addView(Ui.text(this, styleLabel + room + if (emojis.isNotEmpty()) "   $emojis" else "", 14f, Palette.TEXT, true).apply {
                setPadding(dp(2), dp(8), dp(2), 0)
            })
        } else {
            c.addView(Ui.text(this, "Analyse en cours…", 13f, Palette.TEXT_SOFT).apply { setPadding(dp(2), dp(8), dp(2), 0) })
        }
        return c
    }

    private fun buildPanel() {
        panel.removeAllViews()
        fun add(v: View, top: Int = 8) = panel.addView(v, Ui.lp(-1, -2).apply { topMargin = dp(top) })
        fun addButtons(vararg b: Button) = panel.addView(Ui.buttonRow(this, *b), Ui.lp(-1, -2).apply { topMargin = dp(8) })

        val (cols, ws) = aggregatePalette()
        val tags = aggregateTags()
        val items = aggregateItems()

        // ---- Ambiance
        add(Ui.section(this, "Ambiance détectée"), 0)
        if (cols.isEmpty()) {
            add(Ui.tip(this, "Ajoute des images : l'appli en déduit le style, la palette, les matières et une liste d'achats."), 0)
        } else {
            val ai = AiStyle.mean(project.inspirations.filter { it.analyzed })
            if (ai != null) {
                add(Ui.text(this, "🤖 Style reconnu par l'IA (entraînée sur 4 000 photos d'intérieur)", 13f, Palette.TEXT_SOFT, true), 4)
                for ((id, pr) in AiStyle.styleRanking(ai).take(3)) add(styleBar(AiStyle.styleLabel(id), pr), 4)
                add(Ui.text(this, "D'après les couleurs", 13f, Palette.TEXT_SOFT, true), 12)
            }
            val styles = ColorTools.styles(cols, ws, tags).take(3)
            for (s in styles) add(styleBar(s.label, s.score), 4)
            if (tags.isNotEmpty()) {
                add(Ui.text(this, "Matières et détails repérés", 13f, Palette.TEXT_SOFT, true), 14)
                add(Ui.text(this, tags.joinToString("  ·  "), 14f, Palette.TEXT), 4)
            }
        }

        // ---- Palette
        if (cols.isNotEmpty()) {
            add(Ui.section(this, "Palette"))
            for (c in cols) add(colorRow(c, Ui.text(this, "${ColorTools.name(c)}   ${ColorTools.hex(c)}", 14f)), 4)
            add(Ui.text(this, "Touche une image pour prendre une couleur à la pipette.", 12.5f, Palette.TEXT_SOFT), 8)

            add(Ui.section(this, "Mon projet"))
            addButtons(Ui.button(this, "🏠  Appliquer à une pièce…", Ui.Style.PRIMARY) { pickRoom() })
            addButtons(Ui.button(this, "✨  Appliquer à toute la maison") { confirmApplyPalette(cols) })
            if (items.isNotEmpty()) {
                addButtons(Ui.button(this, "➕  Ajouter les meubles repérés au plan") { addMissingFurniture(items) })
            }
        }

        // ---- Meubles à acheter
        if (items.isNotEmpty()) {
            val style = topStyle()?.label?.lowercase(Locale.FRANCE) ?: ""
            add(Ui.section(this, "Meubles à acheter"))
            for (item in items) {
                val t = FurnitureCatalog.byId(item.type)
                val dims = suggestedDims(item.type)
                val colorName = ColorTools.name(item.color)
                add(colorRow(item.color, Ui.text(this, "${t.emoji}  ${t.label} ${colorName}\n" +
                    "≈ ${Geo.cm(dims[0])} × ${Geo.cm(dims[1])} × ${Geo.cm(dims[2])} cm (L × P × H, adapté à ta pièce)", 14f)), 10)
                val q = "${t.label.lowercase(Locale.FRANCE)} $colorName $style".trim()
                addButtons(
                    smallButton("IKEA") { openUrl("https://www.ikea.com/fr/fr/search/?q=" + Uri.encode(q)) },
                    smallButton("Amazon") { openUrl("https://www.amazon.fr/s?k=" + Uri.encode(q)) },
                    smallButton("Google") { openUrl("https://www.google.com/search?tbm=shop&q=" + Uri.encode(q)) },
                    smallButton("＋ Plan") { addOne(item) }
                )
            }
        }

        // ---- Peintures
        if (cols.isNotEmpty()) {
            add(Ui.section(this, "Peintures"))
            val area = ColorTools.wallArea(project)
            val paints = LinkedHashSet<Int>()
            ColorTools.wallCandidate(cols)?.let { paints.add(it) }
            ColorTools.accents(cols).take(2).forEach { paints.add(it) }
            if (paints.isEmpty()) paints.add(cols[0])
            paints.forEachIndexed { i, c ->
                val role = if (i == 0 && ColorTools.wallCandidate(cols) == c) "murs" else "mur d'accent"
                val litres = if (role == "murs") ColorTools.paintLiters(area) else ColorTools.paintLiters(area / 4f)
                val surface = if (role == "murs") area else area / 4f
                val txt = "${ColorTools.name(c).replaceFirstChar { it.uppercase() }} · ${ColorTools.hex(c)}\n" +
                    (if (surface > 0f) "≈ ${Ui.fmt(litres)} L pour ${Ui.fmt(surface)} m² ($role, 2 couches)" else "Dessine ou scanne une pièce pour calculer la quantité")
                add(colorRow(c, Ui.text(this, txt, 14f)), 10)
                addButtons(smallButton("Chercher cette teinte") { openUrl("https://www.google.com/search?tbm=shop&q=" + Uri.encode("peinture murale ${ColorTools.name(c)}")) })
            }
            add(Ui.text(this, "En magasin, montre le code couleur ou une photo : les machines à teinter trouvent la nuance la plus proche.", 12.5f, Palette.TEXT_SOFT), 8)
        }

        // ---- Styles prêts à l'emploi
        add(Ui.section(this, "Styles prêts à l'emploi"))
        val presets = StylePresets.all
        var i = 0
        while (i < presets.size) {
            val row = presets.subList(i, minOf(i + 2, presets.size)).map { ps ->
                Ui.button(this, ps.label, Ui.Style.CHIP) { confirmPreset(ps) }.apply { textSize = 13.5f }
            }.toMutableList()
            while (row.size < 2) row.add(Ui.button(this, "", Ui.Style.CHIP) {}.apply { visibility = View.INVISIBLE })
            addButtons(*row.toTypedArray())
            i += 2
        }
        add(Ui.text(this, "Le rendu photoréaliste généré par IA n'est pas disponible hors ligne.", 12f, Palette.TEXT_SOFT), 14)
    }

    private fun smallButton(label: String, onClick: () -> Unit): Button =
        Ui.button(this, label, Ui.Style.SECONDARY, onClick).apply { textSize = 13f; setPadding(dp(6), dp(4), dp(6), dp(4)) }

    private fun colorRow(c: Int, label: TextView): View {
        val r = Ui.row(this)
        r.addView(View(this).apply {
            background = Ui.rounded(c, dp(8).toFloat(), Palette.LINE, dp(1))
        }, Ui.lp(dp(40), dp(40)))
        r.addView(label.apply { setPadding(dp(12), 0, 0, 0) }, Ui.lp(0, -2, 1f))
        return r
    }

    private fun styleBar(label: String, score: Float): View {
        val r = Ui.row(this)
        r.addView(Ui.text(this, label, 14f, Palette.TEXT, true), Ui.lp(dp(130), -2))
        val track = FrameLayout(this).apply { background = Ui.rounded(Palette.BG, dp(6).toFloat()) }
        val fill = View(this).apply { background = Ui.rounded(Palette.ACCENT, dp(6).toFloat()) }
        track.addView(fill, FrameLayout.LayoutParams(0, -1))
        track.post { fill.layoutParams = FrameLayout.LayoutParams((track.width * score).toInt(), -1) }
        r.addView(track, Ui.lp(0, dp(12), 1f))
        r.addView(Ui.text(this, "${(score * 100).toInt()} %", 13f, Palette.TEXT_SOFT).apply { gravity = Gravity.END }, Ui.lp(dp(52), -2))
        return r
    }

    // ================================================================== import

    private fun pickGallery() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        @Suppress("DEPRECATION")
        startActivityForResult(i, REQ_GALLERY)
    }

    private fun takePhoto() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_PERM_CAMERA)
            return
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "inspiration_${System.currentTimeMillis()}.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Plan3D")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri == null) {
            Ui.toast(this, "Impossible de préparer la photo")
            return
        }
        cameraUri = uri
        val i = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, uri)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, REQ_PHOTO)
        } catch (e: Exception) {
            Ui.toast(this, "Aucune appli photo trouvée")
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERM_CAMERA && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) takePhoto()
    }

    private fun askLink() {
        val clip = (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
        val clipText = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(this)?.toString() else null
        val input = Ui.edit(this).apply {
            hint = "https://pin.it/…  ou l'adresse d'une page"
            setSingleLine(true)
            clipText?.let { InspirationImporter.extractUrl(it) }?.let { setText(it) }
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(22), dp(8), dp(22), 0)
            addView(input)
        }
        Ui.dialog(this)
            .setTitle("Importer depuis un lien")
            .setMessage("Épingle Pinterest, publication Instagram, page d'une boutique ou lien direct vers une image.")
            .setView(box)
            .setPositiveButton("Importer") { _, _ ->
                val url = InspirationImporter.extractUrl(input.text.toString())
                if (url == null) Ui.toast(this, "Ce n'est pas un lien valide")
                else runImport("Récupération de l'image…") {
                    val insp = InspirationImporter.fromUrl(this, url) ?: throw IllegalStateException("Je n'ai pas trouvé d'image sur cette page")
                    listOf(insp)
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun openPinterest() {
        val app = packageManager.getLaunchIntentForPackage("com.pinterest")
        val q = topStyle()?.label?.let { "salon $it" } ?: "décoration intérieure"
        try {
            if (app != null) startActivity(app) else openUrl("https://www.pinterest.fr/search/pins/?q=" + Uri.encode(q))
            Ui.toast(this, "Sur une épingle : Partager › « Inspiration Plan 3D »")
        } catch (e: Exception) {
            Ui.toast(this, "Impossible d'ouvrir Pinterest")
        }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Ui.toast(this, "Aucun navigateur trouvé")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_ROOM) {
            // l'écran de la pièce a enregistré le projet : on repart de cette version
            store.load(project.id)?.let { project = it }
            refresh()
            return
        }
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            REQ_GALLERY -> {
                val uris = ArrayList<Uri>()
                val clip = data?.clipData
                if (clip != null) for (k in 0 until clip.itemCount) clip.getItemAt(k).uri?.let { uris.add(it) }
                else data?.data?.let { uris.add(it) }
                if (uris.isNotEmpty()) runImport("Import de ${uris.size} image(s)…") { uris.mapNotNull { InspirationImporter.fromUri(this, it) } }
            }
            REQ_PHOTO -> {
                val uri = cameraUri ?: return
                runImport("Import de la photo…") { listOfNotNull(InspirationImporter.fromUri(this, uri, "photo")) }
            }
            else -> {}
        }
    }

    /** Importe en arrière-plan, analyse, enregistre et rafraîchit. */
    private fun runImport(message: String, block: () -> List<Inspiration>) {
        if (busy) {
            Ui.toast(this, "Un import est déjà en cours")
            return
        }
        busy = true
        setStatus(message)
        Thread {
            var added: List<Inspiration> = emptyList()
            var error: String? = null
            try {
                added = block()
            } catch (e: Exception) {
                error = e.message ?: "Erreur de connexion"
            }
            runOnUiThread {
                project.inspirations.addAll(added)
                store.save(project)
                refresh()
                if (error != null) Ui.toast(this, error)
                busy = false
                setStatus(null)
                if (added.isNotEmpty()) analyzePending()
            }
        }.start()
    }

    private fun analyzePending() {
        val todo = project.inspirations.filter { !it.analyzed }
        if (todo.isEmpty()) { classifyMissing(); return }
        if (busy) return
        busy = true
        setStatus("Analyse hors ligne : couleurs, style et meubles (${todo.size})…")
        Thread {
            for (insp in todo) InspirationAnalyzer.analyze(this, insp)
            runOnUiThread {
                store.save(project)
                busy = false
                setStatus(null)
                refresh()
            }
        }.start()
    }

    /** Inspirations analysées avant l'arrivée du modèle de style : on les fait passer dedans. */
    private fun classifyMissing() {
        val todo = project.inspirations.filter { it.analyzed && it.ai == null }
        if (todo.isEmpty() || busy) return
        busy = true
        setStatus("🤖 Reconnaissance du style (${todo.size})…")
        Thread {
            for (insp in todo) InspirationImporter.loadBitmap(this, insp, 600)?.let { b -> StyleNet.classify(this, b)?.let { insp.ai = it } }
            runOnUiThread {
                store.save(project)
                busy = false
                setStatus(null)
                refresh()
            }
        }.start()
    }

    private fun confirmDelete(insp: Inspiration) {
        Ui.dialog(this)
            .setTitle("Retirer cette inspiration ?")
            .setPositiveButton("Retirer") { _, _ ->
                project.inspirations.remove(insp)
                InspirationImporter.delete(this, insp)
                thumbs.remove(insp.id)
                store.save(project)
                refresh()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    // ================================================================== détail + pipette

    @SuppressLint("ClickableViewAccessibility")
    private fun showDetail(insp: Inspiration) {
        val bmp = InspirationImporter.loadBitmap(this, insp, 1600) ?: return
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(4))
        }
        val iv = ImageView(this).apply {
            setImageBitmap(bmp)
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = false
        }
        box.addView(iv, Ui.lp(-1, (resources.displayMetrics.heightPixels * 0.55f).toInt()))
        val swatch = View(this).apply { background = Ui.rounded(Color.LTGRAY, dp(8).toFloat()) }
        val label = Ui.text(this, "Pipette : touche l'image pour prendre une couleur", 14f)
        var picked: Int? = null
        val addBtn = Ui.button(this, "＋ Ma palette", Ui.Style.PRIMARY) {
            val c = picked ?: return@button
            if (project.palette.none { ColorTools.dist(it, c) < 20f }) project.palette.add(c)
            store.save(project)
            refresh()
            Ui.toast(this, "${ColorTools.name(c)} ajouté à ta palette")
        }
        addBtn.visibility = View.INVISIBLE
        val row = Ui.row(this)
        row.addView(swatch, Ui.lp(dp(40), dp(40)))
        row.addView(label.apply { setPadding(dp(12), 0, dp(12), 0) }, Ui.lp(0, -2, 1f))
        row.addView(addBtn, Ui.lp(-2, dp(42)))
        box.addView(row, Ui.lp(-1, -2).apply { topMargin = dp(10) })

        iv.setOnTouchListener { v, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE) {
                val inv = Matrix()
                (v as ImageView).imageMatrix.invert(inv)
                val pts = floatArrayOf(e.x - v.paddingLeft, e.y - v.paddingTop)
                inv.mapPoints(pts)
                val x = pts[0].toInt()
                val y = pts[1].toInt()
                if (x in 0 until bmp.width && y in 0 until bmp.height) {
                    // moyenne sur 5×5 pixels
                    var r = 0; var g = 0; var b = 0; var n = 0
                    for (dy in -2..2) for (dx in -2..2) {
                        val px = bmp.getPixel((x + dx).coerceIn(0, bmp.width - 1), (y + dy).coerceIn(0, bmp.height - 1))
                        r += Color.red(px); g += Color.green(px); b += Color.blue(px); n++
                    }
                    val c = Color.rgb(r / n, g / n, b / n)
                    picked = c
                    swatch.background = Ui.rounded(c, dp(8).toFloat(), Palette.LINE, dp(1))
                    label.text = "${ColorTools.name(c).replaceFirstChar { it.uppercase() }}   ${ColorTools.hex(c)}"
                    addBtn.visibility = View.VISIBLE
                }
            }
            true
        }

        if (insp.analyzed && insp.items.isNotEmpty()) {
            box.addView(Ui.text(this, "Reconnu : " + insp.items.joinToString(", ") {
                "${FurnitureCatalog.byId(it.type).label.lowercase(Locale.FRANCE)} ${ColorTools.name(it.color)}"
            }, 13.5f, Palette.TEXT_SOFT), Ui.lp(-1, -2).apply { topMargin = dp(8) })
        }
        val b = Ui.dialog(this)
            .setView(box)
            .setPositiveButton("Fermer", null)
            .setNegativeButton("Retirer") { _, _ -> confirmDelete(insp) }
        val src = insp.source
        if (src != null && src.startsWith("http")) b.setNeutralButton("Voir la source") { _, _ -> openUrl(src) }
        b.show()
    }

    // ================================================================== application au projet

    private fun largestRoomBounds(): Bounds? = project.rooms().maxByOrNull { it.area }?.let { Bounds.of(it.points) }

    /** Dimensions conseillées [largeur, profondeur, hauteur], adaptées à la plus grande pièce. */
    private fun suggestedDims(type: String): FloatArray {
        val t = FurnitureCatalog.byId(type)
        var w = t.w
        var d = t.d
        val b = largestRoomBounds()
        if (b != null) {
            val long = maxOf(b.width, b.height)
            val short = minOf(b.width, b.height)
            when (type) {
                "canape" -> w = w.coerceAtMost(maxOf(1.6f, long * 0.5f))
                "tapis" -> { w = minOf(2.4f, short * 0.7f).coerceAtLeast(1.2f); d = minOf(1.7f, short * 0.5f).coerceAtLeast(0.8f) }
                "table" -> w = w.coerceAtMost(maxOf(1.2f, long * 0.45f))
                "armoire" -> w = w.coerceAtMost(maxOf(0.8f, long * 0.35f))
                "lit" -> if (short < 2.8f) w = 1.4f
                "bibliotheque" -> w = w.coerceAtMost(maxOf(0.6f, long * 0.3f))
                else -> {}
            }
        }
        return floatArrayOf(w, d, t.h)
    }

    private fun colorFurniture(type: String, f: com.ambroise.plan3d.model.Furniture, c: Int) {
        when (type) {
            in setOf("lit", "lit_simple") -> f.color2 = c
            in StylePresets.textileTypes -> { f.color = c; f.color2 = ColorTools.mix(c, Color.WHITE, 0.2f) }
            else -> f.color = c
        }
    }

    private fun addOne(item: DetectedItem) {
        val b = largestRoomBounds()
        if (b == null) {
            Ui.toast(this, "Crée ou scanne d'abord une pièce")
            return
        }
        val state = EditorState(project)
        val dims = suggestedDims(item.type)
        val f = state.addFurniture(item.type, b.center)
        f.w = dims[0]; f.d = dims[1]
        colorFurniture(item.type, f, item.color)
        project.revision++
        store.save(project)
        Ui.toast(this, "${FurnitureCatalog.byId(item.type).label} ajouté au plan")
    }

    private fun addMissingFurniture(items: List<DetectedItem>) {
        val b = largestRoomBounds()
        if (b == null) {
            Ui.toast(this, "Crée ou scanne d'abord une pièce")
            return
        }
        val state = EditorState(project)
        val existing = project.furniture.map { it.type }.toSet()
        var k = 0
        var added = 0
        for (item in items) {
            if (item.type in existing) continue
            val angle = k * 2.4f
            val r = 0.35f * k
            val p = Vec2(b.center.x + kotlin.math.cos(angle) * r, b.center.y + kotlin.math.sin(angle) * r)
            val f = state.addFurniture(item.type, p)
            val dims = suggestedDims(item.type)
            f.w = dims[0]; f.d = dims[1]
            colorFurniture(item.type, f, item.color)
            k++
            added++
        }
        project.revision++
        store.save(project)
        Ui.toast(this, if (added == 0) "Ces meubles sont déjà dans ton plan" else "$added meuble(s) ajouté(s) au plan")
    }

    /** Choix de la pièce qui reçoit l'inspiration (pièces du niveau affiché). */
    private fun pickRoom() {
        val rooms = project.rooms()
        if (rooms.isEmpty()) {
            Ui.toast(this, "Dessine ou scanne d'abord une pièce")
            return
        }
        val labels = rooms.map { r -> "${project.roomName(r)} · ${Geo.area(r.area)}" + (project.styleOf(r)?.let { " · ✨ ${it.label}" } ?: "") }
        Ui.dialog(this).setTitle("Quelle pièce ?").setItems(labels.toTypedArray()) { _, i ->
            store.save(project)
            @Suppress("DEPRECATION")
            startActivityForResult(
                Intent(this, RoomInspirationActivity::class.java)
                    .putExtra(RoomInspirationActivity.EXTRA_PROJECT, project.id)
                    .putExtra(RoomInspirationActivity.EXTRA_ROOM, rooms[i].key)
                    .putExtra(RoomInspirationActivity.EXTRA_SOURCE, "all"),
                REQ_ROOM
            )
        }.show()
    }

    private fun confirmApplyPalette(cols: IntArray) {
        val wall = ColorTools.wallCandidate(cols)
        val wood = ColorTools.woodCandidate(cols)
        val textiles = ColorTools.accents(cols).ifEmpty { cols.toList() }
        val metal = cols.filter { ColorTools.hsl(it)[2] < 0.3f }.minByOrNull { ColorTools.hsl(it)[2] }
        val floor = wood?.let { ColorTools.nearest(it, FurnitureCatalog.floorColors) }
        val lines = ArrayList<String>()
        wall?.let { lines.add("• Murs : ${ColorTools.name(it)}") }
        floor?.let { lines.add("• Sol : ton ${ColorTools.name(it)}") }
        wood?.let { lines.add("• Meubles en bois : ${ColorTools.name(it)}") }
        if (textiles.isNotEmpty()) lines.add("• Canapé, fauteuils, lit, tapis : " + textiles.take(3).joinToString(", ") { ColorTools.name(it) })
        Ui.dialog(this)
            .setTitle("Appliquer cette ambiance ?")
            .setMessage(lines.joinToString("\n") + "\n\nTu pourras revenir en arrière avec ↶ dans le plan.")
            .setPositiveButton("Appliquer") { _, _ -> applyColors(wall, floor, wood, textiles, metal) }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun confirmPreset(ps: StylePreset) {
        Ui.dialog(this)
            .setTitle("Style ${ps.label}")
            .setMessage(ps.description + "\n\nMurs, sol et couleurs des meubles de ton projet seront adaptés. Meubles typiques : " +
                ps.suggested.joinToString(", ") { FurnitureCatalog.byId(it).label.lowercase(Locale.FRANCE) } + ".")
            .setPositiveButton("Appliquer") { _, _ ->
                applyColors(ps.wall, ps.floor, ps.wood, ps.textiles.toList(), ps.metal)
                for (c in ps.textiles) if (project.palette.none { ColorTools.dist(it, c) < 20f }) project.palette.add(c)
                store.save(project)
                refresh()
            }
            .setNeutralButton("+ Meubles typiques") { _, _ ->
                applyColors(ps.wall, ps.floor, ps.wood, ps.textiles.toList(), ps.metal)
                addMissingFurniture(ps.suggested.mapIndexed { i, t -> DetectedItem(t, t, if (t in StylePresets.woodTypes) ps.wood else ps.textiles[i % ps.textiles.size], 1f) })
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun applyColors(wall: Int?, floor: Int?, wood: Int?, textiles: List<Int>, metal: Int?) {
        wall?.let { project.wallColor = it }
        floor?.let { project.floorColor = it }
        var k = 0
        for (f in project.furniture) {
            when (f.type) {
                "lit", "lit_simple" -> {
                    wood?.let { f.color = it }
                    if (textiles.isNotEmpty()) f.color2 = textiles[k++ % textiles.size]
                }
                in StylePresets.textileTypes -> if (textiles.isNotEmpty()) {
                    val c = textiles[k++ % textiles.size]
                    f.color = c
                    f.color2 = ColorTools.mix(c, Color.WHITE, 0.2f)
                }
                in StylePresets.woodTypes -> wood?.let { f.color = it }
                in StylePresets.metalTypes -> metal?.let { f.color = it }
                else -> {}
            }
        }
        project.revision++
        store.save(project)
        Ui.toast(this, "Ambiance appliquée ✓  Retourne au plan pour la voir en 3D")
    }

    // ================================================================== planche d'ambiance

    private fun exportMoodboard() {
        if (project.inspirations.isEmpty()) {
            Ui.toast(this, "Ajoute d'abord des inspirations")
            return
        }
        Exporter.light { exportMoodboardRaw() }
    }

    private fun exportMoodboardRaw() {
        val W = 2400
        val H = 1500
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(250, 248, 244))
        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 64f; color = Palette.TEXT; isFakeBoldText = true }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 30f; color = Palette.TEXT_SOFT }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 34f; color = Palette.TEXT }
        val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 30f; color = Palette.ACCENT; isFakeBoldText = true; letterSpacing = 0.08f }
        val style = topStyle()
        c.drawText(project.name, 70f, 110f, title)
        c.drawText("Planche d'ambiance" + (style?.let { " · ${it.label}" } ?: "") + " · " +
            SimpleDateFormat("d MMMM yyyy", Locale.FRANCE).format(Date()), 70f, 160f, small)

        // Collage
        val imgs = project.inspirations.sortedByDescending { it.added }.take(6)
        val gx = 70f
        val gy = 210f
        val cellW = 470f
        val cellH = 590f
        val gap = 24f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        imgs.forEachIndexed { i, insp ->
            val b = InspirationImporter.loadBitmap(this, insp, 900) ?: return@forEachIndexed
            val col = i % 3
            val row = i / 3
            val dst = RectF(gx + col * (cellW + gap), gy + row * (cellH + gap), gx + col * (cellW + gap) + cellW, gy + row * (cellH + gap) + cellH)
            val scale = maxOf(dst.width() / b.width, dst.height() / b.height)
            val sw = (dst.width() / scale).toInt()
            val sh = (dst.height() / scale).toInt()
            val sx = (b.width - sw) / 2
            val sy = (b.height - sh) / 2
            c.drawBitmap(b, Rect(sx, sy, sx + sw, sy + sh), dst, paint)
        }

        // Colonne de droite
        val x = 1600f
        var y = 250f
        val (cols, _) = aggregatePalette()
        c.drawText("PALETTE", x, y, head); y += 30f
        val sw = Paint(Paint.ANTI_ALIAS_FLAG)
        for (col in cols.take(7)) {
            sw.color = col
            c.drawRoundRect(RectF(x, y, x + 90f, y + 70f), 14f, 14f, sw)
            c.drawText(ColorTools.name(col), x + 115f, y + 34f, body)
            c.drawText(ColorTools.hex(col), x + 115f, y + 66f, small)
            y += 90f
        }
        y += 30f
        val tags = aggregateTags().take(6)
        if (tags.isNotEmpty()) {
            c.drawText("MATIÈRES ET DÉTAILS", x, y, head); y += 46f
            c.drawText(tags.joinToString(" · "), x, y, body); y += 60f
        }
        val items = aggregateItems().take(7)
        if (items.isNotEmpty()) {
            c.drawText("À CHERCHER", x, y, head); y += 46f
            for (item in items) {
                c.drawText("• ${FurnitureCatalog.byId(item.type).label} ${ColorTools.name(item.color)}", x, y, body)
                y += 46f
                if (y > H - 60f) break
            }
        }
        val ok = Exporter.saveToDownloads(this, "${Exporter.safeName(project.name)}_planche_${System.currentTimeMillis() / 1000}.png", "image/png") {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        } != null
        bmp.recycle()
        Ui.toast(this, if (ok) "Planche enregistrée dans Téléchargements › Plan3D" else "L'export a échoué")
    }
}
