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
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.Vec2
import com.ambroise.plan3d.ui.Palette
import com.ambroise.plan3d.ui.Ui
import com.google.ar.core.Anchor
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Scan AR (ARCore).
 * Mode pièce : on vise chaque coin au ras du sol → murs.  Mode mètre : mesures libres.
 */
class ScanActivity : Activity(), GLSurfaceView.Renderer {

    companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_ROOM = 0
        const val MODE_MEASURE = 1
        const val RES_CORNERS = "corners"
        const val RES_HEIGHT = "height"
        private const val REQ_CAMERA = 11
        private const val ACT_ADD = 1
        private const val ACT_UNDO = 2
        private const val ACT_CLEAR = 3
        private const val TAG = "Plan3D-AR"
        private const val PREVIEW_WALL_H = 2.5f
    }

    private var mode = MODE_ROOM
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

    private val view = FloatArray(16)
    private val proj = FloatArray(16)
    private val vp = FloatArray(16)

    private lateinit var statusText: TextView
    private lateinit var infoText: TextView
    private lateinit var angleButton: Button

    // ------------------------------------------------------------------ interface

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = intent.getIntExtra(EXTRA_MODE, MODE_ROOM)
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
        })

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(Ui.dp(this@ScanActivity, 10), Ui.dp(this@ScanActivity, 8), Ui.dp(this@ScanActivity, 10), Ui.dp(this@ScanActivity, 8))
            background = Ui.rounded(Color.argb(200, 20, 28, 30), Ui.dp(this@ScanActivity, 18).toFloat())
        }
        fun add(b: Button) {
            bar.addView(b, LinearLayout.LayoutParams(-2, Ui.dp(this, 54)).apply { setMargins(Ui.dp(this@ScanActivity, 6), 0, Ui.dp(this@ScanActivity, 6), 0) })
        }
        if (mode == MODE_ROOM) {
            add(Ui.button(this, "＋  Coin", Ui.Style.PRIMARY) { actions.add(ACT_ADD) })
            add(Ui.button(this, "↶  Annuler le coin", Ui.Style.DARK) { actions.add(ACT_UNDO) })
            angleButton = Ui.button(this, "📐  Angles droits : oui", Ui.Style.DARK) {
                rightAngles = !rightAngles
                angleButton.text = if (rightAngles) "📐  Angles droits : oui" else "📐  Angles droits : non"
            }
            add(angleButton)
            add(Ui.button(this, "✓  Terminer la pièce", Ui.Style.PRIMARY) { finishRoom() })
        } else {
            add(Ui.button(this, "＋  Point", Ui.Style.PRIMARY) { actions.add(ACT_ADD) })
            add(Ui.button(this, "↶  Annuler", Ui.Style.DARK) { actions.add(ACT_UNDO) })
            add(Ui.button(this, "Effacer", Ui.Style.DARK) { actions.add(ACT_CLEAR) })
        }
        add(Ui.button(this, "✕  Quitter", Ui.Style.DARK) { finish() })
        root.addView(bar, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = Ui.dp(this@ScanActivity, 22)
        })

        setContentView(root)
        statusText.text = "Démarrage de la caméra…"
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

            val current = anchors.filter { it.trackingState != TrackingState.STOPPED }
                .map { val p = it.pose; floatArrayOf(p.tx(), p.ty(), p.tz()) }
            val tgt = if (mode == MODE_ROOM) roomTarget(camPose, current) else measureTarget(frame, camPose)
            target = tgt

            while (true) {
                val a = actions.poll() ?: break
                when (a) {
                    ACT_ADD -> if (tgt != null) addPoint(s, tgt, current)
                    ACT_UNDO -> if (anchors.isNotEmpty()) anchors.removeAt(anchors.size - 1).detach()
                    ACT_CLEAR -> { for (an in anchors) an.detach(); anchors.clear() }
                }
            }

            val pts = anchors.filter { it.trackingState != TrackingState.STOPPED }
                .map { val p = it.pose; floatArrayOf(p.tx(), p.ty(), p.tz()) }
            points = pts
            drawOverlay(pts, tgt, camPos)
            updateUi()
        } catch (t: Throwable) {
            Log.e(TAG, "Erreur AR", t)
        }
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

    /** Point visé au sol (intersection du centre de l'écran avec le plan du sol). */
    private fun roomTarget(camPose: Pose, pts: List<FloatArray>): FloatArray? {
        val fy = if (pts.isNotEmpty()) pts[0][1] else (floorY ?: return null)
        val z = camPose.zAxis
        val dx = -z[0]
        val dy = -z[1]
        val dz = -z[2]
        if (dy > -0.04f) return null
        val t = (fy - camPose.ty()) / dy
        if (t <= 0f || t > 12f) return null
        var px = camPose.tx() + dx * t
        var pz = camPose.tz() + dz * t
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

    private fun measureTarget(frame: com.google.ar.core.Frame, camPose: Pose): FloatArray? {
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
        val z = camPose.zAxis
        if (-z[1] > -0.04f) return null
        val t = (fy - camPose.ty()) / -z[1]
        if (t <= 0f || t > 12f) return null
        return floatArrayOf(camPose.tx() - z[0] * t, fy, camPose.tz() - z[2] * t)
    }

    private fun addPoint(s: Session, p: FloatArray, current: List<FloatArray>) {
        if (mode == MODE_ROOM && current.size >= 3 && hypot(p[0] - current[0][0], p[2] - current[0][2]) < 0.01f) {
            runOnUiThread { finishRoom() }
            return
        }
        anchors.add(s.createAnchor(Pose.makeTranslation(p[0], p[1], p[2])))
    }

    private fun drawOverlay(pts: List<FloatArray>, tgt: FloatArray?, camPos: FloatArray) {
        val accent = Palette.ACCENT
        val yellow = Color.rgb(255, 210, 60)
        if (mode == MODE_ROOM && pts.size >= 2) {
            // Murs en aperçu
            val walls = ArrayList<Float>()
            for (i in 0 until pts.size - 1) {
                val a = pts[i]
                val b = pts[i + 1]
                val y0 = a[1]
                val y1 = a[1] + PREVIEW_WALL_H
                val q = floatArrayOf(
                    a[0], y0, a[2], b[0], y0, b[2], b[0], y1, b[2],
                    a[0], y0, a[2], b[0], y1, b[2], a[0], y1, a[2]
                )
                for (v in q) walls.add(v)
            }
            overlay.triangles(vp, walls.toFloatArray(), Color.WHITE, 0.16f)
        }
        if (mode == MODE_ROOM && pts.size >= 3) {
            val poly = pts.map { Vec2(it[0], it[2]) }
            val idx = Geo.triangulate(poly)
            val tris = ArrayList<Float>()
            for (i in idx) { tris.add(pts[i][0]); tris.add(pts[i][1] + 0.004f); tris.add(pts[i][2]) }
            overlay.triangles(vp, tris.toFloatArray(), accent, 0.28f)
        }
        val segs = ArrayList<Float>()
        for (i in 0 until pts.size - 1) {
            for (v in pts[i]) segs.add(v)
            for (v in pts[i + 1]) segs.add(v)
        }
        if (segs.isNotEmpty()) overlay.segments(vp, segs.toFloatArray(), camPos, 0.012f, Color.WHITE)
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
        if (tgt != null) overlay.points(vp, tgt, yellow, 26f)
        overlay.end()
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
        } else if (mode == MODE_ROOM) {
            status = when {
                floorY == null && pts.isEmpty() -> "Vise le sol et balaye doucement : recherche du sol…"
                pts.isEmpty() -> "Sol détecté ✓  Vise un coin de la pièce au ras du sol, puis « + Coin »"
                pts.size < 3 -> "Vise le coin suivant, puis « + Coin »"
                else -> "Reviens au premier coin ou touche « Terminer la pièce »"
            }
            info.append("Coins : ${pts.size}")
            var per = 0f
            for (i in 0 until pts.size - 1) per += hypot(pts[i + 1][0] - pts[i][0], pts[i + 1][2] - pts[i][2])
            if (pts.size >= 2) info.append("   ·   Longueur des murs : ${fmt(per)}")
            if (tgt != null && pts.isNotEmpty()) {
                val last = pts.last()
                info.append("   ·   Mur en cours : ${fmt(hypot(tgt[0] - last[0], tgt[2] - last[2]))}")
            }
        } else {
            status = if (tgt == null) "Vise une surface (sol, mur, meuble)…" else "Vise un point puis « + Point »"
            var total = 0f
            for (i in 0 until pts.size - 1) {
                val a = pts[i]
                val b = pts[i + 1]
                val d = Math.sqrt(((b[0] - a[0]) * (b[0] - a[0]) + (b[1] - a[1]) * (b[1] - a[1]) + (b[2] - a[2]) * (b[2] - a[2])).toDouble()).toFloat()
                total += d
                if (i >= pts.size - 4) info.append("Segment ${i + 1} : ${fmt(d)}\n")
            }
            if (tgt != null && pts.isNotEmpty()) {
                val a = pts.last()
                val d = Math.sqrt(((tgt[0] - a[0]) * (tgt[0] - a[0]) + (tgt[1] - a[1]) * (tgt[1] - a[1]) + (tgt[2] - a[2]) * (tgt[2] - a[2])).toDouble()).toFloat()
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

    // ------------------------------------------------------------------ fin du scan

    private fun finishRoom() {
        val pts = points
        if (pts.size < 3) {
            Toast.makeText(this, "Place au moins 3 coins", Toast.LENGTH_SHORT).show()
            return
        }
        val a0 = atan2(pts[1][2] - pts[0][2], pts[1][0] - pts[0][0])
        val c = cos(-a0)
        val s = sin(-a0)
        val out = FloatArray(pts.size * 2)
        val plan = ArrayList<Vec2>()
        for (i in pts.indices) {
            val dx = pts[i][0] - pts[0][0]
            val dz = pts[i][2] - pts[0][2]
            val x = dx * c - dz * s
            val y = dx * s + dz * c
            out[i * 2] = x
            out[i * 2 + 1] = y
            plan.add(Vec2(x, y))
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
                text = "${pts.size} murs · surface ≈ ${Geo.area(area)}\n\nHauteur sous plafond (cm) :"
                textSize = 15f
            })
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("Créer la pièce")
            .setView(box)
            .setPositiveButton("Créer") { _, _ ->
                val h = (input.text.toString().replace(',', '.').toFloatOrNull()?.div(100f))?.coerceIn(1.8f, 6f) ?: 2.5f
                setResult(RESULT_OK, Intent().putExtra(RES_CORNERS, out).putExtra(RES_HEIGHT, h))
                finish()
            }
            .setNegativeButton("Continuer le scan", null)
            .show()
    }
}
