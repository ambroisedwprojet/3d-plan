package com.ambroise.plan3d.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.BitmapFactory
import android.widget.ImageView
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.text.TextUtils
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import com.ambroise.plan3d.ar.ScanActivity
import com.ambroise.plan3d.editor.EditorState
import com.ambroise.plan3d.editor.Selection
import com.ambroise.plan3d.editor.Tool
import com.ambroise.plan3d.gl.Camera3D
import com.ambroise.plan3d.gl.Scene3DView
import com.ambroise.plan3d.gl.TextureLib
import com.ambroise.plan3d.model.UserLibrary
import com.ambroise.plan3d.model.Fixture
import com.ambroise.plan3d.model.FixtureCatalog
import com.ambroise.plan3d.model.Furniture
import com.ambroise.plan3d.model.Mount
import com.ambroise.plan3d.model.FurnitureCatalog
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.Opening
import com.ambroise.plan3d.model.OpeningType
import com.ambroise.plan3d.model.ProjectStore
import com.ambroise.plan3d.model.RoomDetector
import com.ambroise.plan3d.model.Vec2
import com.ambroise.plan3d.model.Wall
import java.util.Locale

class EditorActivity : Activity() {

    companion object {
        const val EXTRA_ID = "projectId"
        const val EXTRA_AUTO_SCAN = "autoScan"
        private const val REQ_SCAN = 21
        private const val REQ_INSPI = 22
        private const val REQ_TEX = 23
        private const val REQ_PHOTO_FURN = 24
        private const val REQ_MODEL = 25
        private const val REQ_BROWSER = 26
        private const val REQ_PLAN_FURN = 27
        private const val REQ_POOL = 28
        private const val REQ_ROOM_INSPI = 29
        private const val REQ_CINEMA = 30
        private const val REQ_ACOUSTICS = 31
        private const val REQ_HOMECINEMA = 32
    }

    private lateinit var store: ProjectStore
    private lateinit var state: EditorState
    private lateinit var plan: PlanView
    private lateinit var planBox: FrameLayout
    private lateinit var scene: Scene3DView
    private lateinit var sceneBox: FrameLayout
    private lateinit var divider: View
    private lateinit var panel: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var undoBtn: Button
    private lateinit var redoBtn: Button
    private lateinit var cutBtn: Button
    private lateinit var layerBtn: Button
    private val panelRefresh = Runnable { if (currentFocus !is EditText) rebuildPanel() }
    private val toolButtons = LinkedHashMap<Tool, Button>()
    private val viewButtons = ArrayList<Button>()
    private val camButtons = ArrayList<Pair<Camera3D.Mode, Button>>()
    private var viewMode = 2
    private val handler = Handler(Looper.getMainLooper())
    private val saveTask = Runnable { store.save(state.project) }
    private lateinit var nightBtn: Button
    private lateinit var levelBtn: Button
    private lateinit var floorsBtn: Button

    // Catalogue
    private var catalogFilter = "Salon"
    private var catalogQuery = ""
    /** Position du ruban de catégories du catalogue (gardée quand le panneau se reconstruit). */
    private var catalogScrollX = 0
    private var refurnishSeed = 0
    private var catalogFamily = FurnitureCatalog.families[0].first
    private val familyLast = HashMap<String, String>()
    private var maxWidth = 0f
    private var styleId: String? = null
    private var catalogList: LinearLayout? = null
    private val thumbCache = HashMap<String, android.graphics.Bitmap?>()

    /** Cible de la matière prise en photo : "floor", "wall" ou "furn:<id>". */
    private var texTarget: String? = null

    private fun dp(v: Int) = Ui.dp(this, v)

