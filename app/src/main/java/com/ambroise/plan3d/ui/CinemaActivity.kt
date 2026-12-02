package com.ambroise.plan3d.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.ambroise.plan3d.gl.Ambience
import com.ambroise.plan3d.gl.Camera3D
import com.ambroise.plan3d.gl.CameraPlan
import com.ambroise.plan3d.gl.CinemaPath
import com.ambroise.plan3d.gl.CinemaView
import com.ambroise.plan3d.gl.MeshBatch
import com.ambroise.plan3d.gl.OffscreenRenderer
import com.ambroise.plan3d.gl.SceneBuilder
import com.ambroise.plan3d.gl.SceneData
import com.ambroise.plan3d.gl.SceneOptions
import com.ambroise.plan3d.gl.Sky
import com.ambroise.plan3d.model.Outdoor
import com.ambroise.plan3d.model.Project
import com.ambroise.plan3d.model.ProjectStore
import com.ambroise.plan3d.model.SunStudy
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

/**
 * Mode cinéma : moments de la journée et vrai soleil (orientation, date, lieu), météo, lampes, volets,
 * timelapse, trajets de caméra, vue immersive au gyroscope, étude d'ensoleillement, avant / après,
 * photo haute définition et vidéo MP4.
 */
class CinemaActivity : Activity(), SensorEventListener {

    companion object {
        const val EXTRA_PROJECT = "project"
        const val EXTRA_SEANCE = "seance"
        const val EXTRA_TOUR = "visite"
    }

    private lateinit var store: ProjectStore
    private lateinit var project: Project
    private lateinit var view: CinemaView
    private var base: SceneData = SceneData.EMPTY
    private var heat: List<MeshBatch> = emptyList()

    private var month = 6
    private var hour = 20f
    private var moment: String? = "doree"
    private var weather = "clair"
    private var lampMode = "auto"
    private var timelapse = false
    private var path = "libre"
    private var playing = false
    private var t = 0f
    private var plan: CameraPlan? = null
    private var letterbox = false
    private var compare = false
    private var sunStudy = false
    private var dirty = false
    private var room = 0
    private var clock = 0f
    private var lastTick = 0L
    private var amb: Ambience? = null
    private var busy = false

    private var sensors: SensorManager? = null
    private var yaw0 = Float.NaN
    private var baseYaw = 0f
    private var dragYaw = 0f
    private var dragPitch = 0f

    private val main = Handler(Looper.getMainLooper())
    private lateinit var info: TextView
    private lateinit var hourBar: SeekBar
    private lateinit var hourText: TextView
    private lateinit var controls: LinearLayout
    private lateinit var rows: LinearLayout
    private lateinit var compass: CompassView
    private lateinit var barTop: View
    private lateinit var barBottom: View
    private lateinit var splitLabels: LinearLayout
    private lateinit var roomNav: LinearLayout
    private lateinit var roomLabel: TextView
    private lateinit var sidePanel: ScrollView
    private lateinit var sideText: LinearLayout
    private var playBtn: Button? = null
    private var labelTick = 0
    private var seance = false
    private var seanceSeat = 0
    // visite auto
    private var tour: com.ambroise.plan3d.gl.Tour? = null
    private var tourSeconds = 120f
    private var tourDrone = false
    private var tourVoice = true
    private var tourMusic = true
    private var tourDusk = true
    private var tourChapter: com.ambroise.plan3d.gl.TourChapter? = null
    private var tourTitleOn = false
    private var tourScreen = false
    private var tourHours = 17f to 21f
    private lateinit var tourBox: LinearLayout
    private lateinit var tourTitle: TextView
    private lateinit var tourSub: TextView
    private var tourAudio: com.ambroise.plan3d.audio.RoomAudio? = null
    private fun audio(): com.ambroise.plan3d.audio.RoomAudio = tourAudio ?: com.ambroise.plan3d.audio.RoomAudio(this).also { tourAudio = it }
    private var beforeSeance: Triple<Float, String?, String>? = null

    private fun dp(v: Int) = Ui.dp(this, v)

