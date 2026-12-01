package com.ambroise.plan3d.gl

import android.opengl.Matrix
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Caméra : orbite autour de la pièce, vue de dessus, ou visite à hauteur d'yeux. */
class Camera3D {
    enum class Mode { ORBIT, TOP, WALK }

    @Volatile var mode = Mode.ORBIT

    // Orbite / dessus
    @Volatile var tx = 0f
    @Volatile var tz = 0f
    @Volatile var yaw = 35f
    @Volatile var pitch = 52f
    @Volatile var dist = 9f
    /** Hauteur du point visé en orbite. */
    @Volatile var ty = 0.6f

    // Visite
    @Volatile var ex = 0f
    @Volatile var ez = 0f
    @Volatile var eyeH = 1.6f
    @Volatile var wyaw = 0f
    @Volatile var wpitch = -5f

    private fun rad(d: Float) = Math.toRadians(d.toDouble()).toFloat()

    fun fov(): Float = if (mode == Mode.WALK) 68f else 50f

    fun eye(): FloatArray = when (mode) {
        Mode.ORBIT -> {
            val p = rad(pitch)
            val y = rad(yaw)
            floatArrayOf(tx + dist * cos(p) * sin(y), dist * sin(p), tz + dist * cos(p) * cos(y))
        }
        Mode.TOP -> floatArrayOf(tx, dist * 1.15f, tz)
        Mode.WALK -> floatArrayOf(ex, eyeH, ez)
    }

    fun walkDir(): FloatArray {
        val y = rad(wyaw)
        val p = rad(wpitch)
        return floatArrayOf(-sin(y) * cos(p), sin(p), -cos(y) * cos(p))
    }

    fun view(m: FloatArray) {
        val e = eye()
        when (mode) {
            Mode.ORBIT -> Matrix.setLookAtM(m, 0, e[0], e[1], e[2], tx, ty, tz, 0f, 1f, 0f)
            Mode.TOP -> Matrix.setLookAtM(m, 0, e[0], e[1], e[2], tx, 0f, tz, 0f, 0f, -1f)
            Mode.WALK -> {
                val d = walkDir()
                Matrix.setLookAtM(m, 0, e[0], e[1], e[2], e[0] + d[0], e[1] + d[1], e[2] + d[2], 0f, 1f, 0f)
            }
        }
    }

    fun proj(m: FloatArray, aspect: Float) {
        Matrix.perspectiveM(m, 0, fov(), aspect, 0.05f, 300f)
    }

    /** Taille d'un pixel au sol en vue de dessus. */
    fun topMetersPerPixel(heightPx: Int): Float {
        val h = dist * 1.15f
        return (2f * h * tan(rad(fov() / 2f))) / heightPx.coerceAtLeast(1)
    }

    fun orbitRotate(dx: Float, dy: Float) {
        yaw -= dx * 0.3f
        pitch = (pitch + dy * 0.3f).coerceIn(5f, 89f)
    }

    fun orbitPan(dx: Float, dy: Float) {
        val k = dist * 0.0016f
        val y = rad(yaw)
        val rightX = cos(y)
        val rightZ = -sin(y)
        val fwdX = -sin(y)
        val fwdZ = -cos(y)
        tx += -rightX * dx * k + fwdX * dy * k
        tz += -rightZ * dx * k + fwdZ * dy * k
    }

    fun zoom(factor: Float) {
        dist = (dist / factor).coerceIn(1.2f, 80f)
    }

    fun walkLook(dx: Float, dy: Float) {
        wyaw += dx * 0.18f
        wpitch = (wpitch + dy * 0.18f).coerceIn(-70f, 70f)
    }

    fun walkMove(forward: Float, strafe: Float) {
        val y = rad(wyaw)
        ex += -sin(y) * forward + cos(y) * strafe
        ez += -cos(y) * forward - sin(y) * strafe
    }
}
