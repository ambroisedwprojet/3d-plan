package com.ambroise.plan3d.gl

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import com.ambroise.plan3d.model3d.ModelStore
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** Vue 3D du mode cinéma : orbite libre au doigt, regard autour (immersif), poignée avant / après. */
@SuppressLint("ViewConstructor")
class CinemaView(context: Context) : GLSurfaceView(context) {
    val cam = Camera3D()
    private val appCtx = context.applicationContext
    val renderer = SceneRenderer(cam, { key -> TextureLib.load(appCtx, key) }, { key -> ModelStore.load(key) })

    /** Comparaison avant / après : on peut glisser la séparation. */
    var compare = false
    /** Glisser = regarder autour (vue immersive). */
    var lookMode = false
    var onLook: ((Float, Float) -> Unit)? = null
    /** L'utilisateur a pris la main sur la caméra (le trajet s'arrête). */
    var onUserCamera: (() -> Unit)? = null
    var onSplit: ((Float) -> Unit)? = null

    private var lx = 0f
    private var ly = 0f
    private var lastDist = 0f
    private var lastMidX = 0f
    private var lastMidY = 0f
    private var splitting = false
    private var two = false

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser { egl, display ->
            fun choose(stencil: Int): javax.microedition.khronos.egl.EGLConfig? {
                val attrs = intArrayOf(
                    javax.microedition.khronos.egl.EGL10.EGL_RED_SIZE, 8, javax.microedition.khronos.egl.EGL10.EGL_GREEN_SIZE, 8,
                    javax.microedition.khronos.egl.EGL10.EGL_BLUE_SIZE, 8, javax.microedition.khronos.egl.EGL10.EGL_ALPHA_SIZE, 8,
                    javax.microedition.khronos.egl.EGL10.EGL_DEPTH_SIZE, 16, javax.microedition.khronos.egl.EGL10.EGL_STENCIL_SIZE, stencil,
                    javax.microedition.khronos.egl.EGL10.EGL_RENDERABLE_TYPE, 4, javax.microedition.khronos.egl.EGL10.EGL_NONE
                )
                val num = IntArray(1)
                val cfgs = arrayOfNulls<javax.microedition.khronos.egl.EGLConfig>(1)
                return if (egl.eglChooseConfig(display, attrs, cfgs, 1, num) && num[0] > 0) cfgs[0] else null
            }
            choose(8) ?: choose(0) ?: throw IllegalArgumentException("Aucune configuration OpenGL")
        }
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lx = e.x; ly = e.y
                two = false
                parent?.requestDisallowInterceptTouchEvent(true)
                splitting = compare && abs(e.x - renderer.split * width) < 48f * resources.displayMetrics.density
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount >= 2) {
                splitting = false
                two = true
                lastDist = max(1f, hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)))
                lastMidX = (e.getX(0) + e.getX(1)) / 2f
                lastMidY = (e.getY(0) + e.getY(1)) / 2f
            }
            MotionEvent.ACTION_MOVE -> {
                if (splitting) {
                    renderer.split = (e.x / width.coerceAtLeast(1)).coerceIn(0.03f, 0.97f)
                    onSplit?.invoke(renderer.split)
                } else if (e.pointerCount >= 2 && two) {
                    val d = max(1f, hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)))
                    val mx = (e.getX(0) + e.getX(1)) / 2f
                    val my = (e.getY(0) + e.getY(1)) / 2f
                    if (!lookMode) {
                        onUserCamera?.invoke()
                        if (cam.mode == Camera3D.Mode.ORBIT) { cam.zoom(d / lastDist); cam.orbitPan(mx - lastMidX, my - lastMidY) }
                        else cam.walkMove((d / lastDist - 1f) * 3f + (my - lastMidY) * 0.01f, -(mx - lastMidX) * 0.01f)
                    }
                    lastDist = d; lastMidX = mx; lastMidY = my
                } else if (!two) {
                    val dx = e.x - lx
                    val dy = e.y - ly
                    if (lookMode) onLook?.invoke(dx, dy)
                    else {
                        onUserCamera?.invoke()
                        if (cam.mode == Camera3D.Mode.ORBIT) cam.orbitRotate(dx, dy) else cam.walkLook(dx, dy)
                    }
                    lx = e.x; ly = e.y
                }
                requestRender()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { splitting = false; two = false }
        }
        return true
    }
}
