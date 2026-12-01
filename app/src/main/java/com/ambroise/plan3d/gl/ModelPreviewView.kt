package com.ambroise.plan3d.gl

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import com.ambroise.plan3d.model3d.MeshData
import kotlin.math.hypot
import kotlin.math.max

/** Aperçu 3D d'un modèle importé : glisser pour tourner, pincer pour zoomer. */
@SuppressLint("ViewConstructor")
class ModelPreviewView(context: Context) : GLSurfaceView(context) {
    private val cam = Camera3D()
    @Volatile private var mesh: MeshData? = null
    private var version = 0
    private val renderer = SceneRenderer(cam, { null }, { mesh })
    private val main = Handler(Looper.getMainLooper())
    private var lx = 0f
    private var ly = 0f
    private var lastDist = 0f

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        cam.yaw = 30f
        cam.pitch = 22f
    }

    /** Affiche le maillage aux dimensions w × h × d (mètres). */
    fun show(m: MeshData, w: Float, h: Float, d: Float) {
        mesh = m
        version++
        val key = "apercu$version"
        val mm = FloatArray(16)
        Matrix.setIdentityM(mm, 0)
        Matrix.scaleM(mm, 0, w, h, d)
        val ground = FloatArray(16)
        Matrix.setIdentityM(ground, 0)
        Matrix.translateM(ground, 0, 0f, -0.01f, 0f)
        val gs = max(w, d) * 1.6f + 0.6f
        Matrix.scaleM(ground, 0, gs, 0.02f, gs)
        renderer.scene = SceneData(
            listOf(Box3(ground, 0xFFE4DFD7.toInt(), 1f, false, shape = com.ambroise.plan3d.model.Part.CYL)),
            emptyList(), version, FloatArray(0), listOf(ModelInst(mm, key, false, w, h, d))
        )
        cam.tx = 0f
        cam.tz = 0f
        cam.ty = h / 2f
        cam.dist = (max(max(w, d), h) * 2.3f + 0.6f).coerceIn(1.2f, 80f)
        requestRender()
    }

    fun capture(onDone: (Bitmap) -> Unit) {
        renderer.captureCallback = { b -> main.post { onDone(b) } }
        requestRender()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lx = e.x; ly = e.y; parent?.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount >= 2) lastDist = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount >= 2) {
                    val dd = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
                    if (lastDist > 0f) cam.zoom(dd / lastDist)
                    lastDist = dd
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
