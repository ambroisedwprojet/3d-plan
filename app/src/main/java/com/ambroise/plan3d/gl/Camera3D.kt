package com.ambroise.plan3d.gl

import android.opengl.Matrix
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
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

    /** Angle de vue imposé (mode cinéma), 0 = celui du mode. */
    @Volatile var fovOverride = 0f

    fun fov(): Float = if (fovOverride > 0f) fovOverride else if (mode == Mode.WALK) 68f else 50f

    fun copyFrom(o: Camera3D) {
        mode = o.mode; tx = o.tx; tz = o.tz; ty = o.ty; yaw = o.yaw; pitch = o.pitch; dist = o.dist
        ex = o.ex; ez = o.ez; eyeH = o.eyeH; wyaw = o.wyaw; wpitch = o.wpitch; fovOverride = o.fovOverride
    }

    /** Place la caméra en [eye] et la tourne vers [target] (mode visite). */
    fun lookAt(eye: FloatArray, target: FloatArray) {
        mode = Mode.WALK
        ex = eye[0]; eyeH = eye[1]; ez = eye[2]
        val dx = target[0] - eye[0]; val dy = target[1] - eye[1]; val dz = target[2] - eye[2]
        val l = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-5f)
        wpitch = Math.toDegrees(asin((dy / l).toDouble().coerceIn(-1.0, 1.0))).toFloat()
        wyaw = Math.toDegrees(atan2(-dx.toDouble(), -dz.toDouble())).toFloat()
    }

    /** Rayon (origine, direction normalisée) sous le point (sx, sy) d'une vue de w × h pixels. */
    fun ray(sx: Float, sy: Float, w: Int, h: Int): Pair<FloatArray, FloatArray> {
        val view = FloatArray(16)
        val proj = FloatArray(16)
        val vp = FloatArray(16)
        val inv = FloatArray(16)
        view(view)
        proj(proj, w.coerceAtLeast(1).toFloat() / h.coerceAtLeast(1).toFloat())
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
        Matrix.invertM(inv, 0, vp, 0)
        val nx = 2f * sx / w.coerceAtLeast(1) - 1f
        val ny = 1f - 2f * sy / h.coerceAtLeast(1)
        val n = FloatArray(4)
        val f = FloatArray(4)
        Matrix.multiplyMV(n, 0, inv, 0, floatArrayOf(nx, ny, -1f, 1f), 0)
        Matrix.multiplyMV(f, 0, inv, 0, floatArrayOf(nx, ny, 1f, 1f), 0)
        val o = floatArrayOf(n[0] / n[3], n[1] / n[3], n[2] / n[3])
        val e = floatArrayOf(f[0] / f[3], f[1] / f[3], f[2] / f[3])
        val d = floatArrayOf(e[0] - o[0], e[1] - o[1], e[2] - o[2])
        val l = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]).coerceAtLeast(1e-6f)
        return Pair(o, floatArrayOf(d[0] / l, d[1] / l, d[2] / l))
    }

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
