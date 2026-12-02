package com.ambroise.plan3d.model3d

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Tableau de floats extensible. */
class FloatList(cap: Int = 1024) {
    var data = FloatArray(cap)
    var size = 0
    fun add(v: Float) {
        if (size == data.size) data = data.copyOf(max(16, data.size * 2))
        data[size++] = v
    }
    fun toArray(): FloatArray = data.copyOf(size)
}

/**
 * Groupe de triangles d'une même couleur : 6 floats par sommet (position, normale),
 * ou 9 avec une couleur par sommet (position, normale, rouge, vert, bleu entre 0 et 1) — modèles faits d'après une photo.
 */
class MeshBatch3(val color: Int, val data: FloatArray, val stride: Int = 6) {
    val vertexCount get() = data.size / stride
}

/**
 * Modèle 3D importé, normalisé : x et z dans [-0,5 ; 0,5], y dans [0 ; 1], face avant vers +z.
 * size = dimensions d'origine (unités du fichier, ramenées en mètres si possible).
 * hull = contour vu de dessus (x, z normalisés) pour le plan 2D.
 */
class MeshData(val size: FloatArray, val batches: List<MeshBatch3>, val hull: FloatArray) {
    val triangles: Int get() = batches.sumOf { it.vertexCount } / 3

    fun save(f: File) {
        val v2 = batches.any { it.stride != 6 }
        DataOutputStream(f.outputStream().buffered(1 shl 16)).use { o ->
            o.writeInt(MAGIC)
            o.writeInt(if (v2) 2 else 1)
            for (v in size) o.writeFloat(v)
            o.writeInt(hull.size)
            for (v in hull) o.writeFloat(v)
            o.writeInt(batches.size)
            for (b in batches) {
                o.writeInt(b.color)
                if (v2) o.writeInt(b.stride)
                o.writeInt(b.data.size)
                for (v in b.data) o.writeFloat(v)
            }
        }
    }

