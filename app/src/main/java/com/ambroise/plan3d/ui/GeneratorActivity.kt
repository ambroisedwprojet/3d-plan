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
import com.ambroise.plan3d.model.HousePrompt
import com.ambroise.plan3d.model.HouseVariant
import com.ambroise.plan3d.model.ProjectStore
import com.ambroise.plan3d.model.StylePresets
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
        const val EXAMPLE = "Maison plain-pied de 140 m² avec 4 chambres dont une suite parentale avec dressing, cuisine ouverte avec îlot, 2 salles de bain, " +
            "un bureau, un garage, un home cinéma 7.1.4 pour 8 personnes avec écran 120 pouces, terrain 25 x 40, piscine 8 x 4, terrasse, haie, séjour plein sud, style scandinave."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ProjectStore(this)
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
        row(Ui.button(this, "🔎  Lire ma description", Ui.Style.PRIMARY) { read() }, Ui.button(this, "💡  Exemple") { prompt.setText(EXAMPLE); read() })
        if (understood.isNotEmpty()) {
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = Ui.rounded(Palette.ACCENT_SOFT, dp(12).toFloat()); setPadding(dp(12), dp(8), dp(12), dp(8)) }
            c.addView(Ui.text(this, "J'ai compris :", 13.5f, Palette.TEXT, true))
            for (u in understood) c.addView(Ui.text(this, u, 13f, Palette.TEXT))
            add(c, 8)
        }
        add(Ui.text(this, "Tout est réglable ci-dessous avant de générer.", 12.5f, Palette.TEXT_SOFT), 6)

        section("🏠 Intérieur")
        chips(listOf("1" to "Plain-pied", "2" to "Avec étage"), prog.levels.toString(), 2) { prog.levels = it.toInt() }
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

    private fun read() {
        val (p, got) = HousePrompt.parse(prompt.text.toString(), prog)
        prog = p
        understood = got.ifEmpty { listOf("Je n'ai rien reconnu : essaie « 3 chambres », « 120 m² », « garage », « piscine », « home cinéma »…") }
        Ui.hideKeyboard(prompt)
        buildPanel()
    }

    // ================================================================== génération

    private fun generate() {
        if (prompt.text.isNotBlank() && understood.isEmpty()) read()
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
