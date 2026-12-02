package com.ambroise.plan3d.gl

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.util.Log
import com.ambroise.plan3d.model.Part
import com.ambroise.plan3d.model3d.MeshBatch3
import com.ambroise.plan3d.model3d.MeshData
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Rendu 3D : cubes et cylindres colorés ou avec matière, sols, ombres portées au sol (jour)
 * et éclairage par les lampes de la pièce (nuit).
 */
class SceneRenderer(
    private val cam: Camera3D,
    private val textureLoader: (String) -> Bitmap?,
    private val meshLoader: (String) -> MeshData? = { null }
) : GLSurfaceView.Renderer {

    /** Maillage importé chargé sur la carte graphique. */
    private class GpuModel(
        val vbo: Int, val colors: IntArray, val first: IntArray, val count: IntArray,
        /** Partie colorée sommet par sommet (modèles faits d'après une photo). */
        val cvbo: Int, val cfirst: IntArray, val ccount: IntArray
    )
    private val gpuModels = HashMap<String, GpuModel?>()
    private var uNormalScale = 0

    /** Fond transparent (aperçu) au lieu du gris clair. */
    @Volatile var clearColor: FloatArray? = null

    @Volatile var scene: SceneData = SceneData.EMPTY
    @Volatile var width = 1
    @Volatile var height = 1
    @Volatile var captureCallback: ((Bitmap) -> Unit)? = null

    /** Vue de nuit : seules les lampes éclairent. */
    @Volatile var night = false

    /** Direction vers le soleil (normalisée à l'usage) ; y > 0. */
    @Volatile var sunDir = floatArrayOf(0.35f, 1f, 0.25f)

    /** Ombres portées au sol. */
    @Volatile var shadows = true

    private var program = 0
    private var aPos = 0
    private var aNormal = 0
    private var aColor = -1
    private var uVCol = 0
    private var uMVP = 0
    private var uModel = 0
    private var uColor = 0
    private var uLight = 0
    private var uCam = 0
    private var uHighlight = 0
    private var uSize = 0
    private var uTexOff = 0
    private var uTex = 0
    private var uTexOn = 0
    private var uTexTint = 0
    private var uTexScale = 0
    private var uNight = 0
    private var uEmissive = 0
    private var uShadow = 0
    private var uLights = 0
    private var uLightCount = 0
    private var uLightCols = 0

    private var cubeVbo = 0
    private var cylVbo = 0
    private var meshVbo = 0
    private var meshVersion = -2
    private val meshOffsets = ArrayList<Int>()
    private var hasStencil = false

    private val textures = HashMap<String, Int>()

    private val view = FloatArray(16)
    private val proj = FloatArray(16)
    private val vp = FloatArray(16)
    private val mvp = FloatArray(16)
    private val shadowM = FloatArray(16)
    private val tmp = FloatArray(16)
    private val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    private val vs = """
        uniform mat4 uMVP;
        uniform mat4 uModel;
        uniform vec3 uSize;
        uniform vec3 uTexOff;
        uniform vec3 uNormalScale;
        attribute vec3 aPos;
        attribute vec3 aNormal;
        attribute vec3 aColor;
        varying vec3 vCol;
        varying vec3 vNormal;
        varying vec3 vWorld;
        varying vec3 vObj;
        varying vec3 vObjN;
        void main() {
            vec4 w = uModel * vec4(aPos, 1.0);
            vWorld = w.xyz;
            vNormal = (uModel * vec4(aNormal * uNormalScale, 0.0)).xyz;
            vObj = aPos * uSize + uTexOff;
            vObjN = aNormal;
            vCol = aColor;
            gl_Position = uMVP * vec4(aPos, 1.0);
        }
    """.trimIndent()

    private val fs = """
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif
        varying vec3 vNormal;
        varying vec3 vWorld;
        varying vec3 vObj;
        varying vec3 vObjN;
        varying vec3 vCol;
        uniform float uVCol;
        uniform vec4 uColor;
        uniform vec3 uLight;
        uniform vec3 uCam;
        uniform float uHighlight;
        uniform sampler2D uTex;
        uniform float uTexOn;
        uniform float uTexTint;
        uniform float uTexScale;
        uniform float uNight;
        uniform float uEmissive;
        uniform float uShadow;
        uniform vec3 uLights[8];
        uniform vec3 uLightCols[8];
        uniform int uLightCount;
        void main() {
            if (uShadow > 0.5) {
                gl_FragColor = vec4(0.0, 0.0, 0.0, uColor.a);
                return;
            }
            vec3 base = uVCol > 0.5 ? vCol : uColor.rgb;
            if (uTexOn > 0.5) {
                vec3 an = abs(vObjN);
                vec2 uv;
                if (an.y >= an.x && an.y >= an.z) uv = vObj.xz;
                else if (an.x >= an.z) uv = vec2(vObj.z, -vObj.y);
                else uv = vec2(vObj.x, -vObj.y);
                vec3 t = texture2D(uTex, uv / uTexScale).rgb;
                base = uTexTint > 0.5 ? min(uColor.rgb * t * 1.22, vec3(1.0)) : t;
            }
            vec3 n = normalize(vNormal);
            vec3 v = normalize(uCam - vWorld);
            if (dot(n, v) < 0.0) n = -n;
            float hemi = 0.5 + 0.5 * n.y;
            vec3 col;
            if (uNight < 0.5) {
                float diff = max(dot(n, uLight), 0.0);
                col = base * (0.30 + 0.28 * hemi + 0.52 * diff);
                col += base * 0.10 * max(dot(n, normalize(vec3(-0.5, 0.35, -0.7))), 0.0);
                vec3 h = normalize(uLight + v);
                col += vec3(0.06) * pow(max(dot(n, h), 0.0), 24.0);
            } else {
                vec3 acc = vec3(0.07, 0.08, 0.13) * (0.55 + 0.45 * hemi);
                for (int i = 0; i < 8; i++) {
                    if (i >= uLightCount) break;
                    vec3 d = uLights[i] - vWorld;
                    float d2 = dot(d, d);
                    vec3 l = d * inversesqrt(max(d2, 0.0001));
                    float nd = max(dot(n, l), 0.0) * 0.8 + 0.2;
                    acc += uLightCols[i] * nd * 1.7 / (1.0 + d2 * 0.85);
                }
                col = base * acc;
                if (uEmissive > 0.5) col = mix(base, vec3(1.0, 0.92, 0.72), 0.65) * 1.15;
            }
            col = mix(col, vec3(0.12, 0.55, 0.62), uHighlight * 0.38);
            gl_FragColor = vec4(col, uColor.a);
        }
    """.trimIndent()

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        program = GlUtil.program(vs, fs)
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aNormal = GLES20.glGetAttribLocation(program, "aNormal")
        aColor = GLES20.glGetAttribLocation(program, "aColor")
        uVCol = GLES20.glGetUniformLocation(program, "uVCol")
        uMVP = GLES20.glGetUniformLocation(program, "uMVP")
        uModel = GLES20.glGetUniformLocation(program, "uModel")
        uColor = GLES20.glGetUniformLocation(program, "uColor")
        uLight = GLES20.glGetUniformLocation(program, "uLight")
        uCam = GLES20.glGetUniformLocation(program, "uCam")
        uHighlight = GLES20.glGetUniformLocation(program, "uHighlight")
        uSize = GLES20.glGetUniformLocation(program, "uSize")
        uTexOff = GLES20.glGetUniformLocation(program, "uTexOff")
        uTex = GLES20.glGetUniformLocation(program, "uTex")
        uTexOn = GLES20.glGetUniformLocation(program, "uTexOn")
        uTexTint = GLES20.glGetUniformLocation(program, "uTexTint")
        uTexScale = GLES20.glGetUniformLocation(program, "uTexScale")
        uNight = GLES20.glGetUniformLocation(program, "uNight")
        uEmissive = GLES20.glGetUniformLocation(program, "uEmissive")
        uShadow = GLES20.glGetUniformLocation(program, "uShadow")
        uLights = GLES20.glGetUniformLocation(program, "uLights")
        uLightCount = GLES20.glGetUniformLocation(program, "uLightCount")
        uLightCols = GLES20.glGetUniformLocation(program, "uLightCols")
        uNormalScale = GLES20.glGetUniformLocation(program, "uNormalScale")
        gpuModels.clear()

        val ids = IntArray(3)
        GLES20.glGenBuffers(3, ids, 0)
        cubeVbo = ids[0]
        meshVbo = ids[1]
        cylVbo = ids[2]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, cubeVbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, CUBE.size * 4, GlUtil.floatBuffer(CUBE), GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, cylVbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, CYL.size * 4, GlUtil.floatBuffer(CYL), GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        meshVersion = -2
        textures.clear()
        val bits = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_STENCIL_BITS, bits, 0)
        hasStencil = bits[0] > 0
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        GLES20.glViewport(0, 0, w, h)
        width = maxOf(1, w)
        height = maxOf(1, h)
    }

    /** Texture OpenGL d'une matière, chargée à la première utilisation (0 si indisponible). */
    private fun texture(key: String): Int {
        textures[key]?.let { return it }
        var id = 0
        try {
            val bmp = textureLoader(key)
            if (bmp != null) {
                val ids = IntArray(1)
                GLES20.glGenTextures(1, ids, 0)
                id = ids[0]
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
                GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
                bmp.recycle()
            }
        } catch (t: Throwable) {
            Log.w("Plan3D", "matière $key", t)
            id = 0
        }
        textures[key] = id
        return id
    }

    /** Charge un modèle importé sur la carte graphique à sa première apparition. */
    private fun gpu(key: String): GpuModel? {
        if (gpuModels.containsKey(key)) return gpuModels[key]
        var g: GpuModel? = null
        try {
            val m = meshLoader(key)
            if (m != null && m.batches.isNotEmpty()) {
                val plain = m.batches.filter { it.stride == 6 }
                val vcol = m.batches.filter { it.stride == 9 }
                fun upload(list: List<MeshBatch3>, stride: Int, first: IntArray, count: IntArray): Int {
                    if (list.isEmpty()) return 0
                    var total = 0
                    for (b in list) total += b.data.size
                    val all = FloatArray(total)
                    var off = 0
                    list.forEachIndexed { i, b ->
                        System.arraycopy(b.data, 0, all, off, b.data.size)
                        first[i] = off / stride
                        count[i] = b.data.size / stride
                        off += b.data.size
                    }
                    val ids = IntArray(1)
                    GLES20.glGenBuffers(1, ids, 0)
                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
                    GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, total * 4, GlUtil.floatBuffer(all), GLES20.GL_STATIC_DRAW)
                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
                    return ids[0]
                }
                val first = IntArray(plain.size)
                val count = IntArray(plain.size)
                val cfirst = IntArray(vcol.size)
                val ccount = IntArray(vcol.size)
                val vbo = upload(plain, 6, first, count)
                val cvbo = upload(vcol, 9, cfirst, ccount)
                g = GpuModel(vbo, IntArray(plain.size) { plain[it].color }, first, count, cvbo, cfirst, ccount)
            }
        } catch (t: Throwable) {
            Log.w("Plan3D", "modèle $key", t)
        }
        gpuModels[key] = g
        return g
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
        if (aColor >= 0) {
            GLES20.glDisableVertexAttribArray(aColor)
            GLES20.glVertexAttrib3f(aColor, 1f, 1f, 1f)
        }
    }

    /** Sommets avec couleur (position, normale, couleur). */
    private fun bindVboColored(vbo: Int) {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 36, 0)
        GLES20.glEnableVertexAttribArray(aNormal)
        GLES20.glVertexAttribPointer(aNormal, 3, GLES20.GL_FLOAT, false, 36, 12)
        if (aColor >= 0) {
            GLES20.glEnableVertexAttribArray(aColor)
            GLES20.glVertexAttribPointer(aColor, 3, GLES20.GL_FLOAT, false, 36, 24)
        }
    }

    private fun setColor(c: Int, alpha: Float) {
        GLES20.glUniform4f(uColor, GlUtil.r(c), GlUtil.g(c), GlUtil.b(c), alpha)
    }

    private fun setTexture(key: String?, scale: Float, size: FloatArray?, off: FloatArray?) {
        val id = if (key != null) texture(key) else 0
        if (id == 0) {
            GLES20.glUniform1f(uTexOn, 0f)
            GLES20.glUniform3f(uSize, 1f, 1f, 1f)
            GLES20.glUniform3f(uTexOff, 0f, 0f, 0f)
            return
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        GLES20.glUniform1i(uTex, 0)
        GLES20.glUniform1f(uTexOn, 1f)
        GLES20.glUniform1f(uTexTint, if (TextureLib.isTinted(key)) 1f else 0f)
        GLES20.glUniform1f(uTexScale, max(0.02f, scale))
        if (size != null) GLES20.glUniform3f(uSize, size[0], size[1], size[2]) else GLES20.glUniform3f(uSize, 1f, 1f, 1f)
        if (off != null) GLES20.glUniform3f(uTexOff, off[0], off[1], off[2]) else GLES20.glUniform3f(uTexOff, 0f, 0f, 0f)
    }

    private fun drawShape(bx: Box3) {
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, if (bx.shape == Part.CYL) CYL_VERTS else 36)
    }

    override fun onDrawFrame(gl: GL10?) {
        val s = scene
        val isNight = night
        val cc = clearColor
        if (cc != null) GLES20.glClearColor(cc[0], cc[1], cc[2], cc[3])
        else if (isNight) GLES20.glClearColor(0.06f, 0.07f, 0.11f, 1f) else GLES20.glClearColor(0.93f, 0.92f, 0.90f, 1f)
        GLES20.glClearStencil(0)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT or GLES20.GL_STENCIL_BUFFER_BIT)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)

        cam.view(view)
        cam.proj(proj, width.toFloat() / height.toFloat())
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
        val eye = cam.eye()

        GLES20.glUseProgram(program)
        val sd = sunDir
        val l = floatArrayOf(sd[0], max(0.05f, sd[1]), sd[2])
        val ln = sqrt(l[0] * l[0] + l[1] * l[1] + l[2] * l[2])
        l[0] /= ln; l[1] /= ln; l[2] /= ln
        GLES20.glUniform3f(uLight, l[0], l[1], l[2])
        GLES20.glUniform3f(uCam, eye[0], eye[1], eye[2])
        GLES20.glUniform1f(uNight, if (isNight) 1f else 0f)
        GLES20.glUniform1f(uShadow, 0f)
        GLES20.glUniform1f(uEmissive, 0f)
        GLES20.glUniform1f(uVCol, 0f)
        GLES20.glUniform3f(uNormalScale, 1f, 1f, 1f)
        val nl = minOf(8, s.lights.size / 3)
        GLES20.glUniform1i(uLightCount, nl)
        if (nl > 0) {
            GLES20.glUniform3fv(uLights, nl, s.lights, 0)
            val cols = FloatArray(nl * 3) { i -> if (i < s.lightColors.size) s.lightColors[i] else floatArrayOf(1f, 0.8f, 0.55f)[i % 3] }
            GLES20.glUniform3fv(uLightCols, nl, cols, 0)
        }

        if (s.version != meshVersion) uploadMeshes(s)

        // Sols / plafonds
        if (s.meshes.isNotEmpty() && meshOffsets.size == s.meshes.size) {
            GLES20.glUniformMatrix4fv(uMVP, 1, false, vp, 0)
            GLES20.glUniformMatrix4fv(uModel, 1, false, identity, 0)
            GLES20.glUniform1f(uHighlight, 0f)
            for (i in s.meshes.indices) {
                val m = s.meshes[i]
                if (m.alpha < 0.99f) continue
                setTexture(m.tex, m.texScale, null, null)
                bindVbo(meshVbo)
                setColor(m.color, 1f)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, meshOffsets[i], m.vertexCount)
            }
        }

        // Formes opaques
        var bound = -1
        for (bx in s.boxes) {
            if (bx.alpha < 0.99f) continue
            setTexture(bx.tex, bx.texScale, bx.size, bx.texOff)
            val vbo = if (bx.shape == Part.CYL) cylVbo else cubeVbo
            if (vbo != bound) { bindVbo(vbo); bound = vbo }
            Matrix.multiplyMM(mvp, 0, vp, 0, bx.model, 0)
            GLES20.glUniformMatrix4fv(uMVP, 1, false, mvp, 0)
            GLES20.glUniformMatrix4fv(uModel, 1, false, bx.model, 0)
            GLES20.glUniform1f(uHighlight, if (bx.highlight) 1f else 0f)
            GLES20.glUniform1f(uEmissive, if (bx.emissive) 1f else 0f)
            setColor(bx.color, bx.alpha)
            drawShape(bx)
        }
        GLES20.glUniform1f(uEmissive, 0f)
        setTexture(null, 1f, null, null)

        // Modèles 3D importés
        for (mi in s.models) {
            val g = gpu(mi.key) ?: continue
            Matrix.multiplyMM(mvp, 0, vp, 0, mi.model, 0)
            GLES20.glUniformMatrix4fv(uMVP, 1, false, mvp, 0)
            GLES20.glUniformMatrix4fv(uModel, 1, false, mi.model, 0)
            GLES20.glUniform1f(uHighlight, if (mi.highlight) 1f else 0f)
            GLES20.glUniform3f(uNormalScale, 1f / (mi.w * mi.w), 1f / (mi.h * mi.h), 1f / (mi.d * mi.d))
            if (g.colors.isNotEmpty()) {
                bindVbo(g.vbo)
                for (k in g.colors.indices) {
                    setColor(g.colors[k], 1f)
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLES, g.first[k], g.count[k])
                }
            }
            if (g.cfirst.isNotEmpty()) {
                bindVboColored(g.cvbo)
                GLES20.glUniform1f(uVCol, 1f)
                setColor(0xFFFFFFFF.toInt(), 1f)
                for (k in g.cfirst.indices) GLES20.glDrawArrays(GLES20.GL_TRIANGLES, g.cfirst[k], g.ccount[k])
                GLES20.glUniform1f(uVCol, 0f)
                if (aColor >= 0) GLES20.glDisableVertexAttribArray(aColor)
            }
            bound = -1
        }
        GLES20.glUniform3f(uNormalScale, 1f, 1f, 1f)
        bound = -1

        // Ombres portées au sol (de jour) : projection des meubles sur le plan y ≈ 0
        if (!isNight && shadows) {
            val y0 = 0.006f
            Matrix.setIdentityM(shadowM, 0)
            shadowM[4] = -l[0] / l[1]
            shadowM[5] = 0f
            shadowM[6] = -l[2] / l[1]
            shadowM[12] = l[0] / l[1] * y0
            shadowM[13] = y0
            shadowM[14] = l[2] / l[1] * y0
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glDepthMask(false)
            GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL)
            GLES20.glPolygonOffset(-1f, -4f)
            if (hasStencil) {
                GLES20.glEnable(GLES20.GL_STENCIL_TEST)
                GLES20.glStencilFunc(GLES20.GL_EQUAL, 0, 0xFF)
                GLES20.glStencilOp(GLES20.GL_KEEP, GLES20.GL_KEEP, GLES20.GL_INCR)
            }
            GLES20.glUniform1f(uShadow, 1f)
            GLES20.glUniform1f(uHighlight, 0f)
            GLES20.glUniform4f(uColor, 0f, 0f, 0f, if (hasStencil) 0.2f else 0.07f)
            bound = -1
            for (bx in s.boxes) {
                if (!bx.shadow) continue
                val vbo = if (bx.shape == Part.CYL) cylVbo else cubeVbo
                if (vbo != bound) { bindVbo(vbo); bound = vbo }
                Matrix.multiplyMM(tmp, 0, shadowM, 0, bx.model, 0)
                Matrix.multiplyMM(mvp, 0, vp, 0, tmp, 0)
                GLES20.glUniformMatrix4fv(uMVP, 1, false, mvp, 0)
                GLES20.glUniformMatrix4fv(uModel, 1, false, tmp, 0)
                drawShape(bx)
            }
            for (mi in s.models) {
                val g = gpu(mi.key) ?: continue
                Matrix.multiplyMM(tmp, 0, shadowM, 0, mi.model, 0)
                Matrix.multiplyMM(mvp, 0, vp, 0, tmp, 0)
                GLES20.glUniformMatrix4fv(uMVP, 1, false, mvp, 0)
                GLES20.glUniformMatrix4fv(uModel, 1, false, tmp, 0)
                if (g.colors.isNotEmpty()) {
                    bindVbo(g.vbo)
                    for (k in g.colors.indices) GLES20.glDrawArrays(GLES20.GL_TRIANGLES, g.first[k], g.count[k])
                }
                if (g.cfirst.isNotEmpty()) {
                    bindVboColored(g.cvbo)
                    for (k in g.cfirst.indices) GLES20.glDrawArrays(GLES20.GL_TRIANGLES, g.cfirst[k], g.ccount[k])
                    if (aColor >= 0) GLES20.glDisableVertexAttribArray(aColor)
                }
            }
            bound = -1
            GLES20.glUniform1f(uShadow, 0f)
            if (hasStencil) GLES20.glDisable(GLES20.GL_STENCIL_TEST)
            GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL)
            GLES20.glDepthMask(true)
            GLES20.glDisable(GLES20.GL_BLEND)
        }

        // Formes transparentes (vitres, verre, eau)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDepthMask(false)
        if (s.meshes.isNotEmpty() && meshOffsets.size == s.meshes.size) {
            GLES20.glUniformMatrix4fv(uMVP, 1, false, vp, 0)
            GLES20.glUniformMatrix4fv(uModel, 1, false, identity, 0)
            GLES20.glUniform1f(uHighlight, 0f)
            for (i in s.meshes.indices) {
                val m = s.meshes[i]
                if (m.alpha >= 0.99f) continue
                setTexture(m.tex, m.texScale, null, null)
                bindVbo(meshVbo)
                setColor(m.color, m.alpha)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, meshOffsets[i], m.vertexCount)
            }
            setTexture(null, 1f, null, null)
        }
        bound = -1
        for (bx in s.boxes) {
            if (bx.alpha >= 0.99f) continue
            val vbo = if (bx.shape == Part.CYL) cylVbo else cubeVbo
            if (vbo != bound) { bindVbo(vbo); bound = vbo }
            Matrix.multiplyMM(mvp, 0, vp, 0, bx.model, 0)
            GLES20.glUniformMatrix4fv(uMVP, 1, false, mvp, 0)
            GLES20.glUniformMatrix4fv(uModel, 1, false, bx.model, 0)
            GLES20.glUniform1f(uHighlight, if (bx.highlight) 1f else 0f)
            GLES20.glUniform1f(uEmissive, if (bx.emissive) 1f else 0f)
            val c = if (isNight && bx.color == WINDOW_GLASS) NIGHT_GLASS else bx.color
            setColor(c, bx.alpha)
            drawShape(bx)
        }
        GLES20.glUniform1f(uEmissive, 0f)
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
        const val WINDOW_GLASS = 0xFF9EC9DE.toInt()
        private const val NIGHT_GLASS = 0xFF1B2A44.toInt()

        /** Cube unité centré (position + normale), 36 sommets. */
        val CUBE: FloatArray = run {
            val faces = arrayOf(
                floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 0f, -1f),
                floatArrayOf(1f, 0f, 0f), floatArrayOf(-1f, 0f, 0f),
                floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, -1f, 0f)
            )
            val out = ArrayList<Float>()
            for (n in faces) {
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

        private const val SEG = 28
        const val CYL_VERTS = SEG * 12

        /** Cylindre unité vertical (rayon 0,5, hauteur 1, centré), faces latérales lissées et couvercles. */
        val CYL: FloatArray = run {
            val out = ArrayList<Float>()
            fun v(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float) {
                out.add(x); out.add(y); out.add(z); out.add(nx); out.add(ny); out.add(nz)
            }
            for (i in 0 until SEG) {
                val a0 = (2.0 * Math.PI * i / SEG)
                val a1 = (2.0 * Math.PI * (i + 1) / SEG)
                val c0 = cos(a0).toFloat(); val s0 = sin(a0).toFloat()
                val c1 = cos(a1).toFloat(); val s1 = sin(a1).toFloat()
                val x0 = 0.5f * c0; val z0 = 0.5f * s0
                val x1 = 0.5f * c1; val z1 = 0.5f * s1
                // côté
                v(x0, -0.5f, z0, c0, 0f, s0); v(x1, -0.5f, z1, c1, 0f, s1); v(x1, 0.5f, z1, c1, 0f, s1)
                v(x0, -0.5f, z0, c0, 0f, s0); v(x1, 0.5f, z1, c1, 0f, s1); v(x0, 0.5f, z0, c0, 0f, s0)
                // dessus et dessous
                v(0f, 0.5f, 0f, 0f, 1f, 0f); v(x0, 0.5f, z0, 0f, 1f, 0f); v(x1, 0.5f, z1, 0f, 1f, 0f)
                v(0f, -0.5f, 0f, 0f, -1f, 0f); v(x1, -0.5f, z1, 0f, -1f, 0f); v(x0, -0.5f, z0, 0f, -1f, 0f)
            }
            out.toFloatArray()
        }
    }
}
