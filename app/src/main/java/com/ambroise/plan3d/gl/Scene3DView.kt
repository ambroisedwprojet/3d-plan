package com.ambroise.plan3d.gl

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.ambroise.plan3d.editor.EditorState
import com.ambroise.plan3d.editor.Selection
import com.ambroise.plan3d.model.Furniture
import com.ambroise.plan3d.model.Vec2
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Vue 3D : tourner, zoomer, se déplacer ; toucher un meuble pour le prendre et le déplacer. */
@SuppressLint("ViewConstructor")
class Scene3DView(context: Context, private val state: EditorState) : GLSurfaceView(context) {

    val cam = Camera3D()
    private val appCtx = context.applicationContext
    private val renderer = SceneRenderer(cam, { key -> TextureLib.load(appCtx, key) }, { key -> com.ambroise.plan3d.model3d.ModelStore.load(key) })
    var wallsCut = false
        set(v) { field = v; rebuild() }

    /** Affiche aussi les niveaux au-dessus du niveau actif. */
    var allLevels = false
        set(v) { field = v; rebuild() }

    private fun levelY(): Float = state.project.level().elevation

    /** Vue de nuit : les lampes, plafonniers et spots éclairent la pièce. */
    var night: Boolean
        get() = renderer.night
        set(v) { renderer.night = v; requestRender() }

