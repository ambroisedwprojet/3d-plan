package com.ambroise.plan3d.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.ambroise.plan3d.gl.SceneBuilder
import com.ambroise.plan3d.gl.ScenePreviewView
import com.ambroise.plan3d.model.Bounds
import com.ambroise.plan3d.model.HomeCinema
import com.ambroise.plan3d.model.HouseGen
import com.ambroise.plan3d.model.HouseProgram
import com.ambroise.plan3d.inspi.GeminiClient
import com.ambroise.plan3d.model.HousePrompt
import com.ambroise.plan3d.model.HouseVariant
import com.ambroise.plan3d.model.ProjectStore
import com.ambroise.plan3d.model.StylePresets
import com.ambroise.plan3d.model.AiStyle
import com.ambroise.plan3d.model.GenInspiration
import com.ambroise.plan3d.model.HouseInspi
import com.ambroise.plan3d.model.Inspiration
import com.ambroise.plan3d.model.RoomLooks
import com.ambroise.plan3d.inspi.GeneratorInbox
import com.ambroise.plan3d.inspi.InspirationAnalyzer
import com.ambroise.plan3d.inspi.InspirationImporter
import android.graphics.Bitmap
import android.net.Uri
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * Générateur de maison : description libre → fiche par catégories (intérieur, home cinéma, extérieur, style)
 * → trois variantes de plan notées, meublées et aménagées → nouveau projet.
 */
class GeneratorActivity : Activity() {

    private lateinit var store: ProjectStore
    private var prog = HouseProgram()
    private var understood: List<String> = emptyList()
    /** Origine de la dernière lecture : « 🤖 Lu par l'IA » ou « 📴 Lecture simplifiée… ». */
    private var source = ""
    @Volatile private var reading = false
    private var readJob = 0
    private var variants: List<HouseVariant> = emptyList()
    private var selected = 0
    private lateinit var panel: LinearLayout
    private lateinit var prompt: EditText
    private lateinit var strip: LinearLayout
    private lateinit var preview: ScenePreviewView
    private lateinit var notes: TextView
    private lateinit var status: TextView
    private lateinit var tourBtn: android.widget.Button
    private lateinit var createBtn: Button
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var closed = false
    private var job = 0

    private fun dp(v: Int) = Ui.dp(this, v)

