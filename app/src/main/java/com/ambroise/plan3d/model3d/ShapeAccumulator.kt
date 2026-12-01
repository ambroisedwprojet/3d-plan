package com.ambroise.plan3d.model3d

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Forme d'un meuble à partir de points de profondeur, dans la boîte mesurée au scan.
 * Repère de la boîte : origine = coin avant gauche au sol, U = vers le coin avant droit,
 * N = vers l'arrière, y = vers le haut.
 * Chaque point mesuré « touche » un voxel ; le rayon caméra → point « vide » les voxels traversés.
 * Un voxel est gardé s'il est souvent touché, ou s'il n'a jamais été vu (intérieur, dos contre le mur).
 */
class ShapeAccumulator(
    private val ox: Float, private val oz: Float, private val fy: Float,
    private val ux: Float, private val uz: Float,
    private val nx: Float, private val nz: Float,
    val w: Float, val d: Float, val h: Float
) {
    val vs: Float = max(max(w, max(d, h)) / 40f, 0.02f)
    val gx = ceil(w / vs).toInt().coerceIn(2, 64)
    val gy = ceil(h / vs).toInt().coerceIn(2, 64)
    val gz = ceil(d / vs).toInt().coerceIn(2, 64)
    private val n = gx * gy * gz
    val hits = IntArray(n)
    val empty = IntArray(n)
    private val rs = IntArray(n)
    private val gs = IntArray(n)
    private val bs = IntArray(n)
    var points = 0
        private set
    var frames = 0

    private val margin = 0.03f
    private val cx = (w / gx)
    private val cy = (h / gy)
    private val cz = (d / gz)

    private fun idx(i: Int, j: Int, k: Int) = i + gx * (j + gy * k)

    /** Repère monde → boîte (lx, ly, lz). */
    fun toLocal(x: Float, y: Float, z: Float, out: FloatArray) {
        val dx = x - ox
        val dz = z - oz
        out[0] = dx * ux + dz * uz
        out[1] = y - fy
        out[2] = dx * nx + dz * nz
    }

    private val pl = FloatArray(3)
    private val cl = FloatArray(3)

    /** Ajoute un point mesuré (monde), vu depuis la caméra (monde), avec sa couleur (0 = inconnue). */
    fun add(px: Float, py: Float, pz: Float, camX: Float, camY: Float, camZ: Float, color: Int) {
        toLocal(px, py, pz, pl)
        toLocal(camX, camY, camZ, cl)
        val inside = pl[0] >= -margin && pl[0] <= w + margin && pl[1] >= 0.015f && pl[1] <= h + margin && pl[2] >= -margin && pl[2] <= d + margin
        if (inside) {
            val i = (pl[0] / cx).toInt().coerceIn(0, gx - 1)
            val j = (pl[1] / cy).toInt().coerceIn(0, gy - 1)
            val k = (pl[2] / cz).toInt().coerceIn(0, gz - 1)
            val id = idx(i, j, k)
            hits[id]++
            if (color != 0) {
                rs[id] += (color shr 16) and 0xFF
                gs[id] += (color shr 8) and 0xFF
                bs[id] += color and 0xFF
            }
            points++
        }
        carve(cl[0], cl[1], cl[2], pl[0], pl[1], pl[2])
    }

    /** Vide les voxels traversés par le rayon caméra → point (jusqu'à 2 voxels avant la surface). */
    private fun carve(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float) {
        val dx = bx - ax; val dy = by - ay; val dz = bz - az
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        if (len < 1e-4f) return
        val tEnd = 1f - (2f * vs) / len
        if (tEnd <= 0f) return
        // découpe du segment par la boîte [0,w]×[0,h]×[0,d]
        var t0 = 0f
        var t1 = tEnd
        val o = floatArrayOf(ax, ay, az)
        val dd = floatArrayOf(dx, dy, dz)
        val mx = floatArrayOf(w, h, d)
        for (a in 0..2) {
            if (abs(dd[a]) < 1e-9f) {
                if (o[a] < 0f || o[a] > mx[a]) return
            } else {
                var ta = (0f - o[a]) / dd[a]
                var tb = (mx[a] - o[a]) / dd[a]
                if (ta > tb) { val t = ta; ta = tb; tb = t }
                t0 = max(t0, ta)
                t1 = min(t1, tb)
                if (t0 > t1) return
            }
        }
        val step = (vs * 0.5f) / len
        var t = t0
        var last = -1
        while (t <= t1) {
            val x = ax + dx * t; val y = ay + dy * t; val z = az + dz * t
            val i = (x / cx).toInt(); val j = (y / cy).toInt(); val k = (z / cz).toInt()
            if (i in 0 until gx && j in 0 until gy && k in 0 until gz) {
                val id = idx(i, j, k)
                if (id != last) { empty[id]++; last = id }
            }
            t += step
        }
    }

    /** Part des voxels déjà observés (touchés ou traversés), en %. */
    fun coverage(): Int {
        var seen = 0
        for (i in 0 until n) if (hits[i] > 0 || empty[i] > 0) seen++
        return seen * 100 / n
    }

    /** Centres (monde) des voxels déjà touchés plusieurs fois, pour l'aperçu à l'écran. */
    fun previewPoints(max: Int = 4000): FloatArray {
        val out = ArrayList<Float>()
        for (k in 0 until gz) for (j in 0 until gy) for (i in 0 until gx) {
            if (hits[idx(i, j, k)] < 2) continue
            val lx = (i + 0.5f) * cx
            val ly = (j + 0.5f) * cy
            val lz = (k + 0.5f) * cz
            out.add(ox + ux * lx + nx * lz); out.add(fy + ly); out.add(oz + uz * lx + nz * lz)
            if (out.size >= max * 3) return out.toFloatArray()
        }
        return out.toFloatArray()
    }

    /** Résultat : grille de voxels colorés (x vers U, z vers l'arrière) et palette. */
    fun result(mirrorX: Boolean): Pair<VoxelGrid, IntArray>? {
        val keep = BooleanArray(n)
        var kept = 0
        for (i in 0 until n) {
            val hh = hits[i]
            val e = empty[i]
            keep[i] = (hh > 0 && hh * 2 >= e) || (hh == 0 && e == 0)
            if (keep[i]) kept++
        }
        if (kept == 0) return null
        // palette : moyenne des couleurs des voxels touchés, regroupée en 4 teintes au plus
        val cols = ArrayList<Int>()
        val wts = ArrayList<Float>()
        for (i in 0 until n) if (keep[i] && hits[i] > 0 && (rs[i] + gs[i] + bs[i]) > 0) {
            val c = hits[i]
            cols.add((0xFF shl 24) or ((rs[i] / c).coerceIn(0, 255) shl 16) or ((gs[i] / c).coerceIn(0, 255) shl 8) or (bs[i] / c).coerceIn(0, 255))
            wts.add(c.toFloat())
        }
        val palette = kmeans(cols, wts, 4)
        val g = VoxelGrid(gx, gy, gz)
        for (k in 0 until gz) for (j in 0 until gy) for (i in 0 until gx) {
            val id = idx(i, j, k)
            if (!keep[id]) continue
            val ci = if (hits[id] > 0 && (rs[id] + gs[id] + bs[id]) > 0 && palette.size > 1) {
                val c = hits[id]
                nearest(palette, rs[id] / c, gs[id] / c, bs[id] / c)
            } else 0
            g[if (mirrorX) gx - 1 - i else i, j, k] = ci
        }
        g.keepLargest()
        if (g.count == 0) return null
        return g to (if (palette.isEmpty()) intArrayOf(Colors.DEFAULT) else palette)
    }

    private fun nearest(p: IntArray, r: Int, g: Int, b: Int): Int {
        var best = 0
        var bd = Int.MAX_VALUE
        for (i in p.indices) {
            val dr = ((p[i] shr 16) and 0xFF) - r
            val dg = ((p[i] shr 8) and 0xFF) - g
            val db = (p[i] and 0xFF) - b
            val dd = dr * dr + dg * dg + db * db
            if (dd < bd) { bd = dd; best = i }
        }
        return best
    }

    /** K-moyennes pondérées ; la couleur la plus présente en premier. */
    private fun kmeans(cols: List<Int>, wts: List<Float>, k: Int): IntArray {
        if (cols.isEmpty()) return IntArray(0)
        val kk = min(k, cols.size)
        val cr = FloatArray(kk); val cg = FloatArray(kk); val cb = FloatArray(kk)
        for (i in 0 until kk) {
            val c = cols[i * cols.size / kk]
            cr[i] = ((c shr 16) and 0xFF).toFloat(); cg[i] = ((c shr 8) and 0xFF).toFloat(); cb[i] = (c and 0xFF).toFloat()
        }
        val assign = IntArray(cols.size)
        val weight = FloatArray(kk)
        repeat(10) {
            for ((idx, c) in cols.withIndex()) {
                val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                var best = 0
                var bd = Float.MAX_VALUE
                for (i in 0 until kk) {
                    val dd = (cr[i] - r) * (cr[i] - r) + (cg[i] - g) * (cg[i] - g) + (cb[i] - b) * (cb[i] - b)
                    if (dd < bd) { bd = dd; best = i }
                }
                assign[idx] = best
            }
            val sr = FloatArray(kk); val sg = FloatArray(kk); val sb = FloatArray(kk)
            weight.fill(0f)
            for ((idx, c) in cols.withIndex()) {
                val a = assign[idx]; val wt = wts[idx]
                sr[a] += ((c shr 16) and 0xFF) * wt; sg[a] += ((c shr 8) and 0xFF) * wt; sb[a] += (c and 0xFF) * wt
                weight[a] += wt
            }
            for (i in 0 until kk) if (weight[i] > 0f) { cr[i] = sr[i] / weight[i]; cg[i] = sg[i] / weight[i]; cb[i] = sb[i] / weight[i] }
        }
        val order = (0 until kk).filter { weight[it] > 0f }.sortedByDescending { weight[it] }
        return order.map { (0xFF shl 24) or (cr[it].toInt().coerceIn(0, 255) shl 16) or (cg[it].toInt().coerceIn(0, 255) shl 8) or cb[it].toInt().coerceIn(0, 255) }.toIntArray()
    }
}
