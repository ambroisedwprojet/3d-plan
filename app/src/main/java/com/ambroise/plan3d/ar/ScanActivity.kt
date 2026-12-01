package com.ambroise.plan3d.ar

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.Image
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
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.ambroise.plan3d.gl.GlUtil
import com.ambroise.plan3d.model.Capture
import com.ambroise.plan3d.model.FixtureCatalog
import com.ambroise.plan3d.model.FurnitureCatalog
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.Mount
import com.ambroise.plan3d.model.Vec2
import com.ambroise.plan3d.ui.Palette
import com.ambroise.plan3d.ui.Ui
import com.google.ar.core.Anchor
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.ambroise.plan3d.model3d.ModelStore
import com.ambroise.plan3d.model3d.ShapeAccumulator
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.UUID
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
 * Étape 1 : les coins de la pièce au ras du sol → murs.
 * Étape 2 : meubles, éléments (prises, radiateurs…), portes et fenêtres, hauteur sous plafond.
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
        const val RES_FURN_MODELS = "furnModels"
        const val RES_FIX = "fix"
        const val RES_FIX_TYPES = "fixTypes"
        const val RES_FIX_PHOTOS = "fixPhotos"
        const val RES_OPENINGS = "openings"
        private const val REQ_CAMERA = 11
        private const val ACT_ADD = 1
        private const val ACT_UNDO = 2
        private const val ACT_CLEAR = 3
        private const val ACT_RESET_PENDING = 4
        private const val TAG = "Plan3D-AR"
        private const val PREVIEW_WALL_H = 2.5f
        private const val KIND_WALL = 0
        private const val KIND_FLOOR = 1
        private const val KIND_CEILING = 2
    }

    private enum class Phase { WALLS, DETAILS }
    private enum class Sub(val label: String) { FURNITURE("🛋️  Meubles"), ELEMENT("🔌  Éléments"), OPENING("🚪  Portes et fenêtres"), CEILING("📏  Plafond") }

    /** Surface visée : point, type de surface, normale horizontale (vers la pièce) pour un mur. */
    private class SurfaceHit(val p: FloatArray, val kind: Int, val nx: Float, val nz: Float)

    /** Meuble scanné : coins avant A et B, coin arrière C (au sol, repère monde), hauteur, couleur. */
    private class Scanned(val a: FloatArray, val b: FloatArray, val c: FloatArray, val h: Float, val color: Int, var type: String) {
        /** Forme 3D capturée avec la profondeur (sinon : meuble paramétrique). */
        @Volatile var shape: ShapeAccumulator? = null
    }

    private class ScannedFixture(val type: String, val pts: List<FloatArray>, val kind: Int, val nx: Float, val nz: Float, val photo: String?)

    private class ScannedOpening(val p1: FloatArray, val p2: FloatArray, val nx: Float, val nz: Float)

    /** Rayon de visée (centre de l'écran), lissé pour supprimer le tremblement de la main. */
    private class AimRay(val o: FloatArray, val d: FloatArray) {
        val zAxis: FloatArray get() = floatArrayOf(-d[0], -d[1], -d[2])
        fun tx() = o[0]
        fun ty() = o[1]
        fun tz() = o[2]
    }

    /** Droite au sol d'un mur détecté par ARCore : point (cx, cz), normale (nx, nz), demi-longueur. */
    private class WallLine(val cx: Float, val cz: Float, val nx: Float, val nz: Float, val half: Float)

    private var mode = MODE_ROOM
    @Volatile private var phase = Phase.WALLS
    @Volatile private var sub = Sub.FURNITURE
    @Volatile private var elemType = "prise"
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
    @Volatile private var lockedFloor: Float? = null

    // Visée stabilisée
    private val aimO = FloatArray(3)
    private val aimD = FloatArray(3)
    private var aimInit = false
    private val recentDirs = ArrayDeque<FloatArray>()
    @Volatile private var jitterDeg = 99f
    @Volatile private var snapKind = 0
    @Volatile private var aimDistance = 0f
    private var wallLines: List<WallLine> = emptyList()
    @Volatile private var loupeOn = true
    private lateinit var crosshair: Crosshair
    private lateinit var loupeFrame: View
    @Volatile private var tracking = false
    @Volatile private var target: FloatArray? = null
    private var currentHit: SurfaceHit? = null
    private var lastUi = 0L

    // Meubles
    private val furnPts = ArrayList<FloatArray>()
    @Volatile private var pendingPts: List<FloatArray> = emptyList()
    @Volatile private var pendingHeight = 0f
    private val scanned = CopyOnWriteArrayList<Scanned>()
    @Volatile private var awaiting: Scanned? = null

    // Éléments, ouvertures, plafond
    private val elemPts = ArrayList<FloatArray>()
    private var elemFirst: SurfaceHit? = null
    private val scannedFx = CopyOnWriteArrayList<ScannedFixture>()
    private val openPts = ArrayList<FloatArray>()
    private var openFirst: SurfaceHit? = null
    private val scannedOpenings = CopyOnWriteArrayList<ScannedOpening>()
    @Volatile private var measuredCeiling: Float? = null

    // Forme 3D d'un meuble (profondeur)
    @Volatile private var capture: DepthCapture? = null
    @Volatile private var captureItem: Scanned? = null
    @Volatile private var capturePreview = FloatArray(0)
    @Volatile private var depthSupported = false
    private var frameNo = 0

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
        if (mode == MODE_ROOM && intent.getBooleanExtra(EXTRA_START_FURNITURE, false)) phase = Phase.DETAILS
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
        crosshair = Crosshair(this)
        root.addView(crosshair, FrameLayout.LayoutParams(-1, -1))
        loupeFrame = LoupeFrame(this)
        root.addView(loupeFrame, FrameLayout.LayoutParams(loupeSizePx(), loupeSizePx(), Gravity.END or Gravity.CENTER_VERTICAL).apply {
            rightMargin = loupeMarginPx()
        })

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
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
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
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun add(row: LinearLayout, b: Button, h: Int = 54) {
            row.addView(b, LinearLayout.LayoutParams(-2, Ui.dp(this, h)).apply {
                setMargins(Ui.dp(this@ScanActivity, 5), Ui.dp(this@ScanActivity, 3), Ui.dp(this@ScanActivity, 5), Ui.dp(this@ScanActivity, 3))
            })
        }
        if (capture != null) {
            add(row2, Ui.button(this, "✔  Terminer la forme", Ui.Style.PRIMARY) { endCapture(true) })
            add(row2, Ui.button(this, "✕  Garder la boîte simple", Ui.Style.DARK) { endCapture(false) })
            bar.addView(row2)
            return
        }
        if (mode == MODE_MEASURE) {
            add(row2, Ui.button(this, "＋  Point", Ui.Style.PRIMARY) { actions.add(ACT_ADD) })
            add(row2, Ui.button(this, "↶  Annuler", Ui.Style.DARK) { actions.add(ACT_UNDO) })
            add(row2, Ui.button(this, "Effacer", Ui.Style.DARK) { actions.add(ACT_CLEAR) })
        } else if (phase == Phase.WALLS) {
            add(row2, Ui.button(this, "＋  Coin", Ui.Style.PRIMARY) { actions.add(ACT_ADD) })
            add(row2, Ui.button(this, "↶  Annuler", Ui.Style.DARK) { actions.add(ACT_UNDO) })
            lateinit var angle: Button
            angle = Ui.button(this, if (rightAngles) "📐  Angles droits : oui" else "📐  Angles droits : non", Ui.Style.DARK) {
                rightAngles = !rightAngles
                angle.text = if (rightAngles) "📐  Angles droits : oui" else "📐  Angles droits : non"
            }
            add(row2, angle)
            add(row2, Ui.button(this, "Murs finis → étape 2", Ui.Style.PRIMARY) { toDetailsPhase() })
            add(row2, Ui.button(this, "✓  Terminer", Ui.Style.DARK) { finishScan() })
        } else {
            for (sm in Sub.values()) {
                val b = Ui.button(this, sm.label, if (sm == sub) Ui.Style.CHIP_ON else Ui.Style.DARK) {
                    sub = sm
                    actions.add(ACT_RESET_PENDING)
                    buildBar()
                }
                b.textSize = 14f
                add(row1, b, 44)
            }
            if (sub == Sub.ELEMENT) {
                val t = FixtureCatalog.byId(elemType)
                val b = Ui.button(this, "${t.emoji}  ${t.label}  ▾", Ui.Style.PRIMARY) { chooseElement() }
                b.textSize = 14f
                add(row1, b, 44)
            }
            add(row2, Ui.button(this, "＋  Point", Ui.Style.PRIMARY) { actions.add(ACT_ADD) })
            add(row2, Ui.button(this, "↶  Annuler", Ui.Style.DARK) { actions.add(ACT_UNDO) })
            add(row2, Ui.button(this, "✓  Terminer le scan", Ui.Style.PRIMARY) { finishScan() })
        }
        add(row2, Ui.button(this, if (loupeOn) "🔍  Loupe" else "🔍  Loupe : non", if (loupeOn) Ui.Style.CHIP_ON else Ui.Style.DARK) {
            loupeOn = !loupeOn
            loupeFrame.visibility = if (loupeOn) View.VISIBLE else View.GONE
            buildBar()
        })
        add(row2, Ui.button(this, "✕", Ui.Style.DARK) { confirmQuit() })
        // les rangées défilent si l'écran ou la fenêtre est étroite
        fun scrollable(r: LinearLayout) = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(r)
        }
        if (row1.childCount > 0) bar.addView(scrollable(row1))
        bar.addView(scrollable(row2))
    }

    private fun chooseElement() {
        val types = FixtureCatalog.types
        val labels = types.map { "${it.emoji}  ${it.label}   ·  ${it.group}" }.toTypedArray()
        Ui.dialog(this)
            .setTitle("Que veux-tu scanner ?")
            .setItems(labels) { _, which ->
                elemType = types[which].id
                actions.add(ACT_RESET_PENDING)
                buildBar()
            }
            .show()
    }

    private fun toDetailsPhase() {
        val n = points.size
        if (n in 1..2) {
            Toast.makeText(this, "Place au moins 3 coins, ou annule-les pour scanner seulement des meubles ou des éléments", Toast.LENGTH_LONG).show()
            return
        }
        phase = Phase.DETAILS
        buildBar()
    }

    private fun hasContent() = points.isNotEmpty() || scanned.isNotEmpty() || scannedFx.isNotEmpty() || scannedOpenings.isNotEmpty()

    private fun confirmQuit() {
        if (!hasContent()) {
            finish()
            return
        }
        Ui.dialog(this)
            .setTitle("Quitter sans enregistrer ?")
            .setMessage("Tout ce qui a été scanné sera perdu.")
            .setPositiveButton("Quitter") { _, _ -> finish() }
            .setNegativeButton("Continuer", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        confirmQuit()
    }

    private fun loupeSizePx() = Ui.dp(this, 210)
    private fun loupeMarginPx() = Ui.dp(this, 24)

    /** Viseur : blanc = en mouvement, vert = stable, vert vif avec cercle = coin ou mur détecté. */
    private class Crosshair(ctx: Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }
        private val d = ctx.resources.displayMetrics.density
        var state = 0
            set(v) { if (field != v) { field = v; invalidate() } }
        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val col = when (state) {
                2 -> Color.rgb(80, 230, 120)
                1 -> Color.rgb(170, 240, 190)
                else -> Color.WHITE
            }
            p.strokeWidth = 3f * d
            p.color = Color.argb(150, 0, 0, 0)
            canvas.drawCircle(cx, cy, 13f * d, p)
            canvas.drawLine(cx - 26f * d, cy, cx - 6f * d, cy, p)
            canvas.drawLine(cx + 6f * d, cy, cx + 26f * d, cy, p)
            canvas.drawLine(cx, cy - 26f * d, cx, cy - 6f * d, p)
            canvas.drawLine(cx, cy + 6f * d, cx, cy + 26f * d, p)
            p.strokeWidth = 1.6f * d
            p.color = col
            canvas.drawCircle(cx, cy, 13f * d, p)
            canvas.drawLine(cx - 26f * d, cy, cx - 6f * d, cy, p)
            canvas.drawLine(cx + 6f * d, cy, cx + 26f * d, cy, p)
            canvas.drawLine(cx, cy - 26f * d, cx, cy - 6f * d, p)
            canvas.drawLine(cx, cy + 6f * d, cx, cy + 26f * d, p)
            p.style = Paint.Style.FILL
            canvas.drawCircle(cx, cy, 1.8f * d, p)
            p.style = Paint.Style.STROKE
            if (state == 2) {
                p.strokeWidth = 2.5f * d
                canvas.drawCircle(cx, cy, 22f * d, p)
            }
        }
    }

    /** Cadre et réticule de la loupe (l'image zoomée est dessinée par OpenGL dessous). */
    private class LoupeFrame(ctx: Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val d = ctx.resources.displayMetrics.density
        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            p.color = Color.argb(200, 255, 255, 255)
            p.strokeWidth = 3f * d
            canvas.drawRoundRect(1.5f * d, 1.5f * d, w - 1.5f * d, h - 1.5f * d, 14f * d, 14f * d, p)
            p.strokeWidth = 1.2f * d
            p.color = Color.argb(230, 255, 210, 60)
            canvas.drawLine(w / 2f, h / 2f - 18f * d, w / 2f, h / 2f - 4f * d, p)
            canvas.drawLine(w / 2f, h / 2f + 4f * d, w / 2f, h / 2f + 18f * d, p)
            canvas.drawLine(w / 2f - 18f * d, h / 2f, w / 2f - 4f * d, h / 2f, p)
            canvas.drawLine(w / 2f + 4f * d, h / 2f, w / 2f + 18f * d, h / 2f, p)
            p.style = Paint.Style.FILL
            canvas.drawCircle(w / 2f, h / 2f, 1.5f * d, p)
            p.style = Paint.Style.STROKE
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
                if (s.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) {
                    cfg.depthMode = Config.DepthMode.AUTOMATIC
                    depthSupported = true
                }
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

    private fun toast(msg: String) = runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }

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
            val realPose = camera.displayOrientedPose
            val camPos = floatArrayOf(realPose.tx(), realPose.ty(), realPose.tz())
            val camPose = updateAim(realPose)

            if (lockedFloor == null && (mode == MODE_MEASURE || anchors.isEmpty())) updateFloor(s)
            if (mode == MODE_ROOM && phase == Phase.WALLS) updateWallLines(s)

            val current = cornerPositions()
            currentHit = null
            snapKind = 0
            val tgt: FloatArray? = computeTarget(frame, camPose, current)
            target = tgt
            aimDistance = if (tgt != null) sqrt((tgt[0] - aimO[0]) * (tgt[0] - aimO[0]) + (tgt[1] - aimO[1]) * (tgt[1] - aimO[1]) + (tgt[2] - aimO[2]) * (tgt[2] - aimO[2])) else 0f

            while (true) {
                val a = actions.poll() ?: break
                when (a) {
                    ACT_ADD -> onAdd(s, frame, tgt, current)
                    ACT_UNDO -> onUndo()
                    ACT_CLEAR -> { for (an in anchors) an.detach(); anchors.clear() }
                    ACT_RESET_PENDING -> { furnPts.clear(); elemPts.clear(); openPts.clear(); elemFirst = null; openFirst = null }
                    else -> {}
                }
            }

            val cap = capture
            if (cap != null) {
                cap.addFrame(frame)
                if (frameNo++ % 12 == 0) capturePreview = cap.acc.previewPoints()
            }

            val pts = cornerPositions()
            points = pts
            pendingPts = when (sub) {
                Sub.FURNITURE -> ArrayList(furnPts)
                Sub.ELEMENT -> ArrayList(elemPts)
                Sub.OPENING -> ArrayList(openPts)
                Sub.CEILING -> emptyList()
            }
            drawOverlay(pts, tgt, camPos)
            if (cap != null && capturePreview.isNotEmpty()) overlay.points(vp, capturePreview, Color.rgb(120, 220, 255), 12f)
            if (loupeOn && cap == null) {
                val l = loupeSizePx().toFloat()
                val left = vw - l - loupeMarginPx()
                val top = (vh - l) / 2f
                val zoom = 3.5f
                bg.drawLoupe(
                    frame,
                    left / vw * 2f - 1f, 1f - (top + l) / vh * 2f, (left + l) / vw * 2f - 1f, 1f - top / vh * 2f,
                    l / vw / zoom, l / vh / zoom
                )
            }
            updateUi()
        } catch (t: Throwable) {
            Log.e(TAG, "Erreur AR", t)
        }
    }

    private fun computeTarget(frame: Frame, camPose: AimRay, current: List<FloatArray>): FloatArray? {
        if (mode == MODE_MEASURE) return measureTarget(frame, camPose)
        if (phase == Phase.WALLS) return roomTarget(camPose, current)
        return when (sub) {
            Sub.FURNITURE -> {
                if (furnPts.size < 3) floorTarget(camPose, current)
                else {
                    val h = heightTarget(camPose, current)
                    pendingHeight = if (abs(h - pendingHeight) > 0.15f) h else pendingHeight + (h - pendingHeight) * 0.35f
                    null
                }
            }
            Sub.ELEMENT -> {
                val t = FixtureCatalog.byId(elemType)
                when (t.capture) {
                    Capture.POINT -> surfaceHit(frame, camPose, current)?.also { currentHit = it }?.p
                    Capture.RECT -> {
                        val first = elemFirst
                        if (elemPts.isEmpty() || first == null) surfaceHit(frame, camPose, current)?.also { currentHit = it }?.p
                        else planeOf(first, current)?.let { rayPlane(camPose, it) }
                    }
                    Capture.FOOTPRINT -> floorTarget(camPose, current)
                    Capture.LINE -> {
                        val fy = floorLevel(current) ?: return null
                        rayPlane(camPose, floatArrayOf(0f, fy + ceilingHeight(), 0f, 0f, 1f, 0f))
                    }
                }
            }
            Sub.OPENING -> {
                val first = openFirst
                if (openPts.isEmpty() || first == null) {
                    surfaceHit(frame, camPose, current)?.takeIf { it.kind == KIND_WALL }?.also { currentHit = it }?.p
                } else planeOf(first, current)?.let { rayPlane(camPose, it) }
            }
            Sub.CEILING -> surfaceHit(frame, camPose, current)?.takeIf { it.kind == KIND_WALL }?.also { currentHit = it }?.p
        }
    }

    private fun cornerPositions(): List<FloatArray> =
        anchors.filter { it.trackingState != TrackingState.STOPPED }
            .map { val p = it.pose; floatArrayOf(p.tx(), p.ty(), p.tz()) }

    /** Hauteur du sol : celle des coins de la pièce si elle existe, sinon le plan horizontal le plus bas. */
    private fun floorLevel(corners: List<FloatArray>): Float? = if (corners.isNotEmpty()) corners[0][1] else (lockedFloor ?: floorY)

    private fun ceilingHeight(): Float = measuredCeiling ?: 2.5f

    private fun onAdd(s: Session, frame: Frame, tgt: FloatArray?, current: List<FloatArray>) {
        if (capture != null) return
        if (mode == MODE_MEASURE || phase == Phase.WALLS) {
            if (tgt != null) addPoint(s, tgt, current)
            return
        }
        if (current.isEmpty() && lockedFloor == null && floorY != null && tgt != null) lockedFloor = floorY
        when (sub) {
            Sub.FURNITURE -> addFurniturePoint(frame, tgt, current)
            Sub.ELEMENT -> addElementPoint(frame, tgt, current)
            Sub.OPENING -> {
                if (tgt == null) return
                if (openPts.isEmpty()) {
                    val hit = currentHit ?: return
                    openFirst = hit
                    openPts.add(tgt)
                } else {
                    val first = openFirst ?: return
                    scannedOpenings.add(ScannedOpening(openPts[0], tgt, first.nx, first.nz))
                    openPts.clear()
                    openFirst = null
                    toast("Ouverture ajoutée ✓")
                }
            }
            Sub.CEILING -> {
                val fy = floorLevel(current) ?: return
                if (tgt == null) return
                val h = (tgt[1] - fy).coerceIn(1.8f, 6f)
                measuredCeiling = h
                toast("Hauteur sous plafond : ${fmt(h)}")
            }
        }
    }

    private fun addFurniturePoint(frame: Frame, tgt: FloatArray?, current: List<FloatArray>) {
        if (awaiting != null) return
        if (furnPts.size < 3) {
            if (tgt != null) furnPts.add(tgt)
            return
        }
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

    private fun addElementPoint(frame: Frame, tgt: FloatArray?, current: List<FloatArray>) {
        if (tgt == null) return
        val t = FixtureCatalog.byId(elemType)
        val needed = when (t.capture) {
            Capture.POINT -> 1
            Capture.RECT, Capture.LINE -> 2
            Capture.FOOTPRINT -> 3
        }
        if (elemPts.isEmpty()) {
            val hit = currentHit
            elemFirst = hit ?: SurfaceHit(tgt, if (t.capture == Capture.LINE) KIND_CEILING else KIND_FLOOR, 0f, 0f)
        }
        elemPts.add(tgt)
        if (elemPts.size < needed) return
        val first = elemFirst ?: return
        val photo = capturePhoto(frame)
        scannedFx.add(ScannedFixture(t.id, ArrayList(elemPts), first.kind, first.nx, first.nz, photo))
        elemPts.clear()
        elemFirst = null
        val n = scannedFx.count { it.type == t.id }
        toast("${t.label} ajouté(e) ✓  ($n)")
    }

    private fun onUndo() {
        if (mode == MODE_MEASURE || phase == Phase.WALLS) {
            if (anchors.isNotEmpty()) anchors.removeAt(anchors.size - 1).detach()
            return
        }
        when (sub) {
            Sub.FURNITURE -> {
                if (awaiting != null) return
                if (furnPts.isNotEmpty()) furnPts.removeAt(furnPts.size - 1)
                else if (scanned.isNotEmpty()) scanned.removeAt(scanned.size - 1)
            }
            Sub.ELEMENT -> {
                if (elemPts.isNotEmpty()) { elemPts.removeAt(elemPts.size - 1); if (elemPts.isEmpty()) elemFirst = null }
                else if (scannedFx.isNotEmpty()) scannedFx.removeAt(scannedFx.size - 1)
            }
            Sub.OPENING -> {
                if (openPts.isNotEmpty()) { openPts.clear(); openFirst = null }
                else if (scannedOpenings.isNotEmpty()) scannedOpenings.removeAt(scannedOpenings.size - 1)
            }
            Sub.CEILING -> measuredCeiling = null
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
        if (minY != null) {
            val cur = floorY
            floorY = if (cur == null || abs(minY - cur) > 0.08f) minY else cur * 0.85f + minY * 0.15f
        }
    }

    /** Lisse la direction de visée : très fort quand la tablette est presque immobile, faible quand on la déplace. */
    private fun updateAim(pose: Pose): AimRay {
        val z = pose.zAxis
        var dx = -z[0]
        var dy = -z[1]
        var dz = -z[2]
        val l = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-6f)
        dx /= l; dy /= l; dz /= l
        if (!aimInit) {
            aimO[0] = pose.tx(); aimO[1] = pose.ty(); aimO[2] = pose.tz()
            aimD[0] = dx; aimD[1] = dy; aimD[2] = dz
            aimInit = true
        } else {
            val dot = (aimD[0] * dx + aimD[1] * dy + aimD[2] * dz).coerceIn(-1f, 1f)
            val ang = kotlin.math.acos(dot)
            val alpha = if (ang > 0.05f) 0.85f else (0.08f + ang * 14f).coerceIn(0.08f, 0.6f)
            aimD[0] += (dx - aimD[0]) * alpha
            aimD[1] += (dy - aimD[1]) * alpha
            aimD[2] += (dz - aimD[2]) * alpha
            val n = sqrt(aimD[0] * aimD[0] + aimD[1] * aimD[1] + aimD[2] * aimD[2]).coerceAtLeast(1e-6f)
            aimD[0] /= n; aimD[1] /= n; aimD[2] /= n
            val beta = maxOf(alpha, 0.35f)
            aimO[0] += (pose.tx() - aimO[0]) * beta
            aimO[1] += (pose.ty() - aimO[1]) * beta
            aimO[2] += (pose.tz() - aimO[2]) * beta
        }
        recentDirs.addLast(floatArrayOf(dx, dy, dz))
        while (recentDirs.size > 14) recentDirs.removeFirst()
        var maxAng = 0f
        for (r in recentDirs) {
            val dd = (r[0] * aimD[0] + r[1] * aimD[1] + r[2] * aimD[2]).coerceIn(-1f, 1f)
            maxAng = maxOf(maxAng, kotlin.math.acos(dd))
        }
        jitterDeg = Geo.deg(maxAng)
        return AimRay(aimO.copyOf(), aimD.copyOf())
    }

    /** Murs repérés par ARCore (plans verticaux), réduits à leur droite au sol, pour aimanter les coins. */
    private fun updateWallLines(s: Session) {
        val out = ArrayList<WallLine>()
        for (pl in s.getAllTrackables(Plane::class.java)) {
            if (pl.trackingState != TrackingState.TRACKING || pl.subsumedBy != null || pl.type != Plane.Type.VERTICAL) continue
            val c = pl.centerPose
            val n = c.yAxis
            var nx = n[0]
            var nz = n[2]
            val l = sqrt(nx * nx + nz * nz)
            if (l < 0.5f) continue
            nx /= l; nz /= l
            out.add(WallLine(c.tx(), c.tz(), nx, nz, maxOf(pl.extentX, pl.extentZ) / 2f))
        }
        wallLines = out
    }

    /** Aimante un point au sol sur un mur détecté (à 5 cm près) ou sur l'angle de deux murs (à 9 cm près). */
    private fun snapToDetectedWalls(px: Float, pz: Float): FloatArray? {
        val near = wallLines.mapNotNull { w ->
            val dist = (px - w.cx) * w.nx + (pz - w.cz) * w.nz
            val along = abs((px - w.cx) * (-w.nz) + (pz - w.cz) * w.nx)
            if (abs(dist) < 0.09f && along < w.half + 0.6f) Pair(w, dist) else null
        }.sortedBy { abs(it.second) }
        if (near.size >= 2) {
            for (i in near.indices) for (j in i + 1 until near.size) {
                val a = near[i].first
                val b = near[j].first
                val det = a.nx * b.nz - a.nz * b.nx
                if (abs(det) < 0.5f) continue
                val ca = a.nx * a.cx + a.nz * a.cz
                val cb = b.nx * b.cx + b.nz * b.cz
                val x = (ca * b.nz - cb * a.nz) / det
                val z = (a.nx * cb - b.nx * ca) / det
                if (hypot(x - px, z - pz) < 0.12f) {
                    snapKind = 2
                    return floatArrayOf(x, z)
                }
            }
        }
        val first = near.firstOrNull() ?: return null
        if (abs(first.second) > 0.05f) return null
        snapKind = 1
        return floatArrayOf(px - first.first.nx * first.second, pz - first.first.nz * first.second)
    }

    // ------------------------------------------------------------------ visée

    /** Intersection du rayon central avec un plan [px, py, pz, nx, ny, nz]. */
    private fun rayPlane(camPose: AimRay, plane: FloatArray): FloatArray? {
        val z = camPose.zAxis
        val dx = -z[0]
        val dy = -z[1]
        val dz = -z[2]
        val denom = dx * plane[3] + dy * plane[4] + dz * plane[5]
        if (abs(denom) < 1e-3f) return null
        val t = ((plane[0] - camPose.tx()) * plane[3] + (plane[1] - camPose.ty()) * plane[4] + (plane[2] - camPose.tz()) * plane[5]) / denom
        if (t <= 0f || t > 15f) return null
        return floatArrayOf(camPose.tx() + dx * t, camPose.ty() + dy * t, camPose.tz() + dz * t)
    }

    private fun planeOf(h: SurfaceHit, corners: List<FloatArray>): FloatArray? = when (h.kind) {
        KIND_WALL -> floatArrayOf(h.p[0], h.p[1], h.p[2], h.nx, 0f, h.nz)
        else -> floatArrayOf(h.p[0], h.p[1], h.p[2], 0f, 1f, 0f)
    }

    /** Surface visée : murs, sol et plafond de la pièce scannée ; à défaut, surfaces détectées par ARCore. */
    private fun surfaceHit(frame: Frame, camPose: AimRay, corners: List<FloatArray>): SurfaceHit? {
        val fy = floorLevel(corners)
        if (corners.size >= 3 && fy != null) {
            val z = camPose.zAxis
            val dx = -z[0]
            val dy = -z[1]
            val dz = -z[2]
            val ox = camPose.tx()
            val oy = camPose.ty()
            val oz = camPose.tz()
            val ceil = fy + ceilingHeight()
            val poly = corners.map { Vec2(it[0], it[2]) }
            val sign = if (Geo.polygonArea(poly) > 0f) 1f else -1f
            var best: SurfaceHit? = null
            var bt = Float.MAX_VALUE
            val n = corners.size
            for (i in 0 until n) {
                val a = corners[i]
                val b = corners[(i + 1) % n]
                val ex = b[0] - a[0]
                val ez = b[2] - a[2]
                val len = sqrt(ex * ex + ez * ez)
                if (len < 0.05f) continue
                // normale vers l'intérieur de la pièce
                val nx = -ez / len * sign
                val nz = ex / len * sign
                val denom = dx * nx + dz * nz
                if (abs(denom) < 1e-3f) continue
                val t = ((a[0] - ox) * nx + (a[2] - oz) * nz) / denom
                if (t <= 0f || t >= bt || t > 15f) continue
                val px = ox + dx * t
                val py = oy + dy * t
                val pz = oz + dz * t
                val u = ((px - a[0]) * ex + (pz - a[2]) * ez) / (len * len)
                if (u < -0.02f || u > 1.02f || py < fy - 0.05f || py > ceil + 0.3f) continue
                bt = t
                best = SurfaceHit(floatArrayOf(px, py, pz), KIND_WALL, nx, nz)
            }
            if (abs(dy) > 1e-3f) {
                for ((level, kind) in listOf(fy to KIND_FLOOR, ceil to KIND_CEILING)) {
                    val t = (level - oy) / dy
                    if (t <= 0f || t >= bt || t > 15f) continue
                    val px = ox + dx * t
                    val pz = oz + dz * t
                    if (!Geo.pointInPolygon(Vec2(px, pz), poly)) continue
                    bt = t
                    best = SurfaceHit(floatArrayOf(px, level, pz), kind, 0f, 0f)
                }
            }
            return best
        }
        // Sans pièce scannée : surfaces détectées par ARCore
        val hits = frame.hitTest(camPose.o, 0, camPose.d, 0)
        for (h in hits) {
            val tr = h.trackable
            val p = h.hitPose
            if (tr is Plane && tr.isPoseInPolygon(p)) {
                val pt = floatArrayOf(p.tx(), p.ty(), p.tz())
                return when (tr.type) {
                    Plane.Type.VERTICAL -> {
                        val ny = tr.centerPose.yAxis
                        var nx = ny[0]
                        var nz = ny[2]
                        val l = sqrt(nx * nx + nz * nz).coerceAtLeast(1e-4f)
                        nx /= l; nz /= l
                        // la normale doit regarder vers la caméra
                        if ((camPose.tx() - pt[0]) * nx + (camPose.tz() - pt[2]) * nz < 0f) { nx = -nx; nz = -nz }
                        SurfaceHit(pt, KIND_WALL, nx, nz)
                    }
                    Plane.Type.HORIZONTAL_DOWNWARD_FACING -> SurfaceHit(pt, KIND_CEILING, 0f, 0f)
                    else -> SurfaceHit(pt, KIND_FLOOR, 0f, 0f)
                }
            }
        }
        val h = hits.firstOrNull() ?: return null
        val p = h.hitPose
        val z = camPose.zAxis
        var nx = z[0]
        var nz = z[2]
        val l = sqrt(nx * nx + nz * nz).coerceAtLeast(1e-4f)
        nx /= l; nz /= l
        return SurfaceHit(floatArrayOf(p.tx(), p.ty(), p.tz()), KIND_WALL, nx, nz)
    }

    /** Intersection du centre de l'écran avec le plan du sol. */
    private fun floorHit(camPose: AimRay, fy: Float): FloatArray? {
        val z = camPose.zAxis
        val dx = -z[0]
        val dy = -z[1]
        val dz = -z[2]
        if (dy > -0.04f) return null
        val t = (fy - camPose.ty()) / dy
        if (t <= 0f || t > 12f) return null
        return floatArrayOf(camPose.tx() + dx * t, fy, camPose.tz() + dz * t)
    }

    private fun floorTarget(camPose: AimRay, corners: List<FloatArray>): FloatArray? {
        val fy = floorLevel(corners) ?: return null
        return floorHit(camPose, fy)
    }

    /** Point visé au sol pour les coins de la pièce (aimantation au 1er coin et aux angles droits). */
    private fun roomTarget(camPose: AimRay, pts: List<FloatArray>): FloatArray? {
        val fy = floorLevel(pts) ?: return null
        val hit = floorHit(camPose, fy) ?: return null
        var px = hit[0]
        var pz = hit[2]
        val n = pts.size
        if (n >= 3 && hypot(px - pts[0][0], pz - pts[0][2]) < 0.2f) {
            snapKind = 2
            return floatArrayOf(pts[0][0], fy, pts[0][2])
        }
        snapToDetectedWalls(px, pz)?.let { px = it[0]; pz = it[1] }
        if (rightAngles && n >= 2 && snapKind != 2) {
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
    private fun heightTarget(camPose: AimRay, corners: List<FloatArray>): Float {
        val fy = floorLevel(corners) ?: return pendingHeight
        val a = furnPts[0]
        val b = furnPts[1]
        var nx = -(b[2] - a[2])
        var nz = b[0] - a[0]
        val l = sqrt(nx * nx + nz * nz)
        if (l < 1e-4f) return pendingHeight
        nx /= l; nz /= l
        val p = rayPlane(camPose, floatArrayOf(a[0], a[1], a[2], nx, 0f, nz)) ?: return pendingHeight
        return (p[1] - fy).coerceIn(0.01f, 3.2f)
    }

    private fun measureTarget(frame: Frame, camPose: AimRay): FloatArray? {
        val hits = frame.hitTest(camPose.o, 0, camPose.d, 0)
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
                Toast.makeText(this, "Pièce fermée ✓  Passe à l'étape 2 : meubles, prises, fenêtres…", Toast.LENGTH_SHORT).show()
                toDetailsPhase()
            }
            return
        }
        anchors.add(s.createAnchor(Pose.makeTranslation(p[0], p[1], p[2])))
    }

    // ------------------------------------------------------------------ géométrie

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

    /** Rectangle vertical sur un mur, défini par deux coins opposés : 4 sommets. */
    private fun wallRect(p1: FloatArray, p2: FloatArray, nx: Float, nz: Float): Array<FloatArray> {
        val ux = -nz
        val uz = nx
        val s1 = p1[0] * ux + p1[2] * uz
        val s2 = p2[0] * ux + p2[2] * uz
        val bx = p1[0] - ux * s1
        val bz = p1[2] - uz * s1
        val off = 0.004f
        fun pt(s: Float, y: Float) = floatArrayOf(bx + ux * s + nx * off, y, bz + uz * s + nz * off)
        val y1 = min(p1[1], p2[1])
        val y2 = max(p1[1], p2[1])
        return arrayOf(pt(s1, y1), pt(s2, y1), pt(s2, y2), pt(s1, y2))
    }

    private fun quadTriangles(q: Array<FloatArray>): FloatArray {
        val out = ArrayList<Float>()
        for (i in intArrayOf(0, 1, 2, 0, 2, 3)) { out.add(q[i][0]); out.add(q[i][1]); out.add(q[i][2]) }
        return out.toFloatArray()
    }

    private fun quadEdges(q: Array<FloatArray>): FloatArray {
        val out = ArrayList<Float>()
        for (i in 0..3) { for (v in q[i]) out.add(v); for (v in q[(i + 1) % 4]) out.add(v) }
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

    // ------------------------------------------------------------------ image caméra

    private fun projectToImage(frame: Frame, world: FloatArray): IntArray? {
        val clip = FloatArray(4)
        Matrix.multiplyMV(clip, 0, vp, 0, floatArrayOf(world[0], world[1], world[2], 1f), 0)
        if (clip[3] <= 0f) return null
        val nx = clip[0] / clip[3]
        val ny = clip[1] / clip[3]
        if (abs(nx) > 1f || abs(ny) > 1f) return null
        val inBuf = GlUtil.floatBuffer(floatArrayOf((nx + 1f) / 2f * vw, (1f - ny) / 2f * vh))
        val outBuf = GlUtil.floatBuffer(2)
        frame.transformCoordinates2d(Coordinates2d.VIEW, inBuf, Coordinates2d.IMAGE_PIXELS, outBuf)
        return intArrayOf(outBuf.get(0).toInt(), outBuf.get(1).toInt())
    }

    /** Couleur moyenne de l'image caméra autour d'un point 3D (petite zone de 13×13 pixels). */
    private fun sampleColor(frame: Frame, world: FloatArray): Int? {
        val ip = projectToImage(frame, world) ?: return null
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
                    val x = (ip[0] + ox).coerceIn(0, w - 1)
                    val y = (ip[1] + oy).coerceIn(0, h - 1)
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

    /** Photo de l'image caméra, enregistrée dans les fichiers de l'appli. Renvoie le nom du fichier. */
    private fun capturePhoto(frame: Frame): String? {
        val img = try { frame.acquireCameraImage() } catch (e: Exception) { return null }
        return try {
            val jpeg = toJpeg(img)
            var bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return null
            if (displayRotation() == Surface.ROTATION_180) {
                val m = android.graphics.Matrix()
                m.postRotate(180f)
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            }
            val dir = File(filesDir, "photos").apply { mkdirs() }
            val name = UUID.randomUUID().toString() + ".jpg"
            File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            name
        } catch (e: Exception) {
            Log.e(TAG, "Photo", e)
            null
        } finally {
            img.close()
        }
    }

    /** YUV_420_888 → JPEG (via NV21). */
    private fun toJpeg(img: Image): ByteArray {
        val w = img.width
        val h = img.height
        val nv21 = ByteArray(w * h * 3 / 2)
        val yP = img.planes[0]
        val yb = yP.buffer
        var pos = 0
        for (row in 0 until h) {
            for (col in 0 until w) {
                nv21[pos++] = yb.get(row * yP.rowStride + col * yP.pixelStride)
            }
        }
        val uP = img.planes[1]
        val vP = img.planes[2]
        for (row in 0 until h / 2) {
            for (col in 0 until w / 2) {
                nv21[pos++] = vP.buffer.get(row * vP.rowStride + col * vP.pixelStride)
                nv21[pos++] = uP.buffer.get(row * uP.rowStride + col * uP.pixelStride)
            }
        }
        val out = ByteArrayOutputStream()
        YuvImage(nv21, ImageFormat.NV21, w, h, null).compressToJpeg(Rect(0, 0, w, h), 85, out)
        return out.toByteArray()
    }

    // ------------------------------------------------------------------ dessin

    private fun drawOverlay(pts: List<FloatArray>, tgt: FloatArray?, camPos: FloatArray) {
        val accent = Palette.ACCENT
        val yellow = Color.rgb(255, 210, 60)
        val details = phase == Phase.DETAILS
        if (mode == MODE_ROOM && pts.size >= 2) {
            val quads = ArrayList<Float>()
            val n = pts.size
            val closed = details && n >= 3
            val count = if (closed) n else n - 1
            val wallH = if (details) ceilingHeight() else PREVIEW_WALL_H
            for (i in 0 until count) {
                val a = pts[i]
                val b = pts[(i + 1) % n]
                val y0 = a[1]
                val y1 = a[1] + wallH
                val q = floatArrayOf(
                    a[0], y0, a[2], b[0], y0, b[2], b[0], y1, b[2],
                    a[0], y0, a[2], b[0], y1, b[2], a[0], y1, a[2]
                )
                for (v in q) quads.add(v)
            }
            overlay.triangles(vp, quads.toFloatArray(), Color.WHITE, if (details) 0.07f else 0.16f)
        }
        if (mode == MODE_ROOM && pts.size >= 3) {
            val poly = pts.map { Vec2(it[0], it[2]) }
            val idx = Geo.triangulate(poly)
            val tris = ArrayList<Float>()
            for (i in idx) { tris.add(pts[i][0]); tris.add(pts[i][1] + 0.004f); tris.add(pts[i][2]) }
            overlay.triangles(vp, tris.toFloatArray(), accent, if (details) 0.1f else 0.28f)
        }
        val segs = ArrayList<Float>()
        for (i in 0 until pts.size - 1) {
            for (v in pts[i]) segs.add(v)
            for (v in pts[i + 1]) segs.add(v)
        }
        if (mode == MODE_ROOM && details && pts.size >= 3) {
            for (v in pts.last()) segs.add(v)
            for (v in pts[0]) segs.add(v)
            // contour au plafond
            val ch = ceilingHeight()
            for (i in pts.indices) {
                val a = pts[i]
                val b = pts[(i + 1) % pts.size]
                segs.add(a[0]); segs.add(a[1] + ch); segs.add(a[2])
                segs.add(b[0]); segs.add(b[1] + ch); segs.add(b[2])
            }
        }
        if (segs.isNotEmpty()) overlay.segments(vp, segs.toFloatArray(), camPos, 0.012f, Color.WHITE)
        if (!details || mode == MODE_MEASURE) {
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
        if (mode == MODE_ROOM && details) {
            drawFurniture(pts, tgt, camPos)
            drawFixtures(pts, tgt, camPos)
            drawOpenings(tgt, camPos)
            if (sub == Sub.CEILING && tgt != null && pts.size >= 3) {
                val fy = floorLevel(pts)
                if (fy != null) {
                    val s2 = ArrayList<Float>()
                    for (i in pts.indices) {
                        val a = pts[i]
                        val b = pts[(i + 1) % pts.size]
                        s2.add(a[0]); s2.add(tgt[1]); s2.add(a[2]); s2.add(b[0]); s2.add(tgt[1]); s2.add(b[2])
                    }
                    overlay.segments(vp, s2.toFloatArray(), camPos, 0.01f, yellow)
                }
            }
        }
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
        if (sub != Sub.FURNITURE) return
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

    private fun drawFixtures(corners: List<FloatArray>, tgt: FloatArray?, camPos: FloatArray) {
        val orange = Palette.FIXTURE
        val yellow = Color.rgb(255, 210, 60)
        val fy = floorLevel(corners)
        val dots = ArrayList<Float>()
        for (f in scannedFx) {
            val t = FixtureCatalog.byId(f.type)
            when (t.capture) {
                Capture.POINT -> for (v in f.pts[0]) dots.add(v)
                Capture.RECT -> {
                    if (f.kind == KIND_WALL && f.pts.size >= 2) {
                        val q = wallRect(f.pts[0], f.pts[1], f.nx, f.nz)
                        overlay.triangles(vp, quadTriangles(q), orange, 0.4f)
                        overlay.segments(vp, quadEdges(q), camPos, 0.006f, Color.WHITE)
                    } else for (p in f.pts) for (v in p) dots.add(v)
                }
                Capture.FOOTPRINT -> if (fy != null && f.pts.size >= 3) {
                    val k = boxCorners(f.pts[0], f.pts[1], f.pts[2], fy, ceilingHeight())
                    overlay.triangles(vp, boxTriangles(k), orange, 0.3f)
                    overlay.segments(vp, boxEdges(k), camPos, 0.006f, Color.WHITE)
                }
                Capture.LINE -> if (f.pts.size >= 2) {
                    overlay.segments(vp, floatArrayOf(f.pts[0][0], f.pts[0][1], f.pts[0][2], f.pts[1][0], f.pts[1][1], f.pts[1][2]), camPos, 0.06f, orange)
                }
            }
        }
        if (dots.isNotEmpty()) {
            val arr = dots.toFloatArray()
            overlay.points(vp, arr, Color.WHITE, 30f)
            overlay.points(vp, arr, orange, 20f)
        }
        if (sub != Sub.ELEMENT) return
        val ep = ArrayList(elemPts)
        if (ep.isEmpty()) return
        val t = FixtureCatalog.byId(elemType)
        val first = elemFirst
        if (tgt != null) {
            when (t.capture) {
                Capture.RECT -> if (first != null && first.kind == KIND_WALL) {
                    val q = wallRect(ep[0], tgt, first.nx, first.nz)
                    overlay.triangles(vp, quadTriangles(q), yellow, 0.3f)
                    overlay.segments(vp, quadEdges(q), camPos, 0.006f, yellow)
                }
                Capture.LINE -> overlay.segments(vp, floatArrayOf(ep[0][0], ep[0][1], ep[0][2], tgt[0], tgt[1], tgt[2]), camPos, 0.04f, yellow)
                Capture.FOOTPRINT -> if (fy != null) {
                    if (ep.size == 1) overlay.segments(vp, floatArrayOf(ep[0][0], fy, ep[0][2], tgt[0], fy, tgt[2]), camPos, 0.01f, yellow)
                    else {
                        val k = boxCorners(ep[0], ep[1], tgt, fy, ceilingHeight())
                        overlay.triangles(vp, boxTriangles(k), yellow, 0.25f)
                    }
                }
                else -> {}
            }
        }
        val flat = FloatArray(ep.size * 3)
        ep.forEachIndexed { i, p -> flat[i * 3] = p[0]; flat[i * 3 + 1] = p[1]; flat[i * 3 + 2] = p[2] }
        overlay.points(vp, flat, Color.WHITE, 28f)
        overlay.points(vp, flat, yellow, 18f)
    }

    private fun drawOpenings(tgt: FloatArray?, camPos: FloatArray) {
        val blue = Color.rgb(90, 170, 230)
        val yellow = Color.rgb(255, 210, 60)
        for (o in scannedOpenings) {
            val q = wallRect(o.p1, o.p2, o.nx, o.nz)
            overlay.triangles(vp, quadTriangles(q), blue, 0.4f)
            overlay.segments(vp, quadEdges(q), camPos, 0.008f, Color.WHITE)
        }
        if (sub != Sub.OPENING) return
        val first = openFirst
        if (openPts.isNotEmpty() && first != null) {
            if (tgt != null) {
                val q = wallRect(openPts[0], tgt, first.nx, first.nz)
                overlay.triangles(vp, quadTriangles(q), yellow, 0.3f)
                overlay.segments(vp, quadEdges(q), camPos, 0.008f, yellow)
            }
            overlay.points(vp, openPts[0], yellow, 24f)
        }
    }

    // ------------------------------------------------------------------ textes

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
            if (pts.isEmpty()) info.append("Tu peux aussi passer directement à l'étape 2.")
        } else if (capture != null) {
            val c = capture!!
            val cov = c.acc.coverage()
            status = when {
                c.depthFrames < 3 -> "🧊 Forme 3D · bouge un peu la tablette : la profondeur se calcule…"
                cov < 55 -> "🧊 Forme 3D · tourne lentement autour du meuble (côtés, dessus)"
                cov < 80 -> "🧊 Forme 3D · encore un peu : vise les zones sans points bleus"
                else -> "🧊 Forme 3D · c'est bon, touche « Terminer la forme »"
            }
            info.append("Observé : $cov %   ·   ${c.acc.points} points de profondeur")
        } else if (mode == MODE_ROOM) {
            val fp = pendingPts
            val fy = floorLevel(pts)
            status = when {
                fy == null -> "2/2 · Vise le sol et balaye doucement : recherche du sol…"
                sub == Sub.FURNITURE -> when {
                    awaiting != null -> "2/2 · Choisis le type de meuble"
                    fp.isEmpty() -> "2/2 · Meuble : vise au sol le coin AVANT GAUCHE, puis « + Point »"
                    fp.size == 1 -> "2/2 · Vise au sol le coin AVANT DROIT"
                    fp.size == 2 -> "2/2 · Vise au sol un coin ARRIÈRE (pour la profondeur)"
                    else -> "2/2 · Vise le DESSUS du meuble (bord avant), puis « + Point »"
                }
                sub == Sub.ELEMENT -> {
                    val t = FixtureCatalog.byId(elemType)
                    when (t.capture) {
                        Capture.POINT -> "2/2 · ${t.emoji} Vise le centre de l'élément (${t.label.lowercase(Locale.FRANCE)}), puis « + Point »"
                        Capture.RECT -> if (fp.isEmpty()) "2/2 · ${t.emoji} Vise le coin EN BAS À GAUCHE, puis « + Point »" else "2/2 · ${t.emoji} Vise le coin EN HAUT À DROITE"
                        Capture.FOOTPRINT -> when (fp.size) {
                            0 -> "2/2 · ${t.emoji} Vise au sol un premier coin"
                            1 -> "2/2 · ${t.emoji} Vise au sol le coin voisin"
                            else -> "2/2 · ${t.emoji} Vise au sol le coin opposé (profondeur)"
                        }
                        Capture.LINE -> if (fp.isEmpty()) "2/2 · ${t.emoji} Vise au plafond une extrémité de la poutre" else "2/2 · ${t.emoji} Vise l'autre extrémité"
                    }
                }
                sub == Sub.OPENING -> if (fp.isEmpty()) "2/2 · 🚪 Vise le coin EN BAS À GAUCHE de la porte ou fenêtre" else "2/2 · 🚪 Vise le coin EN HAUT À DROITE"
                else -> "2/2 · 📏 Vise la jonction entre le mur et le plafond, puis « + Point »"
            }
            when (sub) {
                Sub.FURNITURE -> {
                    info.append("Meubles scannés : ${scanned.size}")
                    if (fp.size == 1 && tgt != null) info.append("   ·   Largeur : ${fmt(hypot(tgt[0] - fp[0][0], tgt[2] - fp[0][2]))}")
                    if (fp.size == 2) {
                        info.append("   ·   Largeur : ${fmt(hypot(fp[1][0] - fp[0][0], fp[1][2] - fp[0][2]))}")
                        if (tgt != null) info.append("   ·   Profondeur : ${fmt(footprint(fp[0], fp[1], tgt)[1])}")
                    }
                    if (fp.size == 3) {
                        val g = footprint(fp[0], fp[1], fp[2])
                        info.append("   ·   ${fmt(g[0])} × ${fmt(g[1])}   ·   Hauteur : ${fmt(pendingHeight)}")
                    }
                    if (fp.isEmpty() && scanned.isEmpty()) info.append("\nCommence par le côté où l'on s'assoit ou qui s'ouvre (l'avant du meuble).")
                }
                Sub.ELEMENT -> {
                    info.append("Éléments scannés : ${scannedFx.size}")
                    if (tgt != null && fy != null) info.append("   ·   Hauteur visée : ${fmt(tgt[1] - fy)}")
                    if (fp.size == 1 && tgt != null) info.append("   ·   Largeur : ${fmt(hypot(tgt[0] - fp[0][0], tgt[2] - fp[0][2]))}")
                    info.append("\nUne photo est prise à chaque élément.")
                }
                Sub.OPENING -> {
                    info.append("Ouvertures scannées : ${scannedOpenings.size}")
                    if (fp.size == 1 && tgt != null && fy != null) {
                        val w = hypot(tgt[0] - fp[0][0], tgt[2] - fp[0][2])
                        info.append("   ·   ${fmt(w)} × ${fmt(abs(tgt[1] - fp[0][1]))}   ·   Allège : ${fmt(min(tgt[1], fp[0][1]) - fy)}")
                    }
                }
                Sub.CEILING -> {
                    val m = measuredCeiling
                    info.append(if (m != null) "Hauteur mesurée : ${fmt(m)}" else "Pas encore mesurée (250 cm par défaut)")
                    if (tgt != null && fy != null) info.append("   ·   Visée : ${fmt(tgt[1] - fy)}")
                }
            }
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
        if (tracking && tgt != null) {
            val prec = StringBuilder()
            if (snapKind == 2) prec.append("Coin détecté ✓") else if (snapKind == 1) prec.append("Mur détecté ✓")
            else if (jitterDeg < 0.35f) prec.append("Visée stable ✓") else prec.append("Stabilise la tablette…")
            if (aimDistance > 3.2f) prec.append("   ·   Rapproche-toi pour plus de précision (${String.format(Locale.FRANCE, "%.1f", aimDistance)} m)")
            if (info.isNotEmpty()) info.append("\n")
            info.append(prec)
        }
        val chState = if (snapKind == 2 || snapKind == 1) 2 else if (jitterDeg < 0.35f) 1 else 0
        val infoStr = info.toString().trimEnd()
        runOnUiThread {
            crosshair.state = chState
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
        Ui.dialog(this)
            .setTitle("Quel est ce meuble ?  ${fmt(g[0])} × ${fmt(g[1])} × ${fmt(item.h)}")
            .setItems(labels) { _, which ->
                item.type = types[which].id
                scanned.add(item)
                awaiting = null
                Toast.makeText(this, "${types[which].label} ajouté ✓", Toast.LENGTH_SHORT).show()
                if (depthSupported) offerShape(item)
            }
            .setNegativeButton("Ignorer ce meuble") { _, _ -> awaiting = null }
            .setOnCancelListener { awaiting = null }
            .show()
    }

    // ------------------------------------------------------------------ forme 3D par profondeur

    private fun offerShape(item: Scanned) {
        Ui.dialog(this)
            .setTitle("Capturer sa forme en 3D ?")
            .setMessage("Tourne lentement autour du meuble pendant 20 à 40 secondes, en le gardant au centre de l'écran, à 1 ou 2 m.\n\nLe résultat est approximatif : pratique pour une chaise, un fauteuil, une plante ou un meuble aux formes arrondies. Sinon, la boîte mesurée suffit.")
            .setPositiveButton("🧊  Capturer") { _, _ -> startCapture(item) }
            .setNegativeButton("Garder la boîte", null)
            .show()
    }

    private fun startCapture(item: Scanned) {
        val fy = floorLevel(points) ?: item.a[1]
        val bx = item.b[0] - item.a[0]
        val bz = item.b[2] - item.a[2]
        val w = sqrt(bx * bx + bz * bz).coerceAtLeast(0.05f)
        val ux = bx / w
        val uz = bz / w
        val cx = item.c[0] - item.a[0]
        val cz = item.c[2] - item.a[2]
        val along = cx * ux + cz * uz
        var px = cx - ux * along
        var pz = cz - uz * along
        val d = sqrt(px * px + pz * pz).coerceAtLeast(0.05f)
        px /= d
        pz /= d
        val acc = ShapeAccumulator(item.a[0], item.a[2], fy, ux, uz, px, pz, w, d, max(item.h, 0.05f))
        captureItem = item
        capturePreview = FloatArray(0)
        capture = DepthCapture(acc)
        buildBar()
    }

    private fun endCapture(keep: Boolean) {
        val c = capture ?: return
        val item = captureItem
        capture = null
        captureItem = null
        capturePreview = FloatArray(0)
        if (keep && item != null) {
            if (c.depthFrames < 5 || c.acc.points < 500) {
                toast("Pas assez de mesures de profondeur : la boîte simple est gardée")
            } else {
                item.shape = c.acc
                toast("Forme 3D enregistrée ✓ (${c.acc.coverage()} % observé)")
            }
        }
        buildBar()
    }

    // ------------------------------------------------------------------ fin du scan

    private fun finishScan() {
        if (awaiting != null) return
        val pts = points
        val items = ArrayList(scanned)
        val fixtures = ArrayList(scannedFx)
        val openings = ArrayList(scannedOpenings)
        val hasRoom = pts.size >= 3
        if (!hasRoom && items.isEmpty() && fixtures.isEmpty()) {
            Toast.makeText(this, "Place au moins 3 coins, ou scanne un meuble ou un élément", Toast.LENGTH_SHORT).show()
            return
        }
        val fy = floorLevel(pts) ?: (fixtures.firstOrNull()?.pts?.firstOrNull()?.get(1) ?: 0f)

        // Repère du plan : 1er coin de la pièce, 1er mur selon l'axe x (à défaut, 1er objet scanné)
        val ox: Float
        val oz: Float
        val a0: Float
        when {
            hasRoom -> {
                ox = pts[0][0]; oz = pts[0][2]
                a0 = atan2(pts[1][2] - pts[0][2], pts[1][0] - pts[0][0])
            }
            items.isNotEmpty() -> {
                ox = items[0].a[0]; oz = items[0].a[2]
                a0 = atan2(items[0].b[2] - items[0].a[2], items[0].b[0] - items[0].a[0])
            }
            else -> {
                ox = fixtures[0].pts[0][0]; oz = fixtures[0].pts[0][2]
                a0 = 0f
            }
        }
        val c = cos(-a0)
        val s = sin(-a0)
        fun toPlan(x: Float, z: Float): Vec2 {
            val dx = x - ox
            val dz = z - oz
            return Vec2(dx * c - dz * s, dx * s + dz * c)
        }
        fun dirToPlan(x: Float, z: Float): Vec2 = Vec2(x * c - z * s, x * s + z * c)
        fun rotFacing(nx: Float, nz: Float): Float {
            val n = dirToPlan(nx, nz)
            return Geo.deg(atan2(-n.x, n.y))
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

        // Meubles
        val geom = FloatArray(items.size * 6)
        val typeArr = Array(items.size) { items[it].type }
        val colorArr = IntArray(items.size) { items[it].color }
        val modelArr = Array(items.size) { "" }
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
            geom[i * 6] = center.x
            geom[i * 6 + 1] = center.y
            geom[i * 6 + 2] = Geo.deg(atan2(-front.x, front.y))
            geom[i * 6 + 3] = w.coerceAtLeast(0.05f)
            geom[i * 6 + 4] = d
            geom[i * 6 + 5] = item.h
            // Forme 3D capturée : l'axe x du meuble va-t-il du coin A vers le coin B ?
            val acc = item.shape
            if (acc != null) {
                val xAxis = Vec2(-n.y, n.x)
                val mirror = u.dot(xAxis) < 0f
                try {
                    val res = acc.result(mirror)
                    if (res != null) {
                        val (mb, _) = res.first.toMesh(res.second)
                        val mesh = mb.build(1f)
                        val id = "m_s" + System.currentTimeMillis().toString(36) + i
                        ModelStore.save(id, mesh)
                        modelArr[i] = id
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "forme 3D", e)
                }
            }
        }

        // Éléments : [x, y, z, w, h, d, rotation, fixation]
        val ceil = ceilingHeight()
        val fxGeom = FloatArray(fixtures.size * 8)
        val fxTypes = Array(fixtures.size) { fixtures[it].type }
        val fxPhotos = Array(fixtures.size) { fixtures[it].photo ?: "" }
        fixtures.forEachIndexed { i, f ->
            val t = FixtureCatalog.byId(f.type)
            var x = 0f
            var y = 0f
            var z = 0f
            var w = t.w
            var h = t.h
            var d = t.d
            var rot = 0f
            var mount = when (f.kind) {
                KIND_CEILING -> Mount.CEILING
                else -> Mount.WALL
            }
            when (t.capture) {
                Capture.POINT -> {
                    val p = toPlan(f.pts[0][0], f.pts[0][2])
                    x = p.x; y = p.y
                    z = if (mount == Mount.CEILING) ceil - h / 2f else if (f.kind == KIND_FLOOR) h / 2f else f.pts[0][1] - fy
                    if (f.kind == KIND_WALL) rot = rotFacing(f.nx, f.nz)
                }
                Capture.RECT -> {
                    val p1 = f.pts[0]
                    val p2 = f.pts[1]
                    if (f.kind == KIND_WALL) {
                        val ux = -f.nz
                        val uz = f.nx
                        val s1 = p1[0] * ux + p1[2] * uz
                        val s2 = p2[0] * ux + p2[2] * uz
                        val mid = toPlan(p1[0] + ux * (s2 - s1) / 2f, p1[2] + uz * (s2 - s1) / 2f)
                        x = mid.x; y = mid.y
                        w = abs(s2 - s1).coerceAtLeast(0.03f)
                        h = abs(p2[1] - p1[1]).coerceAtLeast(if (f.type == "etagere_murale") 0.03f else 0.05f)
                        if (f.type == "etagere_murale") h = 0.03f
                        z = (p1[1] + p2[1]) / 2f - fy
                        rot = rotFacing(f.nx, f.nz)
                    } else {
                        val m = toPlan((p1[0] + p2[0]) / 2f, (p1[2] + p2[2]) / 2f)
                        x = m.x; y = m.y
                        w = hypot(p2[0] - p1[0], p2[2] - p1[2]).coerceAtLeast(0.05f)
                        z = if (mount == Mount.CEILING) ceil - h / 2f else t.z
                    }
                }
                Capture.FOOTPRINT -> {
                    val a = toPlan(f.pts[0][0], f.pts[0][2])
                    val b = toPlan(f.pts[1][0], f.pts[1][2])
                    val cc = toPlan(f.pts[2][0], f.pts[2][2])
                    val u = (b - a).normalized()
                    val v = cc - a
                    val perp = v - u * v.dot(u)
                    d = perp.length().coerceAtLeast(0.05f)
                    val n = perp.normalized()
                    val center = (a + b) * 0.5f + n * (d / 2f)
                    x = center.x; y = center.y
                    w = a.dist(b).coerceAtLeast(0.05f)
                    h = ceil
                    z = ceil / 2f
                    rot = Geo.deg(atan2(-n.x, n.y))
                    mount = Mount.FLOOR
                }
                Capture.LINE -> {
                    val a = toPlan(f.pts[0][0], f.pts[0][2])
                    val b = toPlan(f.pts[1][0], f.pts[1][2])
                    val m = (a + b) * 0.5f
                    x = m.x; y = m.y
                    w = a.dist(b).coerceAtLeast(0.1f)
                    z = ceil - h / 2f
                    rot = Geo.deg(atan2(b.y - a.y, b.x - a.x))
                    mount = Mount.CEILING
                }
            }
            val o = i * 8
            fxGeom[o] = x; fxGeom[o + 1] = y; fxGeom[o + 2] = z
            fxGeom[o + 3] = w; fxGeom[o + 4] = h; fxGeom[o + 5] = d
            fxGeom[o + 6] = rot; fxGeom[o + 7] = mount.ordinal.toFloat()
        }

        // Ouvertures : [cx, cy, largeur, hauteur, allège, type]
        val opGeom = FloatArray(if (hasRoom) openings.size * 6 else 0)
        if (hasRoom) {
            openings.forEachIndexed { i, o ->
                val ux = -o.nz
                val uz = o.nx
                val s1 = o.p1[0] * ux + o.p1[2] * uz
                val s2 = o.p2[0] * ux + o.p2[2] * uz
                val mid = toPlan(o.p1[0] + ux * (s2 - s1) / 2f, o.p1[2] + uz * (s2 - s1) / 2f)
                val bottom = min(o.p1[1], o.p2[1]) - fy
                val top = max(o.p1[1], o.p2[1]) - fy
                val isWindow = bottom > 0.15f
                opGeom[i * 6] = mid.x
                opGeom[i * 6 + 1] = mid.y
                opGeom[i * 6 + 2] = abs(s2 - s1).coerceAtLeast(0.3f)
                opGeom[i * 6 + 3] = (top - max(bottom, 0f)).coerceAtLeast(0.3f)
                opGeom[i * 6 + 4] = if (isWindow) bottom else 0f
                opGeom[i * 6 + 5] = if (isWindow) 1f else 0f
            }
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
                    .putExtra(RES_FURN_MODELS, modelArr)
                    .putExtra(RES_FIX, fxGeom)
                    .putExtra(RES_FIX_TYPES, fxTypes)
                    .putExtra(RES_FIX_PHOTOS, fxPhotos)
                    .putExtra(RES_OPENINGS, opGeom)
            )
            finish()
        }

        if (!hasRoom) {
            done(0f)
            return
        }
        val area = abs(Geo.polygonArea(plan))
        val input = Ui.edit(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText((ceil * 100f).roundToInt().toString())
            setSelectAllOnFocus(true)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@ScanActivity, 22), Ui.dp(this@ScanActivity, 8), Ui.dp(this@ScanActivity, 22), 0)
            addView(TextView(this@ScanActivity).apply {
                text = "${pts.size} murs · surface ≈ ${Geo.area(area)}\n" +
                    "${items.size} meuble(s) · ${fixtures.size} élément(s) · ${openings.size} ouverture(s)\n\n" +
                    "Hauteur sous plafond (cm)" + (if (measuredCeiling != null) " — mesurée :" else " :")
                textSize = 15f
            })
            addView(input)
        }
        Ui.dialog(this)
            .setTitle("Créer la pièce")
            .setView(box)
            .setPositiveButton("Créer") { _, _ ->
                val h = (input.text.toString().replace(',', '.').toFloatOrNull()?.div(100f))?.coerceIn(1.8f, 6f) ?: ceil
                done(h)
            }
            .setNegativeButton("Continuer le scan", null)
            .show()
    }
}