    companion object {
        private const val REQ_GALLERY = 51
        const val EXAMPLE = "Maison plain-pied de 140 m² avec 4 chambres dont une suite parentale avec dressing, cuisine ouverte avec îlot, 2 salles de bain, " +
            "un bureau, un garage, un home cinéma 7.1.4 pour 8 personnes avec écran 120 pouces, terrain 25 x 40, piscine 8 x 4, terrasse, haie, séjour plein sud, style scandinave."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ProjectStore(this)
        prog.inspirations.addAll(GeneratorInbox.load(this))
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Palette.BG) }
        val bar = Ui.row(this).apply { setBackgroundColor(Palette.BAR); setPadding(dp(8), 0, dp(10), 0) }
        bar.addView(Ui.button(this, "‹  Retour", Ui.Style.DARK) { finish() }, Ui.lp(-2, dp(44)).apply { leftMargin = dp(6) })
        bar.addView(Ui.text(this, "✨  Générer une maison", 18f, Color.WHITE, true).apply { setPadding(dp(14), 0, dp(8), 0) }, Ui.lp(0, -2, 1f))
        tourBtn = Ui.button(this, "🎥  Visite auto", Ui.Style.DARK) { create(true) }
        tourBtn.isEnabled = false
        bar.addView(tourBtn, Ui.lp(-2, dp(44)).apply { rightMargin = dp(8) })
        createBtn = Ui.button(this, "✔  Créer ce projet", Ui.Style.PRIMARY) { create() }
        createBtn.isEnabled = false
        bar.addView(createBtn, Ui.lp(-2, dp(44)))
        root.addView(bar, Ui.lp(-1, dp(60)))

        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val scroll = ScrollView(this).apply { setBackgroundColor(Palette.PANEL) }
        panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(10), dp(18), dp(30)) }
        scroll.addView(panel)
        body.addView(scroll, Ui.lp(dp(500), -1))

        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(10), dp(10), dp(10), dp(6)) }
        hs.addView(strip)
        right.addView(hs, Ui.lp(-1, -2))
        val stage = FrameLayout(this)
        preview = ScenePreviewView(this)
        stage.addView(preview, FrameLayout.LayoutParams(-1, -1))
        notes = Ui.text(this, "", 13.5f, Color.WHITE).apply {
            background = Ui.rounded(Color.argb(175, 20, 28, 30), dp(12).toFloat())
            setPadding(dp(12), dp(8), dp(12), dp(8))
            visibility = View.GONE
        }
        stage.addView(notes, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(12), dp(12), dp(12), dp(12)) })
        status = Ui.text(this, "Décris ta maison à gauche (ou règle la fiche), puis « Générer 3 plans ».", 15f, Color.WHITE).apply {
            background = Ui.rounded(Color.argb(200, 31, 111, 120), dp(12).toFloat())
            setPadding(dp(14), dp(9), dp(14), dp(9))
        }
        stage.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(12), dp(12), dp(12), dp(12)) })
        right.addView(stage, Ui.lp(-1, 0, 1f))
        body.addView(right, Ui.lp(0, -1, 1f))
        root.addView(body, Ui.lp(-1, 0, 1f))
        setContentView(root)

        prompt = Ui.edit(this).apply {
            hint = "Ex. : maison plain-pied 120 m², 3 chambres dont une suite, cuisine ouverte, garage, home cinéma, piscine 8 × 4, jardin au sud…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 4
            gravity = Gravity.TOP or Gravity.START
            textSize = 15f
            background = Ui.rounded(Palette.BG, dp(12).toFloat(), Palette.LINE, dp(1))
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        buildPanel()
    }

    override fun onResume() { super.onResume(); preview.onResume() }
    override fun onPause() { preview.onPause(); super.onPause() }
    override fun onDestroy() { closed = true; worker.shutdownNow(); super.onDestroy() }

    /** Retour après un partage Pinterest « Pour générer une maison » : on reprend les nouvelles images. */
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        for (g in GeneratorInbox.load(this)) if (prog.inspirations.none { it.insp.id == g.insp.id }) prog.inspirations.add(g)
        buildPanel()
    }

    // ================================================================== fiche

    private fun add(v: View, top: Int = 8) = panel.addView(v, Ui.lp(-1, -2).apply { topMargin = dp(top) })
    private fun section(s: String) = add(Ui.section(this, s), 18)
    private fun row(vararg b: Button) = panel.addView(Ui.buttonRow(this, *b), Ui.lp(-1, -2).apply { topMargin = dp(6) })

    private fun chips(options: List<Pair<String, String>>, selected: String, perRow: Int = 3, onPick: (String) -> Unit) {
        options.chunked(perRow).forEach { r ->
            val bs = r.map { (id, label) -> Ui.button(this, label, if (id == selected) Ui.Style.CHIP_ON else Ui.Style.CHIP) { onPick(id); buildPanel() }.apply { textSize = 12.5f } }.toMutableList()
            while (bs.size < perRow) bs.add(Ui.button(this, "", Ui.Style.CHIP) {}.apply { visibility = View.INVISIBLE })
            row(*bs.toTypedArray())
        }
    }

    private fun stepper(label: String, value: String, minus: () -> Unit, plus: () -> Unit) {
        val r = Ui.row(this).apply { gravity = Gravity.CENTER_VERTICAL }
        r.addView(Ui.text(this, label, 14f), Ui.lp(0, -2, 1f))
        r.addView(Ui.button(this, "−", Ui.Style.CHIP) { minus(); buildPanel() }, Ui.lp(dp(52), dp(40)))
        r.addView(Ui.text(this, value, 15f, Palette.TEXT, true).apply { gravity = Gravity.CENTER }, Ui.lp(dp(92), -2))
        r.addView(Ui.button(this, "+", Ui.Style.CHIP) { plus(); buildPanel() }, Ui.lp(dp(52), dp(40)))
        add(r, 4)
    }

    private fun toggle(label: String, value: Boolean, onSet: (Boolean) -> Unit) {
        add(CheckBox(this).apply {
            text = label; textSize = 14f; setTextColor(Palette.TEXT); isChecked = value
            setOnCheckedChangeListener { _, v -> onSet(v); main.post { buildPanel() } }
        }, 0)
    }

    private fun buildPanel() {
        val keep = prompt.text?.toString() ?: ""
        panel.removeAllViews()
        (prompt.parent as? LinearLayout)?.removeView(prompt)
        add(Ui.text(this, "Décris la maison que tu veux, avec tes mots", 15f, Palette.TEXT, true), 0)
        prompt.setText(keep)
        add(prompt, 6)
        row(Ui.button(this, if (reading) "⏳  Je lis…" else "🔎  Lire ma description", Ui.Style.PRIMARY) { read() }.apply { isEnabled = !reading },
            Ui.button(this, "💡  Exemple") { prompt.setText(EXAMPLE); read() },
            Ui.button(this, if (apiKey().isEmpty()) "🔑  Clé IA" else "🔑  Clé IA ✓") { keyDialog() })
        if (apiKey().isEmpty() && understood.isEmpty())
            add(Ui.text(this, "Avec une clé IA gratuite (bouton « 🔑 Clé IA »), l'appli comprend les phrases libres : « on télétravaille tous les deux », « pour 4 personnes »…", 12.5f, Palette.TEXT_SOFT), 6)
        if (source.isNotEmpty()) add(Ui.text(this, source, 12.5f, Palette.TEXT_SOFT, true), 8)
        if (understood.isNotEmpty()) {
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = Ui.rounded(Palette.ACCENT_SOFT, dp(12).toFloat()); setPadding(dp(12), dp(8), dp(12), dp(8)) }
            c.addView(Ui.text(this, "J'ai compris :", 13.5f, Palette.TEXT, true))
            for (u in understood) c.addView(Ui.text(this, u, 13f, Palette.TEXT))
            add(c, 8)
        }
        if (prog.wishes.isNotEmpty()) {
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = Ui.rounded(Palette.BG, dp(12).toFloat(), Palette.LINE, dp(1)); setPadding(dp(12), dp(8), dp(12), dp(8)) }
            c.addView(Ui.text(this, "⏳ Pas encore possible (noté pour plus tard) :", 13.5f, Palette.TEXT, true))
            for (w in prog.wishes) c.addView(Ui.text(this, "• $w", 13f, Palette.TEXT_SOFT))
            add(c, 8)
        }
        add(Ui.text(this, "Tout est réglable ci-dessous avant de générer.", 12.5f, Palette.TEXT_SOFT), 6)

        inspirationsPanel()

        section("🏠 Intérieur")
        chips(listOf("1" to "Plain-pied", "2" to "Avec étage"), prog.levels.toString(), 2) { prog.levels = it.toInt() }
        if (prog.levels >= 2) {
            add(Ui.text(this, "🪜 Escalier", 14f, Palette.TEXT, true), 10)
            chips(HousePrompt.stairTypes.map { it.first to it.second.removePrefix("Escalier ").replaceFirstChar { c -> c.titlecase(Locale.FRANCE) } }, prog.stairType, 2) { prog.stairType = it }
            chips(HousePrompt.stairPlaces, prog.stairPlace, 3) { prog.stairPlace = it }
            add(Ui.text(this, when (prog.stairPlace) {
                "sejour" -> "Contre le mur du bout du séjour, il arrive sur le palier de l'étage."
                "couloir" -> "Dans un hall ouvert sur le couloir, l'entrée reste à part."
                else -> "Dans l'entrée, à côté de la porte : il arrive sur le palier de l'étage."
            }, 12f, Palette.TEXT_SOFT), 2)
        }
        stepper("Surface habitable", if (prog.area <= 0f) "auto" else "${prog.area.toInt()} m²", { prog.area = if (prog.area <= 70f) 0f else prog.area - 10f }, { prog.area = if (prog.area <= 0f) 80f else (prog.area + 10f).coerceAtMost(400f) })
        stepper("Chambres", "${prog.bedrooms}", { prog.bedrooms = (prog.bedrooms - 1).coerceAtLeast(0) }, { prog.bedrooms = (prog.bedrooms + 1).coerceAtMost(8) })
        stepper("Salles de bain (hors suite)", "${prog.bathrooms}", { prog.bathrooms = (prog.bathrooms - 1).coerceAtLeast(0) }, { prog.bathrooms = (prog.bathrooms + 1).coerceAtMost(4) })
        stepper("WC séparés", "${prog.wc}", { prog.wc = (prog.wc - 1).coerceAtLeast(0) }, { prog.wc = (prog.wc + 1).coerceAtMost(3) })
        toggle("Suite parentale (salle de douche et dressing)", prog.suite) { prog.suite = it }
        toggle("Cuisine ouverte sur le séjour", prog.openKitchen) { prog.openKitchen = it }
        if (prog.openKitchen) toggle("Îlot central", prog.island) { prog.island = it }
        toggle("Bureau", prog.office) { prog.office = it }
        toggle("Buanderie", prog.laundry) { prog.laundry = it }
        toggle("Salle de jeux", prog.playroom) { prog.playroom = it }
        toggle("Garage", prog.garage) { prog.garage = it }
        if (prog.garage) toggle("Garage double", prog.doubleGarage) { prog.doubleGarage = it }

        section("🎬 Home cinéma")
        toggle("Un home cinéma", prog.cinema) { prog.cinema = it }
        if (prog.cinema) {
            chips(listOf("dedie" to "Pièce dédiée", "salon" to "Dans le séjour"), if (prog.cinemaInLiving) "salon" else "dedie", 2) { prog.cinemaInLiving = it == "salon" }
            stepper("Places", "${prog.cinemaSeats}", { prog.cinemaSeats = (prog.cinemaSeats - 1).coerceAtLeast(1) }, { prog.cinemaSeats = (prog.cinemaSeats + 1).coerceAtMost(14) })
            chips(HomeCinema.layouts.map { it to it }, prog.cinemaLayout, 4) { prog.cinemaLayout = it }
            chips(listOf(0, 100, 110, 120, 135, 150).map { (if (it == 0) "0" else "$it") to (if (it == 0) "Écran auto" else "$it\"") }, prog.cinemaScreen.toString()) { prog.cinemaScreen = it.toInt() }
            chips(HomeCinema.budgets, prog.cinemaBudget) { prog.cinemaBudget = it }
        }

        section("🌳 Extérieur")
        add(Ui.text(this, "Séjour et jardin orientés vers :", 13f, Palette.TEXT_SOFT), 4)
        chips(HousePrompt.orientations.map { it to it.replaceFirstChar { c -> c.titlecase(Locale.FRANCE) } }, prog.garden, 4) { prog.garden = it }
        stepper("Largeur du terrain", if (prog.plotW <= 0f) "auto" else "${prog.plotW.toInt()} m", { prog.plotW = if (prog.plotW <= 12f) 0f else prog.plotW - 2f; if (prog.plotW == 0f) prog.plotD = 0f },
            { prog.plotW = if (prog.plotW <= 0f) 20f else (prog.plotW + 2f).coerceAtMost(120f); if (prog.plotD <= 0f) prog.plotD = 35f })
        if (prog.plotW > 0f) stepper("Profondeur du terrain", "${prog.plotD.toInt()} m", { prog.plotD = (prog.plotD - 2f).coerceAtLeast(15f) }, { prog.plotD = (prog.plotD + 2f).coerceAtMost(200f) })
        toggle("Terrasse", prog.terrace) { prog.terrace = it }
        toggle("Piscine", prog.pool) { prog.pool = it }
        if (prog.pool) {
            stepper("Longueur de la piscine", "${prog.poolW.toInt()} m", { prog.poolW = (prog.poolW - 1f).coerceAtLeast(3f) }, { prog.poolW = (prog.poolW + 1f).coerceAtMost(20f) })
            stepper("Largeur de la piscine", "${prog.poolD.toInt()} m", { prog.poolD = (prog.poolD - 0.5f).coerceAtLeast(2f) }, { prog.poolD = (prog.poolD + 0.5f).coerceAtMost(8f) })
        }
        toggle("Pelouse", prog.lawn) { prog.lawn = it }
        toggle("Allées vers l'entrée et le garage", prog.driveway) { prog.driveway = it }
        toggle("Potager", prog.vegetable) { prog.vegetable = it }
        toggle("Abri de jardin", prog.shed) { prog.shed = it }
        toggle("Carport", prog.carport) { prog.carport = it }
        toggle("Arbres fruitiers", prog.trees) { prog.trees = it }
        chips(listOf("haie" to "🌲 Haie", "cloture" to "🚧 Clôture", "" to "Rien autour"), prog.fence) { prog.fence = it }

        section("🎨 Style")
        chips(listOf("" to "Neutre") + StylePresets.all.map { it.id to it.label }, prog.style) { prog.style = it }
        toggle("Meubler la maison", prog.furnish) { prog.furnish = it }

        val gen = Ui.button(this, "✨  Générer 3 plans", Ui.Style.PRIMARY) { generate() }
        panel.addView(gen, Ui.lp(-1, dp(52)).apply { topMargin = dp(20) })
        add(Ui.text(this, "Une base d'aménagement à retravailler, pas un plan d'architecte : pas de calcul de structure ni de vérification des normes.", 11.5f, Palette.TEXT_SOFT), 10)
    }

    // ================================================================== inspirations

    private val thumbs = HashMap<String, Bitmap?>()
    private var importing: String? = null

    private fun thumb(i: Inspiration): Bitmap? = thumbs.getOrPut(i.id) { InspirationImporter.loadBitmap(this, i, 260) }

    private fun saveInbox() = GeneratorInbox.save(this, prog.inspirations)

    private fun inspirationsPanel() {
        section("🖼️ Inspirations (Pinterest, galerie…)")
        add(Ui.text(this, "Dans Pinterest, « Partager » une épingle ou un tableau → Plan 3D → « Pour générer une maison ». " +
            "Ou colle un lien ici. Chaque image sert à l'extérieur (façade, menuiseries, terrasse, piscine, haie) ou à une pièce (couleurs, sol, meubles repérés).",
            12.5f, Palette.TEXT_SOFT), 4)
        row(Ui.button(this, "📌  Lien Pinterest") { askLink() }, Ui.button(this, "🖼️  Galerie") { pickGallery() }, Ui.button(this, "📚  Mes inspis") { pickSaved() })
        importing?.let { add(Ui.text(this, "⏳ $it", 13f, Palette.ACCENT, true), 6) }
        for (g in prog.inspirations.toList()) {
            val r = Ui.row(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = Ui.rounded(Palette.BG, dp(12).toFloat(), Palette.LINE, dp(1))
                setPadding(dp(6), dp(6), dp(6), dp(6))
            }
            r.addView(ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = Ui.rounded(Palette.PLAN_BG, dp(8).toFloat())
                clipToOutline = true
                setImageBitmap(thumb(g.insp))
            }, Ui.lp(dp(76), dp(76)))
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, dp(4), 0) }
            col.addView(Ui.button(this, (HouseInspi.targets.firstOrNull { it.first == g.target }?.second ?: g.target) + "  ▾", Ui.Style.CHIP_ON) { chooseTarget(g) }.apply { textSize = 12.5f },
                Ui.lp(-2, dp(36)))
            col.addView(Ui.text(this, describeOne(g), 12f, Palette.TEXT_SOFT).apply { maxLines = 2 }, Ui.lp(-1, -2).apply { topMargin = dp(4) })
            r.addView(col, Ui.lp(0, -2, 1f))
            r.addView(Ui.button(this, "✕", Ui.Style.CHIP) { prog.inspirations.remove(g); saveInbox(); buildPanel() }, Ui.lp(dp(44), dp(40)))
            add(r, 6)
        }
        if (prog.inspirations.isNotEmpty()) {
            val lines = HouseInspi.describe(prog.inspirations)
            if (lines.isNotEmpty()) {
                val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = Ui.rounded(Palette.ACCENT_SOFT, dp(12).toFloat()); setPadding(dp(12), dp(8), dp(12), dp(8)) }
                c.addView(Ui.text(this, "Ce que je vais reprendre :", 13.5f, Palette.TEXT, true))
                for (u in lines) c.addView(Ui.text(this, u, 13f, Palette.TEXT))
                add(c, 8)
            }
            row(Ui.button(this, "🗑️  Tout retirer") { prog.inspirations.clear(); saveInbox(); buildPanel() })
        }
    }

    private fun describeOne(g: GenInspiration): String {
        if (!g.insp.analyzed) return "Analyse en attente"
        if (g.target == "exterieur") return HouseInspi.exterior(listOf(GenInspiration(g.insp, "exterieur")))?.describe() ?: "Extérieur"
        val style = AiStyle.describe(g.insp.ai) ?: RoomLooks.fromInspirations(listOf(g.insp), emptyList())?.label ?: ""
        val items = g.insp.items.filter { it.confidence >= 0.45f }.take(3).joinToString(", ") { it.label.lowercase(Locale.FRANCE) }
        return listOf(style, items).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    private fun chooseTarget(g: GenInspiration) {
        Ui.dialog(this).setTitle("Cette image inspire…")
            .setItems(HouseInspi.targets.map { it.second }.toTypedArray()) { _, k -> g.target = HouseInspi.targets[k].first; saveInbox(); buildPanel() }
            .setNegativeButton("Annuler", null).show()
    }

    /** Importe (réseau ou fichiers) puis analyse en arrière-plan, et ajoute au générateur. */
    private fun runImport(message: String, block: () -> List<Inspiration>) {
        if (importing != null) { Ui.toast(this, "Un import est déjà en cours"); return }
        importing = message
        buildPanel()
        worker.execute {
            var error: String? = null
            val added = try { block() } catch (e: Exception) { error = e.message; emptyList() }
            for ((k, a) in added.withIndex()) {
                if (!a.analyzed) {
                    main.post { if (!closed) { importing = "Analyse ${k + 1} / ${added.size} : couleurs, matières, meubles…"; buildPanel() } }
                    InspirationAnalyzer.analyze(this, a)
                }
            }
            main.post {
                if (closed) return@post
                importing = null
                for (a in added) if (prog.inspirations.none { it.insp.id == a.id }) prog.inspirations.add(GenInspiration(a, HouseInspi.guessTarget(a)))
                saveInbox()
                Ui.toast(this, when {
                    added.isNotEmpty() -> "${added.size} inspiration${if (added.size > 1) "s" else ""} ajoutée${if (added.size > 1) "s" else ""}"
                    error != null -> "Impossible de récupérer l'image ($error)"
                    else -> "Aucune image trouvée sur cette page"
                })
                buildPanel()
            }
        }
    }

    private fun askLink() {
        val e = Ui.edit(this).apply {
            hint = "https://pin.it/…  ou un lien de tableau Pinterest"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        val clip = (getSystemService(CLIPBOARD_SERVICE) as? android.content.ClipboardManager)?.primaryClip
        val pasted = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(this)?.toString() else null
        pasted?.let { InspirationImporter.extractUrl(it) }?.let { e.setText(it) }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0); addView(e) }
        box.addView(Ui.text(this, "Épingle : son image. Tableau : jusqu'à 12 images du tableau.", 12f, Palette.TEXT_SOFT), Ui.lp(-1, -2).apply { topMargin = dp(6) })
        Ui.dialog(this).setTitle("📌  Lien Pinterest (ou autre site)").setView(box)
            .setPositiveButton("Importer") { _, _ ->
                val url = InspirationImporter.extractUrl(e.text.toString())
                if (url == null) Ui.toast(this, "Ce n'est pas un lien") else runImport("Récupération des images…") { InspirationImporter.fromLink(this, url) }
            }
            .setNegativeButton("Annuler", null).show()
    }

    private fun pickGallery() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        @Suppress("DEPRECATION")
        startActivityForResult(i, REQ_GALLERY)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_GALLERY || resultCode != RESULT_OK) return
        val uris = ArrayList<Uri>()
        val clip = data?.clipData
        if (clip != null) for (k in 0 until clip.itemCount) clip.getItemAt(k).uri?.let { uris.add(it) } else data?.data?.let { uris.add(it) }
        if (uris.isNotEmpty()) runImport("Import de ${uris.size} image${if (uris.size > 1) "s" else ""}…") { uris.mapNotNull { InspirationImporter.fromUri(this, it, "galerie") } }
    }

    /** Inspirations déjà enregistrées dans tes projets. */
    private fun pickSaved() {
        val all = LinkedHashMap<String, Inspiration>()
        for (p in store.list()) for (i in p.inspirations) if (InspirationImporter.file(this, i).exists() && prog.inspirations.none { it.insp.id == i.id }) all.putIfAbsent(i.id, i)
        val list = all.values.sortedByDescending { it.added }.take(60)
        if (list.isEmpty()) { Ui.toast(this, "Pas encore d'inspiration dans tes projets"); return }
        val chosen = HashSet<String>()
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(6), dp(12), dp(6)) }
        for (rowItems in list.chunked(4)) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in rowItems) {
                val iv = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(thumb(i))
                    setPadding(dp(4), dp(4), dp(4), dp(4))
                    background = Ui.rounded(Palette.BG, dp(8).toFloat(), Palette.LINE, dp(1))
                }
                iv.setOnClickListener {
                    if (!chosen.add(i.id)) chosen.remove(i.id)
                    iv.background = if (i.id in chosen) Ui.rounded(Palette.ACCENT_SOFT, dp(8).toFloat(), Palette.ACCENT, dp(4)) else Ui.rounded(Palette.BG, dp(8).toFloat(), Palette.LINE, dp(1))
                }
                r.addView(iv, Ui.lp(0, dp(110), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            }
            repeat(4 - rowItems.size) { r.addView(View(this), Ui.lp(0, dp(110), 1f)) }
            grid.addView(r)
        }
        val sc = ScrollView(this).apply { addView(grid) }
        Ui.dialog(this).setTitle("📚  Choisis des inspirations").setView(sc)
            .setPositiveButton("Ajouter") { _, _ ->
                val picked = list.filter { it.id in chosen }
                if (picked.isNotEmpty()) runImport("Ajout de ${picked.size} inspiration${if (picked.size > 1) "s" else ""}…") { picked }
            }
            .setNegativeButton("Annuler", null).show()
    }

    // ================================================================== lecture du texte (IA, sinon règles hors ligne)

    private fun prefs() = getSharedPreferences("plan3d", MODE_PRIVATE)
    private fun apiKey(): String = prefs().getString("gemini_key", "") ?: ""

    private fun keyDialog() {
        val k = apiKey()
        val field = Ui.edit(this).apply {
            hint = if (k.isEmpty()) "Colle ta clé ici" else "Clé enregistrée : ••••" + k.takeLast(4)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        box.addView(Ui.text(this, "Pour que l'IA comprenne tes descriptions, crée une clé gratuite sur aistudio.google.com (avec ton compte Google), " +
            "puis colle-la ici. Elle reste sur la tablette. Sans clé, ou sans réseau, l'appli lit ton texte toute seule, plus simplement.", 13.5f, Palette.TEXT))
        box.addView(field, Ui.lp(-1, -2).apply { topMargin = dp(10) })
        val b = Ui.dialog(this).setTitle("🔑  Clé IA (Gemini)").setView(box)
            .setPositiveButton("Enregistrer") { _, _ ->
                val v = field.text.toString().trim()
                if (v.isNotEmpty()) { prefs().edit().putString("gemini_key", v).apply(); toast("Clé enregistrée") }
                buildPanel()
            }
            .setNegativeButton("Annuler", null)
        if (k.isNotEmpty()) b.setNeutralButton("Effacer") { _, _ -> prefs().edit().remove("gemini_key").apply(); toast("Clé effacée"); buildPanel() }
        b.show()
    }

    private fun toast(s: String) = android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show()

    /** Lecture hors ligne (règles). */
    private fun readOffline(text: String, why: String) {
        val (p, got) = HousePrompt.parse(text, prog)
        prog = p
        understood = got.ifEmpty { listOf("Je n'ai rien reconnu : essaie « 3 chambres », « 120 m² », « garage », « piscine », « home cinéma »…") }
        source = if (apiKey().isEmpty()) "📴 Lecture simplifiée (sans clé IA)" else "📴 Lecture simplifiée : $why"
    }

    /** Lit la description : par l'IA si une clé est enregistrée, sinon (ou en cas d'échec) avec les règles. [then] suit la lecture. */
    private fun read(then: (() -> Unit)? = null) {
        if (reading) return
        val text = prompt.text.toString()
        Ui.hideKeyboard(prompt)
        val key = apiKey()
        if (key.isEmpty() || text.isBlank()) { readOffline(text, ""); buildPanel(); then?.invoke(); return }
        val id = ++readJob
        val base = prog.copy()
        reading = true
        status.text = "🤖 Je lis ta description…"
        status.visibility = View.VISIBLE
        buildPanel()
        worker.execute {
            val out = try { GeminiClient.ask(key, text, base) } catch (e: Throwable) { GeminiClient.Outcome.Fail("erreur inattendue") }
            main.post {
                if (closed || id != readJob) return@post
                reading = false
                when (out) {
                    is GeminiClient.Outcome.Ok -> {
                        prog = out.r.program
                        understood = out.r.understood.ifEmpty { listOf("Rien de particulier : la fiche reste telle quelle.") }
                        source = "🤖 Lu par l'IA"
                    }
                    is GeminiClient.Outcome.Fail -> readOffline(text, out.reason)
                }
                status.text = "Vérifie la fiche, puis « Générer 3 plans »."
                buildPanel()
                then?.invoke()
            }
        }
    }

    // ================================================================== génération

    private fun generate() {
        if (reading) return
        if (prompt.text.isNotBlank() && understood.isEmpty()) { read { generate() }; return }
        val id = ++job
        val p = prog.copy()
        status.text = "Je dessine trois plans…"
        status.visibility = View.VISIBLE
        createBtn.isEnabled = false
        tourBtn.isEnabled = false
        worker.execute {
            val res = try { HouseGen.generate(p) } catch (e: Throwable) { emptyList() }
            main.post {
                if (closed || id != job) return@post
                variants = res
                selected = 0
                if (res.isEmpty()) { status.text = "Impossible de dessiner ce programme : réduis le nombre de pièces."; return@post }
                status.visibility = View.GONE
                showStrip()
                select(0)
            }
        }
    }

    private fun showStrip() {
        strip.removeAllViews()
        for ((i, v) in variants.withIndex()) {
            val c = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.rounded(if (i == selected) Palette.ACCENT_SOFT else Palette.PANEL, dp(14).toFloat(), if (i == selected) Palette.ACCENT else Palette.LINE, dp(if (i == selected) 2 else 1))
                setPadding(dp(8), dp(8), dp(8), dp(8))
                isClickable = true
                setOnClickListener { select(i) }
            }
            val img = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                background = Ui.rounded(Palette.PLAN_BG, dp(10).toFloat())
                setImageBitmap(Exporter.planBitmap(v.project, dp(250), dp(140), resources.displayMetrics.density * 0.5f))
            }
            c.addView(img, Ui.lp(dp(250), dp(140)))
            c.addView(Ui.text(this, "${if (i == 0) "⭐ " else ""}${v.title}", 15f, Palette.TEXT, true).apply { setPadding(dp(2), dp(6), dp(2), 0) })
            c.addView(Ui.text(this, String.format(Locale.FRANCE, "%.0f m² · note %d/100", v.area, v.score), 13f, Palette.ACCENT, true).apply { setPadding(dp(2), 0, dp(2), 0) })
            c.addView(Ui.text(this, v.description, 12f, Palette.TEXT_SOFT).apply { setPadding(dp(2), dp(2), dp(2), 0); maxWidth = dp(250) })
            strip.addView(c, Ui.lp(dp(270), -2).apply { rightMargin = dp(10) })
        }
    }

    private fun select(i: Int) {
        selected = i
        val v = variants.getOrNull(i) ?: return
        showStrip()
        preview.show(SceneBuilder.build(v.project, true, false, -1L, true, -1L, true))
        val b = v.project.walls.filter { it.kind == "mur" }.flatMap { listOf(it.a, it.b) }.let { Bounds.of(it) } ?: v.project.bounds()
        if (b != null) {
            preview.cam.tx = b.center.x; preview.cam.tz = b.center.y; preview.cam.ty = 1f
            preview.cam.pitch = 48f; preview.cam.yaw = 200f
            preview.cam.dist = (max(b.width, b.height) * 1.5f).coerceIn(10f, 60f)
            preview.requestRender()
        }
        notes.text = "${v.title}\n" + v.notes.joinToString("\n") { "• $it" }
        notes.visibility = View.VISIBLE
        createBtn.isEnabled = true
        tourBtn.isEnabled = true
    }

    /** Enregistre la variante choisie et l'ouvre dans l'éditeur (ou directement en visite auto, l'éditeur derrière). */
    private fun create(tour: Boolean = false) {
        val v = variants.getOrNull(selected) ?: return
        val p = v.project
        p.name = prog.name.ifBlank { "Maison ${prog.bedrooms} chambre${if (prog.bedrooms > 1) "s" else ""} · ${v.title}" }
        store.save(p)
        val editor = Intent(this, EditorActivity::class.java).putExtra(EditorActivity.EXTRA_ID, p.id)
        if (tour) startActivities(arrayOf(editor, Intent(this, CinemaActivity::class.java).putExtra(CinemaActivity.EXTRA_PROJECT, p.id).putExtra(CinemaActivity.EXTRA_TOUR, true)))
        else startActivity(editor)
        finish()
    }
}