    // ================================================================== construction

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ProjectStore(this)
        val id = intent.getStringExtra(EXTRA_ID)
        val project = (if (id != null) store.load(id) else null) ?: store.create("Nouveau projet")
        state = EditorState(project)
        state.setTool(if (project.walls.isEmpty()) Tool.ROOM else Tool.SELECT)
        if (project.exterior) {
            state.wallKind = "cloture"
            if (project.zones.isEmpty()) { state.pendingZone = "terrain"; state.setTool(Tool.ZONE) }
        }
        state.furnitureFactory = { typeId, p, newId -> makeFurniture(typeId, p, newId) }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }
        root.addView(buildTopBar(), Ui.lp(-1, dp(60)))

        val body = Ui.row(this).apply { gravity = Gravity.NO_GRAVITY }
        body.addView(buildToolbar(), Ui.lp(dp(108), -1))

        val content = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        plan = PlanView(this, state)
        planBox = FrameLayout(this)
        planBox.addView(plan, FrameLayout.LayoutParams(-1, -1))
        planBox.addView(
            Ui.button(this, "⤢  Recentrer", Ui.Style.SECONDARY) { plan.fitToProject() },
            FrameLayout.LayoutParams(-2, dp(40), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(10), dp(10), 0) }
        )
        content.addView(planBox, Ui.lp(0, -1, 1f))
        divider = View(this).apply { setBackgroundColor(Palette.LINE) }
        content.addView(divider, Ui.lp(dp(2), -1))
        sceneBox = buildSceneBox()
        content.addView(sceneBox, Ui.lp(0, -1, 1f))
        body.addView(content, Ui.lp(0, -1, 1f))

        val scroll = ScrollView(this).apply { setBackgroundColor(Palette.PANEL); isFillViewport = true }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(6), dp(18), dp(24))
        }
        scroll.addView(panel, FrameLayout.LayoutParams(-1, -2))
        body.addView(scroll, Ui.lp(dp(310), -1))
        root.addView(body, Ui.lp(-1, 0, 1f))
        setContentView(root)

        state.changeListeners.add {
            plan.invalidate()
            scene.rebuild()
            scheduleSave()
            refreshUndo()
            handler.removeCallbacks(panelRefresh)
            handler.postDelayed(panelRefresh, 350)
        }
        state.selectionListeners.add {
            plan.invalidate()
            scene.rebuild()
            rebuildPanel()
        }
        state.toolListeners.add {
            refreshTools()
            rebuildPanel()
            if (state.tool != Tool.MEASURE) plan.clearMeasure()
        }

        scene.rebuild()
        scene.fitCamera()
        refreshTools()
        refreshUndo()
        applyViewMode()
        rebuildPanel()

        if (intent.getBooleanExtra(EXTRA_AUTO_SCAN, false) && savedInstanceState == null) {
            handler.postDelayed({ startScan(ScanActivity.MODE_ROOM) }, 300)
        }
    }

    private fun buildTopBar(): View {
        val bar = Ui.row(this).apply {
            setBackgroundColor(Palette.BAR)
            setPadding(dp(8), 0, dp(10), 0)
        }
        bar.addView(Ui.button(this, "‹  Projets", Ui.Style.DARK) { finish() }, Ui.lp(-2, dp(44)).apply { leftMargin = dp(6) })
        titleView = Ui.text(this, state.project.name, 18f, Color.WHITE, true).apply {
            setPadding(dp(14), 0, dp(8), 0)
            gravity = Gravity.CENTER_VERTICAL
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            minWidth = dp(90)
            setOnClickListener { renameProject() }
        }
        bar.addView(titleView, Ui.lp(0, -1, 1f))
        // Les boutons d'action défilent si la fenêtre est étroite (fenêtre flottante, écran partagé).
        val actions = Ui.row(this)
        val hs = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(actions)
        }
        bar.addView(hs, Ui.lp(-2, -1))
        fun add(v: View, w: Int = -2) = actions.addView(v, Ui.lp(w, dp(44)).apply { leftMargin = dp(6) })

        undoBtn = Ui.button(this, "↩", Ui.Style.DARK) { if (state.undo()) rebuildPanel() }
        redoBtn = Ui.button(this, "↪", Ui.Style.DARK) { if (state.redo()) rebuildPanel() }
        undoBtn.textSize = 22f
        redoBtn.textSize = 22f
        add(undoBtn, dp(54))
        add(redoBtn, dp(54))

        val seg = Ui.row(this).apply { background = Ui.rounded(Color.argb(46, 255, 255, 255), dp(12).toFloat()) }
        listOf("2D", "3D", "2D + 3D").forEachIndexed { i, label ->
            val b = Ui.button(this, label, Ui.Style.TOOL) { viewMode = i; applyViewMode() }
            viewButtons.add(b)
            seg.addView(b, Ui.lp(-2, -1))
        }
        actions.addView(seg, Ui.lp(-2, dp(44)).apply { leftMargin = dp(14); rightMargin = dp(8) })

        levelBtn = Ui.button(this, "", Ui.Style.DARK) { showLevelMenu(levelBtn) }
        add(levelBtn)
        refreshLevelButton()
        lateinit var gardenBtn: Button
        gardenBtn = Ui.button(this, "🌳  Jardin & piscine", Ui.Style.DARK) { showGardenMenu(gardenBtn) }
        add(gardenBtn)
        add(Ui.button(this, "✨  Inspirations", Ui.Style.DARK) { openInspirations() })
        add(Ui.button(this, "📷  Scanner", Ui.Style.PRIMARY) { startScan(ScanActivity.MODE_ROOM) })
        add(Ui.button(this, "📏  Mètre AR", Ui.Style.DARK) { startScan(ScanActivity.MODE_MEASURE) })
        lateinit var exportBtn: Button
        exportBtn = Ui.button(this, "⤓  Exporter", Ui.Style.DARK) { showExportMenu(exportBtn) }
        add(exportBtn)
        return bar
    }

    private var toolbarScroll: ScrollView? = null

    private fun rebuildToolbar() {
        val sc = toolbarScroll ?: return
        sc.removeAllViews()
        toolButtons.clear()
        fillToolbar(sc)
        refreshTools()
    }

    private fun buildToolbar(): View {
        val scroll = ScrollView(this).apply { setBackgroundColor(Palette.BAR) }
        toolbarScroll = scroll
        fillToolbar(scroll)
        return scroll
    }

    private fun fillToolbar(scroll: ScrollView) {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(10), dp(6), dp(10))
        }
        for (t in Tool.values()) {
            if (t == Tool.ZONE && !state.project.exterior && state.project.zones.isEmpty()) continue
            if ((t == Tool.DOOR || t == Tool.WINDOW || t == Tool.FIXTURE) && state.project.exterior && state.project.walls.none { it.kind == "mur" }) continue
            val b = Ui.button(this, "${t.emoji}\n${t.label}", Ui.Style.TOOL) { state.setTool(t) }
            b.textSize = 12.5f
            b.gravity = Gravity.CENTER
            b.setLineSpacing(0f, 1.05f)
            b.setPadding(dp(2), dp(6), dp(2), dp(6))
            b.maxLines = 2
            b.minHeight = dp(64)
            b.minimumHeight = dp(64)
            toolButtons[t] = b
            col.addView(b, Ui.lp(-1, -2).apply { bottomMargin = dp(6) })
        }
        scroll.addView(col)
    }

    private fun buildSceneBox(): FrameLayout {
        val box = FrameLayout(this)
        scene = Scene3DView(this, state)
        box.addView(scene, FrameLayout.LayoutParams(-1, -1))

        val ctrl = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = Ui.rounded(Palette.withAlpha(Palette.PANEL, 225), dp(14).toFloat())
        }
        val modes = listOf(Camera3D.Mode.ORBIT to "🔄  Orbite", Camera3D.Mode.TOP to "⬇  Dessus", Camera3D.Mode.WALK to "🚶  Visite")
        for ((m, label) in modes) {
            val b = Ui.button(this, label, Ui.Style.CHIP) {
                scene.setMode(m)
                refreshCamButtons()
            }
            b.textSize = 13.5f
            camButtons.add(m to b)
            ctrl.addView(b, Ui.lp(-1, dp(40)).apply { bottomMargin = dp(6) })
        }
        cutBtn = Ui.button(this, "✂  Murs coupés", Ui.Style.CHIP) {
            scene.wallsCut = !scene.wallsCut
            refreshCamButtons()
        }
        cutBtn.textSize = 13.5f
        ctrl.addView(cutBtn, Ui.lp(-1, dp(40)).apply { bottomMargin = dp(6) })
        layerBtn = Ui.button(this, "🔌  Réseaux", Ui.Style.CHIP_ON) { toggleFixtures() }
        layerBtn.textSize = 13.5f
        ctrl.addView(layerBtn, Ui.lp(-1, dp(40)).apply { bottomMargin = dp(6) })
        nightBtn = Ui.button(this, "🌙  Nuit", Ui.Style.CHIP) {
            scene.night = !scene.night
            refreshCamButtons()
        }
        nightBtn.textSize = 13.5f
        ctrl.addView(nightBtn, Ui.lp(-1, dp(40)).apply { bottomMargin = dp(6) })
        floorsBtn = Ui.button(this, "🏢  Étages du dessus", Ui.Style.CHIP) {
            scene.allLevels = !scene.allLevels
            refreshCamButtons()
        }
        floorsBtn.textSize = 13.5f
        ctrl.addView(floorsBtn, Ui.lp(-1, dp(40)).apply { bottomMargin = dp(6) })
        val fit = Ui.button(this, "⤢  Recentrer", Ui.Style.CHIP) { scene.fitCamera() }
        fit.textSize = 13.5f
        ctrl.addView(fit, Ui.lp(-1, dp(40)).apply { bottomMargin = dp(6) })
        val shot = Ui.button(this, "📸  Capture", Ui.Style.CHIP) { capture3D() }
        shot.textSize = 13.5f
        ctrl.addView(shot, Ui.lp(-1, dp(40)).apply { bottomMargin = dp(6) })
        val acou = Ui.button(this, "🔊  Acoustique", Ui.Style.CHIP) { pickRoom { openRoomTool(it, AcousticsActivity::class.java, REQ_ACOUSTICS) } }
        acou.textSize = 13.5f
        ctrl.addView(acou, Ui.lp(-1, dp(40)).apply { bottomMargin = dp(6) })
        val cine = Ui.button(this, "🎬  Cinéma", Ui.Style.CHIP_ON) { openCinema() }
        cine.textSize = 13.5f
        ctrl.addView(cine, Ui.lp(-1, dp(40)))
        box.addView(ctrl, FrameLayout.LayoutParams(dp(168), -2, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(10), dp(10), 0) })

        val hint = Ui.text(this, "1 doigt : tourner · 2 doigts : zoom et déplacement · glisse un meuble pour le bouger", 12.5f, Color.WHITE).apply {
            background = Ui.rounded(Color.argb(150, 20, 28, 30), dp(10).toFloat())
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        box.addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(12) })
        refreshCamButtons()
        return box
    }

    // ================================================================== état de l'interface

    private fun refreshTools() {
        for ((t, b) in toolButtons) Ui.styleButton(b, if (t == state.tool) Ui.Style.TOOL_ON else Ui.Style.TOOL)
    }

    private fun refreshUndo() {
        undoBtn.alpha = if (state.canUndo()) 1f else 0.35f
        redoBtn.alpha = if (state.canRedo()) 1f else 0.35f
    }

    private fun refreshCamButtons() {
        for ((m, b) in camButtons) Ui.styleButton(b, if (scene.cam.mode == m) Ui.Style.CHIP_ON else Ui.Style.CHIP)
        Ui.styleButton(cutBtn, if (scene.wallsCut) Ui.Style.CHIP_ON else Ui.Style.CHIP)
        if (::layerBtn.isInitialized) Ui.styleButton(layerBtn, if (state.showFixtures) Ui.Style.CHIP_ON else Ui.Style.CHIP)
        if (::floorsBtn.isInitialized) {
            Ui.styleButton(floorsBtn, if (scene.allLevels) Ui.Style.CHIP_ON else Ui.Style.CHIP)
            floorsBtn.visibility = if (state.project.levels.size > 1 && state.project.activeLevel < state.project.levels.size - 1) View.VISIBLE else View.GONE
        }
        if (::nightBtn.isInitialized) {
            Ui.styleButton(nightBtn, if (scene.night) Ui.Style.CHIP_ON else Ui.Style.CHIP)
            nightBtn.text = if (scene.night) "☀️  Jour" else "🌙  Nuit"
        }
    }

    private fun applyViewMode() {
        planBox.visibility = if (viewMode == 1) View.GONE else View.VISIBLE
        sceneBox.visibility = if (viewMode == 0) View.GONE else View.VISIBLE
        divider.visibility = if (viewMode == 2) View.VISIBLE else View.GONE
        viewButtons.forEachIndexed { i, b -> Ui.styleButton(b, if (i == viewMode) Ui.Style.TOOL_ON else Ui.Style.TOOL) }
        if (viewMode != 0) scene.rebuild()
        if (viewMode != 1) plan.post { plan.fitToProject() }
    }

    private fun scheduleSave() {
        handler.removeCallbacks(saveTask)
        handler.postDelayed(saveTask, 800)
    }

    override fun onResume() {
        super.onResume()
        scene.onResume()
    }

    override fun onPause() {
        super.onPause()
        scene.onPause()
        handler.removeCallbacks(saveTask)
        store.save(state.project)
    }

    // ================================================================== panneau de droite

    private fun add(v: View, topMargin: Int = 8) {
        panel.addView(v, Ui.lp(-1, -2).apply { this.topMargin = dp(topMargin) })
    }

    private fun addButtons(vararg b: Button) {
        panel.addView(Ui.buttonRow(this, *b), Ui.lp(-1, -2).apply { topMargin = dp(8) })
    }

    private fun edit(block: () -> Unit) {
        state.checkpoint()
        block()
        state.changed()
    }

    private fun rebuildPanel() {
        panel.removeAllViews()
        if (::scene.isInitialized && scene.poolTouch.tool != null) {
            val sel = state.selection
            if (sel !is Selection.ZoneSel || state.project.zones.none { it.id == sel.id && it.type == "piscine" }) { scene.poolTouch.tool = null; scene.poolTouch.clearSelection() }
        }
        when (val s = state.selection) {
            is Selection.Furn -> {
                val f = state.project.furn(s.id)
                if (f != null) furniturePanel(f) else projectPanel()
            }
            is Selection.WallSel -> {
                val w = state.project.wall(s.id)
                if (w != null) wallPanel(w) else projectPanel()
            }
            is Selection.OpeningSel -> {
                val o = state.project.opening(s.id)
                if (o != null) openingPanel(o) else projectPanel()
            }
            is Selection.Room -> {
                val r = state.selectedRoom()
                if (r != null) roomPanel(r) else projectPanel()
            }
            is Selection.FixtureSel -> {
                val fx = state.project.fixture(s.id)
                if (fx != null) fixturePanel(fx) else projectPanel()
            }
            is Selection.ZoneSel -> {
                val z = state.project.zone(s.id)
                if (z != null) zonePanel(z) else projectPanel()
            }
            Selection.None -> when (state.tool) {
                Tool.ZONE -> zoneCatalogPanel()
                Tool.FURNITURE -> catalogPanel()
                Tool.FIXTURE -> fixtureCatalogPanel()
                else -> projectPanel()
            }
        }
    }

    private fun toolTip(): String = when (state.tool) {
        Tool.SELECT -> "Touche un élément pour le modifier. Glisse un meuble pour le déplacer, la pastille ronde pour le tourner, les extrémités d'un mur pour le déformer."
        Tool.WALL -> "Trace chaque mur au S Pen. Les extrémités s'aimantent aux autres murs et aux angles de 45°. Une pièce fermée est détectée toute seule."
        Tool.ROOM -> "Fais glisser le S Pen en diagonale pour créer une pièce rectangulaire."
        Tool.DOOR -> "Touche un mur pour y poser une porte, puis ajuste sa largeur à droite."
        Tool.WINDOW -> "Touche un mur pour y poser une fenêtre, puis ajuste ses dimensions à droite."
        Tool.FURNITURE -> "Choisis un meuble, puis touche le plan à l'endroit voulu."
        Tool.ERASER -> "Passe le S Pen sur un meuble, une ouverture ou un mur pour l'effacer. Astuce : le bouton du S Pen maintenu sert aussi de gomme."
        Tool.MEASURE -> "Trace un trait pour mesurer une distance sur le plan."
        Tool.FIXTURE -> "Choisis un élément (prise, radiateur…), puis touche le plan près du mur : il se colle tout seul contre la face du mur."
        Tool.ZONE -> "Choisis le type de zone, puis glisse le S Pen en diagonale pour la tracer. Ensuite, déplace ses sommets, ou tire les petites pastilles pour ajouter des angles."
    }

    private fun projectPanel() {
        add(Ui.section(this, "${state.tool.emoji}  ${state.tool.label}"), 0)
        add(Ui.tip(this, toolTip()), 0)

        add(Ui.section(this, "Créer une pièce"))
        addButtons(
            Ui.button(this, "📐  Dimensions") { manualRoomDialog() },
            Ui.button(this, "📷  Scanner", Ui.Style.PRIMARY) { startScan(ScanActivity.MODE_ROOM) }
        )
        addButtons(Ui.button(this, "🛋️  Scanner des meubles") { startScan(ScanActivity.MODE_ROOM, furnitureOnly = true) })

        if (state.project.rooms().isNotEmpty()) {
            add(Ui.section(this, "🔊  Son et home cinéma"))
            addButtons(
                Ui.button(this, "🔊  Tester l'acoustique") { pickRoom { openRoomTool(it, AcousticsActivity::class.java, REQ_ACOUSTICS) } },
                Ui.button(this, "🎬  Home cinéma") { pickRoom { openRoomTool(it, HomeCinemaActivity::class.java, REQ_HOMECINEMA) } }
            )
        }

        if (state.tool == Tool.WALL) {
            add(Ui.section(this, "Type de mur à tracer"))
            val kinds = listOf("mur" to "🧱 Mur", "cloture" to "🚧 Clôture", "muret" to "🪨 Muret", "haie" to "🌲 Haie", "soutenement" to "⛰️ Soutènement", "garde_corps" to "🛡️ Garde-corps")
            kinds.chunked(3).forEach { row ->
                addButtons(*row.map { (k, l) ->
                    Ui.button(this, l, if (state.wallKind == k) Ui.Style.CHIP_ON else Ui.Style.CHIP) { state.wallKind = k; rebuildPanel() }.apply { textSize = 13f }
                }.toTypedArray())
            }
        }

        if (!state.project.exterior) {
            add(Ui.section(this, "Jardin et piscine"))
            addButtons(
                Ui.button(this, "🌳  Ajouter un jardin") { addGarden(true) },
                Ui.button(this, "🏊  Ajouter une piscine") { addPool() }
            )
            state.project.zones.filter { it.type == "piscine" }.forEach { pz ->
                addButtons(Ui.button(this, "🎨  Studio : ${pz.name ?: "Piscine"}") { openPoolStudio(pz) })
            }
        }

        add(Ui.section(this, "Type de projet"))
        addButtons(
            Ui.button(this, "🏠  Intérieur", if (!state.project.exterior) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
                if (state.project.exterior) { edit { state.project.kind = "interieur" }; store.save(state.project); recreate() }
            },
            Ui.button(this, "🌳  Extérieur", if (state.project.exterior) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
                if (!state.project.exterior) { edit { state.project.kind = "exterieur" }; store.save(state.project); recreate() }
            }
        )
        if (state.project.exterior || state.project.zones.isNotEmpty()) outdoorSections()

        add(Ui.section(this, "Réglages"))
        add(Ui.numberField(this, "Hauteur sous plafond", state.project.wallHeight * 100f, "cm") { v ->
            edit { state.project.wallHeight = (v / 100f).coerceIn(1.8f, 6f) }
        }, 0)
        addButtons(
            Ui.button(this, if (state.snapping) "🧲  Aimantation : oui" else "🧲  Aimantation : non", if (state.snapping) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
                state.snapping = !state.snapping
                rebuildPanel()
            }
        )
        addButtons(
            Ui.button(this, if (state.fingerDraw) "✍️  Dessin au doigt : oui" else "✍️  Dessin au doigt : non", if (state.fingerDraw) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
                state.fingerDraw = !state.fingerDraw
                rebuildPanel()
            }
        )
        addButtons(
            Ui.button(this, if (state.showFixtures) "🔌  Calque réseaux : affiché" else "🔌  Calque réseaux : masqué", if (state.showFixtures) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
                toggleFixtures()
            }
        )

        addButtons(
            Ui.button(this, if (Palette.dark) "🌙  Thème : sombre" else "☀️  Thème : clair", Ui.Style.CHIP) {
                Palette.setDark(this, !Palette.dark)
                store.save(state.project)
                recreate()
            }
        )

        add(Ui.section(this, "Couleur des murs"))
        add(Ui.swatches(this, FurnitureCatalog.wallColors, state.project.wallColor) { c ->
            edit { state.project.wallColor = c }
            rebuildPanel()
        }, 0)
        add(materialRow("Matière des murs", state.project.wallTexture, TextureLib.WALL, "wall"), 6)
        if (state.project.wallTexture != null) {
            add(Ui.numberField(this, "Taille du motif", state.project.wallTexScale * 100f, "cm") { v ->
                edit { state.project.wallTexScale = (v / 100f).coerceIn(0.05f, 10f) }
            }, 0)
        }
        add(Ui.section(this, "Sol"))
        add(Ui.swatches(this, FurnitureCatalog.floorColors, state.project.floorColor) { c ->
            edit { state.project.floorColor = c }
            rebuildPanel()
        }, 0)
        add(materialRow("Matière du sol", state.project.floorTexture, TextureLib.FLOOR, "floor"), 6)
        if (state.project.floorTexture != null) {
            add(Ui.numberField(this, "Taille du motif", state.project.floorTexScale * 100f, "cm") { v ->
                edit { state.project.floorTexScale = (v / 100f).coerceIn(0.05f, 10f) }
            }, 0)
        }

        if (!state.project.exterior) {
            val pr = state.project
            add(Ui.section(this, "Façade et menuiseries"))
            val mats = listOf(null to "Comme les murs", "" to "Enduit", "b:pierre" to "Pierre", "b:brique" to "Brique", "b:bois" to "Bardage bois", "b:beton" to "Béton")
            val cur = if (!pr.hasFacade) null else pr.facadeTexture ?: ""
            for (rowM in mats.chunked(3)) addButtons(*rowM.map { (id, label) ->
                Ui.button(this, label, if (id == cur) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
                    edit {
                        when (id) {
                            null -> { pr.facadeColor = null; pr.facadeTexture = null }
                            "" -> { pr.facadeTexture = null; if (pr.facadeColor == null) pr.facadeColor = 0xFFF1ECE2.toInt() }
                            else -> { pr.facadeTexture = id; pr.facadeColor = 0xFFFFFFFF.toInt() }
                        }
                    }
                    rebuildPanel()
                }
            }.toTypedArray())
            if (cur == "") add(Ui.swatches(this, intArrayOf(0xFFFFFFFF.toInt(), 0xFFF1ECE2.toInt(), 0xFFE6D8BF.toInt(), 0xFFD8C3A0.toInt(), 0xFFC9C6C0.toInt(), 0xFF8E8B86.toInt(),
                0xFF4A4D52.toInt(), 0xFFE3C9B0.toInt(), 0xFFB9C9C2.toInt(), 0xFFD9B99B.toInt(), 0xFFA65E46.toInt(), 0xFF2F3134.toInt()), pr.facadeColor ?: 0) { c ->
                edit { pr.facadeColor = c }
                rebuildPanel()
            }, 0)
            val frames = listOf<Pair<Int?, String>>(null to "Blanc", 0xFFC9CCCF.toInt() to "Gris clair", 0xFF3B3F44.toInt() to "Anthracite", 0xFF1F2124.toInt() to "Noir", 0xFFA87B51.toInt() to "Chêne")
            add(Ui.text(this, "Menuiseries (fenêtres et portes)", 13f, Palette.TEXT_SOFT), 6)
            for (rowF in frames.chunked(3)) addButtons(*rowF.map { (c, label) ->
                Ui.button(this, label, if (c == pr.frameColor) Ui.Style.CHIP_ON else Ui.Style.CHIP) { edit { pr.frameColor = c }; rebuildPanel() }
            }.toTypedArray())
        }

        val p = state.project
        add(Ui.section(this, "Résumé"))
        val rooms = p.rooms()
        add(Ui.text(this, "${rooms.size} pièce(s) · ${Geo.area(p.totalArea())}\n${p.walls.size} mur(s) · ${p.openings.size} ouverture(s) · ${p.furniture.size} meuble(s) · ${p.fixtures.size} élément(s)", 14f, Palette.TEXT_SOFT), 0)
        val hidden = state.hiddenFixtures()
        if (hidden.isNotEmpty()) {
            val lines = hidden.entries.take(6).joinToString("\n") { (id, f) ->
                val fx = p.fixture(id)
                "• ${FixtureCatalog.byId(fx?.type ?: "prise").label} derrière : ${FurnitureCatalog.labelOf(f)}"
            }
            add(Ui.warn(this, "⚠  ${hidden.size} élément(s) caché(s) par des meubles\n$lines"), 10)
        }
    }

    private fun catalogPanel() {
        add(Ui.section(this, "🛋️  Catalogue · ${FurnitureCatalog.types.size} meubles"), 0)
        add(Ui.tip(this, toolTip() + " Appui long : ajouter aux favoris."), 0)

        val search = Ui.edit(this).apply {
            hint = "🔍  Rechercher : douche, lit bébé, îlot…"
            setSingleLine(true)
            textSize = 15f
            setText(catalogQuery)
            background = Ui.rounded(Palette.BG, dp(12).toFloat(), Palette.LINE, dp(1))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) {
                    catalogQuery = e?.toString() ?: ""
                    refreshCatalogList()
                }
            })
        }
        add(search, 4)

        // Filtres : favoris, récents, Mes meubles ; familles (intérieur, cinéma et son, extérieur) ; catégories de la famille
        val mine = listOf("*fav" to "★ Favoris", "*recent" to "🕘 Récents", "*lib" to "📦 Mes meubles").map { (key, label) ->
            Ui.button(this, label, if (catalogFilter == key && catalogQuery.isBlank()) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
                catalogFilter = key; catalogQuery = ""; rebuildPanel()
            }.apply { textSize = 13f }
        }
        addButtons(*mine.toTypedArray())
        if (!catalogFilter.startsWith("*")) catalogFamily = FurnitureCatalog.familyOf(catalogFilter)
        val fams = FurnitureCatalog.families.map { (fam, cats) ->
            val on = fam == catalogFamily && !catalogFilter.startsWith("*")
            Ui.button(this, fam, if (on) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
                catalogFamily = fam
                catalogFilter = familyLast[fam]?.takeIf { it in cats } ?: cats.first()
                catalogQuery = ""
                catalogScrollX = 0
                rebuildPanel()
            }.apply { textSize = 13f }
        }
        addButtons(*fams.toTypedArray())
        if (!catalogFilter.startsWith("*")) familyLast[catalogFamily] = catalogFilter
        val chips = Ui.row(this)
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }
        val filters = (FurnitureCatalog.families.firstOrNull { it.first == catalogFamily }?.second ?: FurnitureCatalog.categories).map { it to it }
        var selectedChip: Button? = null
        for ((key, label) in filters) {
            val on = catalogFilter == key && catalogQuery.isBlank()
            val b = Ui.button(this, label, if (on) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
                catalogFilter = key
                catalogQuery = ""
                rebuildPanel()
            }
            if (on) selectedChip = b
            b.textSize = 13f
            chips.addView(b, Ui.lp(-2, dp(40)).apply { rightMargin = dp(6) })
        }
        // le ruban garde sa position et la catégorie choisie reste visible (au lieu de revenir à Favoris / Récents)
        hs.setOnScrollChangeListener { _, x, _, _, _ -> catalogScrollX = x }
        hs.post {
            val sel = selectedChip
            var x = catalogScrollX
            if (sel != null && (sel.left < x || sel.right > x + hs.width)) x = (sel.left - dp(40)).coerceAtLeast(0)
            hs.scrollTo(x, 0)
        }
        add(hs, 8)
        if (catalogQuery.isBlank() && (catalogFilter == "Acoustique" || catalogFilter == "Home cinéma")) {
            add(Ui.text(this, if (catalogFilter == "Acoustique") "Pour savoir quoi poser et où, teste l'acoustique d'une pièce : l'appli calcule, propose et te fait écouter."
                else "Le configurateur place tout seul l'écran, les enceintes, les fauteuils et le traitement, avec la liste d'achats.", 12.5f, Palette.TEXT_SOFT), 6)
            addButtons(
                Ui.button(this, "🔊  Tester l'acoustique") { pickRoom { openRoomTool(it, AcousticsActivity::class.java, REQ_ACOUSTICS) } },
                Ui.button(this, "🎬  Home cinéma", Ui.Style.PRIMARY) { pickRoom { openRoomTool(it, HomeCinemaActivity::class.java, REQ_HOMECINEMA) } }
            )
        }

        lateinit var widthBtn: Button
        widthBtn = Ui.button(this, if (maxWidth > 0f) "↔ ≤ ${Ui.fmt(maxWidth * 100f)} cm" else "↔ Toutes largeurs", if (maxWidth > 0f) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
            val pm = PopupMenu(this, widthBtn)
            val opts = listOf(0f, 0.5f, 0.8f, 1.0f, 1.4f, 1.8f, 2.2f)
            opts.forEachIndexed { i, v -> pm.menu.add(0, i, i, if (v == 0f) "Toutes largeurs" else "Largeur ≤ ${Ui.fmt(v * 100f)} cm") }
            pm.setOnMenuItemClickListener { maxWidth = opts[it.itemId]; rebuildPanel(); true }
            pm.show()
        }
        lateinit var styleBtn: Button
        val st = styleId?.let { com.ambroise.plan3d.model.StylePresets.byId(it) }
        styleBtn = Ui.button(this, if (st != null) "🎨 ${st.label}" else "🎨 Style : aucun", if (st != null) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
            val pm = PopupMenu(this, styleBtn)
            pm.menu.add(0, 0, 0, "Aucun (couleurs d'origine)")
            com.ambroise.plan3d.model.StylePresets.all.forEachIndexed { i, p -> pm.menu.add(0, i + 1, i + 1, "${p.label} — ${p.description}") }
            pm.setOnMenuItemClickListener {
                styleId = if (it.itemId == 0) null else com.ambroise.plan3d.model.StylePresets.all[it.itemId - 1].id
                rebuildPanel(); true
            }
            pm.show()
        }
        widthBtn.textSize = 13f
        styleBtn.textSize = 13f
        addButtons(widthBtn, styleBtn)
        if (st != null) add(Ui.text(this, "Les nouveaux meubles prennent les couleurs du style ${st.label}.", 12.5f, Palette.TEXT_SOFT), 4)

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        catalogList = list
        add(list, 4)
        refreshCatalogList()

        add(Ui.section(this, "Créer ou importer"))
        addButtons(
            Ui.button(this, "📷  Depuis une photo produit") {
                startActivityForResult(Intent(this, PhotoCropActivity::class.java).putExtra(PhotoCropActivity.EXTRA_MODE, PhotoCropActivity.MODE_FURNITURE), REQ_PHOTO_FURN)
            },
            Ui.button(this, "📐  Depuis un plan coté") { startActivityForResult(Intent(this, PlanFurnitureActivity::class.java), REQ_PLAN_FURN) }
        )
        addButtons(Ui.button(this, "🧊  Scanner la forme d'un meuble") { startScan(ScanActivity.MODE_ROOM, furnitureOnly = true) })
        addButtons(
            Ui.button(this, "🌐  Modèles 3D gratuits") { startActivityForResult(Intent(this, BrowserActivity::class.java), REQ_BROWSER) },
            Ui.button(this, "📥  Importer un fichier 3D") { startActivityForResult(Intent(this, ModelImportActivity::class.java), REQ_MODEL) }
        )
        add(Ui.text(this, "GLB, glTF, OBJ, FBX, DAE, 3DS, STL ou ZIP : le modèle est mis à tes dimensions et rangé dans Mes meubles.", 12.5f, Palette.TEXT_SOFT), 4)
        addButtons(Ui.button(this, "➕  Ajouter au centre de la vue", Ui.Style.PRIMARY) {
            state.checkpoint()
            val f = state.addFurniture(state.pendingType, plan.centerPoint())
            state.changed()
            state.select(Selection.Furn(f.id))
            state.setTool(Tool.SELECT)
        })
    }

    /** Remplit la liste du catalogue selon la recherche et les filtres (sans reconstruire le champ de recherche). */
    private fun refreshCatalogList() {
        val list = catalogList ?: return
        list.removeAllViews()
        val favs = UserLibrary.favorites(this)
        val lib = UserLibrary.all(this)
        // Entrées : (clé, libellé, largeur)
        val entries = ArrayList<Triple<String, String, Float>>()
        fun addType(t: com.ambroise.plan3d.model.FurnitureType) = entries.add(Triple(t.id, "${t.emoji}  ${t.label}", t.w))
        fun addLib(it: com.ambroise.plan3d.model.LibItem) = entries.add(Triple("lib:${it.id}", "📦  ${it.name}", it.w))
        if (catalogQuery.isNotBlank()) {
            FurnitureCatalog.search(catalogQuery).forEach { addType(it) }
            val n = FurnitureCatalog.norm(catalogQuery)
            lib.filter { FurnitureCatalog.norm(it.name + " " + FurnitureCatalog.byId(it.type).label).contains(n) }.forEach { addLib(it) }
        } else when (catalogFilter) {
            "*fav" -> favs.forEach { k ->
                if (k.startsWith("lib:")) UserLibrary.get(this, k.substring(4))?.let { addLib(it) }
                else FurnitureCatalog.types.firstOrNull { it.id == k }?.let { addType(it) }
            }
            "*recent" -> UserLibrary.recents(this).forEach { k ->
                if (k.startsWith("lib:")) UserLibrary.get(this, k.substring(4))?.let { addLib(it) }
                else FurnitureCatalog.types.firstOrNull { it.id == k }?.let { addType(it) }
            }
            "*lib" -> lib.forEach { addLib(it) }
            else -> FurnitureCatalog.types.filter { it.category == catalogFilter }.forEach { addType(it) }
        }
        val shown = if (maxWidth > 0f) entries.filter { it.third <= maxWidth + 0.001f } else entries
        if (shown.isEmpty()) {
            val msg = when {
                catalogQuery.isNotBlank() -> "Aucun meuble ne correspond à « $catalogQuery »."
                catalogFilter == "*fav" -> "Pas encore de favoris : fais un appui long sur un meuble."
                catalogFilter == "*recent" -> "Les meubles que tu poses apparaîtront ici."
                catalogFilter == "*lib" -> "Crée un meuble depuis une photo produit (bouton ci-dessous) : il sera rangé ici."
                else -> "Aucun meuble à cette largeur."
            }
            list.addView(Ui.text(this, msg, 13.5f, Palette.TEXT_SOFT).apply { setPadding(0, dp(10), 0, dp(4)) })
            return
        }
        var i = 0
        while (i < shown.size) {
            val row = ArrayList<Button>()
            for ((key, label, _) in shown.subList(i, minOf(i + 2, shown.size))) {
                val fav = key in favs
                val b = Ui.button(this, (if (fav) "★ " else "") + label, if (state.pendingType == key) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
                    state.pendingType = key
                    refreshCatalogList()
                }
                b.textSize = 13.5f
                b.gravity = Gravity.START or Gravity.CENTER_VERTICAL
                if (key.startsWith("lib:")) UserLibrary.get(this, key.substring(4))?.thumb?.let { th ->
                    val bmp = thumbCache.getOrPut(th) {
                        BitmapFactory.decodeFile(java.io.File(UserLibrary.dir(this), th).absolutePath)?.let { android.graphics.Bitmap.createScaledBitmap(it, dp(34), dp(34), true) }
                    }
                    if (bmp != null) {
                        val dr = android.graphics.drawable.BitmapDrawable(resources, bmp)
                        dr.setBounds(0, 0, dp(34), dp(34))
                        b.setCompoundDrawables(dr, null, null, null)
                        b.compoundDrawablePadding = dp(8)
                        b.text = (if (fav) "★ " else "") + label.removePrefix("📦  ")
                    }
                }
                b.setOnLongClickListener {
                    if (key.startsWith("lib:")) libItemMenu(b, key.substring(4))
                    else {
                        val on = UserLibrary.toggleFavorite(this, key)
                        Ui.toast(this, if (on) "Ajouté aux favoris" else "Retiré des favoris")
                        refreshCatalogList()
                    }
                    true
                }
                row.add(b)
            }
            if (row.size == 1) row.add(Ui.button(this, "", Ui.Style.CHIP) {}.apply { visibility = View.INVISIBLE })
            list.addView(Ui.buttonRow(this, *row.toTypedArray()), Ui.lp(-1, -2).apply { topMargin = dp(8) })
            i += 2
        }
    }

    private fun libItemMenu(anchor: View, id: String) {
        val item = UserLibrary.get(this, id) ?: return
        val pm = PopupMenu(this, anchor)
        val fav = "lib:$id" in UserLibrary.favorites(this)
        pm.menu.add(0, 1, 1, if (fav) "Retirer des favoris" else "Ajouter aux favoris")
        pm.menu.add(0, 2, 2, "Infos (source, licence)")
        pm.menu.add(0, 3, 3, "Supprimer de Mes meubles")
        pm.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> { UserLibrary.toggleFavorite(this, "lib:$id"); refreshCatalogList() }
                2 -> Ui.dialog(this).setTitle(item.name).setMessage(
                    "Type : ${FurnitureCatalog.byId(item.type).label}\n" +
                        "Dimensions : ${Ui.fmt(item.w * 100)} × ${Ui.fmt(item.d * 100)} × ${Ui.fmt(item.h * 100)} cm\n" +
                        "Source : ${item.source ?: "—"}\nLicence : ${item.license ?: "—"}" + (item.author?.let { "\nAuteur : $it" } ?: "")
                ).setPositiveButton("OK", null).show()
                3 -> Ui.dialog(this).setTitle("Supprimer « ${item.name} » ?")
                    .setMessage("Les meubles déjà posés dans tes projets restent en place.")
                    .setPositiveButton("Supprimer") { _, _ ->
                        val mid = item.model
                        UserLibrary.remove(this, id)
                        if (mid != null && state.project.furniture.none { it.model == mid } && store.list().none { pr -> pr.furniture.any { it.model == mid } }) {
                            com.ambroise.plan3d.model3d.ModelStore.delete(mid)
                        }
                        if (state.pendingType == "lib:$id") state.pendingType = "canape"
                        refreshCatalogList()
                    }.setNegativeButton("Annuler", null).show()
            }
            true
        }
        pm.show()
    }

    /** Crée le meuble à poser : depuis Mes meubles, ou du catalogue avec les couleurs du style choisi. */
    private fun makeFurniture(typeId: String, p: Vec2, newId: Long): Furniture? {
        UserLibrary.pushRecent(this, typeId)
        val pr = state.project
        if (typeId.startsWith("escalier") && pr.activeLevel + 1 < pr.levels.size) {
            val t = FurnitureCatalog.byId(typeId)
            val h = pr.levels[pr.activeLevel + 1].elevation - pr.level().elevation
            return Furniture(newId, t.id, p.x, p.y, 0f, t.w, if (typeId == "escalier_droit" || typeId == "escalier_suspendu") maxOf(t.d, h * 1.15f) else t.d, h, t.color, t.color2, false, 0f)
        }
        if (typeId.startsWith("lib:")) {
            val item = UserLibrary.get(this, typeId.substring(4)) ?: return null
            return item.toFurniture(newId, p.x, p.y)
        }
        val st = styleId?.let { com.ambroise.plan3d.model.StylePresets.byId(it) } ?: return null
        val t = FurnitureCatalog.byId(typeId)
        val f = Furniture(newId, t.id, p.x, p.y, 0f, t.w, t.d, t.h, t.color, t.color2, false, t.elevation)
        when (t.id) {
            in com.ambroise.plan3d.model.StylePresets.woodTypes -> f.color = st.wood
            in com.ambroise.plan3d.model.StylePresets.textileTypes -> {
                f.color = st.textiles[(newId % st.textiles.size).toInt()]
                f.color2 = Palette.mix(f.color, Color.WHITE, 0.2f)
            }
            in com.ambroise.plan3d.model.StylePresets.metalTypes -> f.color = st.metal
        }
        return f
    }

    /** Ligne « matière » : vignette, nom, bouton pour changer. */
    private fun materialRow(label: String, key: String?, use: Int, target: String): View {
        val r = Ui.row(this)
        val iv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = Ui.rounded(Palette.BG, dp(8).toFloat(), Palette.LINE, dp(1))
            clipToOutline = true
        }
        r.addView(iv, Ui.lp(dp(44), dp(44)))
        if (key != null) Thread {
            val b = TextureLib.thumb(this, key, dp(44))
            handler.post { if (b != null) iv.setImageBitmap(b) }
        }.start()
        val b = Ui.button(this, "$label : ${TextureLib.label(key)}  ▾") {
            MaterialPicker.show(this, label, use, key, { k -> applyMaterial(target, k, 0) }, {
                texTarget = target
                startActivityForResult(Intent(this, PhotoCropActivity::class.java).putExtra(PhotoCropActivity.EXTRA_MODE, PhotoCropActivity.MODE_TEXTURE), REQ_TEX)
            })
        }
        b.textSize = 13.5f
        b.gravity = Gravity.START or Gravity.CENTER_VERTICAL
        r.addView(b, Ui.lp(0, -2, 1f).apply { leftMargin = dp(8) })
        return r
    }

    /** Applique une matière (ou l'enlève si null) au sol, aux murs ou à un meuble. */
    private fun applyMaterial(target: String, key: String?, photoColor: Int) {
        val p = state.project
        fun avgOf(k: String): Int {
            if (photoColor != 0) return photoColor
            val b = TextureLib.load(this, k) ?: return 0
            return TextureLib.average(b).also { b.recycle() }
        }
        val tinted = TextureLib.isTinted(key)
        when {
            target == "floor" -> edit {
                p.floorTexture = key
                if (key != null) {
                    p.floorTexScale = TextureLib.defaultScale(key, 1.0f)
                    if (!tinted) avgOf(key).takeIf { it != 0 }?.let { p.floorColor = it }
                }
            }
            target == "wall" -> edit {
                p.wallTexture = key
                if (key != null) {
                    p.wallTexScale = TextureLib.defaultScale(key, 1.0f)
                    if (!tinted) avgOf(key).takeIf { it != 0 }?.let { p.wallColor = it }
                }
            }
            target.startsWith("furn:") -> {
                val f = p.furn(target.substring(5).toLongOrNull() ?: return) ?: return
                edit {
                    f.texture = key
                    if (key != null) {
                        f.texScale = TextureLib.defaultScale(key, 0.5f)
                        f.texColor = if (tinted) 0 else avgOf(key)
                    } else f.texColor = 0
                }
            }
        }
        rebuildPanel()
    }

    private fun furniturePanel(f: Furniture) {
        val t = FurnitureCatalog.byId(f.type)
        add(Ui.section(this, "${t.emoji}  ${FurnitureCatalog.labelOf(f)}"), 0)
        if (f.name != null && f.name != t.label) add(Ui.text(this, t.label + " · " + t.category, 12.5f, Palette.TEXT_SOFT), 0)
        add(Ui.numberField(this, "Largeur", f.w * 100f, "cm") { v -> edit { f.w = (v / 100f).coerceIn(0.05f, 8f) } }, 0)
        add(Ui.numberField(this, "Profondeur", f.d * 100f, "cm") { v -> edit { f.d = (v / 100f).coerceIn(0.02f, 8f) } }, 0)
        add(Ui.numberField(this, "Hauteur", f.h * 100f, "cm") { v -> edit { f.h = (v / 100f).coerceIn(0.005f, 4f) } }, 0)
        add(Ui.numberField(this, "Hauteur au sol", f.elevation * 100f, "cm") { v -> edit { f.elevation = (v / 100f).coerceIn(0f, 4f) } }, 0)

        add(Ui.section(this, "Orientation  ·  ${Ui.fmt(((f.rotation % 360f) + 360f) % 360f)}°"))
        addButtons(
            Ui.button(this, "⟲ 15°") { edit { f.rotation -= 15f }; rebuildPanel() },
            Ui.button(this, "⟳ 15°") { edit { f.rotation += 15f }; rebuildPanel() },
            Ui.button(this, "↻ 90°") { edit { f.rotation += 90f }; rebuildPanel() }
        )
        addButtons(Ui.button(this, "🧲  Coller au mur le plus proche") {
            state.checkpoint()
            if (state.snapFurnitureToWall(f, 3f)) {
                state.changed()
                rebuildPanel()
            } else Ui.toast(this, "Aucun mur à proximité")
        })

        val modelOk = com.ambroise.plan3d.model3d.ModelStore.exists(f.model)
        if (f.model != null) {
            add(Ui.section(this, "Modèle 3D importé"))
            val lib = UserLibrary.all(this).firstOrNull { it.model == f.model }
            val info = StringBuilder()
            if (!modelOk) info.append("⚠  Fichier du modèle absent sur cette tablette : affiché comme un meuble simple.\n")
            lib?.source?.let { info.append("Source : $it\n") }
            lib?.license?.let { info.append("Licence : $it\n") }
            lib?.author?.let { info.append("Auteur : $it\n") }
            if (info.isNotEmpty()) add(Ui.text(this, info.toString().trim(), 13f, Palette.TEXT_SOFT), 0)
            addButtons(Ui.button(this, "↺  Proportions d'origine") {
                val l = lib ?: return@button
                edit { val k = f.w / l.w; f.d = l.d * k; f.h = l.h * k }
                rebuildPanel()
            })
        }
        if (!modelOk) {
        add(Ui.section(this, "Couleur principale"))
        add(Ui.swatches(this, FurnitureCatalog.furnitureColors, f.color) { c -> edit { f.color = c }; rebuildPanel() }, 0)
        add(Ui.section(this, "Couleur secondaire"))
        add(Ui.swatches(this, FurnitureCatalog.furnitureColors, f.color2) { c -> edit { f.color2 = c }; rebuildPanel() }, 0)
        add(Ui.section(this, "Matière"))
        add(materialRow("Matière", f.texture, TextureLib.FURN or TextureLib.FLOOR, "furn:${f.id}"), 0)
        if (f.texture != null) {
            add(Ui.numberField(this, "Taille du motif", f.texScale * 100f, "cm") { v -> edit { f.texScale = (v / 100f).coerceIn(0.03f, 5f) } }, 0)
            if (TextureLib.isTinted(f.texture)) add(Ui.text(this, "Cette matière prend la couleur principale.", 12.5f, Palette.TEXT_SOFT), 2)
        }
        }

        add(Ui.section(this, "Actions"))
        addButtons(
            Ui.button(this, if (f.locked) "🔓  Déverrouiller" else "🔒  Verrouiller") { edit { f.locked = !f.locked }; rebuildPanel() },
            Ui.button(this, "⧉  Dupliquer") {
                state.checkpoint()
                val c = state.duplicateFurniture(f)
                state.changed()
                state.select(Selection.Furn(c.id))
            }
        )
        addButtons(
            Ui.button(this, "✏️  Renommer") { renameFurniture(f) },
            Ui.button(this, "📦  Mes meubles") {
                val item = com.ambroise.plan3d.model.LibItem(
                    UserLibrary.newId(), FurnitureCatalog.labelOf(f), f.type, t.category, f.w, f.d, f.h, f.color, f.color2,
                    f.texture, f.texScale, f.texColor, null, "Projet ${state.project.name}", null, null, f.model
                )
                UserLibrary.add(this, item)
                Ui.toast(this, "« ${item.name} » ajouté à Mes meubles")
            }
        )
        addButtons(Ui.button(this, "🗑  Supprimer", Ui.Style.DANGER) {
            edit { state.project.furniture.remove(f) }
            state.select(Selection.None)
        })
        val covers = state.hiddenFixtures().filterValues { it.id == f.id }.keys.mapNotNull { state.project.fixture(it) }
        if (covers.isNotEmpty()) {
            add(Ui.warn(this, "⚠  Ce meuble cache : " + covers.joinToString(", ") { FixtureCatalog.byId(it.type).label.lowercase(Locale.FRANCE) }), 14)
        }
        add(Ui.text(this, if (modelOk) "Modèle 3D importé, mis à l'échelle de ces dimensions." else "Ce meuble est composé de ${FurnitureCatalog.parts(f).size} pièces 3D, recalculées à chaque changement de dimensions.", 12.5f, Palette.TEXT_SOFT), 14)
    }

    private fun renameFurniture(f: Furniture) {
        val input = Ui.edit(this).apply {
            setText(FurnitureCatalog.labelOf(f))
            setSelectAllOnFocus(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        Ui.dialog(this).setTitle("Nom du meuble").setView(framed(input))
            .setPositiveButton("OK") { _, _ ->
                val n = input.text.toString().trim()
                edit { f.name = if (n.isEmpty() || n == FurnitureCatalog.byId(f.type).label) null else n }
                rebuildPanel()
            }.setNegativeButton("Annuler", null).show()
    }

    // ================================================================== extérieur

    private fun showGardenMenu(anchor: View) {
        val p = state.project
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 1, 0, if (p.zones.any { it.type == "terrain" }) "🌳  Jardin : sélectionner le terrain" else "🌳  Créer le jardin autour de la maison")
        m.menu.add(0, 2, 1, "🏊  Ajouter une piscine")
        p.zones.filter { it.type == "piscine" }.forEachIndexed { i, z -> m.menu.add(0, 100 + i, 2 + i, "🎨  Studio piscine : ${z.name ?: "Piscine ${i + 1}"}") }
        m.menu.add(0, 3, 50, "🌿  Tracer une zone (terrasse, pelouse, potager…)")
        m.menu.add(0, 4, 51, "🚧  Clôtures, murets, haies")
        m.menu.add(0, 5, 52, "🛋️  Mobilier et équipements d'extérieur")
        m.menu.add(0, 6, 53, "☀️  Orientation, soleil et budget")
        m.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> addGarden(true)
                2 -> addPool()
                3 -> { ensureZoneTool(); state.select(Selection.None); state.setTool(Tool.ZONE) }
                4 -> { state.wallKind = "cloture"; state.select(Selection.None); state.setTool(Tool.WALL) }
                5 -> { catalogFilter = "Mobilier de jardin"; catalogQuery = ""; state.select(Selection.None); state.setTool(Tool.FURNITURE) }
                6 -> { if (p.zones.isEmpty()) addGarden(false); state.select(Selection.None); state.setTool(Tool.SELECT); rebuildPanel() }
                else -> p.zones.filter { it.type == "piscine" }.getOrNull(item.itemId - 100)?.let { openPoolStudio(it) }
            }
            true
        }
        m.show()
    }

    private fun ensureZoneTool() {
        if (!toolButtons.containsKey(Tool.ZONE)) rebuildToolbar()
    }

    /** Direction du sud sur le plan (selon le nord du projet). */
    private fun southDir(): Vec2 {
        val a = Math.toRadians(state.project.north.toDouble())
        return Vec2(-kotlin.math.sin(a).toFloat(), kotlin.math.cos(a).toFloat())
    }

    /** Crée le terrain du jardin autour de la maison (plus grand côté sud). */
    private fun addGarden(select: Boolean): com.ambroise.plan3d.model.Zone {
        val p = state.project
        p.zones.firstOrNull { it.type == "terrain" }?.let { t ->
            if (select) { state.select(Selection.ZoneSel(t.id)); state.setTool(Tool.SELECT) }
            return t
        }
        state.checkpoint()
        val b = com.ambroise.plan3d.model.Bounds.of(p.walls.flatMap { listOf(it.a, it.b) })
        var x0 = (b?.minX ?: -5f) - 5f; var x1 = (b?.maxX ?: 5f) + 5f
        var y0 = (b?.minY ?: -5f) - 5f; var y1 = (b?.maxY ?: 5f) + 5f
        val sd = southDir()
        if (kotlin.math.abs(sd.x) > kotlin.math.abs(sd.y)) { if (sd.x > 0) x1 += 8f else x0 -= 8f } else { if (sd.y > 0) y1 += 8f else y0 -= 8f }
        val old = state.pendingZone
        state.pendingZone = "terrain"
        val z = state.addZone(Vec2(x0, y0), Vec2(x1, y1))
        z.name = "Jardin"
        state.pendingZone = old
        state.changed()
        rebuildToolbar()
        if (select) {
            state.select(Selection.ZoneSel(z.id))
            state.setTool(Tool.SELECT)
            Ui.toast(this, "Jardin créé : trace une terrasse, une pelouse, un potager… avec l'outil Zone 🌿")
        }
        return z
    }

    /** Ajoute une piscine côté sud de la maison, puis ouvre le studio. */
    private fun addPool() {
        val p = state.project
        val garden = p.zones.firstOrNull { it.type == "terrain" } ?: addGarden(false)
        state.checkpoint()
        val b = com.ambroise.plan3d.model.Bounds.of(p.walls.flatMap { listOf(it.a, it.b) })
        val sd = southDir()
        val alongX = kotlin.math.abs(sd.y) >= kotlin.math.abs(sd.x)
        val l = 8f
        val w = 4f
        val c = if (b != null) {
            val half = if (alongX) b.height / 2f else b.width / 2f
            b.center + sd * (half + 2.5f + w / 2f + 1.2f)
        } else Geo.centroid(garden.points)
        val hx = if (alongX) l / 2f else w / 2f
        val hy = if (alongX) w / 2f else l / 2f
        val old = state.pendingZone
        state.pendingZone = "piscine"
        val z = state.addZone(Vec2(c.x - hx, c.y - hy), Vec2(c.x + hx, c.y + hy))
        state.pendingZone = old
        z.name = "Piscine"
        // le jardin s'agrandit si la piscine dépasse
        val pb = com.ambroise.plan3d.model.Bounds.of(Geo.offsetPolygon(z.points, z.border + 2f))
        val gb = com.ambroise.plan3d.model.Bounds.of(garden.points)
        if (pb != null && gb != null && garden.points.size == 4 && (pb.minX < gb.minX || pb.maxX > gb.maxX || pb.minY < gb.minY || pb.maxY > gb.maxY)) {
            val nx0 = minOf(pb.minX, gb.minX); val nx1 = maxOf(pb.maxX, gb.maxX)
            val ny0 = minOf(pb.minY, gb.minY); val ny1 = maxOf(pb.maxY, gb.maxY)
            garden.points.clear()
            garden.points.addAll(listOf(Vec2(nx0, ny0), Vec2(nx1, ny0), Vec2(nx1, ny1), Vec2(nx0, ny1)))
            garden.alts.clear()
        }
        state.changed()
        rebuildToolbar()
        state.select(Selection.ZoneSel(z.id))
        state.setTool(Tool.SELECT)
        openPoolStudio(z)
    }

    /** Équipements de la piscine à poser au doigt dans la vue 3D. */
    private fun poolEquipSection(z: com.ambroise.plan3d.model.Zone) {
        if (!::scene.isInitialized) return
        val P = com.ambroise.plan3d.model.Pool
        add(Ui.section(this, "💦  Équipements (dans la vue 3D)"))
        val tool = scene.poolTouch.tool
        add(Ui.text(this, if (tool == null) "Choisis un équipement puis touche une paroi ou le fond du bassin dans la vue 3D. Glisse un équipement pour le déplacer."
            else "Outil : " + when (tool) {
                com.ambroise.plan3d.gl.PoolEquipTouch.MOVE -> "déplacer (glisse un équipement)"
                com.ambroise.plan3d.gl.PoolEquipTouch.DELETE -> "retirer (touche un équipement)"
                else -> "${P.equipType(tool).label.lowercase()} — touche la paroi ou le fond dans la vue 3D (${P.equipType(tool).hint})"
            }, 12.5f, Palette.TEXT_SOFT), 0)
        fun pick(t: String?) {
            scene.poolTouch.tool = if (scene.poolTouch.tool == t) null else t
            scene.poolTouch.clearSelection()
            if (scene.poolTouch.tool != null && viewMode == 0) { viewMode = 2; applyViewMode() }
            scene.rebuild()
            rebuildPanel()
        }
        val chips = P.equipTypes.map { t ->
            Ui.button(this, "${t.emoji} ${t.label}", if (tool == t.id) Ui.Style.CHIP_ON else Ui.Style.CHIP) { pick(t.id) }.apply { textSize = 12.5f }
        } + listOf(
            Ui.button(this, "✋ Déplacer", if (tool == com.ambroise.plan3d.gl.PoolEquipTouch.MOVE) Ui.Style.CHIP_ON else Ui.Style.CHIP) { pick(com.ambroise.plan3d.gl.PoolEquipTouch.MOVE) }.apply { textSize = 12.5f },
            Ui.button(this, "🗑 Retirer", if (tool == com.ambroise.plan3d.gl.PoolEquipTouch.DELETE) Ui.Style.CHIP_ON else Ui.Style.CHIP) { pick(com.ambroise.plan3d.gl.PoolEquipTouch.DELETE) }.apply { textSize = 12.5f }
        )
        for (row in chips.chunked(2)) addButtons(*row.toTypedArray())
        val eq = P.equipment(z)
        val counts = P.equipTypes.mapNotNull { t -> eq.count { it.type == t.id }.takeIf { it > 0 }?.let { "${t.emoji} $it" } }
        add(Ui.text(this, (if (P.customEquipment(z)) "Placés à la main : " else "Disposition automatique : ") + counts.joinToString("  ").ifEmpty { "aucun" }, 13f, Palette.TEXT), 6)
        for (a in P.equipmentAdvice(z)) add(Ui.text(this, a, 12.5f, Palette.TEXT_SOFT), 2)
        if (P.customEquipment(z)) addButtons(Ui.button(this, "↺  Disposition automatique") {
            edit { P.resetEquipment(z) }
            scene.poolTouch.clearSelection()
            rebuildPanel()
        })
    }

    private fun openCinema() {
        handler.removeCallbacks(saveTask)
        store.save(state.project)
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(this, CinemaActivity::class.java).putExtra(CinemaActivity.EXTRA_PROJECT, state.project.id), REQ_CINEMA)
    }

    /** Choisit la pièce : celle sélectionnée, la seule du niveau, ou dans une liste. */
    private fun pickRoom(onPick: (RoomDetector.Face) -> Unit) {
        state.selectedRoom()?.let { onPick(it); return }
        val rooms = state.project.rooms().sortedByDescending { it.area }
        when (rooms.size) {
            0 -> Ui.toast(this, "Dessine d'abord une pièce fermée (outil Pièce ou Murs), ou scanne-la.")
            1 -> onPick(rooms[0])
            else -> Ui.dialog(this).setTitle("Quelle pièce ?")
                .setItems(rooms.map { "${state.project.roomName(it)} · ${Geo.area(it.area)}" }.toTypedArray()) { _, i -> onPick(rooms[i]) }
                .setNegativeButton("Annuler", null)
                .show()
        }
    }

    private fun openRoomTool(r: RoomDetector.Face, cls: Class<*>, req: Int) {
        handler.removeCallbacks(saveTask)
        store.save(state.project)
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(this, cls).putExtra(RoomToolActivity.EXTRA_PROJECT, state.project.id).putExtra(RoomToolActivity.EXTRA_ROOM, r.key), req)
    }

    private fun openRoomInspiration(r: RoomDetector.Face, source: String? = null) {
        handler.removeCallbacks(saveTask)
        store.save(state.project)
        val i = Intent(this, com.ambroise.plan3d.inspi.RoomInspirationActivity::class.java)
            .putExtra(com.ambroise.plan3d.inspi.RoomInspirationActivity.EXTRA_PROJECT, state.project.id)
            .putExtra(com.ambroise.plan3d.inspi.RoomInspirationActivity.EXTRA_ROOM, r.key)
        if (source != null) i.putExtra(com.ambroise.plan3d.inspi.RoomInspirationActivity.EXTRA_SOURCE, source)
        @Suppress("DEPRECATION")
        startActivityForResult(i, REQ_ROOM_INSPI)
    }

    private fun openPoolStudio(z: com.ambroise.plan3d.model.Zone) {
        handler.removeCallbacks(saveTask)
        store.save(state.project)
        @Suppress("DEPRECATION")
        startActivityForResult(
            Intent(this, PoolDesignerActivity::class.java)
                .putExtra(PoolDesignerActivity.EXTRA_PROJECT, state.project.id)
                .putExtra(PoolDesignerActivity.EXTRA_ZONE, z.id),
            REQ_POOL
        )
    }

    private fun zoneCatalogPanel() {
        add(Ui.section(this, "🌿  Zones d'extérieur"), 0)
        add(Ui.tip(this, toolTip()), 0)
        if (state.project.zones.none { it.type == "terrain" }) add(Ui.text(this, "Conseil : commence par le Terrain, pour ses limites et sa surface.", 13f, Palette.TEXT_SOFT), 8)
        com.ambroise.plan3d.model.Outdoor.zoneTypes.chunked(2).forEach { row ->
            val bs = row.map { zt ->
                Ui.button(this, "${zt.emoji}  ${zt.label}", if (state.pendingZone == zt.id) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
                    state.pendingZone = zt.id
                    rebuildPanel()
                }.apply { textSize = 13.5f; gravity = Gravity.START or Gravity.CENTER_VERTICAL }
            }.toMutableList()
            if (bs.size == 1) bs.add(Ui.button(this, "", Ui.Style.CHIP) {}.apply { visibility = View.INVISIBLE })
            addButtons(*bs.toTypedArray())
        }
        add(Ui.text(this, com.ambroise.plan3d.model.Outdoor.zoneType(state.pendingZone).tip, 13f, Palette.TEXT_SOFT), 10)
        add(Ui.section(this, "Clôtures, murets, haies"))
        add(Ui.text(this, "Avec l'outil Mur : choisis le type dans le panneau, puis trace-les comme des murs.", 13f, Palette.TEXT_SOFT), 0)
        addButtons(Ui.button(this, "🚧  Tracer une clôture") { state.wallKind = "cloture"; state.setTool(Tool.WALL) })
        add(Ui.section(this, "Équipements"))
        add(Ui.text(this, "Pergola, spa, abri, barbecue, cuisine d'été, carport, portail, arbres, éclairage et arrosage : dans le catalogue, catégorie Extérieur.", 13f, Palette.TEXT_SOFT), 0)
        addButtons(Ui.button(this, "🛋️  Catalogue Extérieur") { catalogFilter = "Mobilier de jardin"; catalogQuery = ""; state.setTool(Tool.FURNITURE) })
    }

    private fun zonePanel(z: com.ambroise.plan3d.model.Zone) {
        val O = com.ambroise.plan3d.model.Outdoor
        val zt = O.zoneType(z.type)
        add(Ui.section(this, "${zt.emoji}  ${z.name ?: zt.label}"), 0)
        add(Ui.text(this, "Surface ${Geo.area(z.area)} · périmètre ${String.format(Locale.FRANCE, "%.1f m", z.perimeter)}", 14f, Palette.TEXT), 0)
        // type
        add(Ui.section(this, "Type"))
        O.zoneTypes.chunked(3).forEach { row ->
            addButtons(*row.map { t ->
                Ui.button(this, "${t.emoji} ${t.label}", if (t.id == z.type) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
                    edit { z.type = t.id; z.material = ""; O.defaults(z) }
                    rebuildPanel()
                }.apply { textSize = 12.5f }
            }.toTypedArray())
        }
        if (zt.materials.isNotEmpty() && z.type != "piscine") {
            add(Ui.section(this, "Matériau"))
            zt.materials.chunked(3).forEach { row ->
                addButtons(*row.map { (k, l) ->
                    Ui.button(this, l, if (z.material == k) Ui.Style.CHIP_ON else Ui.Style.CHIP) { edit { z.material = k }; rebuildPanel() }.apply { textSize = 13f }
                }.toTypedArray())
            }
        }
        when (z.type) {
            "terrasse" -> add(Ui.numberField(this, "Hauteur", z.height * 100f, "cm") { v -> edit { z.height = (v / 100f).coerceIn(0f, 3f) } }, 8)
            "piscine" -> {
                val P = com.ambroise.plan3d.model.Pool
                P.init(z)
                val vol = P.volume(z)
                add(Ui.tip(this, "${P.shapes.firstOrNull { it.id == P.shape(z) }?.label ?: "Piscine"} · ${P.implantations.firstOrNull { it.id == P.implantation(z) }?.label?.lowercase()} · " +
                    "${String.format(Locale.FRANCE, "%.1f", P.pmin(z))} → ${String.format(Locale.FRANCE, "%.1f", P.pmax(z))} m\n" +
                    "💧 ${String.format(Locale.FRANCE, "%.1f", vol)} m³, soit ${String.format(Locale.FRANCE, "%,d", (vol * 1000f).toInt())} litres"), 8)
                addButtons(Ui.button(this, "🎨  Ouvrir le studio piscine", Ui.Style.PRIMARY) { openPoolStudio(z) })
                add(Ui.text(this, "Forme, profondeur, revêtement et couleur, margelles, escalier, toboggan, plongeoir, cascade, spa, éclairage, couverture, chauffage… avec aperçu 3D.", 12.5f, Palette.TEXT_SOFT), 4)
                poolEquipSection(z)
            }
            "bassin" -> add(Ui.numberField(this, "Profondeur", z.depth * 100f, "cm") { v -> edit { z.depth = (v / 100f).coerceIn(0.1f, 3f) } }, 8)
            "dalle" -> add(Ui.numberField(this, "Épaisseur", z.depth * 100f, "cm") { v -> edit { z.depth = (v / 100f).coerceIn(0.05f, 0.5f) } }, 8)
            "terrain" -> {
                add(Ui.section(this, "Pente : altitude de chaque coin"))
                add(Ui.text(this, "0 = niveau de la maison et des terrasses. Positif = plus haut.", 12.5f, Palette.TEXT_SOFT), 0)
                while (z.alts.size < z.points.size) z.alts.add(0f)
                while (z.alts.size > z.points.size) z.alts.removeAt(z.alts.size - 1)
                for (i in z.points.indices) {
                    add(Ui.numberField(this, "Coin ${i + 1}", z.alts[i] * 100f, "cm") { v -> edit { z.alts[i] = (v / 100f).coerceIn(-20f, 20f) } }, 0)
                }
                if (z.alts.any { kotlin.math.abs(it) > 0.005f }) {
                    val (cut, fill) = O.earthworks(z)
                    add(Ui.tip(this, "Terrassement pour tout mettre à niveau 0 : ${String.format(Locale.FRANCE, "%.1f", cut)} m³ à enlever, ${String.format(Locale.FRANCE, "%.1f", fill)} m³ à apporter. Pense aux murs de soutènement (outil Mur › Soutènement) le long des talus."), 8)
                }
            }
        }
        if (z.type != "terrain") {
            val cen = Geo.centroid(z.points)
            val june = O.sunHours(state.project, cen, 6)
            val dec = O.sunHours(state.project, cen, 12)
            val mar = O.sunHours(state.project, cen, 3)
            add(Ui.section(this, "Ensoleillement au centre de la zone"))
            add(Ui.text(this, "☀️ 21 juin : ${O.hhmm(june)}  ·  21 mars : ${O.hhmm(mar)}  ·  21 décembre : ${O.hhmm(dec)} de soleil direct", 13.5f, Palette.TEXT), 0)
            add(Ui.text(this, "Selon l'orientation du nord, les murs, haies, arbres et abris du projet.", 12.5f, Palette.TEXT_SOFT), 2)
        }
        val q = O.quantities(state.project, z)
        if (q.isNotEmpty()) {
            add(Ui.section(this, "Quantités"))
            add(Ui.text(this, q.joinToString("\n") { l -> "• ${l.label}" + (if (l.unit.isNotEmpty()) " : ${fmtQty(l.qty, l.unit)}" else "") + if (l.unitPrice > 0f) "  ≈ ${euros(l.total)}" else "" }, 13.5f, Palette.TEXT), 0)
        }
        add(Ui.section(this, "Actions"))
        addButtons(
            Ui.button(this, "✏️  Renommer") {
                val input = Ui.edit(this).apply { setText(z.name ?: zt.label); setSelectAllOnFocus(true) }
                Ui.dialog(this).setTitle("Nom de la zone").setView(framed(input))
                    .setPositiveButton("OK") { _, _ -> edit { z.name = input.text.toString().trim().ifEmpty { null } }; rebuildPanel() }
                    .setNegativeButton("Annuler", null).show()
            },
            Ui.button(this, "🗑  Supprimer", Ui.Style.DANGER) {
                edit { state.project.zones.remove(z) }
                state.select(Selection.None)
            }
        )
        add(Ui.tip(this, "Glisse les pastilles blanches pour déplacer les angles, les petites pastilles pour en ajouter. Glisse l'intérieur de la zone pour la déplacer."), 10)
    }

    private fun fmtQty(v: Float, unit: String): String = when (unit) {
        "" -> ""
        "u", "sacs" -> "${kotlin.math.ceil(v).toInt()} $unit".replace(" u", "")
        "L" -> String.format(Locale.FRANCE, "%,d L", v.toInt())
        else -> String.format(Locale.FRANCE, "%.1f %s", v, unit)
    }

    private fun euros(v: Float): String = String.format(Locale.FRANCE, "%,d €", v.toInt())

    /** Sections du panneau projet pour l'extérieur : orientation, soleil, quantités, budget, démarches. */
    private fun outdoorSections() {
        val O = com.ambroise.plan3d.model.Outdoor
        val p = state.project
        add(Ui.section(this, "Orientation"))
        add(Ui.numberField(this, "Nord (0° = en haut du plan)", p.north, "°") { v -> edit { p.north = ((v % 360f) + 360f) % 360f }; rebuildPanel() }, 0)
        addButtons(*listOf(0f to "↑", 90f to "→", 180f to "↓", 270f to "←").map { (a, l) ->
            Ui.button(this, "N $l", if (kotlin.math.abs(p.north - a) < 0.5f) Ui.Style.CHIP_ON else Ui.Style.CHIP) { edit { p.north = a }; rebuildPanel() }.apply { textSize = 13f }
        }.toTypedArray())
        add(Ui.numberField(this, "Latitude", p.latitude, "°") { v -> edit { p.latitude = v.coerceIn(-66f, 66f) }; rebuildPanel() }, 0)
        add(Ui.numberField(this, "Longitude", p.longitude, "°") { v -> edit { p.longitude = v.coerceIn(-180f, 180f) }; rebuildPanel() }, 0)

        add(Ui.section(this, "Soleil (vue 3D)"))
        val months = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")
        val info = Ui.text(this, "", 13.5f, Palette.TEXT)
        fun refreshSun() {
            val s = O.sun(p.latitude, p.longitude, p.sunMonth, 21, p.sunHour)
            val rs = O.sunriseSunset(p.latitude, p.longitude, p.sunMonth, 21)
            info.text = "21 ${months[p.sunMonth - 1]}, ${O.hhmm(p.sunHour)} : " +
                (if (s[1] > 0f) "soleil au ${O.compass(s[0])}, à ${s[1].toInt()}° de haut" else "nuit") +
                (if (rs != null) "\nLever ${O.hhmm(rs.first)} · coucher ${O.hhmm(rs.second)}" else "")
        }
        val monthBar = android.widget.SeekBar(this).apply {
            max = 11; progress = p.sunMonth - 1
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: android.widget.SeekBar?, v: Int, user: Boolean) { if (user) { p.sunMonth = v + 1; refreshSun(); scene.rebuild() } }
                override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(sb: android.widget.SeekBar?) { scheduleSave() }
            })
        }
        val hourBar = android.widget.SeekBar(this).apply {
            max = 34; progress = ((p.sunHour - 5f) * 2f).toInt().coerceIn(0, 34)
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: android.widget.SeekBar?, v: Int, user: Boolean) { if (user) { p.sunHour = 5f + v / 2f; refreshSun(); scene.rebuild() } }
                override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(sb: android.widget.SeekBar?) { scheduleSave() }
            })
        }
        add(Ui.text(this, "Mois", 12.5f, Palette.TEXT_SOFT), 0)
        add(monthBar, 0)
        add(Ui.text(this, "Heure", 12.5f, Palette.TEXT_SOFT), 4)
        add(hourBar, 0)
        refreshSun()
        add(info, 4)
        add(Ui.text(this, "Les ombres de la vue 3D suivent le soleil. Sélectionne une zone pour voir ses heures de soleil.", 12.5f, Palette.TEXT_SOFT), 4)

        val q = O.quantities(p)
        if (q.isNotEmpty()) {
            add(Ui.section(this, "Quantités et budget"))
            val sb = StringBuilder()
            for ((g, lines) in q.groupBy { it.group }) {
                sb.append(g).append('\n')
                for (l in lines) sb.append("   • ${l.label}" + (if (l.unit.isNotEmpty()) " : ${fmtQty(l.qty, l.unit)}" else "") + (if (l.unitPrice > 0f) "  ≈ ${euros(l.total)}" else "") + "\n")
            }
            add(Ui.text(this, sb.toString().trimEnd(), 13f, Palette.TEXT), 0)
            val total = q.sumOf { it.total.toDouble() }.toFloat()
            add(Ui.tip(this, "💶 Budget matériaux estimé : ${euros(total)}\nPrix indicatifs, fournitures seules, hors pose et livraison."), 8)
            addButtons(Ui.button(this, "✏️  Modifier les prix") { pricesDialog(q.mapNotNull { it.priceKey }.distinct()) })
        }
        val r = O.reminders(p)
        if (r.isNotEmpty()) {
            add(Ui.section(this, "Démarches (indicatif)"))
            add(Ui.text(this, r.joinToString("\n\n"), 13f, Palette.TEXT), 0)
        }
    }

    private fun pricesDialog(keys: List<String>) {
        val O = com.ambroise.plan3d.model.Outdoor
        val p = state.project
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)) }
        val fields = HashMap<String, EditText>()
        for (k in keys) {
            val (label, def) = O.defaultPrices[k] ?: continue
            val row = Ui.row(this)
            row.addView(Ui.text(this, label, 13.5f, Palette.TEXT), Ui.lp(0, -2, 1f))
            val et = Ui.edit(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(Ui.fmt(p.prices[k] ?: def))
                gravity = Gravity.END
                setSelectAllOnFocus(true)
            }
            row.addView(et, Ui.lp(dp(100), -2))
            row.addView(Ui.text(this, "€", 13f, Palette.TEXT_SOFT).apply { setPadding(dp(6), 0, 0, 0) })
            fields[k] = et
            col.addView(row, Ui.lp(-1, -2).apply { topMargin = dp(4) })
        }
        val sc = ScrollView(this).apply { addView(col) }
        Ui.dialog(this).setTitle("Prix unitaires (€ TTC)").setView(sc)
            .setPositiveButton("Enregistrer") { _, _ ->
                edit {
                    for ((k, et) in fields) {
                        val v = et.text.toString().replace(',', '.').toFloatOrNull() ?: continue
                        val def = O.defaultPrices[k]?.second
                        if (def != null && kotlin.math.abs(v - def) < 0.001f) p.prices.remove(k) else p.prices[k] = v
                    }
                }
                rebuildPanel()
            }
            .setNeutralButton("Prix par défaut") { _, _ -> edit { p.prices.clear() }; rebuildPanel() }
            .setNegativeButton("Annuler", null).show()
    }

    private fun toggleFixtures() {
        state.showFixtures = !state.showFixtures
        if (!state.showFixtures && state.selection is Selection.FixtureSel) state.select(Selection.None)
        plan.invalidate()
        scene.rebuild()
        refreshCamButtons()
        rebuildPanel()
    }

    private fun fixtureCatalogPanel() {
        add(Ui.section(this, "🔌  Éléments"), 0)
        add(Ui.tip(this, toolTip()), 0)
        for (g in FixtureCatalog.groups) {
            add(Ui.section(this, g))
            val types = FixtureCatalog.types.filter { it.group == g }
            var i = 0
            while (i < types.size) {
                val row = ArrayList<Button>()
                for (t in types.subList(i, minOf(i + 2, types.size))) {
                    val b = Ui.button(this, "${t.emoji}  ${t.label}", if (state.pendingFixture == t.id) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
                        state.pendingFixture = t.id
                        rebuildPanel()
                    }
                    b.textSize = 13f
                    b.gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    row.add(b)
                }
                if (row.size == 1) row.add(Ui.button(this, "", Ui.Style.CHIP) {}.apply { visibility = View.INVISIBLE })
                addButtons(*row.toTypedArray())
                i += 2
            }
        }
        add(Ui.section(this, "Ou"))
        addButtons(Ui.button(this, "📷  Les scanner avec la caméra", Ui.Style.PRIMARY) { startScan(ScanActivity.MODE_ROOM, furnitureOnly = true) })
    }

    private fun fixturePanel(fx: Fixture) {
        val t = FixtureCatalog.byId(fx.type)
        add(Ui.section(this, "${t.emoji}  ${t.label}"), 0)
        state.hiddenBy(fx)?.let { f ->
            add(Ui.warn(this, "⚠  Caché par : ${FurnitureCatalog.labelOf(f)}. Déplace le meuble pour garder l'accès."), 0)
        }
        val photo = fx.photo
        if (photo != null) {
            val file = java.io.File(filesDir, "photos/$photo")
            if (file.exists()) {
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                BitmapFactory.decodeFile(file.absolutePath, opts)?.let { bmp ->
                    val iv = ImageView(this).apply {
                        setImageBitmap(bmp)
                        adjustViewBounds = true
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        background = Ui.rounded(Palette.BG, dp(10).toFloat())
                    }
                    add(iv, 10)
                }
            }
        }
        val isBeam = fx.type == "poutre"
        add(Ui.numberField(this, if (isBeam) "Longueur" else "Largeur", fx.w * 100f, "cm") { v -> edit { fx.w = (v / 100f).coerceIn(0.02f, 10f) } }, 0)
        if (fx.mount != Mount.FLOOR) {
            add(Ui.numberField(this, if (isBeam) "Retombée" else "Hauteur", fx.h * 100f, "cm") { v -> edit { fx.h = (v / 100f).coerceIn(0.005f, 4f) } }, 0)
        }
        add(Ui.numberField(this, if (fx.mount == Mount.WALL) "Épaisseur" else "Profondeur", fx.d * 100f, "cm") { v -> edit { fx.d = (v / 100f).coerceIn(0.005f, 3f) } }, 0)
        if (fx.mount == Mount.WALL) {
            add(Ui.numberField(this, "Hauteur du centre au sol", fx.z * 100f, "cm") { v -> edit { fx.z = (v / 100f).coerceIn(0f, 6f) } }, 0)
        }
        add(Ui.tip(this, if (fx.mount == Mount.WALL) "Glisse-le le long du mur avec l'outil Sélection : il reste collé au mur." else "Glisse-le avec l'outil Sélection pour le déplacer."), 10)
        add(Ui.section(this, "Actions"))
        if (fx.mount == Mount.WALL) {
            addButtons(Ui.button(this, "🧲  Recoller au mur le plus proche") {
                state.checkpoint()
                if (state.snapFixtureToWall(fx, 3f)) state.changed() else Ui.toast(this, "Aucun mur à proximité")
            })
        }
        addButtons(
            Ui.button(this, "⧉  Dupliquer") {
                state.checkpoint()
                val c = fx.copy(state.project.newId())
                c.photo = null
                val shift = c.localToPlan(0.3f, 0f)
                c.x = shift.x
                c.y = shift.y
                state.project.fixtures.add(c)
                state.changed()
                state.select(Selection.FixtureSel(c.id))
            },
            Ui.button(this, "🗑  Supprimer", Ui.Style.DANGER) {
                edit { state.project.fixtures.remove(fx) }
                state.select(Selection.None)
            }
        )
    }

    private fun wallPanel(w: Wall) {
        add(Ui.section(this, "🧱  Mur"), 0)
        add(Ui.numberField(this, "Longueur", w.length * 100f, "cm") { v ->
            edit { state.setWallLength(w, v / 100f) }
            state.validateSelection()
        }, 0)
        add(Ui.numberField(this, "Épaisseur", w.thickness * 100f, "cm") { v -> edit { w.thickness = (v / 100f).coerceIn(0.03f, 1.0f) } }, 0)
        add(Ui.numberField(this, "Hauteur", com.ambroise.plan3d.model.Outdoor.wallHeight(state.project, w) * 100f, "cm") { v ->
            edit { w.height = (v / 100f).coerceIn(0.1f, 8f) }
        }, 0)
        add(Ui.section(this, "Type"))
        val kinds = listOf("mur" to "🧱 Mur", "cloture" to "🚧 Clôture", "muret" to "🪨 Muret", "haie" to "🌲 Haie", "soutenement" to "⛰️ Soutènement", "garde_corps" to "🛡️ Garde-corps")
        kinds.chunked(3).forEach { row ->
            addButtons(*row.map { (k, l) ->
                Ui.button(this, l, if (w.kind == k) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
                    edit {
                        w.kind = k
                        w.height = 0f
                        w.thickness = when (k) { "haie" -> 0.6f; "cloture", "garde_corps" -> 0.05f; "muret", "soutenement" -> 0.2f; else -> 0.12f }
                    }
                    rebuildPanel()
                }.apply { textSize = 13f }
            }.toTypedArray())
        }
        add(Ui.tip(this, "Glisse les pastilles blanches aux extrémités pour déplacer les angles."), 10)
        add(Ui.section(this, "Ajouter au milieu du mur"))
        addButtons(
            Ui.button(this, "🚪  Porte") { addOpeningMid(w, OpeningType.DOOR) },
            Ui.button(this, "🪟  Fenêtre") { addOpeningMid(w, OpeningType.WINDOW) }
        )
        add(Ui.section(this, "Actions"))
        addButtons(Ui.button(this, "🗑  Supprimer le mur", Ui.Style.DANGER) {
            edit { state.deleteWall(w.id) }
            state.select(Selection.None)
        })
    }

    private fun addOpeningMid(w: Wall, type: OpeningType) {
        state.checkpoint()
        val o = state.addOpening(type, (w.a + w.b) * 0.5f, 0.5f)
        if (o != null) {
            state.changed()
            state.select(Selection.OpeningSel(o.id))
        } else Ui.toast(this, "Ce mur est trop court")
    }

    private fun openingPanel(o: Opening) {
        val isDoor = o.type == OpeningType.DOOR
        add(Ui.section(this, if (isDoor) "🚪  Porte" else "🪟  Fenêtre"), 0)
        add(Ui.numberField(this, "Largeur", o.width * 100f, "cm") { v -> edit { o.width = v / 100f; state.clampOpening(o) } }, 0)
        add(Ui.numberField(this, "Hauteur", o.height * 100f, "cm") { v -> edit { o.height = v / 100f; state.clampOpening(o) } }, 0)
        if (!isDoor) add(Ui.numberField(this, "Allège (hauteur du bas)", o.sill * 100f, "cm") { v -> edit { o.sill = v / 100f; state.clampOpening(o) } }, 0)
        add(Ui.text(this, "Volets", 12.5f, Palette.TEXT_SOFT), 8)
        addButtons(*listOf("" to "Aucun", "roulant" to "Roulant", "battants" to "Battants").map { (k, l) ->
            Ui.button(this, l, if (o.shutter == k) Ui.Style.CHIP_ON else Ui.Style.CHIP) { edit { o.shutter = k }; rebuildPanel() }.apply { textSize = 13f }
        }.toTypedArray())
        if (o.shutter.isNotEmpty()) add(Ui.text(this, "Ouvre ou ferme tous les volets dans le mode 🎬 Cinéma pour voir l'effet sur la lumière.", 12.5f, Palette.TEXT_SOFT), 4)
        add(Ui.tip(this, "Glisse l'ouverture le long du mur avec l'outil Sélection."), 10)
        add(Ui.section(this, "Actions"))
        addButtons(Ui.button(this, if (isDoor) "Transformer en fenêtre" else "Transformer en porte") {
            edit {
                if (isDoor) {
                    o.type = OpeningType.WINDOW; o.sill = 0.9f; o.height = 1.25f
                } else {
                    o.type = OpeningType.DOOR; o.sill = 0f; o.height = 2.04f
                }
                state.clampOpening(o)
            }
            rebuildPanel()
        })
        addButtons(Ui.button(this, "🗑  Supprimer", Ui.Style.DANGER) {
            edit { state.project.openings.remove(o) }
            state.select(Selection.None)
        })
    }

    private fun roomPanel(r: RoomDetector.Face) {
        add(Ui.section(this, "⬛  Pièce"), 0)
        val name = Ui.edit(this).apply {
            setText(state.project.roomName(r))
            setSingleLine(true)
            textSize = 16f
            background = Ui.rounded(Palette.BG, dp(8).toFloat(), Palette.LINE, dp(1))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { v, _, _ ->
                renameRoom(r, text.toString())
                Ui.hideKeyboard(v)
                clearFocus()
                true
            }
            setOnFocusChangeListener { _, has -> if (!has) renameRoom(r, text.toString()) }
        }
        add(name, 0)
        val chips = listOf("Salon", "Cuisine", "Chambre", "Salle de bain", "Bureau", "Entrée", "WC", "Couloir", "Salle à manger")
        var i = 0
        while (i < chips.size) {
            val row = chips.subList(i, minOf(i + 3, chips.size)).map { c ->
                Ui.button(this, c, Ui.Style.CHIP) { renameRoom(r, c); rebuildPanel() }.apply { textSize = 13f }
            }.toMutableList()
            while (row.size < 3) row.add(Ui.button(this, "", Ui.Style.CHIP) {}.apply { visibility = View.INVISIBLE })
            addButtons(*row.toTypedArray())
            i += 3
        }
        add(Ui.section(this, "✨  Inspiration"))
        val st = state.project.styleOf(r)
        if (st != null) add(Ui.text(this, "Style de la pièce : ${st.label.ifBlank { "personnalisé" }}", 14.5f, Palette.TEXT, true), 0)
        add(Ui.text(this, "Applique une inspiration à cette pièce : couleurs des murs et du sol, meubles assortis, modèles 3D faits d'après des photos trouvées sur internet.", 13f, Palette.TEXT_SOFT), 0)
        addButtons(Ui.button(this, "✨  Inspirer cette pièce", Ui.Style.PRIMARY) { openRoomInspiration(r) })
        if (st != null) addButtons(Ui.button(this, "Retirer le style de la pièce") {
            edit { state.project.setStyle(r, state.project.activeLevel, null) }
            rebuildPanel()
        })
        addButtons(Ui.button(this, "🎲  Remeubler cette pièce") {
            edit { com.ambroise.plan3d.model.HouseGen.refurnish(state.project, r, state.project.activeLevel, ++refurnishSeed) }
            rebuildPanel()
        })
        add(Ui.section(this, "🔊  Son et cinéma"))
        try {
            val ar = com.ambroise.plan3d.model.Acoustics.room(state.project, r, state.project.activeLevel)
            val res = com.ambroise.plan3d.model.Acoustics.analyze(state.project, ar,
                com.ambroise.plan3d.model.Acoustics.settingsFor(state.project, r, state.project.activeLevel), state.project.furniture, withNeighbors = false)
            add(Ui.text(this, "Acoustique : ${res.score}/100 (${res.verdict.lowercase(Locale.FRANCE)}) · le son traîne ${String.format(Locale.FRANCE, "%.2f", res.mid)} s", 14f, Palette.TEXT, true), 0)
        } catch (e: Exception) {}
        add(Ui.text(this, "Teste l'acoustique (et écoute-la au casque), ou transforme la pièce en home cinéma.", 13f, Palette.TEXT_SOFT), 0)
        addButtons(
            Ui.button(this, "🔊  Acoustique") { openRoomTool(r, AcousticsActivity::class.java, REQ_ACOUSTICS) },
            Ui.button(this, "🎬  Home cinéma", Ui.Style.PRIMARY) { openRoomTool(r, HomeCinemaActivity::class.java, REQ_HOMECINEMA) }
        )
        add(Ui.section(this, "Mesures"))
        add(Ui.text(this, "Surface : ${Geo.area(r.area)}\nPérimètre : ${Geo.length(r.perimeter)}\nVolume : ${String.format(Locale.FRANCE, "%.1f m³", r.area * state.project.wallHeight)}", 15f), 0)
    }

    private fun renameRoom(r: RoomDetector.Face, n: String) {
        val clean = n.trim()
        if (clean.isEmpty() || clean == state.project.roomName(r)) return
        edit { state.project.roomNames[r.key] = clean }
    }

    // ================================================================== dialogues & actions

    private fun renameProject() {
        val input = Ui.edit(this).apply {
            setText(state.project.name)
            setSingleLine(true)
            setSelectAllOnFocus(true)
        }
        Ui.dialog(this)
            .setTitle("Nom du projet")
            .setView(framed(input))
            .setPositiveButton("OK") { _, _ ->
                val n = input.text.toString().trim()
                if (n.isNotEmpty()) {
                    state.project.name = n
                    titleView.text = n
                    scheduleSave()
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun framed(v: View): View = FrameLayout(this).apply {
        setPadding(dp(22), dp(8), dp(22), 0)
        addView(v)
    }

    private fun manualRoomDialog() {
        fun field(hint: String, value: String) = Ui.edit(this).apply {
            this.hint = hint
            setText(value)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSelectAllOnFocus(true)
        }
        val wIn = field("Largeur (cm)", "400")
        val lIn = field("Longueur (cm)", "350")
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), 0)
            addView(Ui.text(this@EditorActivity, "Largeur (cm)", 13f, Palette.TEXT_SOFT))
            addView(wIn)
            addView(Ui.text(this@EditorActivity, "Longueur (cm)", 13f, Palette.TEXT_SOFT))
            addView(lIn)
        }
        Ui.dialog(this)
            .setTitle("Pièce rectangulaire")
            .setView(box)
            .setPositiveButton("Créer") { _, _ ->
                val w = wIn.text.toString().replace(',', '.').toFloatOrNull()?.div(100f)
                val l = lIn.text.toString().replace(',', '.').toFloatOrNull()?.div(100f)
                if (w == null || l == null || w < 0.3f || l < 0.3f) {
                    Ui.toast(this, "Dimensions invalides")
                } else {
                    val o = state.freeOrigin()
                    edit { state.addRect(o, Vec2(o.x + w, o.y + l)) }
                    plan.fitToProject()
                    scene.fitCamera()
                    state.setTool(Tool.SELECT)
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun startScan(mode: Int, furnitureOnly: Boolean = false) {
        val i = Intent(this, ScanActivity::class.java)
            .putExtra(ScanActivity.EXTRA_MODE, mode)
            .putExtra(ScanActivity.EXTRA_START_FURNITURE, furnitureOnly)
        if (mode == ScanActivity.MODE_ROOM) {
            @Suppress("DEPRECATION")
            startActivityForResult(i, REQ_SCAN)
        } else {
            startActivity(i)
        }
    }

    private fun openInspirations() {
        handler.removeCallbacks(saveTask)
        store.save(state.project)
        @Suppress("DEPRECATION")
        startActivityForResult(
            Intent(this, com.ambroise.plan3d.inspi.InspirationActivity::class.java)
                .putExtra(com.ambroise.plan3d.inspi.InspirationActivity.EXTRA_ID, state.project.id),
            REQ_INSPI
        )
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_POOL || requestCode == REQ_ROOM_INSPI || requestCode == REQ_CINEMA || requestCode == REQ_ACOUSTICS || requestCode == REQ_HOMECINEMA) {
            if (resultCode == RESULT_OK) store.load(state.project.id)?.let { fresh ->
                state.checkpoint()
                val sel = state.selection
                state.project.loadFrom(fresh)
                state.select(sel)
                state.validateSelection()
                state.changed()
                rebuildPanel()
            }
            return
        }
        if (requestCode == REQ_INSPI) {
            // L'écran Inspirations a pu changer les couleurs, ajouter des meubles ou des inspirations.
            store.load(state.project.id)?.let { fresh ->
                state.checkpoint()
                state.project.loadFrom(fresh)
                state.validateSelection()
                state.changed()
                rebuildPanel()
            }
            return
        }
        if (requestCode == REQ_TEX) {
            val key = data?.getStringExtra(PhotoCropActivity.RES_KEY)
            val target = texTarget
            texTarget = null
            if (resultCode == RESULT_OK && key != null && target != null) {
                applyMaterial(target, key, data.getIntExtra(PhotoCropActivity.RES_COLOR, 0))
                if (target == "floor" || target == "wall") {
                    if (target == "floor") state.project.floorTexScale = 0.8f else state.project.wallTexScale = 0.8f
                    state.changed()
                }
            }
            return
        }
        if (requestCode == REQ_MODEL || requestCode == REQ_BROWSER) {
            val ids = if (requestCode == REQ_MODEL) listOfNotNull(data?.getStringExtra(ModelImportActivity.RES_LIB_ID))
            else data?.getStringArrayExtra(BrowserActivity.RES_IDS)?.toList() ?: emptyList()
            if (resultCode == RESULT_OK && ids.isNotEmpty()) {
                catalogFilter = "*lib"
                catalogQuery = ""
                state.pendingType = "lib:${ids.last()}"
                state.checkpoint()
                val f = state.addFurniture("lib:${ids.last()}", plan.centerPoint())
                state.changed()
                state.select(Selection.Furn(f.id))
                state.setTool(Tool.SELECT)
                Ui.toast(this, if (ids.size == 1) "Modèle placé au centre du plan" else "${ids.size} modèles dans Mes meubles ; le dernier est placé")
            }
            return
        }
        if (requestCode == REQ_PHOTO_FURN || requestCode == REQ_PLAN_FURN) {
            val id = data?.getStringExtra(if (requestCode == REQ_PLAN_FURN) PlanFurnitureActivity.RES_LIB_ID else PhotoCropActivity.RES_LIB_ID)
            if (resultCode == RESULT_OK && id != null) {
                state.pendingType = "lib:$id"
                catalogFilter = "*lib"
                state.checkpoint()
                val f = state.addFurniture("lib:$id", plan.centerPoint())
                state.changed()
                state.select(Selection.Furn(f.id))
                state.setTool(Tool.SELECT)
                Ui.toast(this, "Meuble ajouté au plan et rangé dans Mes meubles")
            }
            return
        }
        if (requestCode != REQ_SCAN || resultCode != RESULT_OK || data == null) return
        val arr = data.getFloatArrayExtra(ScanActivity.RES_CORNERS) ?: FloatArray(0)
        val h = data.getFloatExtra(ScanActivity.RES_HEIGHT, 0f)
        val geom = data.getFloatArrayExtra(ScanActivity.RES_FURN) ?: FloatArray(0)
        val types = data.getStringArrayExtra(ScanActivity.RES_FURN_TYPES) ?: emptyArray()
        val colors = data.getIntArrayExtra(ScanActivity.RES_FURN_COLORS) ?: IntArray(0)
        val models = data.getStringArrayExtra(ScanActivity.RES_FURN_MODELS) ?: emptyArray()
        val fxGeom = data.getFloatArrayExtra(ScanActivity.RES_FIX) ?: FloatArray(0)
        val fxTypes = data.getStringArrayExtra(ScanActivity.RES_FIX_TYPES) ?: emptyArray()
        val fxPhotos = data.getStringArrayExtra(ScanActivity.RES_FIX_PHOTOS) ?: emptyArray()
        val opGeom = data.getFloatArrayExtra(ScanActivity.RES_OPENINGS) ?: FloatArray(0)

        val pts = ArrayList<Vec2>()
        var i = 0
        while (i + 1 < arr.size) {
            pts.add(Vec2(arr[i], arr[i + 1]))
            i += 2
        }
        val hasRoom = pts.size >= 3
        val count = minOf(geom.size / 6, types.size)
        val fxCount = minOf(fxGeom.size / 8, fxTypes.size)
        if (!hasRoom && count == 0 && fxCount == 0) return

        // Tout ce qui a été scanné garde ses positions relatives ; on choisit seulement où le poser.
        val all = ArrayList<Vec2>(pts)
        for (k in 0 until count) all.add(Vec2(geom[k * 6], geom[k * 6 + 1]))
        for (k in 0 until fxCount) all.add(Vec2(fxGeom[k * 8], fxGeom[k * 8 + 1]))
        val minX = all.minOf { it.x }
        val minY = all.minOf { it.y }
        val shift: Vec2 = if (hasRoom) {
            val o = state.freeOrigin()
            Vec2(o.x - minX + 0.12f, o.y - minY + 0.12f)
        } else {
            val room = state.project.rooms().maxByOrNull { it.area }
            if (room != null) {
                val maxX = all.maxOf { it.x }
                val maxY = all.maxOf { it.y }
                val c = room.centroid
                Vec2(c.x - (minX + maxX) / 2f, c.y - (minY + maxY) / 2f)
            } else {
                val o = state.freeOrigin()
                Vec2(o.x - minX, o.y - minY)
            }
        }

        // Les coins scannés sont la face intérieure des murs : on pose les murs juste derrière.
        val inner = pts.map { it + shift }
        val wallLine = if (hasRoom) Geo.offsetPolygon(inner, 0.06f) else inner
        var openingsAdded = 0
        edit {
            if (hasRoom) {
                if (h > 0f) state.project.wallHeight = h
                state.addPolygon(wallLine)
            }
            for (k in 0 until count) {
                val t = FurnitureCatalog.byId(types[k])
                val color = if (k < colors.size && colors[k] != 0) colors[k] else t.color
                val color2 = if (k < colors.size && colors[k] != 0) Palette.mix(color, Color.WHITE, 0.2f) else t.color2
                val nf = Furniture(
                    state.project.newId(), t.id,
                    geom[k * 6] + shift.x, geom[k * 6 + 1] + shift.y, geom[k * 6 + 2],
                    geom[k * 6 + 3], geom[k * 6 + 4], geom[k * 6 + 5].coerceAtLeast(0.01f),
                    color, color2, false, 0f
                )
                val mid = models.getOrNull(k)?.takeIf { it.isNotEmpty() }
                if (mid != null) {
                    nf.model = mid
                    nf.name = "${t.label} scanné"
                    UserLibrary.add(this, com.ambroise.plan3d.model.LibItem(
                        UserLibrary.newId(), "${t.label} scanné", t.id, t.category, nf.w, nf.d, nf.h, color, color2,
                        null, 0.5f, 0, null, "Scan 3D (profondeur)", null, null, mid
                    ))
                }
                state.project.furniture.add(nf)
            }
            for (k in 0 until fxCount) {
                val b = k * 8
                val mount = Mount.values().getOrElse(fxGeom[b + 7].toInt()) { Mount.WALL }
                val fx = Fixture(
                    state.project.newId(), fxTypes[k],
                    fxGeom[b] + shift.x, fxGeom[b + 1] + shift.y, fxGeom[b + 2],
                    fxGeom[b + 3], fxGeom[b + 4], fxGeom[b + 5], fxGeom[b + 6], mount,
                    fxPhotos.getOrNull(k)?.takeIf { it.isNotEmpty() }
                )
                if (mount == Mount.WALL) state.snapFixtureToWall(fx, if (hasRoom) 0.3f else 0.8f)
                state.project.fixtures.add(fx)
            }
            if (hasRoom) {
                var k = 0
                while (k + 5 < opGeom.size) {
                    val type = if (opGeom[k + 5] > 0.5f) OpeningType.WINDOW else OpeningType.DOOR
                    val center = Vec2(opGeom[k] + shift.x, opGeom[k + 1] + shift.y)
                    val o = state.addOpening(type, center, 0.4f)
                    if (o != null) {
                        val w = state.project.wall(o.wallId)
                        if (w != null) o.t = Geo.projectT(center, w.a, w.b)
                        o.width = opGeom[k + 2]
                        o.height = opGeom[k + 3]
                        o.sill = if (type == OpeningType.DOOR) 0f else opGeom[k + 4]
                        state.clampOpening(o)
                        openingsAdded++
                    }
                    k += 6
                }
            }
        }
        if (fxCount > 0) state.showFixtures = true
        state.setTool(Tool.SELECT)
        plan.fitToProject()
        scene.fitCamera()
        refreshCamButtons()
        val parts = ArrayList<String>()
        if (hasRoom) parts.add("pièce de ${Geo.area(kotlin.math.abs(Geo.polygonArea(inner)))}")
        if (openingsAdded > 0) parts.add("$openingsAdded ouverture(s)")
        if (count > 0) parts.add("$count meuble(s)")
        if (fxCount > 0) parts.add("$fxCount élément(s)")
        Ui.toast(this, "Ajouté : " + parts.joinToString(" + "))
        if (!hasRoom && (count > 0 || fxCount > 0)) {
            Ui.toast(this, "Glisse-les pour les placer exactement dans la pièce")
        }
    }

    private fun exportCahier() {
        store.save(state.project)
        Ui.toast(this, "Préparation du cahier des charges…")
        val go = { shot: android.graphics.Bitmap? ->
            Thread {
                val uri = CahierExporter.export(this, state.project, shot)
                handler.post {
                    if (uri == null) Ui.toast(this, "Échec de l'export")
                    else Ui.dialog(this).setTitle("Cahier des charges prêt")
                        .setMessage("Enregistré dans Téléchargements › Plan3D.")
                        .setPositiveButton("Partager") { _, _ ->
                            val i = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            startActivity(Intent.createChooser(i, "Partager le cahier des charges"))
                        }
                        .setNegativeButton("OK", null).show()
                }
            }.start()
        }
        if (sceneBox.visibility == View.VISIBLE) {
            var done = false
            scene.capture { b -> if (!done) { done = true; go(b) } }
            handler.postDelayed({ if (!done) { done = true; go(null) } }, 2500)
        } else go(null)
    }

    // ================================================================== niveaux

    private fun refreshLevelButton() {
        val p = state.project
        p.ensureLevels()
        levelBtn.text = "🏢  ${p.level().name}  ▾"
    }

    private fun showLevelMenu(anchor: View) {
        val p = state.project
        p.ensureLevels()
        val m = PopupMenu(this, anchor)
        p.levels.forEachIndexed { i, l -> m.menu.add(0, i, i, (if (i == p.activeLevel) "✓ " else "    ") + l.name) }
        m.menu.add(1, 1000, 100, "➕  Ajouter un étage")
        m.menu.add(1, 1001, 101, "➕  Ajouter une mezzanine")
        m.menu.add(1, 1002, 102, "⚙️  Gérer les niveaux")
        m.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1000 -> addLevel(false)
                1001 -> addLevel(true)
                1002 -> manageLevels()
                else -> switchLevel(item.itemId)
            }
            true
        }
        m.show()
    }

    private fun switchLevel(i: Int) {
        val p = state.project
        if (i == p.activeLevel) return
        store.save(p)
        p.switchLevel(i)
        state.select(Selection.None)
        state.changed()
        if (scene.cam.mode == Camera3D.Mode.WALK) scene.cam.eyeH = 1.6f + p.level().elevation
        refreshLevelButton()
        refreshCamButtons()
        rebuildPanel()
        Ui.toast(this, "Niveau : ${p.level().name}")
    }

    private fun addLevel(mezzanine: Boolean) {
        val p = state.project
        p.ensureLevels()
        val nameField = Ui.edit(this).apply { setText(if (mezzanine) "Mezzanine" else "Étage ${p.levels.count { !it.name.startsWith("Mezzanine") }}") }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        col.addView(nameField)
        var copyWalls = !mezzanine
        var elev = p.level().elevation + 2.3f
        var height = if (mezzanine) 2.2f else 2.5f
        if (mezzanine) col.addView(Ui.numberField(this, "Hauteur du plancher", elev * 100f, "cm") { elev = it / 100f })
        col.addView(Ui.numberField(this, "Hauteur sous plafond", height * 100f, "cm") { height = it / 100f })
        if (!mezzanine) {
            lateinit var cb: Button
            cb = Ui.button(this, "📋  Recopier les murs extérieurs : oui", Ui.Style.CHIP_ON) {
                copyWalls = !copyWalls
                cb.text = if (copyWalls) "📋  Recopier les murs extérieurs : oui" else "📋  Recopier les murs extérieurs : non"
                Ui.styleButton(cb, if (copyWalls) Ui.Style.CHIP_ON else Ui.Style.CHIP)
            }
            col.addView(cb, Ui.lp(-1, -2).apply { topMargin = dp(8) })
        }
        if (mezzanine) col.addView(Ui.text(this, "Trace ensuite le plancher avec l'outil Mur en type Garde-corps (ou des murs), puis pose un escalier au niveau du dessous.", 12.5f, Palette.TEXT_SOFT).apply { setPadding(0, dp(8), 0, 0) })
        Ui.dialog(this).setTitle(if (mezzanine) "Nouvelle mezzanine" else "Nouvel étage").setView(col)
            .setPositiveButton("Créer") { _, _ ->
                currentFocus?.clearFocus()
                state.checkpoint()
                val nm = nameField.text.toString().trim().ifEmpty { "Étage" }
                // murs à recopier : uniquement le contour (murs qui bordent l'extérieur)
                val src = p.walls.filter { it.kind == "mur" }
                val outer = if (copyWalls) outerWalls(src) else emptyList()
                val l = com.ambroise.plan3d.model.LevelData(if (mezzanine && !nm.startsWith("Mezzanine")) "Mezzanine $nm" else nm, elev, height.coerceIn(1.8f, 6f))
                for (w in outer) l.walls.add(com.ambroise.plan3d.model.Wall(p.newId(), w.a, w.b, w.thickness, "mur"))
                if (mezzanine) {
                    p.levels.add(p.activeLevel + 1, l)
                } else {
                    p.levels.add(l)
                }
                p.restack()
                switchLevel(p.levels.indexOf(l))
                state.changed()
                rebuildToolbarIfNeeded()
            }.setNegativeButton("Annuler", null).show()
    }

    /** Murs du contour : ceux qui ne bordent qu'une seule pièce. */
    private fun outerWalls(walls: List<Wall>): List<Wall> {
        val rooms = com.ambroise.plan3d.model.RoomDetector.detect(walls)
        return walls.filter { w ->
            val mid = (w.a + w.b) * 0.5f
            val n = w.dir.perp() * 0.15f
            val inA = rooms.any { Geo.pointInPolygon(mid + n, it.points) }
            val inB = rooms.any { Geo.pointInPolygon(mid - n, it.points) }
            inA != inB
        }
    }

    private fun rebuildToolbarIfNeeded() { refreshCamButtons() }

    private fun manageLevels() {
        val p = state.project
        p.ensureLevels()
        val names = p.levels.mapIndexed { i, l -> "${l.name} · sol à ${Geo.length(l.elevation)} · ${Geo.length(p.levelHeight(i))} sous plafond" }.toTypedArray()
        Ui.dialog(this).setTitle("Niveaux").setItems(names) { _, i ->
            val l = p.levels[i]
            val opts = arrayListOf("Renommer", "Hauteur sous plafond")
            if (l.name.startsWith("Mezzanine")) opts.add("Hauteur du plancher")
            if (i > 0) opts.add("Supprimer ce niveau")
            Ui.dialog(this).setTitle(l.name).setItems(opts.toTypedArray()) { _, k ->
                when (opts[k]) {
                    "Renommer" -> {
                        val input = Ui.edit(this).apply { setText(l.name); setSelectAllOnFocus(true) }
                        Ui.dialog(this).setTitle("Nom du niveau").setView(framed(input))
                            .setPositiveButton("OK") { _, _ -> edit { l.name = input.text.toString().trim().ifEmpty { l.name } }; refreshLevelButton() }
                            .setNegativeButton("Annuler", null).show()
                    }
                    "Hauteur sous plafond", "Hauteur du plancher" -> {
                        val isH = opts[k] == "Hauteur sous plafond"
                        val input = Ui.edit(this).apply {
                            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                            setText(Ui.fmt((if (isH) p.levelHeight(i) else l.elevation) * 100f))
                            setSelectAllOnFocus(true)
                        }
                        Ui.dialog(this).setTitle(opts[k] + " (cm)").setView(framed(input))
                            .setPositiveButton("OK") { _, _ ->
                                val v = (input.text.toString().replace(',', '.').toFloatOrNull() ?: return@setPositiveButton) / 100f
                                edit {
                                    if (isH) { if (i == p.activeLevel) p.wallHeight = v.coerceIn(1.8f, 6f) else l.height = v.coerceIn(1.8f, 6f) }
                                    else l.elevation = v.coerceIn(0.5f, 30f)
                                    p.restack()
                                }
                                rebuildPanel()
                            }.setNegativeButton("Annuler", null).show()
                    }
                    "Supprimer ce niveau" -> Ui.dialog(this).setTitle("Supprimer « ${l.name} » ?")
                        .setMessage("Ses murs, meubles et éléments seront supprimés.")
                        .setPositiveButton("Supprimer") { _, _ ->
                            state.checkpoint()
                            if (p.activeLevel == i) p.switchLevel(i - 1)
                            p.levels.removeAt(i)
                            if (p.activeLevel > i) p.activeLevel--
                            p.restack()
                            state.select(Selection.None)
                            state.changed()
                            refreshLevelButton()
                            refreshCamButtons()
                            rebuildPanel()
                        }.setNegativeButton("Annuler", null).show()
                }
            }.show()
        }.show()
    }

    private fun showExportMenu(anchor: View) {
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 9, 0, "📘 Cahier des charges complet (PDF)")
        m.menu.add(0, 1, 0, "Plan en PDF")
        m.menu.add(0, 2, 1, "Plan en image (PNG)")
        m.menu.add(0, 3, 2, "Capture de la vue 3D")
        m.menu.add(0, 4, 3, "Fichier projet (.json)")
        m.setOnMenuItemClickListener { item ->
            store.save(state.project)
            when (item.itemId) {
                9 -> { exportCahier(); return@setOnMenuItemClickListener true }
                1 -> done(Exporter.exportPdf(this, state.project))
                2 -> done(Exporter.exportPng(this, state.project))
                3 -> capture3D()
                4 -> done(Exporter.exportProject(this, state.project))
            }
            true
        }
        m.show()
    }

    private fun done(ok: Boolean) {
        Ui.toast(this, if (ok) "Enregistré dans Téléchargements › Plan3D" else "L'export a échoué")
    }

    private fun capture3D() {
        if (viewMode == 0) {
            Ui.toast(this, "Affiche la vue 3D pour faire une capture")
            return
        }
        scene.capture { bmp ->
            done(Exporter.saveBitmap(this, bmp, state.project.name))
            bmp.recycle()
        }
    }
}
