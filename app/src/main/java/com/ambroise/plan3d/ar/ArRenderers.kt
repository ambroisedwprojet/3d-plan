package com.ambroise.plan3d.ar

import android.opengl.GLES11Ext
import android.opengl.GLES20
import com.ambroise.plan3d.gl.GlUtil
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import java.nio.FloatBuffer
import kotlin.math.sqrt

/** Affiche l'image de la caméra en fond (texture externe OES fournie à ARCore). */
class BackgroundRenderer {
    var textureId = -1
        private set

    private var program = 0
    private var aPos = 0
    private var aTex = 0
    private var uTex = 0

    private val quadNdc: FloatBuffer = GlUtil.floatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private val quadTex: FloatBuffer = GlUtil.floatBuffer(8)

    private val vs = """
        attribute vec2 aPos;
        attribute vec2 aTex;
        varying vec2 vTex;
        void main() {
            gl_Position = vec4(aPos, 0.0, 1.0);
            vTex = aTex;
        }
    """.trimIndent()

    private val fs = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        varying vec2 vTex;
        uniform samplerExternalOES uTex;
        void main() {
            gl_FragColor = texture2D(uTex, vTex);
        }
    """.trimIndent()

    fun create() {
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        textureId = t[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        program = GlUtil.program(vs, fs)
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aTex = GLES20.glGetAttribLocation(program, "aTex")
        uTex = GLES20.glGetUniformLocation(program, "uTex")
    }

    private val loupeNdc: FloatBuffer = GlUtil.floatBuffer(8)
    private val loupeSrc: FloatBuffer = GlUtil.floatBuffer(8)
    private val loupeTex: FloatBuffer = GlUtil.floatBuffer(8)

    /**
     * Loupe : agrandit la zone autour du centre de l'écran (demi-taille halfW × halfH en coordonnées NDC)
     * et la dessine dans le rectangle (x0, y0) – (x1, y1), y0 étant le bas.
     */
    fun drawLoupe(frame: Frame, x0: Float, y0: Float, x1: Float, y1: Float, halfW: Float, halfH: Float) {
        if (frame.timestamp == 0L) return
        loupeSrc.position(0)
        loupeSrc.put(floatArrayOf(-halfW, -halfH, halfW, -halfH, -halfW, halfH, halfW, halfH))
        loupeSrc.position(0)
        loupeTex.position(0)
        frame.transformCoordinates2d(
            Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, loupeSrc,
            Coordinates2d.TEXTURE_NORMALIZED, loupeTex
        )
        loupeNdc.position(0)
        loupeNdc.put(floatArrayOf(x0, y0, x1, y0, x0, y1, x1, y1))
        loupeNdc.position(0)
        loupeTex.position(0)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glUseProgram(program)
        GLES20.glUniform1i(uTex, 0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, loupeNdc)
        GLES20.glEnableVertexAttribArray(aTex)
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, loupeTex)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aTex)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }

    fun draw(frame: Frame) {
        if (frame.hasDisplayGeometryChanged()) {
            quadNdc.position(0)
            quadTex.position(0)
            frame.transformCoordinates2d(
                Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, quadNdc,
                Coordinates2d.TEXTURE_NORMALIZED, quadTex
            )
        }
        if (frame.timestamp == 0L) return
        quadNdc.position(0)
        quadTex.position(0)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glUseProgram(program)
        GLES20.glUniform1i(uTex, 0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quadNdc)
        GLES20.glEnableVertexAttribArray(aTex)
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, quadTex)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aTex)
        GLES20.glDepthMask(true)
    }
}

/** Points, traits et surfaces dessinés par-dessus l'image caméra. */
class OverlayRenderer {
    private var program = 0
    private var aPos = 0
    private var uMVP = 0
    private var uColor = 0
    private var uPointSize = 0
    private var uRound = 0

    private val vs = """
        uniform mat4 uMVP;
        uniform float uPointSize;
        attribute vec3 aPos;
        void main() {
            gl_Position = uMVP * vec4(aPos, 1.0);
            gl_PointSize = uPointSize;
        }
    """.trimIndent()

    private val fs = """
        precision mediump float;
        uniform vec4 uColor;
        uniform float uRound;
        void main() {
            if (uRound > 0.5) {
                vec2 c = gl_PointCoord - vec2(0.5);
                if (dot(c, c) > 0.25) discard;
            }
            gl_FragColor = uColor;
        }
    """.trimIndent()

    fun create() {
        program = GlUtil.program(vs, fs)
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        uMVP = GLES20.glGetUniformLocation(program, "uMVP")
        uColor = GLES20.glGetUniformLocation(program, "uColor")
        uPointSize = GLES20.glGetUniformLocation(program, "uPointSize")
        uRound = GLES20.glGetUniformLocation(program, "uRound")
    }

    private fun begin(vp: FloatArray, color: Int, alpha: Float) {
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(uMVP, 1, false, vp, 0)
        GLES20.glUniform4f(uColor, GlUtil.r(color), GlUtil.g(color), GlUtil.b(color), alpha)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    }

    private fun drawArray(data: FloatArray, mode: Int) {
        if (data.isEmpty()) return
        val buf = GlUtil.floatBuffer(data)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, buf)
        GLES20.glDrawArrays(mode, 0, data.size / 3)
        GLES20.glDisableVertexAttribArray(aPos)
    }

    fun points(vp: FloatArray, pts: FloatArray, color: Int, sizePx: Float) {
        begin(vp, color, 1f)
        GLES20.glUniform1f(uPointSize, sizePx)
        GLES20.glUniform1f(uRound, 1f)
        drawArray(pts, GLES20.GL_POINTS)
    }

    fun triangles(vp: FloatArray, tris: FloatArray, color: Int, alpha: Float) {
        begin(vp, color, alpha)
        GLES20.glUniform1f(uPointSize, 1f)
        GLES20.glUniform1f(uRound, 0f)
        drawArray(tris, GLES20.GL_TRIANGLES)
    }

    /** Traits épais (rubans tournés vers la caméra). segs = [x0,y0,z0,x1,y1,z1, ...] */
    fun segments(vp: FloatArray, segs: FloatArray, cam: FloatArray, width: Float, color: Int) {
        val out = ArrayList<Float>()
        var i = 0
        while (i + 5 < segs.size) {
            val ax = segs[i]; val ay = segs[i + 1]; val az = segs[i + 2]
            val bx = segs[i + 3]; val by = segs[i + 4]; val bz = segs[i + 5]
            val dx = bx - ax; val dy = by - ay; val dz = bz - az
            val mx = (ax + bx) / 2f - cam[0]; val my = (ay + by) / 2f - cam[1]; val mz = (az + bz) / 2f - cam[2]
            var sx = dy * mz - dz * my
            var sy = dz * mx - dx * mz
            var sz = dx * my - dy * mx
            val l = sqrt(sx * sx + sy * sy + sz * sz)
            if (l > 1e-6f) {
                sx = sx / l * width / 2f; sy = sy / l * width / 2f; sz = sz / l * width / 2f
                val q = floatArrayOf(
                    ax - sx, ay - sy, az - sz, ax + sx, ay + sy, az + sz, bx + sx, by + sy, bz + sz,
                    ax - sx, ay - sy, az - sz, bx + sx, by + sy, bz + sz, bx - sx, by - sy, bz - sz
                )
                for (v in q) out.add(v)
            }
            i += 6
        }
        triangles(vp, out.toFloatArray(), color, 1f)
    }

    fun end() {
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }
}