    // ================================================================== cycle de vie

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        store = ProjectStore(this)
        val p = store.load(intent.getStringExtra(EXTRA_PROJECT) ?: "")
        if (p == null) { finish(); return }
        project = p
        month = p.sunMonth.coerceIn(1, 12)
        hour = Sky.hourOf("doree", p.latitude, p.longitude, month)
        sensors = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        buildUi()
        rebuildScene()
        fitFree()
        refreshControls()
        if (intent.getBooleanExtra(EXTRA_SEANCE, false)) main.post { toggleSeance(true) }
        if (intent.getBooleanExtra(EXTRA_TOUR, false)) main.post { selectPath("auto") }
    }

    override fun onResume() {
        super.onResume()
        view.onResume()
        lastTick = SystemClock.uptimeMillis()
        main.post(tick)
        if (path == "immersif") startSensor()
    }

    override fun onDestroy() {
        tourAudio?.release()
        super.onDestroy()
    }

    override fun onPause() {
        main.removeCallbacks(tick)
        tourAudio?.stopLoop()
        tourAudio?.silence()
        stopSensor()
        view.onPause()
        if (dirty) saveProject()
        super.onPause()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { close() }

    private fun close() {
        if (dirty) saveProject()
        setResult(RESULT_OK)
        finish()
    }

    private fun saveProject() {
        project.sunMonth = month
        project.sunHour = hour.coerceIn(0f, 23.9f)
        store.save(project)
        dirty = false
    }

    // ================================================================== boucle d'animation

    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastTick) / 1000f).coerceIn(0f, 0.1f)
            lastTick = now
            clock += dt
            if (playing) {
                if (timelapse) {
                    val (h0, h1) = dayRange()
                    hour += dt * (h1 - h0) / 24f
                    if (hour > h1) hour = h0
                    moment = null
                }
                val pl = plan
                if (pl != null) {
                    t += dt
                    if (t > pl.duration) { if (path == "auto") { t = pl.duration; endTour() } else t = 0f }
                    applyShot(pl, t)
                    if (path == "auto") tourUpdate()
                }
            }
            updateLight()
            view.renderer.time = clock
            view.requestRender()
            if (++labelTick % 6 == 0) refreshLabel()
            main.postDelayed(this, 33)
        }
    }

    private fun dayRange(): Pair<Float, Float> {
        val rs = Outdoor.sunriseSunset(project.latitude, project.longitude, month, 21)
        return ((rs?.first ?: 6f) - 0.8f) to min(23.8f, (rs?.second ?: 20f) + 1.8f)
    }

    private fun updateLight() {
        val a = Sky.at(project.latitude, project.longitude, month, hour, project.north, weather, lampMode)
        amb = a
        view.renderer.ambience = a
        compass.sunAz = if (a.elevation > 0f) a.azimuth else null
    }

    private fun applyShot(pl: CameraPlan, time: Float) {
        val s = pl.at(time)
        view.cam.lookAt(s.eye, s.target)
        view.cam.fovOverride = s.fov
        view.renderer.fade = s.fade
    }

    // ================================================================== scène

    private fun sceneOf(p: Project): SceneData =
        SceneBuilder.build(p, false, true, -1L, false, -1L, true, SceneOptions(wallShadows = true, screenOn = seance || tourScreen))

    // ================================================================== visite auto

    private fun startTour() {
        val tr = com.ambroise.plan3d.gl.AutoTour.plan(project, tourDrone, tourSeconds)
        if (tr == null) {
            Ui.toast(this, "Il faut au moins une pièce ou un jardin pour la visite")
            path = "libre"; plan = null; fitFree(); return
        }
        tour = tr
        path = "auto"
        plan = tr.plan
        t = 0f
        playing = true
        timelapse = false
        tourChapter = null
        tourTitleOn = false
        val golden = Sky.hourOf("doree", project.latitude, project.longitude, month)
        val blue = Sky.hourOf("bleue", project.latitude, project.longitude, month)
        tourHours = (golden - 1.3f) to (blue + 0.3f)
        if (tourDusk) { hour = tourHours.first; moment = null }
        audio().silence()
        if (tourMusic) startMusic() else tourAudio?.stopLoop()
        applyShot(tr.plan, 0f)
        tourUpdate()
    }

    private var music: Pair<FloatArray, FloatArray>? = null

    private fun startMusic() {
        val m = music
        if (m != null) { audio().playLoop(m.first, m.second, 22050, 0.32f); return }
        Thread {
            val gen = com.ambroise.plan3d.audio.AudioDsp.ambient(22050)
            main.post {
                music = gen
                if (path == "auto" && playing && tourMusic) audio().playLoop(gen.first, gen.second, 22050, 0.32f)
            }
        }.start()
    }

    /** Titres, voix, lumière et écran allumé selon le chapitre en cours. */
    private fun tourUpdate() {
        val tr = tour ?: return
        val dur = tr.plan.duration
        if (tourDusk) { hour = tourHours.first + (tourHours.second - tourHours.first) * (t / dur).coerceIn(0f, 1f); moment = null }
        val ch = tr.chapterAt(t)
        if (ch !== tourChapter) {
            tourChapter = ch
            if (ch != null && ch.kind != "fin" && ch.title.isNotEmpty()) {
                tourTitle.text = ch.title
                tourSub.text = ch.subtitle
                tourSub.visibility = if (ch.subtitle.isEmpty()) View.GONE else View.VISIBLE
                tourBox.animate().cancel()
                tourBox.alpha = 0f
                tourBox.visibility = View.VISIBLE
                tourBox.animate().alpha(1f).setDuration(600).start()
                tourTitleOn = true
                if (tourVoice && playing) audio().speak(ch.speech)
            } else if (tourTitleOn) { tourBox.animate().alpha(0f).setDuration(500).start(); tourTitleOn = false }
            val wantScreen = ch?.kind == "cinema"
            if (wantScreen != tourScreen) { tourScreen = wantScreen; rebuildScene() }
        }
        if (ch != null && tourTitleOn && t > ch.t0 + min(4.5f, (ch.t1 - ch.t0) * 0.75f)) {
            tourBox.animate().alpha(0f).setDuration(700).start()
            tourTitleOn = false
        }
    }

    private fun endTour() {
        playing = false
        tourAudio?.stopLoop()
        if (tourTitleOn) { tourBox.animate().alpha(0f).setDuration(500).start(); tourTitleOn = false }
        if (tourScreen) { tourScreen = false; rebuildScene() }
        Ui.toast(this, "Fin de la visite · ▶ pour la revoir")
        main.post { refreshControls() }
    }

    private fun stopTour() {
        tour = null
        tourChapter = null
        tourAudio?.stopLoop()
        tourAudio?.silence()
        tourBox.animate().cancel()
        tourBox.visibility = View.GONE
        tourTitleOn = false
        if (tourScreen) { tourScreen = false; rebuildScene() }
    }

    // ================================================================== séance

    private fun screenOf(): com.ambroise.plan3d.model.Furniture? =
        project.furniture.firstOrNull { it.type == "ecran_projection" } ?: project.furniture.firstOrNull { it.type == "tv" }

    private fun frontOf(f: com.ambroise.plan3d.model.Furniture) = com.ambroise.plan3d.model.Vec2(-kotlin.math.sin(f.rad()), kotlin.math.cos(f.rad()))

    private fun seatsFacing(s: com.ambroise.plan3d.model.Furniture): List<com.ambroise.plan3d.model.Furniture> {
        val front = frontOf(s)
        val side = com.ambroise.plan3d.model.Vec2(front.y, -front.x)
        return project.furniture.filter { it.type in setOf("fauteuil_cinema", "canape", "canape_angle", "fauteuil") }
            .filter { (it.center - s.center).dot(front) > 1.0f }
            .sortedWith(compareBy({ ((it.center - s.center).dot(front) / 1.2f).toInt() }, { kotlin.math.abs((it.center - s.center).dot(side)) }))
    }

    /** Séance : la nuit tombe, les lampes s'éteignent, l'écran s'allume, la caméra rejoint le fauteuil. */
    private fun toggleSeance(on: Boolean) {
        if (on && screenOf() == null) { Ui.toast(this, "Ajoute d'abord un écran ou une télé (bouton « 🎬 Home cinéma » d'une pièce)"); return }
        seance = on
        if (on) {
            beforeSeance = Triple(hour, moment, lampMode)
            hour = 22.5f; moment = "nuit"; lampMode = "on"; timelapse = false
            rebuildScene()
            startSeancePath()
        } else {
            beforeSeance?.let { hour = it.first; moment = it.second; lampMode = it.third }
            rebuildScene()
            selectPath("libre")
        }
        refreshControls()
    }

    private fun startSeancePath() {
        val s = screenOf() ?: return
        val seats = seatsFacing(s)
        val y0 = project.level(project.activeLevel).elevation
        val target = floatArrayOf(s.x, y0 + s.elevation + s.h / 2f, s.y)
        val front = frontOf(s)
        val seat = seats.getOrNull(seanceSeat % max(1, seats.size))
        val seatPos = seat?.let { it.localToPlan(0f, -it.d * 0.1f) } ?: (s.center + front * 3f)
        val seatEye = floatArrayOf(seatPos.x, y0 + (seat?.elevation ?: 0f) + 1.12f, seatPos.y)
        val inRoom = { q: com.ambroise.plan3d.model.Vec2 -> project.rooms().any { com.ambroise.plan3d.model.Geo.pointInPolygon(q, it.points) } }
        var back = seatPos + front * 2.0f
        if (!inRoom(back)) back = seatPos + front * 0.7f
        val startEye = floatArrayOf(back.x, y0 + min(2.0f, project.wallHeight - 0.3f), back.y)
        path = "seance"
        val pl = CameraPlan(3600f) { tt ->
            val u = (tt / 6f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
            val eye = FloatArray(3) { startEye[it] + (seatEye[it] - startEye[it]) * u }
            com.ambroise.plan3d.gl.Shot(eye, target, 58f, max(0f, 1f - tt / 2.5f))
        }
        plan = pl; t = 0f; playing = true
        applyShot(pl, 0f)
    }

    private fun rebuildScene() {
        base = sceneOf(project)
        pushScene()
    }

    private fun pushScene() {
        view.renderer.scene = if (sunStudy && heat.isNotEmpty()) SceneBuilder.withMeshes(base, heat) else base
        view.requestRender()
    }

    private fun fitFree() {
        val b = project.bounds()
        val c = view.cam
        c.mode = Camera3D.Mode.ORBIT
        c.fovOverride = 0f
        view.renderer.fade = 0f
        c.tx = b?.center?.x ?: 0f
        c.tz = b?.center?.y ?: 0f
        c.ty = 1f
        c.dist = ((b?.let { max(it.width, it.height) } ?: 10f) * 1.25f + 5f).coerceIn(6f, 80f)
        c.pitch = 24f
        c.yaw = project.north + 200f
        view.requestRender()
    }

    // ================================================================== interface

    private fun chip(label: String, on: Boolean, onClick: () -> Unit): Button =
        Ui.button(this, label, if (on) Ui.Style.CHIP_ON else Ui.Style.CHIP, onClick).apply { textSize = 13f; setPadding(dp(12), 0, dp(12), 0) }

    private fun scrollRow(vararg views: View): HorizontalScrollView {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        for (v in views) r.addView(v, LinearLayout.LayoutParams(-2, dp(40)).apply { rightMargin = dp(6) })
        return HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) }
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        view = CinemaView(this)
        view.onUserCamera = {
            if (plan != null) { if (path == "auto") main.post { stopTour() }; plan = null; path = "libre"; playing = timelapse && playing; main.post { refreshControls() } }
        }
        view.onLook = { dx, dy -> dragYaw += dx * 0.18f; dragPitch = (dragPitch + dy * 0.18f).coerceIn(-60f, 60f); applyImmersive() }
        root.addView(view, FrameLayout.LayoutParams(-1, -1))

        barTop = View(this).apply { setBackgroundColor(Color.BLACK); visibility = View.GONE }
        barBottom = View(this).apply { setBackgroundColor(Color.BLACK); visibility = View.GONE }
        root.addView(barTop, FrameLayout.LayoutParams(-1, 0, Gravity.TOP))
        root.addView(barBottom, FrameLayout.LayoutParams(-1, 0, Gravity.BOTTOM))
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> layoutBars() }

        // haut : retour, infos, boussole
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP; setPadding(dp(12), dp(10), dp(12), 0) }
        top.addView(Ui.button(this, "‹  Retour", Ui.Style.DARK) { close() }, LinearLayout.LayoutParams(-2, dp(44)))
        info = Ui.text(this, "", 14f, Color.WHITE).apply {
            background = Ui.rounded(Color.argb(150, 15, 20, 24), dp(12).toFloat())
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        top.addView(info, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(10); rightMargin = dp(10) })
        compass = CompassView(this) { n -> project.north = n; dirty = true; if (sunStudy) computeSunStudy(); refreshLabel() }
        compass.north = project.north
        top.addView(compass, LinearLayout.LayoutParams(dp(110), dp(110)))
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        // étiquettes avant / après
        splitLabels = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; visibility = View.GONE; setPadding(dp(16), 0, dp(16), 0) }
        splitLabels.addView(Ui.text(this, "◀  AVANT", 15f, Color.WHITE, true).apply { setShadowLayer(6f, 0f, 0f, Color.BLACK) }, LinearLayout.LayoutParams(0, -2, 1f))
        splitLabels.addView(Ui.text(this, "APRÈS  ▶", 15f, Color.WHITE, true).apply { setShadowLayer(6f, 0f, 0f, Color.BLACK); gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(splitLabels, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL))

        // pièce suivante / précédente (immersif)
        roomNav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE }
        roomNav.addView(Ui.button(this, "◀", Ui.Style.DARK) { room--; startImmersive() }, LinearLayout.LayoutParams(dp(52), dp(44)))
        roomLabel = Ui.text(this, "", 14f, Color.WHITE, true).apply {
            background = Ui.rounded(Color.argb(150, 15, 20, 24), dp(12).toFloat()); setPadding(dp(12), dp(8), dp(12), dp(8)); gravity = Gravity.CENTER
        }
        roomNav.addView(roomLabel, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8); rightMargin = dp(8) })
        roomNav.addView(Ui.button(this, "▶", Ui.Style.DARK) { room++; startImmersive() }, LinearLayout.LayoutParams(dp(52), dp(44)))
        root.addView(roomNav, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(132) })

        // panneau d'étude d'ensoleillement
        sidePanel = ScrollView(this).apply { visibility = View.GONE; background = Ui.rounded(Color.argb(205, 15, 20, 24), dp(14).toFloat()) }
        sideText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12)) }
        sidePanel.addView(sideText)
        root.addView(sidePanel, FrameLayout.LayoutParams(dp(330), -2, Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dp(12); topMargin = dp(120); bottomMargin = dp(200) })

        // bas : réglages
        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(Color.argb(195, 15, 20, 24), dp(16).toFloat())
            setPadding(dp(12), dp(8), dp(12), dp(10))
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        hourText = Ui.text(this, "", 14f, Color.WHITE, true)
        head.addView(hourText, LinearLayout.LayoutParams(dp(92), -2))
        hourBar = SeekBar(this).apply {
            max = 1439
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, v: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    hour = v / 60f; moment = null; dirty = true; refreshLabel()
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) { refreshControls() }
            })
        }
        head.addView(hourBar, LinearLayout.LayoutParams(0, dp(40), 1f))
        head.addView(Ui.button(this, "▾", Ui.Style.DARK) {
            rows.visibility = if (rows.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }, LinearLayout.LayoutParams(dp(48), dp(40)))
        controls.addView(head)
        rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        controls.addView(rows)
        root.addView(controls, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), dp(12)) })
        // titres de la visite auto
        tourBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; visibility = View.GONE }
        tourTitle = Ui.text(this, "", 34f, Color.WHITE, true).apply { setShadowLayer(14f, 0f, 2f, Color.BLACK); gravity = Gravity.CENTER }
        tourSub = Ui.text(this, "", 17f, Color.argb(235, 255, 255, 255)).apply { setShadowLayer(10f, 0f, 1f, Color.BLACK); gravity = Gravity.CENTER }
        tourBox.addView(tourTitle); tourBox.addView(tourSub)
        root.addView(tourBox, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM).apply { bottomMargin = dp(230) })
        setContentView(root)
    }

    private fun refreshControls() {
        rows.removeAllViews()
        fun add(v: View) = rows.addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        // moments
        add(scrollRow(*Sky.moments.map { m ->
            chip("${m.emoji} ${m.label}", moment == m.id) {
                moment = m.id; hour = Sky.hourOf(m.id, project.latitude, project.longitude, month); dirty = true
                if (timelapse) { timelapse = false }
                refreshControls()
            }
        }.toTypedArray()))
        // saisons, météo, lampes
        val season = Sky.seasons.map { (id, label, mo) ->
            chip(label, month == mo) {
                month = mo; dirty = true
                moment?.let { hour = Sky.hourOf(it, project.latitude, project.longitude, month) }
                if (sunStudy) computeSunStudy()
                refreshControls()
            }
        }
        val meteo = Sky.weathers.map { (id, label) -> chip(label, weather == id) { weather = id; refreshControls() } }
        val lamps = Sky.lampModes.map { (id, label) -> chip(label, lampMode == id) { lampMode = id; refreshControls() } }
        add(scrollRow(*(season + meteo + lamps).toTypedArray()))
        // trajets et lecture
        val paths = (listOf("auto" to "🎥 Visite auto") + CinemaPath.paths).map { (id, label) -> chip(label, path == id) { selectPath(id) } }
        val play = chip(if (playing) "⏸ Pause" else "▶ Lecture", playing) {
            playing = !playing
            if (playing && plan == null && path != "libre" && path != "immersif") selectPath(path)
            else if (path == "auto") {
                if (playing) {
                    if (t >= (plan?.duration ?: 0f) - 0.05f) { t = 0f; tourChapter = null }
                    if (tourMusic) startMusic()
                } else { tourAudio?.stopLoop(); tourAudio?.silence() }
            }
            refreshControls()
        }
        playBtn = play
        val tl = chip("⏱ Timelapse", timelapse) { timelapse = !timelapse; if (timelapse) playing = true; refreshControls() }
        val lb = chip("▭ Cinéma 21:9", letterbox) { letterbox = !letterbox; layoutBars(); refreshControls() }
        add(scrollRow(*(paths + listOf(play, tl, lb)).toTypedArray()))
        if (path == "auto") {
            val opts = ArrayList<View>()
            for ((sec, lab) in listOf(60f to "⏱ 1 min", 120f to "⏱ 2 min", 240f to "⏱ 4 min")) opts.add(chip(lab, tourSeconds == sec) { tourSeconds = sec; startTour(); refreshControls() })
            opts.add(chip("🚶 À hauteur d'homme", !tourDrone) { tourDrone = false; startTour(); refreshControls() })
            opts.add(chip("🚁 Drone", tourDrone) { tourDrone = true; startTour(); refreshControls() })
            opts.add(chip("🗣️ Voix", tourVoice) { tourVoice = !tourVoice; if (!tourVoice) tourAudio?.silence(); refreshControls() })
            opts.add(chip("🎵 Musique", tourMusic) { tourMusic = !tourMusic; if (tourMusic && playing) startMusic() else tourAudio?.stopLoop(); refreshControls() })
            opts.add(chip("🌇 Le jour tombe", tourDusk) { tourDusk = !tourDusk; refreshControls() })
            opts.add(chip("🎬 Exporter en MP4", false) { videoDialog() })
            add(scrollRow(*opts.toTypedArray()))
        }
        // études, comparaison, export
        val hasShutters = project.openings.any { it.shutter.isNotEmpty() } || project.levels.any { l -> l.openings.any { it.shutter.isNotEmpty() } }
        val extra = ArrayList<View>()
        extra.add(chip("☀️ Ensoleillement", sunStudy) {
            sunStudy = !sunStudy
            if (sunStudy) computeSunStudy() else { sidePanel.visibility = View.GONE; pushScene() }
            refreshControls()
        })
        extra.add(chip("⇆ Avant / après", compare) { toggleCompare() })
        extra.add(chip("📌 Mémoriser « avant »", false) {
            store.saveSnapshot(project)
            Ui.toast(this, "Version actuelle mémorisée : fais tes changements, puis compare avec ⇆")
        })
        if (screenOf() != null) extra.add(0, chip("🍿 Séance", seance) { toggleSeance(!seance) })
        extra.add(chip("📸 Photo HD", false) { photoHd() })
        extra.add(chip("🎬 Vidéo MP4", false) { videoDialog() })
        add(scrollRow(*extra.toTypedArray()))
        if (seance) {
            val s = screenOf()
            val seats = if (s != null) seatsFacing(s) else emptyList()
            if (seats.size > 1) add(scrollRow(*seats.take(10).mapIndexed { i, _ ->
                chip("💺 Place ${i + 1}", seanceSeat == i) { seanceSeat = i; startSeancePath(); refreshControls() }
            }.toTypedArray()))
        }
        if (hasShutters) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val lab = Ui.text(this, "Volets : ${(project.shutterClose * 100).toInt()} % fermés", 13.5f, Color.WHITE)
            r.addView(lab, LinearLayout.LayoutParams(dp(190), -2))
            r.addView(SeekBar(this).apply {
                max = 100; progress = (project.shutterClose * 100).toInt()
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, v: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        project.shutterClose = v / 100f; dirty = true
                        lab.text = "Volets : $v % fermés"
                        main.removeCallbacks(shutterTask); main.postDelayed(shutterTask, 120)
                    }
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) {}
                })
            }, LinearLayout.LayoutParams(0, dp(36), 1f))
            add(r)
        }
        hourBar.progress = (hour * 60f).toInt().coerceIn(0, 1439)
        refreshLabel()
    }

    private val shutterTask = Runnable { rebuildScene(); if (compare) toggleCompare(true) }

    private fun refreshLabel() {
        val a = amb ?: Sky.at(project.latitude, project.longitude, month, hour, project.north, weather, lampMode)
        hourText.text = Outdoor.hhmm(hour)
        if (!hourBar.isPressed) hourBar.progress = (hour * 60f).toInt().coerceIn(0, 1439)
        val monthName = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")[month - 1]
        info.text = "🎬  ${project.name}\n${Sky.describe(hour, a)} · 21 $monthName" +
            if (path == "auto") "\n🎥 Visite auto · " + (tourChapter?.title?.ifEmpty { null } ?: "en route") + String.format(Locale.FRANCE, " · %d:%02d / %d:%02d", t.toInt() / 60, t.toInt() % 60, (plan?.duration ?: 0f).toInt() / 60, (plan?.duration ?: 0f).toInt() % 60)
            else if (path != "libre") "\n" + (CinemaPath.paths.firstOrNull { it.first == path }?.second ?: "") + if (path == "immersif") " : bouge la tablette pour regarder autour de toi" else "" else ""
    }

    private fun layoutBars() {
        val w = view.width
        val h = view.height
        val bh = if (letterbox && w > 0) max(0, ((h - w / 2.39f) / 2f).toInt()) else 0
        for (b in listOf(barTop, barBottom)) {
            b.visibility = if (bh > 0) View.VISIBLE else View.GONE
            val lp = b.layoutParams
            if (lp.height != bh) { lp.height = bh; b.layoutParams = lp }
        }
    }

    // ================================================================== trajets

    private fun selectPath(id: String) {
        if (path == "auto" && id != "auto") stopTour()
        stopSensor()
        view.lookMode = false
        roomNav.visibility = View.GONE
        view.renderer.fade = 0f
        path = id
        when (id) {
            "auto" -> { startTour(); refreshControls(); return }
            "libre" -> { plan = null; fitFree() }
            "immersif" -> {
                plan = null
                view.lookMode = true
                room = 0
                startImmersive()
                startSensor()
                roomNav.visibility = View.VISIBLE
            }
            else -> {
                val pl = CinemaPath.plan(id, project)
                if (pl == null) {
                    Ui.toast(this, if (id == "piscine") "Ajoute d'abord une piscine au projet" else "Il faut au moins une pièce")
                    path = "libre"; plan = null; fitFree()
                } else {
                    plan = pl; t = 0f; playing = true
                    applyShot(pl, 0f)
                }
            }
        }
        refreshControls()
    }

    private fun startImmersive() {
        val s = CinemaPath.immersiveStart(project, room) ?: return
        val eye = s.first
        roomLabel.text = "🧭  ${s.second}"
        baseYaw = view.cam.wyaw
        dragYaw = 0f
        dragPitch = 0f
        yaw0 = Float.NaN
        view.cam.mode = Camera3D.Mode.WALK
        view.cam.ex = eye[0]; view.cam.eyeH = eye[1]; view.cam.ez = eye[2]
        view.cam.wpitch = 0f
        view.cam.fovOverride = 70f
        view.requestRender()
    }

    private fun applyImmersive() {
        view.cam.wyaw = baseYaw + dragYaw
        view.requestRender()
    }

    private fun startSensor() {
        val sm = sensors ?: return
        val s = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: return
        yaw0 = Float.NaN
        sm.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME)
    }

    private fun stopSensor() { sensors?.unregisterListener(this) }

    private val rot = FloatArray(9)

    override fun onSensorChanged(e: SensorEvent) {
        if (path != "immersif") return
        SensorManager.getRotationMatrixFromVector(rot, e.values)
        // direction de l'arrière de la tablette, dans le repère est / nord / haut
        val lx = -rot[2]
        val ly = -rot[5]
        val lz = -rot[8]
        val yaw = Math.toDegrees(atan2(lx.toDouble(), ly.toDouble())).toFloat()
        val pitch = Math.toDegrees(asin(lz.toDouble().coerceIn(-1.0, 1.0))).toFloat()
        if (yaw0.isNaN()) { yaw0 = yaw; baseYaw = view.cam.wyaw }
        var d = yaw - yaw0
        while (d > 180f) d -= 360f
        while (d < -180f) d += 360f
        view.cam.wyaw = baseYaw - d + dragYaw
        view.cam.wpitch = (pitch + dragPitch).coerceIn(-70f, 70f)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    // ================================================================== études

    private fun computeSunStudy() {
        val snapshot = project
        val mo = month
        sidePanel.visibility = View.VISIBLE
        sideText.removeAllViews()
        sideText.addView(Ui.text(this, "☀️  Calcul de l'ensoleillement…", 14f, Color.WHITE, true))
        Thread {
            val grid = try { SunStudy.grid(snapshot, mo) } catch (e: Exception) { null }
            val rooms = try { SunStudy.rooms(snapshot, mo, snapshot.activeLevel) } catch (e: Exception) { emptyList() }
            val pools = try { SunStudy.pools(snapshot, mo) } catch (e: Exception) { emptyList() }
            val meshes = grid?.let { heatMeshes(it) } ?: emptyList()
            main.post {
                if (!sunStudy) return@post
                heat = meshes
                pushScene()
                showStudy(rooms, pools, mo)
            }
        }.start()
    }

    private fun heatMeshes(g: SunStudy.Grid): List<MeshBatch> {
        val bins = LinkedHashMap<Int, ArrayList<Float>>()
        val y = 0.03f
        for (j in 0 until g.ny) for (i in 0 until g.nx) {
            val k = j * g.nx + i
            if (g.skip[k]) continue
            val col = SunStudy.color((g.hours[k] * 2f).toInt() / 2f)
            val d = bins.getOrPut(col) { ArrayList() }
            val x0 = g.x0 + i * g.step
            val z0 = g.y0 + j * g.step
            val x1 = x0 + g.step
            val z1 = z0 + g.step
            for ((x, z) in listOf(x0 to z0, x1 to z0, x1 to z1, x0 to z0, x1 to z1, x0 to z1)) {
                d.add(x); d.add(y); d.add(z); d.add(0f); d.add(1f); d.add(0f)
            }
        }
        return bins.map { (c, d) -> MeshBatch(c, d.toFloatArray(), null, 1f, 0.55f) }
    }

    private fun showStudy(rooms: List<SunStudy.Period>, pools: List<SunStudy.Period>, mo: Int) {
        sideText.removeAllViews()
        val monthName = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")[mo - 1]
        sideText.addView(Ui.text(this, "☀️  Ensoleillement le 21 $monthName", 15f, Color.WHITE, true))
        val legend = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((h, lab) in SunStudy.legend) {
            legend.addView(Ui.text(this, lab, 11f, Color.WHITE).apply {
                gravity = Gravity.CENTER
                background = Ui.rounded(SunStudy.color(h), dp(4).toFloat())
                setPadding(dp(4), dp(3), dp(4), dp(3))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(3) })
        }
        sideText.addView(legend, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        sideText.addView(Ui.text(this, "Heures de soleil direct sur le terrain (carte au sol).", 12f, Color.argb(210, 255, 255, 255)), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        if (rooms.isNotEmpty()) {
            sideText.addView(Ui.text(this, "Pièces (soleil par les fenêtres)", 13.5f, Color.WHITE, true), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            for (r in rooms.sortedByDescending { it.hours }) sideText.addView(Ui.text(this, "• " + r.text() + if (r.count == 0) " (aucune fenêtre)" else "", 12.5f, Color.WHITE), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
        }
        for (p in pools) sideText.addView(Ui.text(this, "🏊 " + p.text(), 12.5f, Color.WHITE), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        sideText.addView(Ui.text(this, "Calcul simplifié : murs, haies, arbres et grands meubles font de l'ombre ; le relief et les bâtiments voisins ne sont pas pris en compte.", 11.5f, Color.argb(190, 255, 255, 255)), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    private fun toggleCompare(refresh: Boolean = false) {
        if (compare && !refresh) {
            compare = false
            view.compare = false
            view.renderer.beforeScene = null
            splitLabels.visibility = View.GONE
            refreshControls()
            return
        }
        val before = store.loadSnapshot(project.id)
        if (before == null) {
            Ui.dialog(this).setTitle("Pas encore de version « avant »")
                .setMessage("Elle est mémorisée automatiquement quand tu appliques une inspiration à une pièce. Tu peux aussi la mémoriser maintenant avec « 📌 Mémoriser « avant » », faire tes changements, puis revenir comparer.")
                .setPositiveButton("OK", null).show()
            return
        }
        compare = true
        view.compare = true
        view.renderer.beforeScene = sceneOf(before)
        if (!refresh) view.renderer.split = 0.5f
        splitLabels.visibility = View.VISIBLE
        val d = store.snapshotDate(project.id)
        if (!refresh) Ui.toast(this, "Avant : version du " + SimpleDateFormat("d MMMM à HH:mm", Locale.FRANCE).format(Date(d)) + " · glisse la séparation")
        refreshControls()
    }

    // ================================================================== export

    private fun currentScene(): SceneData = if (sunStudy && heat.isNotEmpty()) SceneBuilder.withMeshes(base, heat) else base

    private fun photoHd() {
        if (busy) return
        busy = true
        val camCopy = Camera3D().also { it.copyFrom(view.cam) }
        val sc = currentScene()
        val before = if (compare) view.renderer.beforeScene else null
        val split = view.renderer.split
        val a = amb
        val time = clock
        val w = 3840
        val h = if (letterbox) 1608 else 2160
        Ui.toast(this, "Photo en cours…")
        Thread {
            val off = OffscreenRenderer(this)
            val prep: (com.ambroise.plan3d.gl.SceneRenderer, Camera3D) -> Unit = { r, c ->
                c.copyFrom(camCopy); r.scene = sc; r.beforeScene = before; r.split = split; r.ambience = a; r.time = time
            }
            val bmp = off.photo(w, h, prep) ?: off.photo(2560, if (letterbox) 1072 else 1440, prep)
            val ok = bmp != null && Exporter.saveBitmap(this, bmp, "Plan3D-photo-${project.name}")
            main.post {
                busy = false
                Ui.toast(this, if (ok) "Photo ${bmp!!.width} × ${bmp.height} enregistrée dans Téléchargements ✓" else "Impossible de créer la photo")
            }
        }.start()
    }

    private fun videoDialog() {
        if (busy) return
        val pl = if (path != "libre" && path != "immersif") (plan ?: CinemaPath.plan(path, project)) else null
        val duration = pl?.duration ?: 20f
        val w = 1920
        val h = if (letterbox) 800 else 1080
        val what = when {
            path == "auto" && pl != null -> "Visite auto · " + (if (tourDrone) "drone" else "à hauteur d'homme") + (if (tourDusk) " · le jour tombe" else "")
            pl != null -> CinemaPath.paths.firstOrNull { it.first == path }?.second ?: "Trajet"
            timelapse -> "Plan fixe, journée en accéléré"
            else -> "Plan fixe, tour lent"
        }
        Ui.dialog(this).setTitle("🎬  Vidéo MP4")
            .setMessage("$what\n${duration.toInt()} s · $w × $h · 30 images/s" + (if (timelapse) "\nLa lumière défile du lever au coucher du soleil." else "") +
                (if (path == "auto") "\nL'écran du home cinéma s'allume pendant la séance. Les titres, la voix et la musique ne sont pas dans la vidéo." else "") +
                "\n\nLa vidéo est calculée image par image (cela peut prendre une à deux minutes), puis enregistrée dans Téléchargements.")
            .setPositiveButton("Créer la vidéo") { _, _ -> makeVideo(pl, duration, w, h) }
            .setNegativeButton("Annuler", null).show()
    }

    private fun makeVideo(pl: CameraPlan?, duration: Float, w: Int, h: Int) {
        busy = true
        playing = false
        refreshControls()
        val camCopy = Camera3D().also { it.copyFrom(view.cam) }
        val sc = currentScene()
        val fps = 30
        val frames = (duration * fps).toInt()
        val (h0, h1) = dayRange()
        val startHour = hour
        val lat = project.latitude
        val lon = project.longitude
        val north = project.north
        val mo = month
        val wea = weather
        val lm = lampMode
        val tl = timelapse
        val tr = if (path == "auto") tour else null
        val dusk = tr != null && tourDusk
        val (th0, th1) = tourHours
        val scOn = if (tr != null && tr.chapters.any { it.kind == "cinema" })
            SceneBuilder.build(project, false, true, -1L, false, -1L, true, SceneOptions(wallShadows = true, screenOn = true)) else null
        val scOff = if (scOn != null && tourScreen) SceneBuilder.build(project, false, true, -1L, false, -1L, true, SceneOptions(wallShadows = true, screenOn = false)) else sc
        val cancelFlag = java.util.concurrent.atomic.AtomicBoolean(false)
        val text = Ui.text(this, "Préparation…", 15f)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(18), dp(24), dp(8)); addView(text) }
        val dlg: AlertDialog = Ui.dialog(this).setTitle("🎬  Création de la vidéo").setView(box).setCancelable(false)
            .setNegativeButton("Arrêter") { _, _ -> cancelFlag.set(true) }.show()
        val file = File(cacheDir, "plan3d-video.mp4")
        Thread {
            val ok = OffscreenRenderer(this).video(file, w, h, fps, frames, { i, r, c ->
                val tt = i / fps.toFloat()
                r.scene = if (tr != null && scOn != null && tr.chapterAt(tt)?.kind == "cinema") scOn else if (tr != null) scOff else sc
                r.time = tt
                val hh = if (dusk) th0 + (th1 - th0) * tt / duration else if (tl) h0 + (h1 - h0) * tt / duration else startHour
                r.ambience = Sky.at(lat, lon, mo, hh, north, wea, lm)
                if (pl != null) {
                    val s = pl.at(tt)
                    c.lookAt(s.eye, s.target); c.fovOverride = s.fov; r.fade = s.fade
                } else {
                    c.copyFrom(camCopy)
                    if (!tl && c.mode == Camera3D.Mode.ORBIT) c.yaw = camCopy.yaw + 40f * tt / duration
                    r.fade = 0f
                }
            }, { f ->
                main.post { text.text = "Images calculées : ${(f * 100).toInt()} %" }
                !cancelFlag.get()
            })
            var saved = false
            if (ok) {
                val name = "Plan3D-${Exporter.safeName(project.name)}-${SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.FRANCE).format(Date())}.mp4"
                saved = Exporter.saveToDownloads(this, name, "video/mp4") { out -> file.inputStream().use { it.copyTo(out) } } != null
            }
            file.delete()
            main.post {
                busy = false
                try { dlg.dismiss() } catch (_: Exception) {}
                Ui.toast(this, when {
                    saved -> "Vidéo enregistrée dans Téléchargements ✓"
                    cancelFlag.get() -> "Vidéo arrêtée"
                    else -> "Impossible de créer la vidéo sur cet appareil"
                })
            }
        }.start()
    }
}
