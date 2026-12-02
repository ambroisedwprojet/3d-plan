package com.ambroise.plan3d.gl

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import kotlin.math.hypot

/** Petite vue 3D autonome (aperçu d'une scène) : glisser pour tourner, pincer pour zoomer. */
@SuppressLint("ViewConstructor")
class ScenePreviewView(context: Context) : GLSurfaceView(context) {
    val cam = Camera3D()
    private val appCtx = context.applicationContext
    private val renderer = SceneRenderer(cam, { key -> TextureLib.load(appCtx, key) }, { key -> com.ambroise.plan3d.model3d.ModelStore.load(key) })
    private val main = Handler(Looper.getMainLooper())
    private var lx = 0f
    private var ly = 0f
    private var lastDist = 0f

    var night: Boolean
        get() = renderer.night
        set(v) { renderer.night = v; requestRender() }

    /** Gestes de placement des équipements de piscine (null = la vue tourne simplement). */
    var equipTouch: PoolEquipTouch? = null
    private var equipGesture = false

    fun ray(x: Float, y: Float) = cam.ray(x, y, width, height)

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
        cam.yaw = 35f
        cam.pitch = 32f
    }

    fun show(scene: SceneData, sun: FloatArray? = null) {
        renderer.scene = scene
        if (sun != null) renderer.sunDir = sun
        requestRender()
    }

    fun capture(onDone: (Bitmap) -> Unit) {
        renderer.captureCallback = { b -> main.post { onDone(b) } }
        requestRender()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lx = e.x; ly = e.y; parent?.requestDisallowInterceptTouchEvent(true)
                equipGesture = equipTouch?.down(e.x, e.y) == true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (equipGesture) { equipTouch?.up(); equipGesture = false }
                if (e.pointerCount >= 2) lastDist = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (equipGesture) { equipTouch?.up(); equipGesture = false }
            MotionEvent.ACTION_MOVE -> {
                if (equipGesture) {
                    equipTouch?.move(e.x, e.y)
                } else if (e.pointerCount >= 2) {
                    val d = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
                    if (lastDist > 0f) cam.zoom(d / lastDist)
                    lastDist = d
                } else if (cam.mode == Camera3D.Mode.WALK) {
                    cam.wyaw += (e.x - lx) * 0.15f
                    cam.wpitch = (cam.wpitch + (e.y - ly) * 0.15f).coerceIn(-60f, 60f)
                    lx = e.x; ly = e.y
                } else {
                    cam.orbitRotate(e.x - lx, e.y - ly)
                    lx = e.x; ly = e.y
                }
                requestRender()
            }
        }
        return true
    }
}
