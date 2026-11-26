package com.ambroise.plan3d.ar

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.ambroise.plan3d.gl.GlUtil
import com.ambroise.plan3d.model.FurnitureCatalog
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.Vec2
import com.ambroise.plan3d.ui.Palette
import com.ambroise.plan3d.ui.Ui
import com.google.ar.core.Anchor
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Scan AR (ARCore).
 * Mode pièce : 1) on vise chaque coin au ras du sol → murs ; 2) on scanne les meubles
 * (2 coins avant, 1 coin arrière, puis le dessus) → chaque meuble devient un objet 3D séparé.
 * Mode mètre : mesures libres.
 */
class ScanActivity : Activity(), GLSurfaceView.Renderer {

    companion object {
        const val EXTRA_MODE = "mode"
        const val EXTRA_START_FURNITURE = "startFurniture"
        const val MODE_ROOM = 0
        const val MODE_MEASURE = 1
        const val RES_CORNERS = "corners"
        const val RES_HEIGHT = "height"
        const val RES_FURN = "furn"
        const val RES_FURN_TYPES = "furnTypes"
        const val RES_FURN_COLORS = "furnColors"
        private const val REQ_CAMERA = 11
        private const val ACT_ADD = 1
        private const val ACT_UNDO = 2
        private const val ACT_CLEAR = 3
        private const val TAG = "Plan3D-AR"
        private const val PREVIEW_WALL_H = 2.5f
    }

    private enum class Phase { WALLS, FURNITURE }

    /** Meuble scanné : coins avant A et B, coin arrière C (au sol, repère monde), hauteur, couleur. */
    private class Scanned(val a: FloatArray, val b: FloatArray, val c: FloatArray, val h: Float, val color: Int, var type: String)

    private var mode = MODE_ROOM
    @Volatile private var phase = Phase.WALLS
    private var session: Session? = null
    private var installRequested = false
    private lateinit var surface: GLSurfaceView
    private val bg = BackgroundRenderer()
    private val overlay = OverlayRenderer()

    private var vw = 1
    private var vh = 1
    @Volatile private var geometryChanged = true

    private val anchors = ArrayList<Anchor>()
    private val actions = ConcurrentLinkedQueue<Int>()
    @Volatile private var rightAngles = true
    @Volatile private var points: List<FloatArray> = emptyList()
    @Volatile private var floorY: Float? = null
    @Volatile private var tracking = false
    @Volatile private var target: FloatArray? = null
    private var lastUi = 0L

    // Meubles
    private val furnPts = ArrayList<FloatArray>()
    @Volatile private var furnPtsSnapshot: List<FloatArray> = emptyList()
    @Volatile private var pendingHeight = 0f
    private val scanned = CopyOnWriteArrayList<Scanned>()
    @Volatile private var awaiting: Scanned? = null

    private val view = FloatArray(16)
    private val proj = FloatArray(16)
    private val vp = FloatArray(16)

    private lateinit var statusText: TextView
    private lateinit var infoText: TextView
    private lateinit var bar: LinearLayout