    companion object {
        private const val MAGIC = 0x50334D44 // "P3MD"

        fun load(f: File): MeshData? = try {
            DataInputStream(f.inputStream().buffered(1 shl 16)).use { i ->
                if (i.readInt() != MAGIC) return null
                val version = i.readInt()
                val size = FloatArray(3) { i.readFloat() }
                val hn = i.readInt()
                val hull = FloatArray(hn) { i.readFloat() }
                val bn = i.readInt()
                val batches = ArrayList<MeshBatch3>(bn)
                repeat(bn) {
                    val c = i.readInt()
                    val stride = if (version >= 2) i.readInt() else 6
                    val n = i.readInt()
                    val d = FloatArray(n)
                    for (k in 0 until n) d[k] = i.readFloat()
                    batches.add(MeshBatch3(c, d, stride))
                }
                MeshData(size, batches, hull)
            }
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * Accumule des triangles (en coordonnées du fichier, après transformations des nœuds),
 * puis les normalise en [MeshData].
 */
class MeshBuilder {
    /** Couleur → sommets (position + normale). */
    val groups = LinkedHashMap<Int, FloatList>()
    var triangles = 0
        private set

    private fun list(color: Int) = groups.getOrPut(color) { FloatList(4096) }

    /** Ajoute un triangle ; normales facultatives (sinon normale de la face). */
    fun tri(color: Int, a: FloatArray, b: FloatArray, c: FloatArray, na: FloatArray? = null, nb: FloatArray? = null, nc: FloatArray? = null) {
        val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]
        val vx = c[0] - a[0]; val vy = c[1] - a[1]; val vz = c[2] - a[2]
        var nx = uy * vz - uz * vy
        var ny = uz * vx - ux * vz
        var nz = ux * vy - uy * vx
        val l = sqrt(nx * nx + ny * ny + nz * nz)
        if (l < 1e-12f || l.isNaN()) return
        nx /= l; ny /= l; nz /= l
        val out = list(color)
        fun v(p: FloatArray, n: FloatArray?) {
            out.add(p[0]); out.add(p[1]); out.add(p[2])
            if (n != null && (n[0] != 0f || n[1] != 0f || n[2] != 0f)) { out.add(n[0]); out.add(n[1]); out.add(n[2]) }
            else { out.add(nx); out.add(ny); out.add(nz) }
        }
        v(a, na); v(b, nb); v(c, nc)
        triangles++
    }

    /** Applique une rotation (matrice 3×3 en lignes) à tout le modèle, positions et normales. */
    fun rotate(m: FloatArray) {
        for (g in groups.values) {
            val d = g.data
            var i = 0
            while (i < g.size) {
                for (o in intArrayOf(0, 3)) {
                    val x = d[i + o]; val y = d[i + o + 1]; val z = d[i + o + 2]
                    d[i + o] = m[0] * x + m[1] * y + m[2] * z
                    d[i + o + 1] = m[3] * x + m[4] * y + m[5] * z
                    d[i + o + 2] = m[6] * x + m[7] * y + m[8] * z
                }
                i += 6
            }
        }
    }

    fun bounds(): FloatArray {
        val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (g in groups.values) {
            val d = g.data
            var i = 0
            while (i < g.size) {
                for (k in 0..2) {
                    val v = d[i + k]
                    if (v < b[k]) b[k] = v
                    if (v > b[3 + k]) b[3 + k] = v
                }
                i += 6
            }
        }
        return b
    }

    /**
     * Normalise (boîte unité, base à y = 0), réduit le nombre de triangles si besoin,
     * et calcule le contour vu de dessus. [unit] = facteur vers les mètres.
     */
    fun build(unit: Float, maxTriangles: Int = 160_000): MeshData {
        val b = bounds()
        val sx = max(1e-6f, b[3] - b[0])
        val sy = max(1e-6f, b[4] - b[1])
        val sz = max(1e-6f, b[5] - b[2])
        val cx = (b[0] + b[3]) / 2f
        val cz = (b[2] + b[5]) / 2f
        val batches = ArrayList<MeshBatch3>()
        val keep = if (triangles > maxTriangles) decimationGrid(b, maxTriangles) else 0
        val hullPts = FloatList(4096)
        val hullStep = max(1, triangles * 3 / 20000)
        var counter = 0
        for ((color, g) in groups) {
            var d = g.toArray()
            if (keep > 0) d = decimate(d, b, keep)
            val n = d.size / 6
            for (k in 0 until n) {
                val o = k * 6
                d[o] = (d[o] - cx) / sx
                d[o + 1] = (d[o + 1] - b[1]) / sy
                d[o + 2] = (d[o + 2] - cz) / sz
                // normale dans l'espace normalisé (inverse transposée de l'échelle)
                var nx = d[o + 3] * sx
                var ny = d[o + 4] * sy
                var nz = d[o + 5] * sz
                val l = sqrt(nx * nx + ny * ny + nz * nz)
                if (l > 1e-9f) { nx /= l; ny /= l; nz /= l }
                d[o + 3] = nx; d[o + 4] = ny; d[o + 5] = nz
                if (counter++ % hullStep == 0) { hullPts.add(d[o]); hullPts.add(d[o + 2]) }
            }
            if (d.isNotEmpty()) batches.add(MeshBatch3(color, d))
        }
        return MeshData(floatArrayOf(sx * unit, sy * unit, sz * unit), batches, convexHull(hullPts.toArray()))
    }

    /** Résolution de grille qui ramène le modèle sous maxTriangles (essais successifs). */
    private fun decimationGrid(b: FloatArray, maxTriangles: Int): Int {
        var res = 300
        while (res > 24) {
            var kept = 0
            for (g in groups.values) kept += countKept(g.data, g.size, b, res)
            if (kept <= maxTriangles) return res
            res = (res * 0.75f).toInt()
        }
        return 24
    }

    private fun countKept(d: FloatArray, size: Int, b: FloatArray, res: Int): Int {
        val m = max(b[3] - b[0], max(b[4] - b[1], b[5] - b[2])).coerceAtLeast(1e-6f)
        val cell = m / res
        var kept = 0
        val n = size / 18
        val keys = LongArray(3)
        for (t in 0 until n) {
            for (k in 0..2) {
                val o = t * 18 + k * 6
                keys[k] = (((d[o] - b[0]) / cell).toLong() shl 42) or (((d[o + 1] - b[1]) / cell).toLong() shl 21) or ((d[o + 2] - b[2]) / cell).toLong()
            }
            if (keys[0] != keys[1] && keys[1] != keys[2] && keys[0] != keys[2]) kept++
        }
        return kept
    }

    /** Regroupement de sommets sur une grille : les triangles dégénérés disparaissent. */
    private fun decimate(d: FloatArray, b: FloatArray, res: Int): FloatArray {
        val m = max(b[3] - b[0], max(b[4] - b[1], b[5] - b[2])).coerceAtLeast(1e-6f)
        val cell = m / res
        val rep = HashMap<Long, Int>()
        val out = FloatList(d.size / 2)
        val n = d.size / 18
        val keys = LongArray(3)
        for (t in 0 until n) {
            for (k in 0..2) {
                val o = t * 18 + k * 6
                val ix = ((d[o] - b[0]) / cell).toLong()
                val iy = ((d[o + 1] - b[1]) / cell).toLong()
                val iz = ((d[o + 2] - b[2]) / cell).toLong()
                keys[k] = (ix shl 42) or (iy shl 21) or iz
            }
            if (keys[0] == keys[1] || keys[1] == keys[2] || keys[0] == keys[2]) continue
            for (k in 0..2) {
                val o = t * 18 + k * 6
                val r = rep.getOrPut(keys[k]) { o }
                out.add(d[r]); out.add(d[r + 1]); out.add(d[r + 2])
                out.add(d[o + 3]); out.add(d[o + 4]); out.add(d[o + 5])
            }
        }
        return out.toArray()
    }

    companion object {
        /** Enveloppe convexe (chaîne monotone) de points (x, z). */
        fun convexHull(pts: FloatArray): FloatArray {
            val n = pts.size / 2
            if (n < 3) return floatArrayOf(-0.5f, -0.5f, 0.5f, -0.5f, 0.5f, 0.5f, -0.5f, 0.5f)
            val idx = (0 until n).sortedWith(compareBy({ pts[it * 2] }, { pts[it * 2 + 1] }))
            fun cross(o: Int, a: Int, b: Int) =
                (pts[a * 2] - pts[o * 2]) * (pts[b * 2 + 1] - pts[o * 2 + 1]) - (pts[a * 2 + 1] - pts[o * 2 + 1]) * (pts[b * 2] - pts[o * 2])
            val h = IntArray(2 * n)
            var k = 0
            for (i in idx) {
                while (k >= 2 && cross(h[k - 2], h[k - 1], i) <= 0) k--
                h[k++] = i
            }
            val lower = k + 1
            for (j in idx.indices.reversed()) {
                val i = idx[j]
                while (k >= lower && cross(h[k - 2], h[k - 1], i) <= 0) k--
                h[k++] = i
            }
            val m = max(0, k - 1)
            val out = FloatArray(m * 2)
            for (i in 0 until m) { out[i * 2] = pts[h[i] * 2]; out[i * 2 + 1] = pts[h[i] * 2 + 1] }
            return if (m >= 3) out else floatArrayOf(-0.5f, -0.5f, 0.5f, -0.5f, 0.5f, 0.5f, -0.5f, 0.5f)
        }
    }
}

/** Petites opérations sur des matrices 4×4 en colonnes (comme OpenGL). */
object M4 {
    fun identity() = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)

    fun mul(a: FloatArray, b: FloatArray): FloatArray {
        val r = FloatArray(16)
        for (c in 0..3) for (row in 0..3) {
            var s = 0f
            for (k in 0..3) s += a[k * 4 + row] * b[c * 4 + k]
            r[c * 4 + row] = s
        }
        return r
    }

    fun point(m: FloatArray, x: Float, y: Float, z: Float) = floatArrayOf(
        m[0] * x + m[4] * y + m[8] * z + m[12],
        m[1] * x + m[5] * y + m[9] * z + m[13],
        m[2] * x + m[6] * y + m[10] * z + m[14]
    )

    /** Normale transformée par l'inverse transposée (approchée par la matrice elle-même puis cofacteurs). */
    fun normal(m: FloatArray, x: Float, y: Float, z: Float): FloatArray {
        // cofacteurs de la partie 3×3 = inverse transposée × déterminant
        val a = m[0]; val b = m[4]; val c = m[8]
        val d = m[1]; val e = m[5]; val f = m[9]
        val g = m[2]; val h = m[6]; val i = m[10]
        val c00 = e * i - f * h; val c01 = -(d * i - f * g); val c02 = d * h - e * g
        val c10 = -(b * i - c * h); val c11 = a * i - c * g; val c12 = -(a * h - b * g)
        val c20 = b * f - c * e; val c21 = -(a * f - c * d); val c22 = a * e - b * d
        var nx = c00 * x + c01 * y + c02 * z
        var ny = c10 * x + c11 * y + c12 * z
        var nz = c20 * x + c21 * y + c22 * z
        val det = a * c00 + b * c01 + c * c02
        if (det < 0) { nx = -nx; ny = -ny; nz = -nz }
        val l = sqrt(nx * nx + ny * ny + nz * nz)
        return if (l > 1e-12f) floatArrayOf(nx / l, ny / l, nz / l) else floatArrayOf(0f, 1f, 0f)
    }

    fun translation(x: Float, y: Float, z: Float) = identity().also { it[12] = x; it[13] = y; it[14] = z }
    fun scale(x: Float, y: Float, z: Float) = identity().also { it[0] = x; it[5] = y; it[10] = z }

    /** Quaternion (x, y, z, w) → matrice. */
    fun quat(x: Float, y: Float, z: Float, w: Float): FloatArray {
        val r = identity()
        r[0] = 1 - 2 * (y * y + z * z); r[4] = 2 * (x * y - z * w); r[8] = 2 * (x * z + y * w)
        r[1] = 2 * (x * y + z * w); r[5] = 1 - 2 * (x * x + z * z); r[9] = 2 * (y * z - x * w)
        r[2] = 2 * (x * z - y * w); r[6] = 2 * (y * z + x * w); r[10] = 1 - 2 * (x * x + y * y)
        return r
    }

    /** Rotation autour d'un axe (degrés). */
    fun rot(deg: Float, ax: Int): FloatArray {
        val r = Math.toRadians(deg.toDouble())
        val c = Math.cos(r).toFloat()
        val s = Math.sin(r).toFloat()
        val m = identity()
        when (ax) {
            0 -> { m[5] = c; m[9] = -s; m[6] = s; m[10] = c }
            1 -> { m[0] = c; m[8] = s; m[2] = -s; m[10] = c }
            else -> { m[0] = c; m[4] = -s; m[1] = s; m[5] = c }
        }
        return m
    }

    /** Euler XYZ (degrés), ordre d'application X puis Y puis Z (convention FBX par défaut). */
    fun eulerXYZ(x: Float, y: Float, z: Float): FloatArray = mul(rot(z, 2), mul(rot(y, 1), rot(x, 0)))

    @Suppress("unused")
    fun approxEq(a: Float, b: Float) = abs(a - b) < 1e-5f || min(a, b) == max(a, b)
}