    /** Direction du soleil (vers le soleil) pour les ombres et la lumière. */
    fun setSun(dir: FloatArray?) {
        renderer.sunDir = dir ?: floatArrayOf(0.35f, 1f, 0.25f)
        requestRender()
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val main = Handler(Looper.getMainLooper())

    private enum class G { NONE, ONE, TWO, DONE }

    private var g = G.NONE
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var moved = false
    private var lastDist = 1f
    private var lastMidX = 0f
    private var lastMidY = 0f
    private var dragFurn: Furniture? = null
    private var dragOffset = Vec2(0f, 0f)
    private var pickedOnDown: Furniture? = null
    private var checkpointed = false

    init {
        setEGLContextClientVersion(2)
        // Tampon stencil pour des ombres sans double assombrissement ; repli sans stencil sinon.
        setEGLConfigChooser { egl, display ->
            fun choose(stencil: Int): javax.microedition.khronos.egl.EGLConfig? {
                val attrs = intArrayOf(
                    javax.microedition.khronos.egl.EGL10.EGL_RED_SIZE, 8,
                    javax.microedition.khronos.egl.EGL10.EGL_GREEN_SIZE, 8,
                    javax.microedition.khronos.egl.EGL10.EGL_BLUE_SIZE, 8,
                    javax.microedition.khronos.egl.EGL10.EGL_ALPHA_SIZE, 8,
                    javax.microedition.khronos.egl.EGL10.EGL_DEPTH_SIZE, 16,
                    javax.microedition.khronos.egl.EGL10.EGL_STENCIL_SIZE, stencil,
                    javax.microedition.khronos.egl.EGL10.EGL_RENDERABLE_TYPE, 4,
                    javax.microedition.khronos.egl.EGL10.EGL_NONE
                )
                val num = IntArray(1)
                val cfgs = arrayOfNulls<javax.microedition.khronos.egl.EGLConfig>(1)
                return if (egl.eglChooseConfig(display, attrs, cfgs, 1, num) && num[0] > 0) cfgs[0] else null
            }
            choose(8) ?: choose(0) ?: throw IllegalArgumentException("Aucune configuration OpenGL")
        }
        setRenderer(renderer)
        renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
    }

    /** Piscine sélectionnée (pour placer ses équipements). */
    private fun selectedPool() = (state.selection as? Selection.ZoneSel)?.let { s -> state.project.zones.firstOrNull { it.id == s.id && it.type == "piscine" } }

    /** Placement des équipements de la piscine sélectionnée directement en 3D. */
    val poolTouch = PoolEquipTouch({ selectedPool() }, { x, y -> ray(x, y) }, { final ->
        if (final) state.changed() else rebuild()
    }, { state.checkpoint() })
    private var poolGesture = false

    fun rebuild() {
        val sel = state.selection
        val selId = if (sel is Selection.Furn) sel.id else -1L
        val fxSel = (sel as? Selection.FixtureSel)?.id ?: -1L
        val pool = if (poolTouch.tool != null) selectedPool() else null
        renderer.scene = SceneBuilder.build(state.project, wallsCut, cam.mode == Camera3D.Mode.WALK, selId, state.showFixtures, fxSel, allLevels,
            SceneOptions(poolZone = pool?.id ?: -1L, poolEquip = if (pool != null) poolTouch.selected else -1))
        val pr = state.project
        if (pr.exterior || pr.zones.isNotEmpty()) {
            val sun = com.ambroise.plan3d.model.Outdoor.sun(pr.latitude, pr.longitude, pr.sunMonth, 21, pr.sunHour)
            renderer.sunDir = com.ambroise.plan3d.model.Outdoor.sunDirection(pr.north, sun[0], maxOf(3f, sun[1]))
        } else renderer.sunDir = floatArrayOf(0.35f, 1f, 0.25f)
        requestRender()
    }

    fun setMode(m: Camera3D.Mode) {
        if (m == Camera3D.Mode.WALK && cam.mode != Camera3D.Mode.WALK) {
            val b = state.project.bounds()
            val c = b?.center ?: Vec2(0f, 0f)
            val room = state.project.rooms().maxByOrNull { it.area }
            val start = room?.centroid ?: c
            cam.ex = start.x
            cam.ez = start.y
            cam.wyaw = cam.yaw
            cam.wpitch = -5f
            cam.eyeH = 1.6f + levelY()
        }
        if (m == Camera3D.Mode.TOP) cam.pitch = 89f
        if (m == Camera3D.Mode.ORBIT && cam.pitch > 80f) cam.pitch = 52f
        cam.mode = m
        rebuild()
    }

    fun fitCamera() {
        val b = state.project.bounds()
        if (b == null) {
            cam.tx = 0f; cam.tz = 0f; cam.dist = 9f
        } else {
            cam.tx = b.center.x
            cam.tz = b.center.y
            cam.dist = (max(b.width, b.height) * 1.35f + 2f).coerceIn(3f, 60f)
        }
        requestRender()
    }

    /** Capture l'image 3D ; le résultat arrive sur le fil principal. */
    fun capture(onDone: (Bitmap) -> Unit) {
        renderer.captureCallback = { bmp -> main.post { onDone(bmp) } }
        requestRender()
    }

    // ------------------------------------------------------------------ lancer de rayon

    private fun ray(sx: Float, sy: Float): Pair<FloatArray, FloatArray> = cam.ray(sx, sy, width, height)

    /** Intersection rayon / boîte orientée du meuble. Renvoie la distance ou -1. */
    private fun hitFurniture(f: Furniture, o: FloatArray, d: FloatArray): Float {
        val r = f.rad()
        val c = cos(r)
        val s = sin(r)
        val rx = o[0] - f.x
        val ry = o[1] - (levelY() + f.elevation + f.h / 2f)
        val rz = o[2] - f.y
        val lo = floatArrayOf(rx * c + rz * s, ry, -rx * s + rz * c)
        val ld = floatArrayOf(d[0] * c + d[2] * s, d[1], -d[0] * s + d[2] * c)
        val half = floatArrayOf(f.w / 2f, max(f.h / 2f, 0.03f), f.d / 2f)
        var tmin = -Float.MAX_VALUE
        var tmax = Float.MAX_VALUE
        for (k in 0..2) {
            if (abs(ld[k]) < 1e-7f) {
                if (lo[k] < -half[k] || lo[k] > half[k]) return -1f
            } else {
                var t1 = (-half[k] - lo[k]) / ld[k]
                var t2 = (half[k] - lo[k]) / ld[k]
                if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
                tmin = max(tmin, t1)
                tmax = min(tmax, t2)
                if (tmin > tmax) return -1f
            }
        }
        return if (tmax < 0f) -1f else max(tmin, 0f)
    }

    private fun pick(sx: Float, sy: Float): Furniture? {
        val (o, d) = ray(sx, sy)
        var best: Furniture? = null
        var bt = Float.MAX_VALUE
        for (f in state.project.furniture) {
            val t = hitFurniture(f, o, d)
            if (t >= 0f && t < bt) { bt = t; best = f }
        }
        return best
    }

    private fun floorHit(sx: Float, sy: Float, y: Float): Vec2? {
        val (o, d) = ray(sx, sy)
        if (abs(d[1]) < 1e-5f) return null
        val t = (y - o[1]) / d[1]
        if (t < 0f || t > 200f) return null
        return Vec2(o[0] + d[0] * t, o[2] + d[2] * t)
    }

    // ------------------------------------------------------------------ gestes

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                poolGesture = poolTouch.tool != null && poolTouch.down(e.x, e.y)
                if (poolGesture) { g = G.DONE; return true }
                g = G.ONE
                downX = e.x; downY = e.y; lastX = e.x; lastY = e.y
                moved = false
                checkpointed = false
                dragFurn = null
                val f = pick(e.x, e.y)
                pickedOnDown = f
                if (f != null && !f.locked) {
                    val hit = floorHit(e.x, e.y, levelY() + f.elevation)
                    if (hit != null) {
                        dragFurn = f
                        dragOffset = hit - f.center
                    }
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (poolGesture) { poolTouch.up(); poolGesture = false }
                if (e.pointerCount >= 2) {
                    g = G.TWO
                    dragFurn = null
                    lastMidX = (e.getX(0) + e.getX(1)) / 2f
                    lastMidY = (e.getY(0) + e.getY(1)) / 2f
                    lastDist = max(1f, hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)))
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (poolGesture) { poolTouch.move(e.x, e.y); return true }
                if (g == G.ONE) {
                    val dx = e.x - lastX
                    val dy = e.y - lastY
                    if (!moved && hypot(e.x - downX, e.y - downY) > slop) {
                        moved = true
                        val df = dragFurn
                        if (df != null) state.select(Selection.Furn(df.id))
                    }
                    if (moved) {
                        val df = dragFurn
                        if (df != null) {
                            val hit = floorHit(e.x, e.y, levelY() + df.elevation)
                            if (hit != null) {
                                if (!checkpointed) { state.checkpoint(); checkpointed = true }
                                var c = hit - dragOffset
                                if (state.snapping) c = Vec2((c.x * 100f).roundToInt() / 100f, (c.y * 100f).roundToInt() / 100f)
                                df.x = c.x
                                df.y = c.y
                                if (state.snapping) state.snapFurnitureToWall(df, 0.1f)
                                state.changed()
                            }
                        } else {
                            when (cam.mode) {
                                Camera3D.Mode.ORBIT -> cam.orbitRotate(dx, dy)
                                Camera3D.Mode.TOP -> {
                                    val k = cam.topMetersPerPixel(height)
                                    cam.tx -= dx * k
                                    cam.tz -= dy * k
                                }
                                Camera3D.Mode.WALK -> cam.walkLook(dx, dy)
                            }
                            requestRender()
                        }
                    }
                    lastX = e.x; lastY = e.y
                } else if (g == G.TWO && e.pointerCount >= 2) {
                    val mx = (e.getX(0) + e.getX(1)) / 2f
                    val my = (e.getY(0) + e.getY(1)) / 2f
                    val d = max(1f, hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)))
                    val factor = d / lastDist
                    val dx = mx - lastMidX
                    val dy = my - lastMidY
                    when (cam.mode) {
                        Camera3D.Mode.ORBIT -> { cam.zoom(factor); cam.orbitPan(dx, dy) }
                        Camera3D.Mode.TOP -> {
                            cam.zoom(factor)
                            val k = cam.topMetersPerPixel(height)
                            cam.tx -= dx * k
                            cam.tz -= dy * k
                        }
                        Camera3D.Mode.WALK -> {
                            cam.walkMove((factor - 1f) * 3f + dy * 0.01f, -dx * 0.01f)
                        }
                    }
                    lastMidX = mx; lastMidY = my; lastDist = d
                    requestRender()
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (g == G.TWO) g = G.DONE
            }
            MotionEvent.ACTION_UP -> {
                if (poolGesture) { poolTouch.up(); poolGesture = false; g = G.NONE; return true }
                if (g == G.ONE && !moved) {
                    val f = pickedOnDown
                    state.select(if (f != null) Selection.Furn(f.id) else Selection.None)
                }
                g = G.NONE
                dragFurn = null
            }
            MotionEvent.ACTION_CANCEL -> {
                if (poolGesture) { poolTouch.up(); poolGesture = false }
                g = G.NONE
                dragFurn = null
            }
        }
        return true
    }
}
