package com.ambroise.plan3d.gl

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class SceneRenderer(private val cam: Camera3D) : GLSurfaceView.Renderer {

    @Volatile var scene: SceneData = SceneData.EMPTY
    @Volatile var width = 1
    @Volatile var height = 1
    @Volatile var captureCallback: ((Bitmap) -> Unit)? = null

    private var program = 0
    private var aPos = 0
    private var aNormal = 0
    private var uMVP = 0
    private var uModel = 0
    private var uColor = 0
    private var uLight = 0
    private var uCam = 0
    private var uHighlight = 0

    private var cubeVbo = 0
    private var meshVbo = 0
    private var meshVersion = -2
    private val meshOffsets = ArrayList<Int>()

    private val view = FloatArray(16)
    private val proj = FloatArray(16)
    private val vp = FloatArray(16)
    private val mvp = FloatArray(16)
    private val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    private val vs = """
        uniform mat4 uMVP;
        uniform mat4 uModel;
        attribute vec3 aPos;
        attribute vec3 aNormal;
        varying vec3 vNormal;
        varying vec3 vWorld;
        void main() {
            vec4 w = uModel * vec4(aPos, 1.0);
            vWorld = w.xyz;
            vNormal = (uModel * vec4(aNormal, 0.0)).xyz;
            gl_Position = uMVP * vec4(aPos, 1.0);
        }
    """.trimIndent()

    private val fs = """
        precision mediump float;
        varying vec3 vNormal;
        varying vec3 vWorld;
        uniform vec4 uColor;
        uniform vec3 uLight;
        uniform vec3 uCam;
        uniform float uHighlight;
        void main() {
            vec3 n = normalize(vNormal);
            vec3 v = normalize(uCam - vWorld);
            if (dot(n, v) < 0.0) n = -n;
            float diff = max(dot(n, uLight), 0.0);
            float hemi = 0.5 + 0.5 * n.y;
            vec3 base = uColor.rgb;
            vec3 col = base * (0.30 + 0.28 * hemi + 0.52 * diff);
            col += base * 0.10 * max(dot(n, normalize(vec3(-0.5, 0.35, -0.7))), 0.0);
            vec3 h = normalize(uLight + v);
            col += vec3(0.06) * pow(max(dot(n, h), 0.0), 24.0);
            col = mix(col, vec3(0.12, 0.55, 0.62), uHighlight * 0.38);
            gl_FragColor = vec4(col, uColor.a);
        }
    """.trimIndent()

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        program = GlUtil.program(vs, fs)
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aNormal = GLES20.glGetAttribLocation(program, "aNormal")
        uMVP = GLES20.glGetUniformLocation(program, "uMVP")
        uModel = GLES20.glGetUniformLocation(program, "uModel")
        uColor = GLES20.glGetUniformLocation(program, "uColor")
        uLight = GLES20.glGetUniformLocation(program, "uLight")
        uCam = GLES20.glGetUniformLocation(program, "uCam")
        uHighlight = GLES20.glGetUniformLocation(program, "uHighlight")

        val ids = IntArray(2)
        GLES20.glGenBuffers(2, ids, 0)
        cubeVbo = ids[0]
        meshVbo = ids[1]
        val cube = GlUtil.floatBuffer(CUBE)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, cubeVbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, CUBE.size * 4, cube, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        meshVersion = -2
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        GLES20.glViewport(0, 0, w, h)
        width = maxOf(1, w)
        height = maxOf(1, h)
    }

    private fun uploadMeshes(s: SceneData) {
        meshOffsets.clear()
        var total = 0
        for (m in s.meshes) total += m.data.size
        if (total == 0) {
            meshVersion = s.version
            return
        }
        val all = FloatArray(total)
        var off = 0
        for (m in s.meshes) {
            meshOffsets.add(off / 6)
            System.arraycopy(m.data, 0, all, off, m.data.size)
            off += m.data.size
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, meshVbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, total * 4, GlUtil.floatBuffer(all), GLES20.GL_DYNAMIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        meshVersion = s.version
    }

    private fun bindVbo(vbo: Int) {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 24, 0)
        GLES20.glEnableVertexAttribArray(aNormal)
        GLES20.glVertexAttribPointer(aNormal, 3, GLES20.GL_FLOAT, false, 24, 12)
    }

    private fun setColor(c: Int, alpha: Float) {
        GLES20.glUniform4f(uColor, GlUtil.r(c), GlUtil.g(c), GlUtil.b(c), alpha)
    }

    override fun onDrawFrame(gl: GL10?) {
        val s = scene
        GLES20.glClearColor(0.93f, 0.92f, 0.90f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)

        cam.view(view)
        cam.proj(proj, width.toFloat() / height.toFloat())
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
        val eye = cam.eye()

        GLES20.glUseProgram(program)
        val l = floatArrayOf(0.45f, 0.8f, 0.35f)
        val ln = Math.sqrt((l[0] * l[0] + l[1] * l[1] + l[2] * l[2]).toDouble()).toFloat()
        GLES20.glUniform3f(uLight, l[0] / ln, l[1] / ln, l[2] / ln)
        GLES20.glUniform3f(uCam, eye[0], eye[1], eye[2])

        if (s.version != meshVersion) uploadMeshes(s)

        // Sols / plafonds
        if (s.meshes.isNotEmpty() && meshOffsets.size == s.meshes.size) {
            bindVbo(meshVbo)
            GLES20.glUniformMatrix4fv(uMVP, 1, false, vp, 0)
            GLES20.glUniformMatrix4fv(uModel, 1, false, identity, 0)
            GLES20.glUniform1f(uHighlight, 0f)
            for (i in s.meshes.indices) {
                val m = s.meshes[i]
                setColor(m.color, 1f)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, meshOffsets[i], m.vertexCount)
            }
        }

        // Boîtes opaques puis transparentes
        bindVbo(cubeVbo)
        for (pass in 0..1) {
            if (pass == 1) {
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                GLES20.glDepthMask(false)
            }
            for (bx in s.boxes) {
                val transparent = bx.alpha < 0.99f
                if (transparent != (pass == 1)) continue
                Matrix.multiplyMM(mvp, 0, vp, 0, bx.model, 0)
                GLES20.glUniformMatrix4fv(uMVP, 1, false, mvp, 0)
                GLES20.glUniformMatrix4fv(uModel, 1, false, bx.model, 0)
                GLES20.glUniform1f(uHighlight, if (bx.highlight) 1f else 0f)
                setColor(bx.color, bx.alpha)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 36)
            }
        }
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

        val cb = captureCallback
        if (cb != null) {
            captureCallback = null
            cb(readPixels())
        }
    }

    private fun readPixels(): Bitmap {
        val w = width
        val h = height
        val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
        val raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        buf.position(0)
        raw.copyPixelsFromBuffer(buf)
        val m = android.graphics.Matrix()
        m.preScale(1f, -1f)
        val flipped = Bitmap.createBitmap(raw, 0, 0, w, h, m, false)
        raw.recycle()
        return flipped
    }

    companion object {
        /** Cube unité centré (position + normale), 36 sommets. */
        val CUBE: FloatArray = run {
            val faces = arrayOf(
                floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 0f, -1f),
                floatArrayOf(1f, 0f, 0f), floatArrayOf(-1f, 0f, 0f),
                floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, -1f, 0f)
            )
            val out = ArrayList<Float>()
            for (n in faces) {
                // deux axes tangents
                val u = if (n[1] != 0f) floatArrayOf(1f, 0f, 0f) else floatArrayOf(0f, 1f, 0f)
                val v = floatArrayOf(
                    n[1] * u[2] - n[2] * u[1],
                    n[2] * u[0] - n[0] * u[2],
                    n[0] * u[1] - n[1] * u[0]
                )
                val corners = arrayOf(
                    floatArrayOf(-1f, -1f), floatArrayOf(1f, -1f), floatArrayOf(1f, 1f),
                    floatArrayOf(-1f, -1f), floatArrayOf(1f, 1f), floatArrayOf(-1f, 1f)
                )
                for (c in corners) {
                    for (k in 0..2) out.add(0.5f * (n[k] + c[0] * u[k] + c[1] * v[k]))
                    for (k in 0..2) out.add(n[k])
                }
            }
            out.toFloatArray()
        }
    }
}
