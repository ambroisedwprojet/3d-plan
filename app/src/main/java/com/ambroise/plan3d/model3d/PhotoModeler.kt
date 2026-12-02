package com.ambroise.plan3d.model3d

import com.ambroise.plan3d.model.Part
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Image en mémoire : pixels ARGB, ligne par ligne (indépendante d'Android). */
class Img(val w: Int, val h: Int, val px: IntArray)

/** Objet détouré sur une photo : masque, cadre et qualité du détourage (0 à 1). */
class Cutout(
    val w: Int, val h: Int, val mask: BooleanArray,
    /** Pixels vraiment différents du fond (sans les petits trous bouchés) : on y prend les couleurs. */
    val solid: BooleanArray,
    val x0: Int, val y0: Int, val x1: Int, val y1: Int,
    val quality: Float, val background: Int, val main: Int, val second: Int
) {
    val bw: Int get() = x1 - x0 + 1
    val bh: Int get() = y1 - y0 + 1
    val aspect: Float get() = bw.toFloat() / bh
    val count: Int get() = mask.count { it }
    fun inside(x: Int, y: Int) = x in 0 until w && y in 0 until h && mask[y * w + x]
    fun opaque(x: Int, y: Int) = x in 0 until w && y in 0 until h && solid[y * w + x]
}

/** Résultat : maillage coloré, dimensions réelles (m), orientation retrouvée et notes de confiance. */
class PhotoModel(
    val mesh: MeshData,
    val w: Float, val h: Float, val d: Float,
    val yaw: Float, val pitch: Float,
    /** Ressemblance entre la photo et la forme type du meuble (0 à 1). */
    val fit: Float,
    /** Qualité du détourage (0 à 1). */
    val quality: Float,
    val color: Int, val color2: Int,
    /** Faux si la forme n'a pas pu être taillée d'après la photo (forme type du catalogue, aux couleurs de la photo). */
    val carved: Boolean
) {
    /** Voxels du modèle (pour les tests). */
    internal var voxels: PhotoModeler.Grid? = null
}

/**
 * Photo d'un meuble (fiche produit, de face ou de trois quarts) → modèle 3D.
 *
 * 1. Détourage : fond uni pris sur les bords de l'image (ou transparence d'un PNG).
 * 2. Forme type : le meuble du catalogue aux mêmes dimensions, en voxels.
 * 3. Orientation : on cherche l'angle de vue (tour et plongée) où la silhouette de la forme type
 *    ressemble le plus à celle de la photo, puis on ajuste la largeur aux proportions de la photo.
 * 4. Taille : on garde les voxels qui tombent dans la silhouette (et dans son reflet, les meubles étant
 *    symétriques), dans le profil et dans la vue de dessus de la forme type.
 * 5. Couleurs : chaque voxel visible prend la couleur de la photo ; les faces cachées prennent
 *    celle de leur reflet ou de leurs voisines.
 * 6. Surface lissée (« surface nets ») avec une couleur par sommet.
 */
object PhotoModeler {

    // ------------------------------------------------------------------ couleurs

    private fun r(c: Int) = (c shr 16) and 0xFF
    private fun g(c: Int) = (c shr 8) and 0xFF
    private fun b(c: Int) = c and 0xFF
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    private fun dist(a: Int, c: Int): Float {
        val dr = (r(a) - r(c)).toFloat(); val dg = (g(a) - g(c)).toFloat(); val db = (b(a) - b(c)).toFloat()
        return sqrt(dr * dr + dg * dg + db * db)
    }

    private fun median(v: IntArray, n: Int): Int {
        if (n == 0) return 0
        val s = v.copyOf(n); s.sort(); return s[n / 2]
    }

    // ------------------------------------------------------------------ 1. détourage

    fun cutout(img: Img): Cutout? {
        val w = img.w
        val h = img.h
        if (w < 16 || h < 16) return null
        val n = w * h
        var transparent = 0
        for (c in img.px) if ((c ushr 24) < 128) transparent++
        var mask: BooleanArray
        var uniform: Float
        var bg: Int
        if (transparent > n * 0.04f) {
            mask = BooleanArray(n) { (img.px[it] ushr 24) >= 128 }
            uniform = 1f
            bg = 0xFFFFFFFF.toInt()
        } else {
            // fond = médiane des bords
            val ring = max(2, min(w, h) / 50)
            val step = max(1, (2 * (w + h) * ring) / 6000)
            val rs = IntArray(8000); val gs = IntArray(8000); val bs = IntArray(8000)
            val cols = IntArray(8000)
            var k = 0
            var i = 0
            for (y in 0 until h) for (x in 0 until w) {
                if (x >= ring && y >= ring && x < w - ring && y < h - ring) continue
                if (i++ % step != 0 || k >= 8000) continue
                val c = img.px[y * w + x]
                rs[k] = r(c); gs[k] = g(c); bs[k] = b(c); cols[k] = c; k++
            }
            bg = rgb(median(rs, k), median(gs, k), median(bs, k))
            var close = 0
            for (j in 0 until k) if (dist(cols[j], bg) < 30f) close++
            uniform = if (k == 0) 0f else close.toFloat() / k
            val d = FloatArray(n) { dist(img.px[it], bg) }
            val gray = IntArray(n) { (d[it] * 255f / 442f).toInt().coerceIn(0, 255) }
            val ot = Mask.otsu(gray) * 442f / 255f
            val t = (ot * 0.55f).coerceIn(26f, 75f)
            mask = BooleanArray(n) { d[it] > t }
            mask = Mask.erode(Mask.dilate(mask, w, h, 1), w, h, 1)
        }
        val raw = mask.copyOf()
        // petits trous intérieurs bouchés (reflets, motifs clairs) ; les grands restent (entre les pieds d'une table, sous une étagère)
        val outside = BooleanArray(n)
        val q = ArrayDeque<Int>()
        fun seed(i: Int) { if (!mask[i] && !outside[i]) { outside[i] = true; q.add(i) } }
        for (x in 0 until w) { seed(x); seed((h - 1) * w + x) }
        for (y in 0 until h) { seed(y * w); seed(y * w + w - 1) }
        while (q.isNotEmpty()) {
            val i = q.poll()
            val x = i % w
            val y = i / w
            if (x > 0) seed(i - 1)
            if (x < w - 1) seed(i + 1)
            if (y > 0) seed(i - w)
            if (y < h - 1) seed(i + w)
        }
        var objCount = 0
        for (i in 0 until n) if (mask[i]) objCount++
        val hole = IntArray(n) { -1 }
        var label = 0
        for (s0 in 0 until n) {
            if (mask[s0] || outside[s0] || hole[s0] >= 0) continue
            val members = ArrayList<Int>()
            hole[s0] = label
            q.add(s0)
            while (q.isNotEmpty()) {
                val i = q.poll()
                members.add(i)
                val x = i % w
                val y = i / w
                for (j in intArrayOf(if (x > 0) i - 1 else -1, if (x < w - 1) i + 1 else -1, if (y > 0) i - w else -1, if (y < h - 1) i + w else -1)) {
                    if (j < 0 || mask[j] || outside[j] || hole[j] >= 0) continue
                    hole[j] = label
                    q.add(j)
                }
            }
            if (members.size < objCount * 0.04f) for (i in members) mask[i] = true
            label++
        }
        val rr = max(1, min(w, h) / 160)
        mask = Mask.dilate(Mask.erode(mask, w, h, rr), w, h, rr)
        mask = Mask.largest(mask, w, h) ?: return null
        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
        var count = 0
        var touch = 0
        for (y in 0 until h) for (x in 0 until w) if (mask[y * w + x]) {
            count++
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
            if (x == 0 || y == 0 || x == w - 1 || y == h - 1) touch++
        }
        if (count < 60 || x1 - x0 < 6 || y1 - y0 < 6) return null
        val fill = count.toFloat() / n
        val fillScore = when {
            fill < 0.06f -> 0.3f
            fill < 0.12f -> 0.7f
            fill > 0.93f -> 0.15f
            else -> 1f
        }
        val touchFrac = touch.toFloat() / (2f * (w + h))
        val quality = (uniform * fillScore * (1f - min(1f, touchFrac * 3f))).coerceIn(0f, 1f)
        // couleurs : médiane de l'objet, et du bas (pieds, socle)
        val rs = IntArray(5000); val gs = IntArray(5000); val bs = IntArray(5000)
        val rs2 = IntArray(5000); val gs2 = IntArray(5000); val bs2 = IntArray(5000)
        var k1 = 0; var k2 = 0
        val st = max(1, count / 4000)
        var c = 0
        val low = y1 - (y1 - y0) / 5
        for (y in y0..y1) for (x in x0..x1) {
            val i = y * w + x
            if (!mask[i] || c++ % st != 0) continue
            val p = img.px[i]
            if (k1 < 5000) { rs[k1] = r(p); gs[k1] = g(p); bs[k1] = b(p); k1++ }
            if (y >= low && k2 < 5000) { rs2[k2] = r(p); gs2[k2] = g(p); bs2[k2] = b(p); k2++ }
        }
        val main = rgb(median(rs, k1), median(gs, k1), median(bs, k1))
        val second = if (k2 > 0) rgb(median(rs2, k2), median(gs2, k2), median(bs2, k2)) else main
        for (i in 0 until n) raw[i] = raw[i] && mask[i]
        return Cutout(w, h, mask, raw, x0, y0, x1, y1, quality, bg, main, second)
    }

    // ------------------------------------------------------------------ 2. forme type en voxels

    /** Grille : x = largeur, y = hauteur (0 au sol), z = profondeur (arrière → avant, comme le repère du catalogue). */
    internal class Grid(val nx: Int, val ny: Int, val nz: Int, val W: Float, val H: Float, val D: Float) {
        val occ = BooleanArray(nx * ny * nz)
        val vx = W / nx
        val vy = H / ny
        val vz = D / nz
        fun idx(x: Int, y: Int, z: Int) = x + nx * (y + ny * z)
        fun on(x: Int, y: Int, z: Int) = x in 0 until nx && y in 0 until ny && z in 0 until nz && occ[idx(x, y, z)]
        fun cx(x: Int) = (x + 0.5f) * vx - W / 2f
        fun cy(y: Int) = (y + 0.5f) * vy
        fun cz(z: Int) = (z + 0.5f) * vz - D / 2f
        val count: Int get() = occ.count { it }

        /** Voxels pleins ayant au moins un voisin (6) vide. */
        fun surface(): IntArray {
            val out = ArrayList<Int>()
            for (z in 0 until nz) for (y in 0 until ny) for (x in 0 until nx) {
                if (!occ[idx(x, y, z)]) continue
                if (!on(x - 1, y, z) || !on(x + 1, y, z) || !on(x, y - 1, z) || !on(x, y + 1, z) || !on(x, y, z - 1) || !on(x, y, z + 1)) out.add(idx(x, y, z))
            }
            return out.toIntArray()
        }

        fun keepLargest() {
            val label = IntArray(occ.size) { -1 }
            var best = -1
            var bestSize = 0
            var cur = 0
            val q = ArrayDeque<Int>()
            for (s in occ.indices) {
                if (!occ[s] || label[s] >= 0) continue
                var size = 0
                label[s] = cur
                q.add(s)
                while (q.isNotEmpty()) {
                    val i = q.poll()
                    size++
                    val x = i % nx
                    val y = (i / nx) % ny
                    val z = i / (nx * ny)
                    fun visit(xx: Int, yy: Int, zz: Int) {
                        if (xx !in 0 until nx || yy !in 0 until ny || zz !in 0 until nz) return
                        val j = idx(xx, yy, zz)
                        if (occ[j] && label[j] < 0) { label[j] = cur; q.add(j) }
                    }
                    visit(x - 1, y, z); visit(x + 1, y, z); visit(x, y - 1, z); visit(x, y + 1, z); visit(x, y, z - 1); visit(x, y, z + 1)
                }
                if (size > bestSize) { bestSize = size; best = cur }
                cur++
            }
            for (i in occ.indices) if (occ[i] && label[i] != best) occ[i] = false
        }
    }

    internal fun template(parts: List<Part>, W: Float, H: Float, D: Float, n: Int): Grid {
        val m = max(W, max(H, D))
        val nx = (n * W / m).roundToInt().coerceIn(4, n)
        val ny = (n * H / m).roundToInt().coerceIn(4, n)
        val nz = (n * D / m).roundToInt().coerceIn(4, n)
        val gr = Grid(nx, ny, nz, W, H, D)
        val tx = gr.vx * 0.5f
        val ty = gr.vy * 0.5f
        val tz = gr.vz * 0.5f
        for (p in parts) {
            val rad = Math.toRadians(p.ry.toDouble())
            val c = cos(rad).toFloat()
            val s = sin(rad).toFloat()
            val reach = sqrt(p.sx * p.sx + p.sz * p.sz) / 2f
            val xa = ((p.cx - reach - tx + W / 2f) / gr.vx).toInt().coerceIn(0, nx - 1)
            val xb = ((p.cx + reach + tx + W / 2f) / gr.vx).toInt().coerceIn(0, nx - 1)
            val ya = ((p.cy - p.sy / 2f - ty) / gr.vy).toInt().coerceIn(0, ny - 1)
            val yb = ((p.cy + p.sy / 2f + ty) / gr.vy).toInt().coerceIn(0, ny - 1)
            val za = ((p.cz - reach - tz + D / 2f) / gr.vz).toInt().coerceIn(0, nz - 1)
            val zb = ((p.cz + reach + tz + D / 2f) / gr.vz).toInt().coerceIn(0, nz - 1)
            for (z in za..zb) for (y in ya..yb) for (x in xa..xb) {
                val dx = gr.cx(x) - p.cx
                val dy = gr.cy(y) - p.cy
                val dz = gr.cz(z) - p.cz
                if (abs(dy) > p.sy / 2f + ty) continue
                val inside = if (p.shape == Part.CYL) {
                    val ax = p.sx / 2f + tx
                    val az = p.sz / 2f + tz
                    (dx * dx) / (ax * ax) + (dz * dz) / (az * az) <= 1f
                } else {
                    val lx = dx * c + dz * s
                    val lz = -dx * s + dz * c
                    abs(lx) <= p.sx / 2f + tx && abs(lz) <= p.sz / 2f + tz
                }
                if (inside) gr.occ[gr.idx(x, y, z)] = true
            }
        }
        return gr
    }

    /** Dilatation 3D (cube de côté 2r + 1), séparable. */
    internal fun dilate3(g: Grid, r: Int): BooleanArray {
        val nx = g.nx; val ny = g.ny; val nz = g.nz
        var a = g.occ.copyOf()
        fun pass(src: BooleanArray, axis: Int): BooleanArray {
            val out = BooleanArray(src.size)
            for (z in 0 until nz) for (y in 0 until ny) for (x in 0 until nx) {
                if (!src[g.idx(x, y, z)]) continue
                for (k in -r..r) {
                    val xx = if (axis == 0) x + k else x
                    val yy = if (axis == 1) y + k else y
                    val zz = if (axis == 2) z + k else z
                    if (xx in 0 until nx && yy in 0 until ny && zz in 0 until nz) out[g.idx(xx, yy, zz)] = true
                }
            }
            return out
        }
        a = pass(a, 0); a = pass(a, 1); a = pass(a, 2)
        return a
    }

    // ------------------------------------------------------------------ 3. orientation

    internal class Pose(val yaw: Float, val pitch: Float) {
        private val ry = Math.toRadians(yaw.toDouble())
        private val rp = Math.toRadians(pitch.toDouble())
        // axe droit de l'image, axe haut de l'image, direction vers l'appareil photo
        val rx = cos(ry).toFloat()
        val rz = (-sin(ry)).toFloat()
        val ux = (-sin(ry) * sin(rp)).toFloat()
        val uy = cos(rp).toFloat()
        val uz = (-cos(ry) * sin(rp)).toFloat()
        val kx = (sin(ry) * cos(rp)).toFloat()
        val ky = sin(rp).toFloat()
        val kz = (cos(ry) * cos(rp)).toFloat()
        fun u(x: Float, z: Float) = x * rx + z * rz
        fun v(x: Float, y: Float, z: Float) = x * ux + y * uy + z * uz
    }

    /** Silhouette de la grille vue sous [pose] (largeur [sx] appliquée en x), rastérisée sur res cases au plus. */
    internal class Sil(val gw: Int, val gh: Int, val m: BooleanArray, val u0: Float, val u1: Float, val v0: Float, val v1: Float) {
        val aspect: Float get() = (u1 - u0) / max(1e-6f, v1 - v0)
    }

    internal fun silhouette(gr: Grid, surf: IntArray, pose: Pose, res: Int, sx: Float = 1f): Sil {
        val hu = (gr.vx * sx * abs(pose.rx) + gr.vz * abs(pose.rz)) / 2f
        val hv = (gr.vx * sx * abs(pose.ux) + gr.vy * abs(pose.uy) + gr.vz * abs(pose.uz)) / 2f
        var u0 = Float.MAX_VALUE; var u1 = -Float.MAX_VALUE; var v0 = Float.MAX_VALUE; var v1 = -Float.MAX_VALUE
        val us = FloatArray(surf.size)
        val vs = FloatArray(surf.size)
        for ((k, i) in surf.withIndex()) {
            val x = i % gr.nx
            val y = (i / gr.nx) % gr.ny
            val z = i / (gr.nx * gr.ny)
            val px = gr.cx(x) * sx
            val u = pose.u(px, gr.cz(z))
            val v = pose.v(px, gr.cy(y), gr.cz(z))
            us[k] = u; vs[k] = v
            if (u - hu < u0) u0 = u - hu; if (u + hu > u1) u1 = u + hu
            if (v - hv < v0) v0 = v - hv; if (v + hv > v1) v1 = v + hv
        }
        if (surf.isEmpty()) return Sil(1, 1, BooleanArray(1), 0f, 1f, 0f, 1f)
        val aspect = (u1 - u0) / max(1e-6f, v1 - v0)
        val gw = if (aspect >= 1f) res else max(4, (res * aspect).roundToInt())
        val gh = if (aspect >= 1f) max(4, (res / aspect).roundToInt()) else res
        val m = BooleanArray(gw * gh)
        val ku = gw / (u1 - u0)
        val kv = gh / (v1 - v0)
        for (k in us.indices) {
            val a0 = ((us[k] - hu - u0) * ku).toInt().coerceIn(0, gw - 1)
            val a1 = ((us[k] + hu - u0) * ku).toInt().coerceIn(0, gw - 1)
            val b0 = ((v1 - vs[k] - hv) * kv).toInt().coerceIn(0, gh - 1)
            val b1 = ((v1 - vs[k] + hv) * kv).toInt().coerceIn(0, gh - 1)
            for (bb in b0..b1) for (aa in a0..a1) m[bb * gw + aa] = true
        }
        return Sil(gw, gh, m, u0, u1, v0, v1)
    }

    /** Ressemblance (intersection sur union) entre la silhouette et le détourage, ramenés au même cadre. */
    internal fun iou(s: Sil, cut: Cutout): Float {
        var inter = 0
        var uni = 0
        for (bb in 0 until s.gh) for (aa in 0 until s.gw) {
            val px = cut.x0 + ((aa + 0.5f) / s.gw * cut.bw).toInt()
            val py = cut.y0 + ((bb + 0.5f) / s.gh * cut.bh).toInt()
            val a = s.m[bb * s.gw + aa]
            val c = cut.inside(px, py)
            if (a && c) inter++
            if (a || c) uni++
        }
        return if (uni == 0) 0f else inter.toFloat() / uni
    }

    /** [mismatch] = écart de proportions restant (logarithme du rapport largeur / hauteur). */
    internal class PoseFit(val pose: Pose, val score: Float, val iou: Float, val sx: Float, val mismatch: Float)

    /**
     * Meilleur angle de vue. Avec [adapt], chaque angle essayé reçoit la largeur (facteur entre [lo] et [hi])
     * qui donne les proportions de la photo : on départage alors sur la forme, pas sur les proportions.
     */
    internal fun bestPose(gr: Grid, cut: Cutout, res: Int = 48, adapt: Boolean = false, lo: Float = 0.7f, hi: Float = 1.45f): PoseFit {
        val surf = gr.surface()
        fun eval(pose: Pose): PoseFit {
            val sx = if (adapt) widthFactor(gr, surf, pose, cut.aspect, lo, hi) else 1f
            val s = silhouette(gr, surf, pose, res, sx)
            val io = iou(s, cut)
            val mis = abs(ln(cut.aspect / s.aspect))
            val score = io - 0.35f * mis - 0.06f * abs(ln(sx)) - 0.0012f * abs(pose.yaw) - 0.0015f * pose.pitch
            return PoseFit(pose, score, io, sx, mis)
        }
        var best: PoseFit? = null
        for (pitch in floatArrayOf(0f, 12f, 24f)) {
            var yaw = -50f
            while (yaw <= 50.1f) {
                val f = eval(Pose(yaw, pitch))
                if (best == null || f.score > best.score) best = f
                yaw += 10f
            }
        }
        // affinage autour du meilleur angle
        val b0 = best!!
        for (dy in floatArrayOf(-5f, 0f, 5f)) for (dp in floatArrayOf(-6f, 0f, 6f)) {
            if (dy == 0f && dp == 0f) continue
            val f = eval(Pose((b0.pose.yaw + dy).coerceIn(-60f, 60f), (b0.pose.pitch + dp).coerceIn(0f, 35f)))
            if (f.score > best!!.score) best = f
        }
        return best!!
    }

    /** Facteur de largeur qui donne à la forme type les proportions de la photo (vue sous [pose]). */
    internal fun widthFactor(gr: Grid, surf: IntArray, pose: Pose, target: Float, lo: Float, hi: Float): Float {
        fun aspect(s: Float) = silhouetteAspect(gr, surf, pose, s)
        if (hi <= lo) return lo
        if (aspect(lo) >= target) return lo
        if (aspect(hi) <= target) return hi
        var a = lo
        var b = hi
        repeat(12) {
            val m = (a + b) / 2f
            if (aspect(m) < target) a = m else b = m
        }
        return (a + b) / 2f
    }

    private fun silhouetteAspect(gr: Grid, surf: IntArray, pose: Pose, sx: Float): Float {
        val hu = (gr.vx * sx * abs(pose.rx) + gr.vz * abs(pose.rz)) / 2f
        val hv = (gr.vx * sx * abs(pose.ux) + gr.vy * abs(pose.uy) + gr.vz * abs(pose.uz)) / 2f
        var u0 = Float.MAX_VALUE; var u1 = -Float.MAX_VALUE; var v0 = Float.MAX_VALUE; var v1 = -Float.MAX_VALUE
        for (i in surf) {
            val x = i % gr.nx
            val y = (i / gr.nx) % gr.ny
            val z = i / (gr.nx * gr.ny)
            val px = gr.cx(x) * sx
            val u = pose.u(px, gr.cz(z))
            val v = pose.v(px, gr.cy(y), gr.cz(z))
            if (u < u0) u0 = u; if (u > u1) u1 = u
            if (v < v0) v0 = v; if (v > v1) v1 = v
        }
        return (u1 - u0 + 2 * hu) / max(1e-6f, v1 - v0 + 2 * hv)
    }

    // ------------------------------------------------------------------ 4 à 6. modèle

    /**
     * [parts] = forme type du catalogue pour une largeur donnée (les profondeur [d] et hauteur [h] restent fixes).
     * [symmetric] : le meuble est symétrique gauche-droite (presque toujours).
     * [adapt] : la largeur suit les proportions de la photo, entre 0,7 et 1,45 fois [w], sans dépasser [maxW].
     */
    fun model(
        img: Img, cut: Cutout, parts: (Float) -> List<Part>, w: Float, d: Float, h: Float,
        symmetric: Boolean = true, adapt: Boolean = true, maxW: Float = Float.MAX_VALUE, res: Int = 64
    ): PhotoModel {
        // orientation (et largeur) sur une grille grossière
        val coarse = template(parts(w), w, h, d, 36)
        val hi = min(1.45f, maxW / w).coerceAtLeast(0.5f)
        val fit0 = bestPose(coarse, cut, adapt = adapt, lo = min(0.7f, hi), hi = hi)
        val W = if (adapt) w * fit0.sx else min(w, maxW)
        val fit = if (abs(W - w) > 0.03f * w) bestPose(template(parts(W), W, h, d, 36), cut) else fit0
        val pose = fit.pose

        val tpl = template(parts(W), W, h, d, res)
        val gr = Grid(tpl.nx, tpl.ny, tpl.nz, W, h, d)
        val nx = gr.nx
        val ny = gr.ny
        val nz = gr.nz
        // forme type un peu élargie : la photo affine le contour, la forme type garde les creux
        // invisibles sur une seule vue (l'assise d'un canapé entre ses accoudoirs, le dessous d'une table)
        val near = dilate3(tpl, 2)
        // cadre de la silhouette type ↔ cadre du détourage
        val sil = silhouette(tpl, tpl.surface(), pose, 64)
        val ku = cut.bw / max(1e-6f, sil.u1 - sil.u0)
        val kv = cut.bh / max(1e-6f, sil.v1 - sil.v0)
        fun pxOf(x: Float, z: Float) = cut.x0 + (pose.u(x, z) - sil.u0) * ku
        fun pyOf(x: Float, y: Float, z: Float) = cut.y0 + (sil.v1 - pose.v(x, y, z)) * kv
        val hu = 0.35f * (gr.vx * abs(pose.rx) + gr.vz * abs(pose.rz)) * ku
        val hv = 0.35f * (gr.vx * abs(pose.ux) + gr.vy * abs(pose.uy) + gr.vz * abs(pose.uz)) * kv
        fun seen(x: Float, y: Float, z: Float): Boolean {
            val px = pxOf(x, z)
            val py = pyOf(x, y, z)
            return cut.inside(px.toInt(), py.toInt()) || cut.inside((px - hu).toInt(), py.toInt()) || cut.inside((px + hu).toInt(), py.toInt()) ||
                cut.inside(px.toInt(), (py - hv).toInt()) || cut.inside(px.toInt(), (py + hv).toInt())
        }
        for (z in 0 until nz) for (y in 0 until ny) for (x in 0 until nx) {
            if (!near[gr.idx(x, y, z)]) continue
            val X = gr.cx(x); val Y = gr.cy(y); val Z = gr.cz(z)
            if (!seen(X, Y, Z)) continue
            if (symmetric && !seen(-X, Y, Z)) continue
            gr.occ[gr.idx(x, y, z)] = true
        }
        gr.keepLargest()
        val carved = gr.count >= tpl.count * 0.15f
        val solid = if (carved) gr else tpl

        // couleurs
        val colors = colorize(img, cut, solid, pose, symmetric, ::pxOf, ::pyOf)
        val mesh = surfaceMesh(solid, colors, cut.main)
        val q = mesh.size
        return PhotoModel(
            mesh, q[0], q[1], q[2], pose.yaw, pose.pitch,
            fit.iou.coerceIn(0f, 1f), cut.quality, cut.main, cut.second, carved
        ).also { it.voxels = solid }
    }

    /** Couleur de chaque voxel de surface (0 = aucun) d'après la photo. */
    private fun colorize(
        img: Img, cut: Cutout, gr: Grid, pose: Pose, symmetric: Boolean,
        pxOf: (Float, Float) -> Float, pyOf: (Float, Float, Float) -> Float
    ): IntArray {
        val nx = gr.nx
        val ny = gr.ny
        val nz = gr.nz
        val col = IntArray(gr.occ.size)
        val surf = ArrayList<Int>()
        for (z in 0 until nz) for (y in 0 until ny) for (x in 0 until nx) {
            if (!gr.occ[gr.idx(x, y, z)]) continue
            var edge = false
            loop@ for (dz in -1..1) for (dy in -1..1) for (dx in -1..1) {
                if (!gr.on(x + dx, y + dy, z + dz)) { edge = true; break@loop }
            }
            if (edge) surf.add(gr.idx(x, y, z))
        }
        // marche vers l'appareil photo, en unités de voxels
        val sx = pose.kx / gr.vx
        val sy = pose.ky / gr.vy
        val sz = pose.kz / gr.vz
        val sl = sqrt(sx * sx + sy * sy + sz * sz)
        val stx = sx / sl * 0.6f
        val sty = sy / sl * 0.6f
        val stz = sz / sl * 0.6f
        fun visible(x: Int, y: Int, z: Int): Boolean {
            var fx = x + 0.5f + stx * 2f
            var fy = y + 0.5f + sty * 2f
            var fz = z + 0.5f + stz * 2f
            while (true) {
                val ix = fx.toInt(); val iy = fy.toInt(); val iz = fz.toInt()
                if (fx < 0f || fy < 0f || fz < 0f || ix >= nx || iy >= ny || iz >= nz) return true
                if ((ix != x || iy != y || iz != z) && gr.occ[gr.idx(ix, iy, iz)]) return false
                fx += stx; fy += sty; fz += stz
            }
        }
        fun sample(X: Float, Y: Float, Z: Float): Int {
            val px = pxOf(X, Z).toInt()
            val py = pyOf(X, Y, Z).toInt()
            for (rad in intArrayOf(1, 2, 3, 5)) {
                var rs = 0; var gs = 0; var bs = 0; var n = 0
                for (dy in -rad..rad) for (dx in -rad..rad) {
                    if (rad > 1 && abs(dx) < rad && abs(dy) < rad) continue
                    val xx = px + dx; val yy = py + dy
                    if (!cut.opaque(xx, yy)) continue
                    val c = img.px[yy * img.w + xx]
                    rs += r(c); gs += g(c); bs += b(c); n++
                }
                if (n > 0) return lift(rgb(rs / n, gs / n, bs / n))
            }
            return 0
        }
        for (i in surf) {
            val x = i % nx
            val y = (i / nx) % ny
            val z = i / (nx * ny)
            col[i] = if (!visible(x, y, z) && symmetric && gr.occ[gr.idx(nx - 1 - x, y, z)] && visible(nx - 1 - x, y, z)) sample(-gr.cx(x), gr.cy(y), gr.cz(z))
            else sample(gr.cx(x), gr.cy(y), gr.cz(z)) // face cachée : couleur vue à travers (même tissu, même bois)
        }
        // faces jamais vues : couleur des voisines les plus proches
        val q = ArrayDeque<Int>()
        val isSurf = BooleanArray(gr.occ.size)
        for (i in surf) { isSurf[i] = true; if (col[i] != 0) q.add(i) }
        if (q.isEmpty()) { for (i in surf) col[i] = lift(cut.main); return col }
        while (q.isNotEmpty()) {
            val i = q.poll()
            val x = i % nx
            val y = (i / nx) % ny
            val z = i / (nx * ny)
            for (dz in -1..1) for (dy in -1..1) for (dx in -1..1) {
                val xx = x + dx; val yy = y + dy; val zz = z + dz
                if (xx !in 0 until nx || yy !in 0 until ny || zz !in 0 until nz) continue
                val j = gr.idx(xx, yy, zz)
                if (isSurf[j] && col[j] == 0) { col[j] = col[i]; q.add(j) }
            }
        }
        for (i in surf) if (col[i] == 0) col[i] = lift(cut.main)
        return col
    }

    /** Éclaircit un peu : l'éclairage de la photo s'ajoute à celui de la scène. */
    private fun lift(c: Int): Int {
        fun l(v: Int) = (255.0 * (v / 255.0).pow(0.88)).toInt()
        return rgb(l(r(c)), l(g(c)), l(b(c)))
    }

    // ------------------------------------------------------------------ surface lissée

    /**
     * « Surface nets » : un sommet par cube de 8 voxels mixte, des quadrilatères entre voxels plein / vide,
     * deux passes de lissage, normales moyennées. Coordonnées normalisées comme les modèles importés.
     */
    internal fun surfaceMesh(gr: Grid, col: IntArray, fallback: Int): MeshData {
        val nx = gr.nx
        val ny = gr.ny
        val nz = gr.nz
        val cnx = nx + 1
        val cny = ny + 1
        val cnz = nz + 1
        fun cell(ci: Int, cj: Int, ck: Int) = ci + cnx * (cj + cny * ck)
        val vid = IntArray(cnx * cny * cnz) { -1 }
        val pos = FloatList(8192)
        val vcol = ArrayList<Int>()
        val corner = BooleanArray(8)
        val edges = arrayOf(
            intArrayOf(0, 1), intArrayOf(2, 3), intArrayOf(4, 5), intArrayOf(6, 7),
            intArrayOf(0, 2), intArrayOf(1, 3), intArrayOf(4, 6), intArrayOf(5, 7),
            intArrayOf(0, 4), intArrayOf(1, 5), intArrayOf(2, 6), intArrayOf(3, 7)
        )
        for (ck in 0 until cnz) for (cj in 0 until cny) for (ci in 0 until cnx) {
            var any = false
            var all = true
            for (k in 0 until 8) {
                val a = k and 1; val bb = (k shr 1) and 1; val c = (k shr 2) and 1
                corner[k] = gr.on(ci - 1 + a, cj - 1 + bb, ck - 1 + c)
                any = any || corner[k]
                all = all && corner[k]
            }
            if (!any || all) continue
            var sx = 0f; var sy = 0f; var sz = 0f; var n = 0
            for (e in edges) {
                if (corner[e[0]] == corner[e[1]]) continue
                val a0 = e[0] and 1; val b0 = (e[0] shr 1) and 1; val c0 = (e[0] shr 2) and 1
                val a1 = e[1] and 1; val b1 = (e[1] shr 1) and 1; val c1 = (e[1] shr 2) and 1
                sx += ci - 1 + (a0 + a1) / 2f
                sy += cj - 1 + (b0 + b1) / 2f
                sz += ck - 1 + (c0 + c1) / 2f
                n++
            }
            var rs = 0; var gs = 0; var bs = 0; var m = 0
            for (k in 0 until 8) if (corner[k]) {
                val x = ci - 1 + (k and 1); val y = cj - 1 + ((k shr 1) and 1); val z = ck - 1 + ((k shr 2) and 1)
                val c = col[gr.idx(x, y, z)]
                if (c != 0) { rs += r(c); gs += g(c); bs += b(c); m++ }
            }
            vid[cell(ci, cj, ck)] = vcol.size
            pos.add(sx / n); pos.add(sy / n); pos.add(sz / n)
            vcol.add(if (m > 0) rgb(rs / m, gs / m, bs / m) else lift(fallback))
        }
        val quads = ArrayList<Int>()
        fun quad(a: Int, bq: Int, c: Int, d: Int, flip: Boolean) {
            if (a < 0 || bq < 0 || c < 0 || d < 0) return
            if (flip) { quads.add(a); quads.add(d); quads.add(c); quads.add(bq) } else { quads.add(a); quads.add(bq); quads.add(c); quads.add(d) }
        }
        for (z in 0 until nz) for (y in 0 until ny) for (x in -1 until nx) {
            val a = gr.on(x, y, z); val bq = gr.on(x + 1, y, z)
            if (a == bq) continue
            val ci = x + 1
            quad(vid[cell(ci, y, z)], vid[cell(ci, y + 1, z)], vid[cell(ci, y + 1, z + 1)], vid[cell(ci, y, z + 1)], !a)
        }
        for (z in 0 until nz) for (y in -1 until ny) for (x in 0 until nx) {
            val a = gr.on(x, y, z); val bq = gr.on(x, y + 1, z)
            if (a == bq) continue
            val cj = y + 1
            quad(vid[cell(x, cj, z)], vid[cell(x, cj, z + 1)], vid[cell(x + 1, cj, z + 1)], vid[cell(x + 1, cj, z)], !a)
        }
        for (z in -1 until nz) for (y in 0 until ny) for (x in 0 until nx) {
            val a = gr.on(x, y, z); val bq = gr.on(x, y, z + 1)
            if (a == bq) continue
            val ck = z + 1
            quad(vid[cell(x, y, ck)], vid[cell(x + 1, y, ck)], vid[cell(x + 1, y + 1, ck)], vid[cell(x, y + 1, ck)], !a)
        }
        val nv = vcol.size
        val p = pos.toArray()
        // en mètres
        for (i in 0 until nv) {
            p[i * 3] = (p[i * 3] + 0.5f) * gr.vx - gr.W / 2f
            p[i * 3 + 1] = (p[i * 3 + 1] + 0.5f) * gr.vy
            p[i * 3 + 2] = (p[i * 3 + 2] + 0.5f) * gr.vz - gr.D / 2f
        }
        // lissage
        val sum = FloatArray(nv * 3)
        val cnt = IntArray(nv)
        repeat(2) {
            java.util.Arrays.fill(sum, 0f)
            java.util.Arrays.fill(cnt, 0)
            var qi = 0
            while (qi < quads.size) {
                for (e in 0 until 4) {
                    val a = quads[qi + e]
                    val bq = quads[qi + (e + 1) % 4]
                    for (k in 0..2) { sum[a * 3 + k] += p[bq * 3 + k]; sum[bq * 3 + k] += p[a * 3 + k] }
                    cnt[a]++; cnt[bq]++
                }
                qi += 4
            }
            for (i in 0 until nv) if (cnt[i] > 0) for (k in 0..2) p[i * 3 + k] += 0.45f * (sum[i * 3 + k] / cnt[i] - p[i * 3 + k])
        }
        // normales
        val nrm = FloatArray(nv * 3)
        val tris = IntArray(quads.size / 4 * 6)
        var t = 0
        var qi = 0
        while (qi < quads.size) {
            val a = quads[qi]; val bq = quads[qi + 1]; val c = quads[qi + 2]; val d = quads[qi + 3]
            tris[t++] = a; tris[t++] = bq; tris[t++] = c
            tris[t++] = a; tris[t++] = c; tris[t++] = d
            qi += 4
        }
        var k = 0
        while (k < tris.size) {
            val a = tris[k]; val bq = tris[k + 1]; val c = tris[k + 2]
            val ux = p[bq * 3] - p[a * 3]; val uy = p[bq * 3 + 1] - p[a * 3 + 1]; val uz = p[bq * 3 + 2] - p[a * 3 + 2]
            val vx = p[c * 3] - p[a * 3]; val vy = p[c * 3 + 1] - p[a * 3 + 1]; val vz = p[c * 3 + 2] - p[a * 3 + 2]
            val fx = uy * vz - uz * vy
            val fy = uz * vx - ux * vz
            val fz = ux * vy - uy * vx
            for (v in intArrayOf(a, bq, c)) { nrm[v * 3] += fx; nrm[v * 3 + 1] += fy; nrm[v * 3 + 2] += fz }
            k += 3
        }
        // boîte englobante → coordonnées normalisées
        var x0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var y1 = -Float.MAX_VALUE; var z0 = Float.MAX_VALUE; var z1 = -Float.MAX_VALUE
        for (i in 0 until nv) {
            x0 = min(x0, p[i * 3]); x1 = max(x1, p[i * 3])
            y0 = min(y0, p[i * 3 + 1]); y1 = max(y1, p[i * 3 + 1])
            z0 = min(z0, p[i * 3 + 2]); z1 = max(z1, p[i * 3 + 2])
        }
        if (nv == 0) { x0 = -0.5f; x1 = 0.5f; y0 = 0f; y1 = 1f; z0 = -0.5f; z1 = 0.5f }
        val sxx = max(1e-4f, x1 - x0)
        val syy = max(1e-4f, y1 - y0)
        val szz = max(1e-4f, z1 - z0)
        val cx = (x0 + x1) / 2f
        val cz = (z0 + z1) / 2f
        val out = FloatArray(tris.size * 9)
        val hull = FloatList(4096)
        var o = 0
        for ((n, v) in tris.withIndex()) {
            out[o] = (p[v * 3] - cx) / sxx
            out[o + 1] = (p[v * 3 + 1] - y0) / syy
            out[o + 2] = (p[v * 3 + 2] - cz) / szz
            var fx = nrm[v * 3] * sxx
            var fy = nrm[v * 3 + 1] * syy
            var fz = nrm[v * 3 + 2] * szz
            val l = sqrt(fx * fx + fy * fy + fz * fz)
            if (l > 1e-12f) { fx /= l; fy /= l; fz /= l } else { fy = 1f }
            out[o + 3] = fx; out[o + 4] = fy; out[o + 5] = fz
            val c = vcol[v]
            out[o + 6] = r(c) / 255f; out[o + 7] = g(c) / 255f; out[o + 8] = b(c) / 255f
            if (n % 3 == 0 && hull.size < 30000) { hull.add(out[o]); hull.add(out[o + 2]) }
            o += 9
        }
        return MeshData(floatArrayOf(sxx, syy, szz), listOf(MeshBatch3(fallback, out, 9)), MeshBuilder.convexHull(hull.toArray()))
    }

    // ------------------------------------------------------------------ choix d'une photo

    /**
     * Note d'une photo candidate (0 à 1) : détourage net, silhouette proche de la forme type,
     * couleur proche de celle voulue ([target] = 0 pour ignorer la couleur).
     */
    fun rate(img: Img, parts: List<Part>, w: Float, d: Float, h: Float, target: Int): Float {
        val cut = cutout(img) ?: return 0f
        val gr = template(parts, w, h, d, 28)
        val fit = bestPose(gr, cut, 32, adapt = true)
        val shape = fit.iou.coerceIn(0f, 1f) * kotlin.math.exp(-1.2f * fit.mismatch)
        val colorScore = if (target == 0) 0.6f else (1f - dist(cut.main, target) / 240f).coerceIn(0f, 1f)
        return (0.42f * cut.quality + 0.38f * shape + 0.2f * colorScore) * (if (cut.quality < 0.35f) 0.5f else 1f)
    }
}