    // ------------------------------------------------------------------ interface

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = intent.getIntExtra(EXTRA_MODE, MODE_ROOM)
        if (mode == MODE_ROOM && intent.getBooleanExtra(EXTRA_START_FURNITURE, false)) phase = Phase.FURNITURE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = FrameLayout(this)
        surface = GLSurfaceView(this)
        surface.preserveEGLContextOnPause = true
        surface.setEGLContextClientVersion(2)
        surface.setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        surface.setRenderer(this)
        surface.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        surface.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) actions.add(ACT_ADD)
            true
        }
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))
        root.addView(Crosshair(this), FrameLayout.LayoutParams(-1, -1))

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@ScanActivity, 16), Ui.dp(this@ScanActivity, 10), Ui.dp(this@ScanActivity, 16), Ui.dp(this@ScanActivity, 10))
            background = Ui.rounded(Color.argb(200, 20, 28, 30), Ui.dp(this@ScanActivity, 14).toFloat())
        }
        statusText = TextView(this).apply { setTextColor(Color.WHITE); textSize = 17f; paint.isFakeBoldText = true }
        infoText = TextView(this).apply { setTextColor(Color.argb(230, 255, 255, 255)); textSize = 14f }
        top.addView(statusText)
        top.addView(infoText)
        root.addView(top, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = Ui.dp(this@ScanActivity, 18)
            leftMargin = Ui.dp(this@ScanActivity, 18)
            rightMargin = Ui.dp(this@ScanActivity, 18)
        })

        bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(Ui.dp(this@ScanActivity, 10), Ui.dp(this@ScanActivity, 8), Ui.dp(this@ScanActivity, 10), Ui.dp(this@ScanActivity, 8))
            background = Ui.rounded(Color.argb(200, 20, 28, 30), Ui.dp(this@ScanActivity, 18).toFloat())
        }
        root.addView(bar, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = Ui.dp(this@ScanActivity, 22)
        })
        buildBar()

        setContentView(root)
        statusText.text = "Démarrage de la caméra…"
    }

    private fun buildBar() {
        bar.removeAllViews()
        fun add(b: Button) {
            bar.addView(b, LinearLayout.LayoutParams(-2, Ui.dp(this, 54)).apply {
                setMargins(Ui.dp(this@ScanActivity, 5), 0, Ui.dp(this@ScanActivity, 5), 0)
            })
        }
        if (mode == MODE_MEASURE) {
            add(Ui.button(this, "＋  Point", Ui.Style.PRIMARY) { actions.add(ACT_ADD) })
            add(Ui.button(this, "↶  Annuler", Ui.Style.DARK) { actions.add(ACT_UNDO) })
            add(Ui.button(this, "Effacer", Ui.Style.DARK) { actions.add(ACT_CLEAR) })
        } else if (phase == Phase.WALLS) {
            add(Ui.button(this, "＋  Coin", Ui.Style.PRIMARY) { actions.add(ACT_ADD) })
            add(Ui.button(this, "↶  Annuler", Ui.Style.DARK) { actions.add(ACT_UNDO) })
            lateinit var angle: Button
            angle = Ui.button(this, if (rightAngles) "📐  Angles droits : oui" else "📐  Angles droits : non", Ui.Style.DARK) {
                rightAngles = !rightAngles
                angle.text = if (rightAngles) "📐  Angles droits : oui" else "📐  Angles droits : non"
            }
            add(angle)
            add(Ui.button(this, "🛋️  Murs finis → meubles", Ui.Style.PRIMARY) { toFurniturePhase() })
            add(Ui.button(this, "✓  Terminer", Ui.Style.DARK) { finishScan() })
        } else {
            add(Ui.button(this, "＋  Point", Ui.Style.PRIMARY) { actions.add(ACT_ADD) })
            add(Ui.button(this, "↶  Annuler", Ui.Style.DARK) { actions.add(ACT_UNDO) })
            add(Ui.button(this, "✓  Terminer le scan", Ui.Style.PRIMARY) { finishScan() })
        }
        add(Ui.button(this, "✕", Ui.Style.DARK) { confirmQuit() })
    }

    private fun toFurniturePhase() {
        val n = points.size
        if (n in 1..2) {
            Toast.makeText(this, "Place au moins 3 coins, ou annule-les pour scanner seulement des meubles", Toast.LENGTH_LONG).show()
            return
        }
        phase = Phase.FURNITURE
        buildBar()
    }

    private fun confirmQuit() {
        if (points.isEmpty() && scanned.isEmpty()) {
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Quitter sans enregistrer ?")
            .setMessage("Les murs et les meubles scannés seront perdus.")
            .setPositiveButton("Quitter") { _, _ -> finish() }
            .setNegativeButton("Continuer", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        confirmQuit()
    }

    private class Crosshair(ctx: Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }
        private val d = ctx.resources.displayMetrics.density
        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            p.strokeWidth = 2.5f * d
            p.color = Color.argb(140, 0, 0, 0)
            canvas.drawCircle(cx, cy, 15f * d, p)
            p.strokeWidth = 2f * d
            p.color = Color.WHITE
            canvas.drawCircle(cx, cy, 14f * d, p)
            canvas.drawLine(cx - 24f * d, cy, cx - 8f * d, cy, p)
            canvas.drawLine(cx + 8f * d, cy, cx + 24f * d, cy, p)
            canvas.drawLine(cx, cy - 24f * d, cx, cy - 8f * d, p)
            canvas.drawLine(cx, cy + 8f * d, cx, cy + 24f * d, p)
        }
    }

    // ------------------------------------------------------------------ cycle de vie

    override fun onResume() {
        super.onResume()
        if (session == null) {
            try {
                when (ArCoreApk.getInstance().requestInstall(this, !installRequested)) {
                    ArCoreApk.InstallStatus.INSTALL_REQUESTED -> {
                        installRequested = true
                        return
                    }
                    else -> {}
                }
                if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAMERA)
                    return
                }
                val s = Session(this)
                val cfg = Config(s)
                cfg.planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                cfg.focusMode = Config.FocusMode.AUTO
                cfg.updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                if (s.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) cfg.depthMode = Config.DepthMode.AUTOMATIC
                s.configure(cfg)
                session = s
            } catch (e: Exception) {
                fail("La réalité augmentée n'est pas disponible : ${e.javaClass.simpleName}")
                return
            }
        }
        try {
            session?.resume()
        } catch (e: CameraNotAvailableException) {
            fail("La caméra n'est pas disponible.")
            session = null
            return
        }
        surface.onResume()
        geometryChanged = true
    }

    override fun onPause() {
        super.onPause()
        if (::surface.isInitialized) surface.onPause()
        session?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        session?.close()
        session = null
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CAMERA && (grantResults.isEmpty() || grantResults[0] != PackageManager.PERMISSION_GRANTED)) {
            fail("L'appli a besoin de la caméra pour scanner la pièce.")
        }
    }

    private fun fail(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        finish()
    }

    private fun displayRotation(): Int {
        return if (Build.VERSION.SDK_INT >= 30) {
            display?.rotation ?: 0
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.rotation
        }
    }

    // ------------------------------------------------------------------ rendu AR

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        bg.create()
        overlay.create()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        vw = width
        vh = height
        geometryChanged = true
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val s = session ?: return
        try {
            if (geometryChanged) {
                s.setDisplayGeometry(displayRotation(), vw, vh)
                geometryChanged = false
            }
            s.setCameraTextureName(bg.textureId)
            val frame = s.update()
            val camera = frame.camera
            bg.draw(frame)

            tracking = camera.trackingState == TrackingState.TRACKING
            if (!tracking) {
                target = null
                updateUi()
                return
            }
            camera.getProjectionMatrix(proj, 0, 0.05f, 60f)
            camera.getViewMatrix(view, 0)
            Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
            val camPose = camera.displayOrientedPose
            val camPos = floatArrayOf(camPose.tx(), camPose.ty(), camPose.tz())

            if (mode == MODE_MEASURE || anchors.isEmpty()) updateFloor(s)

            val current = cornerPositions()
            val tgt: FloatArray? = when {
                mode == MODE_MEASURE -> measureTarget(frame, camPose)
                phase == Phase.WALLS -> roomTarget(camPose, current)
                furnPts.size < 3 -> floorTarget(camPose, current)
                else -> null
            }
            target = tgt
            if (mode == MODE_ROOM && phase == Phase.FURNITURE && furnPts.size == 3) {
                pendingHeight = heightTarget(camPose, current)
            }

            while (true) {
                val a = actions.poll() ?: break
                when (a) {
                    ACT_ADD -> onAdd(s, frame, tgt, current)
                    ACT_UNDO -> onUndo()
                    ACT_CLEAR -> { for (an in anchors) an.detach(); anchors.clear() }
                    else -> {}
                }
            }

            val pts = cornerPositions()
            points = pts
            furnPtsSnapshot = ArrayList(furnPts)
            drawOverlay(pts, tgt, camPos)
            updateUi()
        } catch (t: Throwable) {
            Log.e(TAG, "Erreur AR", t)
        }
    }

    private fun cornerPositions(): List<FloatArray> =
        anchors.filter { it.trackingState != TrackingState.STOPPED }
            .map { val p = it.pose; floatArrayOf(p.tx(), p.ty(), p.tz()) }

    /** Hauteur du sol : celle des coins de la pièce si elle existe, sinon le plan horizontal le plus bas. */
    private fun floorLevel(corners: List<FloatArray>): Float? = if (corners.isNotEmpty()) corners[0][1] else floorY

    private fun onAdd(s: Session, frame: Frame, tgt: FloatArray?, current: List<FloatArray>) {
        if (mode == MODE_MEASURE || phase == Phase.WALLS) {
            if (tgt != null) addPoint(s, tgt, current)
            return
        }
        if (awaiting != null) return
        if (furnPts.size < 3) {
            if (tgt != null) furnPts.add(tgt)
            return
        }
        // 4e appui : on valide la hauteur, on prend la couleur puis on demande le type
        val fy = floorLevel(current) ?: return
        val a = furnPts[0]
        val b = furnPts[1]
        val c = furnPts[2]
        val h = pendingHeight
        val g = footprint(a, b, c)
        val faceCenter = floatArrayOf((a[0] + b[0]) / 2f, fy + max(0.02f, h / 2f), (a[2] + b[2]) / 2f)
        val sampled = sampleColor(frame, faceCenter)
        val item = Scanned(a.copyOf(), b.copyOf(), c.copyOf(), h, sampled ?: 0, guessType(g[0], g[1], h))
        awaiting = item
        furnPts.clear()
        runOnUiThread { askType(item) }
    }

    private fun onUndo() {
        if (mode == MODE_MEASURE || phase == Phase.WALLS) {
            if (anchors.isNotEmpty()) anchors.removeAt(anchors.size - 1).detach()
            return
        }
        if (awaiting != null) return
        if (furnPts.isNotEmpty()) furnPts.removeAt(furnPts.size - 1)
        else if (scanned.isNotEmpty()) scanned.removeAt(scanned.size - 1)
    }

    private fun updateFloor(s: Session) {
        var minY: Float? = null
        for (pl in s.getAllTrackables(Plane::class.java)) {
            if (pl.trackingState != TrackingState.TRACKING) continue
            if (pl.subsumedBy != null) continue
            if (pl.type != Plane.Type.HORIZONTAL_UPWARD_FACING) continue
            val y = pl.centerPose.ty()
            if (minY == null || y < minY) minY = y
        }
        if (minY != null) floorY = minY
    }

    /** Intersection du centre de l'écran avec le plan du sol. */
    private fun floorHit(camPose: Pose, fy: Float): FloatArray? {
        val z = camPose.zAxis
        val dx = -z[0]
        val dy = -z[1]
        val dz = -z[2]
        if (dy > -0.04f) return null
        val t = (fy - camPose.ty()) / dy
        if (t <= 0f || t > 12f) return null
        return floatArrayOf(camPose.tx() + dx * t, fy, camPose.tz() + dz * t)
    }

    private fun floorTarget(camPose: Pose, corners: List<FloatArray>): FloatArray? {
        val fy = floorLevel(corners) ?: return null
        return floorHit(camPose, fy)
    }

    /** Point visé au sol pour les coins de la pièce (aimantation au 1er coin et aux angles droits). */
    private fun roomTarget(camPose: Pose, pts: List<FloatArray>): FloatArray? {
        val fy = floorLevel(pts) ?: return null
        val hit = floorHit(camPose, fy) ?: return null
        var px = hit[0]
        var pz = hit[2]
        val n = pts.size
        if (n >= 3 && hypot(px - pts[0][0], pz - pts[0][2]) < 0.2f) {
            return floatArrayOf(pts[0][0], fy, pts[0][2])
        }
        if (rightAngles && n >= 2) {
            val a0 = atan2(pts[1][2] - pts[0][2], pts[1][0] - pts[0][0])
            val prev = pts[n - 1]
            val ang = atan2(pz - prev[2], px - prev[0])
            val q = (PI / 2).toFloat()
            val k = ((ang - a0) / q).roundToInt()
            val snapped = a0 + k * q
            if (abs(Geo.normDeg(Geo.deg(ang - snapped))) < 10f) {
                val len = hypot(px - prev[0], pz - prev[2])
                px = prev[0] + cos(snapped) * len
                pz = prev[2] + sin(snapped) * len
            }
        }
        return floatArrayOf(px, fy, pz)
    }

    /** Hauteur du meuble : le centre de l'écran vise le bord supérieur de la face avant (plan vertical passant par A et B). */
    private fun heightTarget(camPose: Pose, corners: List<FloatArray>): Float {
        val fy = floorLevel(corners) ?: return pendingHeight
        val a = furnPts[0]
        val b = furnPts[1]
        var nx = -(b[2] - a[2])
        var nz = b[0] - a[0]
        val l = sqrt(nx * nx + nz * nz)
        if (l < 1e-4f) return pendingHeight
        nx /= l; nz /= l
        val z = camPose.zAxis
        val dx = -z[0]
        val dy = -z[1]
        val dz = -z[2]
        val denom = dx * nx + dz * nz
        if (abs(denom) < 0.02f) return pendingHeight
        val t = ((a[0] - camPose.tx()) * nx + (a[2] - camPose.tz()) * nz) / denom
        if (t <= 0f || t > 15f) return pendingHeight
        val y = camPose.ty() + dy * t
        return (y - fy).coerceIn(0.01f, 3.2f)
    }

    private fun measureTarget(frame: Frame, camPose: Pose): FloatArray? {
        val hits = frame.hitTest(vw / 2f, vh / 2f)
        var best: HitResult? = null
        for (h in hits) {
            val tr = h.trackable
            if (tr is Plane && tr.isPoseInPolygon(h.hitPose)) { best = h; break }
        }
        if (best == null) best = hits.firstOrNull()
        val b = best
        if (b != null) {
            val p = b.hitPose
            return floatArrayOf(p.tx(), p.ty(), p.tz())
        }
        val fy = floorY ?: return null
        return floorHit(camPose, fy)
    }

    private fun addPoint(s: Session, p: FloatArray, current: List<FloatArray>) {
        if (mode == MODE_ROOM && current.size >= 3 && hypot(p[0] - current[0][0], p[2] - current[0][2]) < 0.01f) {
            runOnUiThread {
                Toast.makeText(this, "Pièce fermée ✓  Scanne maintenant les meubles", Toast.LENGTH_SHORT).show()
                toFurniturePhase()
            }
            return
        }
        anchors.add(s.createAnchor(Pose.makeTranslation(p[0], p[1], p[2])))
    }

    // ------------------------------------------------------------------ géométrie des meubles

    /** [largeur, profondeur, nx, nz] : n = vecteur unitaire de l'avant (A,B) vers l'arrière (C). */
    private fun footprint(a: FloatArray, b: FloatArray, c: FloatArray): FloatArray {
        val ux0 = b[0] - a[0]
        val uz0 = b[2] - a[2]
        val w = sqrt(ux0 * ux0 + uz0 * uz0).coerceAtLeast(1e-4f)
        val ux = ux0 / w
        val uz = uz0 / w
        val vx = c[0] - a[0]
        val vz = c[2] - a[2]
        val dot = vx * ux + vz * uz
        val px = vx - ux * dot
        val pz = vz - uz * dot
        val d = sqrt(px * px + pz * pz).coerceAtLeast(1e-4f)
        return floatArrayOf(w, d, px / d, pz / d)
    }

    /** Les 8 sommets de la boîte : 0..3 en bas (A, B, B+n, A+n), 4..7 en haut. */
    private fun boxCorners(a: FloatArray, b: FloatArray, c: FloatArray, fy: Float, h: Float): Array<FloatArray> {
        val g = footprint(a, b, c)
        val ox = g[2] * g[1]
        val oz = g[3] * g[1]
        val base = arrayOf(
            floatArrayOf(a[0], fy, a[2]), floatArrayOf(b[0], fy, b[2]),
            floatArrayOf(b[0] + ox, fy, b[2] + oz), floatArrayOf(a[0] + ox, fy, a[2] + oz)
        )
        return Array(8) { i -> if (i < 4) base[i] else floatArrayOf(base[i - 4][0], fy + h, base[i - 4][2]) }
    }

    private fun boxTriangles(k: Array<FloatArray>): FloatArray {
        val faces = arrayOf(
            intArrayOf(0, 1, 2, 3), intArrayOf(4, 5, 6, 7), intArrayOf(0, 1, 5, 4),
            intArrayOf(1, 2, 6, 5), intArrayOf(2, 3, 7, 6), intArrayOf(3, 0, 4, 7)
        )
        val out = ArrayList<Float>()
        for (f in faces) {
            for (i in intArrayOf(f[0], f[1], f[2], f[0], f[2], f[3])) { out.add(k[i][0]); out.add(k[i][1]); out.add(k[i][2]) }
        }
        return out.toFloatArray()
    }

    private fun boxEdges(k: Array<FloatArray>): FloatArray {
        val e = arrayOf(0 to 1, 1 to 2, 2 to 3, 3 to 0, 4 to 5, 5 to 6, 6 to 7, 7 to 4, 0 to 4, 1 to 5, 2 to 6, 3 to 7)
        val out = ArrayList<Float>()
        for ((i, j) in e) { for (v in k[i]) out.add(v); for (v in k[j]) out.add(v) }
        return out.toFloatArray()
    }

    /** Devine le type de meuble à partir de ses dimensions (en mètres). */
    private fun guessType(w: Float, d: Float, h: Float): String {
        val long = max(w, d)
        val short = min(w, d)
        return when {
            h < 0.05f -> "tapis"
            h > 1.5f && short < 0.45f -> "bibliotheque"
            h > 1.5f && short < 0.75f && long < 0.8f -> "frigo"
            h > 1.5f && long < 0.6f -> "lampadaire"
            h > 1.5f -> "armoire"
            long > 1.8f && short > 1.25f && h < 1.3f -> "lit"
            long > 1.8f && short in 0.8f..1.25f && h < 0.75f -> "lit_simple"
            h in 0.68f..1.1f && long > 1.3f && short in 0.7f..1.2f && w >= d -> "canape"
            h in 0.68f..0.8f && long > 0.9f && short >= 0.6f -> "table"
            h in 0.68f..0.8f && long > 0.9f -> "bureau"
            h in 0.85f..1.0f && short < 0.7f && long > 1.4f -> "cuisine"
            h in 0.65f..1.1f && long <= 1.1f && short > 0.65f -> "fauteuil"
            h < 0.6f && long < 0.6f -> "chevet"
            h < 0.55f && short < 0.5f && long > 0.9f -> "meuble_tv"
            h < 0.55f -> "table_basse"
            short < 0.35f && long < 0.6f && h > 0.8f -> "chaise"
            else -> "commode"
        }
    }

    /** Couleur moyenne de l'image caméra autour d'un point 3D (petite zone de 13×13 pixels). */
    private fun sampleColor(frame: Frame, world: FloatArray): Int? {
        val clip = FloatArray(4)
        Matrix.multiplyMV(clip, 0, vp, 0, floatArrayOf(world[0], world[1], world[2], 1f), 0)
        if (clip[3] <= 0f) return null
        val nx = clip[0] / clip[3]
        val ny = clip[1] / clip[3]
        if (abs(nx) > 1f || abs(ny) > 1f) return null
        val inBuf = GlUtil.floatBuffer(floatArrayOf((nx + 1f) / 2f * vw, (1f - ny) / 2f * vh))
        val outBuf = GlUtil.floatBuffer(2)
        frame.transformCoordinates2d(Coordinates2d.VIEW, inBuf, Coordinates2d.IMAGE_PIXELS, outBuf)
        val ix = outBuf.get(0).toInt()
        val iy = outBuf.get(1).toInt()
        val img = try { frame.acquireCameraImage() } catch (e: Exception) { return null }
        try {
            val w = img.width
            val h = img.height
            val yP = img.planes[0]
            val uP = img.planes[1]
            val vP = img.planes[2]
            var rs = 0L
            var gs = 0L
            var bs = 0L
            var n = 0
            for (oy in -6..6 step 2) {
                for (ox in -6..6 step 2) {
                    val x = (ix + ox).coerceIn(0, w - 1)
                    val y = (iy + oy).coerceIn(0, h - 1)
                    val yy = yP.buffer.get(y * yP.rowStride + x * yP.pixelStride).toInt() and 0xFF
                    val u = (uP.buffer.get((y / 2) * uP.rowStride + (x / 2) * uP.pixelStride).toInt() and 0xFF) - 128
                    val v = (vP.buffer.get((y / 2) * vP.rowStride + (x / 2) * vP.pixelStride).toInt() and 0xFF) - 128
                    rs += (yy + 1.402f * v).toInt().coerceIn(0, 255)
                    gs += (yy - 0.344f * u - 0.714f * v).toInt().coerceIn(0, 255)
                    bs += (yy + 1.772f * u).toInt().coerceIn(0, 255)
                    n++
                }
            }
            if (n == 0) return null
            return Palette.mix(Color.rgb((rs / n).toInt(), (gs / n).toInt(), (bs / n).toInt()), Color.WHITE, 0.08f)
        } catch (e: Exception) {
            return null
        } finally {
            img.close()
        }
    }

    // ------------------------------------------------------------------ dessin

    private fun drawOverlay(pts: List<FloatArray>, tgt: FloatArray?, camPos: FloatArray) {
        val accent = Palette.ACCENT
        val yellow = Color.rgb(255, 210, 60)
        val walls = mode == MODE_ROOM && pts.size >= 2
        if (walls) {
            val quads = ArrayList<Float>()
            val n = pts.size
            val closed = phase == Phase.FURNITURE && n >= 3
            val count = if (closed) n else n - 1
            for (i in 0 until count) {
                val a = pts[i]
                val b = pts[(i + 1) % n]
                val y0 = a[1]
                val y1 = a[1] + PREVIEW_WALL_H
                val q = floatArrayOf(
                    a[0], y0, a[2], b[0], y0, b[2], b[0], y1, b[2],
                    a[0], y0, a[2], b[0], y1, b[2], a[0], y1, a[2]
                )
                for (v in q) quads.add(v)
            }
            overlay.triangles(vp, quads.toFloatArray(), Color.WHITE, if (phase == Phase.FURNITURE) 0.08f else 0.16f)
        }
        if (mode == MODE_ROOM && pts.size >= 3) {
            val poly = pts.map { Vec2(it[0], it[2]) }
            val idx = Geo.triangulate(poly)
            val tris = ArrayList<Float>()
            for (i in idx) { tris.add(pts[i][0]); tris.add(pts[i][1] + 0.004f); tris.add(pts[i][2]) }
            overlay.triangles(vp, tris.toFloatArray(), accent, if (phase == Phase.FURNITURE) 0.12f else 0.28f)
        }
        val segs = ArrayList<Float>()
        for (i in 0 until pts.size - 1) {
            for (v in pts[i]) segs.add(v)
            for (v in pts[i + 1]) segs.add(v)
        }
        if (mode == MODE_ROOM && phase == Phase.FURNITURE && pts.size >= 3) {
            for (v in pts.last()) segs.add(v)
            for (v in pts[0]) segs.add(v)
        }
        if (segs.isNotEmpty()) overlay.segments(vp, segs.toFloatArray(), camPos, 0.012f, Color.WHITE)
        if (phase == Phase.WALLS || mode == MODE_MEASURE) {
            if (tgt != null && pts.isNotEmpty()) {
                val last = pts.last()
                overlay.segments(vp, floatArrayOf(last[0], last[1], last[2], tgt[0], tgt[1], tgt[2]), camPos, 0.008f, yellow)
            }
            if (pts.isNotEmpty()) {
                val flat = FloatArray(pts.size * 3)
                pts.forEachIndexed { i, p -> flat[i * 3] = p[0]; flat[i * 3 + 1] = p[1]; flat[i * 3 + 2] = p[2] }
                overlay.points(vp, flat, Color.WHITE, 34f)
                overlay.points(vp, flat, accent, 22f)
            }
        }
        if (mode == MODE_ROOM && phase == Phase.FURNITURE) drawFurniture(pts, tgt, camPos)
        if (tgt != null) overlay.points(vp, tgt, yellow, 26f)
        overlay.end()
    }

    private fun drawFurniture(corners: List<FloatArray>, tgt: FloatArray?, camPos: FloatArray) {
        val fy = floorLevel(corners) ?: return
        val accent = Palette.ACCENT
        val yellow = Color.rgb(255, 210, 60)
        val all = ArrayList<Scanned>(scanned)
        awaiting?.let { all.add(it) }
        for (sItem in all) {
            val k = boxCorners(sItem.a, sItem.b, sItem.c, fy, max(sItem.h, 0.01f))
            val col = if (sItem.color != 0) sItem.color else accent
            overlay.triangles(vp, boxTriangles(k), col, 0.45f)
            overlay.segments(vp, boxEdges(k), camPos, 0.008f, Color.WHITE)
        }
        val fp = ArrayList(furnPts)
        if (fp.isEmpty()) return
        val flat = FloatArray(fp.size * 3)
        fp.forEachIndexed { i, p -> flat[i * 3] = p[0]; flat[i * 3 + 1] = p[1]; flat[i * 3 + 2] = p[2] }
        when (fp.size) {
            1 -> if (tgt != null) overlay.segments(vp, floatArrayOf(fp[0][0], fy, fp[0][2], tgt[0], fy, tgt[2]), camPos, 0.01f, yellow)
            2 -> {
                overlay.segments(vp, floatArrayOf(fp[0][0], fy, fp[0][2], fp[1][0], fy, fp[1][2]), camPos, 0.012f, Color.WHITE)
                if (tgt != null) {
                    val k = boxCorners(fp[0], fp[1], tgt, fy, 0.005f)
                    overlay.triangles(vp, boxTriangles(k), yellow, 0.3f)
                    overlay.segments(vp, boxEdges(k), camPos, 0.008f, yellow)
                }
            }
            else -> {
                val k = boxCorners(fp[0], fp[1], fp[2], fy, max(pendingHeight, 0.01f))
                overlay.triangles(vp, boxTriangles(k), yellow, 0.3f)
                overlay.segments(vp, boxEdges(k), camPos, 0.01f, yellow)
            }
        }
        overlay.points(vp, flat, Color.WHITE, 30f)
        overlay.points(vp, flat, yellow, 20f)
    }

    private fun fmt(m: Float) = String.format(Locale.FRANCE, "%.0f cm", m * 100f)

    private fun updateUi() {
        val now = SystemClock.uptimeMillis()
        if (now - lastUi < 120) return
        lastUi = now
        val pts = points
        val tgt = target
        val status: String
        val info = StringBuilder()
        if (!tracking) {
            status = "Bouge lentement la tablette pour que la caméra repère la pièce"
        } else if (mode == MODE_ROOM && phase == Phase.WALLS) {
            status = when {
                floorY == null && pts.isEmpty() -> "1/2 · Vise le sol et balaye doucement : recherche du sol…"
                pts.isEmpty() -> "1/2 · Murs : vise un coin de la pièce au ras du sol, puis « + Coin »"
                pts.size < 3 -> "1/2 · Vise le coin suivant, puis « + Coin »"
                else -> "1/2 · Reviens au premier coin pour fermer la pièce"
            }
            info.append("Coins : ${pts.size}")
            var per = 0f
            for (i in 0 until pts.size - 1) per += hypot(pts[i + 1][0] - pts[i][0], pts[i + 1][2] - pts[i][2])
            if (pts.size >= 2) info.append("   ·   Longueur des murs : ${fmt(per)}")
            if (tgt != null && pts.isNotEmpty()) {
                val last = pts.last()
                info.append("   ·   Mur en cours : ${fmt(hypot(tgt[0] - last[0], tgt[2] - last[2]))}")
            }
            if (pts.isEmpty()) info.append("Tu peux aussi passer directement aux meubles.")
        } else if (mode == MODE_ROOM) {
            val fp = furnPtsSnapshot
            status = when {
                floorLevel(pts) == null -> "2/2 · Vise le sol et balaye doucement : recherche du sol…"
                awaiting != null -> "2/2 · Choisis le type de meuble"
                fp.isEmpty() -> "2/2 · Meuble : vise au sol le coin AVANT GAUCHE, puis « + Point »"
                fp.size == 1 -> "2/2 · Vise au sol le coin AVANT DROIT"
                fp.size == 2 -> "2/2 · Vise au sol un coin ARRIÈRE (pour la profondeur)"
                else -> "2/2 · Vise le DESSUS du meuble (bord avant), puis « + Point »"
            }
            info.append("Meubles scannés : ${scanned.size}")
            if (fp.size == 1 && tgt != null) info.append("   ·   Largeur : ${fmt(hypot(tgt[0] - fp[0][0], tgt[2] - fp[0][2]))}")
            if (fp.size == 2) {
                val w = hypot(fp[1][0] - fp[0][0], fp[1][2] - fp[0][2])
                info.append("   ·   Largeur : ${fmt(w)}")
                if (tgt != null) info.append("   ·   Profondeur : ${fmt(footprint(fp[0], fp[1], tgt)[1])}")
            }
            if (fp.size == 3) {
                val g = footprint(fp[0], fp[1], fp[2])
                info.append("   ·   ${fmt(g[0])} × ${fmt(g[1])}   ·   Hauteur : ${fmt(pendingHeight)}")
            }
            if (fp.isEmpty() && scanned.isEmpty()) info.append("\nCommence par le côté où l'on s'assoit ou qui s'ouvre (l'avant du meuble).")
        } else {
            status = if (tgt == null) "Vise une surface (sol, mur, meuble)…" else "Vise un point puis « + Point »"
            var total = 0f
            for (i in 0 until pts.size - 1) {
                val a = pts[i]
                val b = pts[i + 1]
                val d = sqrt((b[0] - a[0]) * (b[0] - a[0]) + (b[1] - a[1]) * (b[1] - a[1]) + (b[2] - a[2]) * (b[2] - a[2]))
                total += d
                if (i >= pts.size - 4) info.append("Segment ${i + 1} : ${fmt(d)}\n")
            }
            if (tgt != null && pts.isNotEmpty()) {
                val a = pts.last()
                val d = sqrt((tgt[0] - a[0]) * (tgt[0] - a[0]) + (tgt[1] - a[1]) * (tgt[1] - a[1]) + (tgt[2] - a[2]) * (tgt[2] - a[2]))
                info.append("En cours : ${fmt(d)}\n")
            }
            if (pts.size >= 3) info.append("Total : ${fmt(total)}")
            if (pts.isEmpty()) info.append("Les points se posent à l'endroit visé par la croix.")
        }
        val infoStr = info.toString().trimEnd()
        runOnUiThread {
            statusText.text = status
            infoText.text = infoStr
            infoText.visibility = if (infoStr.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    // ------------------------------------------------------------------ type de meuble

    private fun askType(item: Scanned) {
        val g = footprint(item.a, item.b, item.c)
        val types = FurnitureCatalog.types.sortedBy { if (it.id == item.type) 0 else 1 }
        val labels = types.map { t -> "${t.emoji}  ${t.label}" + if (t.id == item.type) "   (suggéré)" else "" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Quel est ce meuble ?  ${fmt(g[0])} × ${fmt(g[1])} × ${fmt(item.h)}")
            .setItems(labels) { _, which ->
                item.type = types[which].id
                scanned.add(item)
                awaiting = null
                Toast.makeText(this, "${types[which].label} ajouté ✓", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Ignorer ce meuble") { _, _ -> awaiting = null }
            .setOnCancelListener { awaiting = null }
            .show()
    }

    // ------------------------------------------------------------------ fin du scan

    private fun finishScan() {
        if (awaiting != null) return
        val pts = points
        val items = ArrayList(scanned)
        val hasRoom = pts.size >= 3
        if (!hasRoom && items.isEmpty()) {
            Toast.makeText(this, "Place au moins 3 coins ou scanne un meuble", Toast.LENGTH_SHORT).show()
            return
        }
        // Repère du plan : 1er coin de la pièce et 1er mur selon l'axe x (ou 1er meuble à défaut)
        val ox: Float
        val oz: Float
        val a0: Float
        if (hasRoom) {
            ox = pts[0][0]; oz = pts[0][2]
            a0 = atan2(pts[1][2] - pts[0][2], pts[1][0] - pts[0][0])
        } else {
            ox = items[0].a[0]; oz = items[0].a[2]
            a0 = atan2(items[0].b[2] - items[0].a[2], items[0].b[0] - items[0].a[0])
        }
        val c = cos(-a0)
        val s = sin(-a0)
        fun toPlan(x: Float, z: Float): Vec2 {
            val dx = x - ox
            val dz = z - oz
            return Vec2(dx * c - dz * s, dx * s + dz * c)
        }

        val corners = FloatArray(if (hasRoom) pts.size * 2 else 0)
        val plan = ArrayList<Vec2>()
        if (hasRoom) {
            for (i in pts.indices) {
                val p = toPlan(pts[i][0], pts[i][2])
                corners[i * 2] = p.x
                corners[i * 2 + 1] = p.y
                plan.add(p)
            }
        }
        val geom = FloatArray(items.size * 6)
        val typeArr = Array(items.size) { items[it].type }
        val colorArr = IntArray(items.size) { items[it].color }
        items.forEachIndexed { i, item ->
            val a = toPlan(item.a[0], item.a[2])
            val b = toPlan(item.b[0], item.b[2])
            val cc = toPlan(item.c[0], item.c[2])
            val u = (b - a).normalized()
            val w = a.dist(b)
            val v = cc - a
            val perp = v - u * v.dot(u)
            val d = perp.length().coerceAtLeast(0.02f)
            val n = perp.normalized()
            val center = (a + b) * 0.5f + n * (d / 2f)
            val front = Vec2(-n.x, -n.y)
            val rot = Geo.deg(atan2(-front.x, front.y))
            geom[i * 6] = center.x
            geom[i * 6 + 1] = center.y
            geom[i * 6 + 2] = rot
            geom[i * 6 + 3] = w.coerceAtLeast(0.05f)
            geom[i * 6 + 4] = d
            geom[i * 6 + 5] = item.h
        }

        fun done(height: Float) {
            setResult(
                RESULT_OK,
                Intent()
                    .putExtra(RES_CORNERS, corners)
                    .putExtra(RES_HEIGHT, height)
                    .putExtra(RES_FURN, geom)
                    .putExtra(RES_FURN_TYPES, typeArr)
                    .putExtra(RES_FURN_COLORS, colorArr)
            )
            finish()
        }

        if (!hasRoom) {
            done(0f)
            return
        }
        val area = abs(Geo.polygonArea(plan))
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText("250")
            setSelectAllOnFocus(true)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@ScanActivity, 22), Ui.dp(this@ScanActivity, 8), Ui.dp(this@ScanActivity, 22), 0)
            addView(TextView(this@ScanActivity).apply {
                text = "${pts.size} murs · surface ≈ ${Geo.area(area)} · ${items.size} meuble(s)\n\nHauteur sous plafond (cm) :"
                textSize = 15f
            })
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("Créer la pièce")
            .setView(box)
            .setPositiveButton("Créer") { _, _ ->
                val h = (input.text.toString().replace(',', '.').toFloatOrNull()?.div(100f))?.coerceIn(1.8f, 6f) ?: 2.5f
                done(h)
            }
            .setNegativeButton("Continuer le scan", null)
            .show()
    }
}
