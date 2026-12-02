package com.ambroise.plan3d.gl

import android.opengl.Matrix
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.Part
import com.ambroise.plan3d.model.Pool
import com.ambroise.plan3d.model.Vec2
import com.ambroise.plan3d.model.Zone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Géométrie 3D d'une piscine : bassin creusé (parois et fond suivant le profil), eau transparente,
 * margelles, plage, escalier, banquette, plage immergée, toboggan, plongeoir, cascade, spa,
 * projecteurs (allumés de nuit), couverture, barrière, douche, local technique.
 */
object PoolBuilder {
    private const val WHITE = 0xFFF4F6F7.toInt()
    private const val INOX = 0xFFCFD4D8.toInt()
    private const val DARK = 0xFF34373B.toInt()
    private const val HIGHLIGHT = 0xFFFF8A3D.toInt()

    private class Mesh {
        val d = ArrayList<Float>()
        fun v(p: FloatArray, n: FloatArray) { d.add(p[0]); d.add(p[1]); d.add(p[2]); d.add(n[0]); d.add(n[1]); d.add(n[2]) }
        fun tri(a: FloatArray, b: FloatArray, c: FloatArray) {
            val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]
            val vx = c[0] - a[0]; val vy = c[1] - a[1]; val vz = c[2] - a[2]
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
            val l = sqrt(nx * nx + ny * ny + nz * nz)
            if (l < 1e-9f) return
            nx /= l; ny /= l; nz /= l
            val n = floatArrayOf(nx, ny, nz)
            v(a, n); v(b, n); v(c, n)
        }
        fun quad(a: FloatArray, b: FloatArray, c: FloatArray, d2: FloatArray) { tri(a, b, c); tri(a, c, d2) }
        fun batch(color: Int, tex: String? = null, scale: Float = 1f, alpha: Float = 1f, fx: Int = 0) = MeshBatch(color, d.toFloatArray(), tex, scale, alpha, fx)
    }

    private fun box(x: Float, y: Float, z: Float, ang: Float, sx: Float, sy: Float, sz: Float): FloatArray {
        val m = FloatArray(16)
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, x, y, z)
        Matrix.rotateM(m, 0, -ang, 0f, 1f, 0f)
        Matrix.scaleM(m, 0, sx, sy, sz)
        return m
    }

    /** Découpe d'un polygone par une bande x0 ≤ x ≤ x1 (Sutherland–Hodgman). */
    private fun clipX(poly: List<Vec2>, x0: Float, x1: Float): List<Vec2> {
        fun clip(src: List<Vec2>, inside: (Vec2) -> Boolean, cut: (Vec2, Vec2) -> Vec2): List<Vec2> {
            val out = ArrayList<Vec2>()
            if (src.isEmpty()) return out
            var prev = src.last()
            for (cur in src) {
                val ci = inside(cur); val pi = inside(prev)
                if (ci) { if (!pi) out.add(cut(prev, cur)); out.add(cur) } else if (pi) out.add(cut(prev, cur))
                prev = cur
            }
            return out
        }
        fun atX(a: Vec2, b: Vec2, x: Float): Vec2 { val t = (x - a.x) / (b.x - a.x); return Vec2(x, a.y + (b.y - a.y) * t) }
        val p1 = clip(poly, { it.x >= x0 }) { a, b -> atX(a, b, x0) }
        return clip(p1, { it.x <= x1 }) { a, b -> atX(a, b, x1) }
    }

    /** [selectedEquip] = numéro de l'équipement en cours de placement (surligné). */
    fun build(z: Zone, boxes: ArrayList<Box3>, meshes: ArrayList<MeshBatch>, lights: ArrayList<Float>, lightCols: ArrayList<Float>, selectedEquip: Int = -1) {
        if (z.points.size < 3) return
        Pool.init(z)
        val local = Pool.localPoints(z)
        val minX = local.minOf { it.x }; val maxX = local.maxOf { it.x }
        val minY = local.minOf { it.y }; val maxY = local.maxOf { it.y }
        val (cen, ang) = Pool.frame(z)
        val top = Pool.topY(z)
        val water = Pool.waterY(z)
        val liner = Pool.linerColor(z)
        val linerTex = Pool.linerTex(z)
        val impl = Pool.implantation(z)
        fun P(lx: Float, ly: Float, h: Float): FloatArray { val q = Pool.toPlan(cen.x, cen.y, ang, Vec2(lx, ly)); return floatArrayOf(q.x, h, q.y) }
        fun depth(lx: Float) = Pool.depthAt(z, lx, minX, maxX)
        fun bx(lx: Float, ly: Float, y0: Float, y1: Float, sx: Float, sz: Float, color: Int, alpha: Float = 1f, rot: Float = 0f, cyl: Boolean = false, emissive: Boolean = false, shadow: Boolean = false) {
            val q = Pool.toPlan(cen.x, cen.y, ang, Vec2(lx, ly))
            boxes.add(Box3(box(q.x, (y0 + y1) / 2f, q.y, ang + rot, sx, abs(y1 - y0), sz), color, alpha, false,
                shape = if (cyl) Part.CYL else Part.BOX, emissive = emissive, shadow = shadow))
        }
        val shallowLeft = Pool.s(z, "sens", "gauche") == "gauche"
        val shallowX = if (shallowLeft) minX else maxX
        val deepX = if (shallowLeft) maxX else minX
        val dirIn = if (shallowLeft) 1f else -1f // du petit bain vers le grand bain

        // -------------------------------------------------------------- parois du bassin
        val walls = Mesh()
        for (i in local.indices) {
            val a = local[i]
            val b = local[(i + 1) % local.size]
            val len = a.dist(b)
            val n = max(1, (len / 0.5f).toInt())
            for (k in 0 until n) {
                val p0 = a + (b - a) * (k.toFloat() / n)
                val p1 = a + (b - a) * ((k + 1).toFloat() / n)
                val b0 = top - depth(p0.x)
                val b1 = top - depth(p1.x)
                walls.quad(P(p0.x, p0.y, top), P(p1.x, p1.y, top), P(p1.x, p1.y, b1), P(p0.x, p0.y, b0))
            }
        }
        meshes.add(walls.batch(liner, linerTex, if (linerTex == "b:mosaique") 0.4f else 0.6f, fx = 2))

        // -------------------------------------------------------------- fond (bandes suivant le profil)
        val floor = Mesh()
        val strips = 24
        val sw = (maxX - minX) / strips
        for (k in 0 until strips) {
            val x0 = minX + k * sw - 0.0005f
            val x1 = minX + (k + 1) * sw + 0.0005f
            val piece = clipX(local, x0, x1)
            if (piece.size < 3 || abs(Geo.polygonArea(piece)) < 1e-5f) continue
            val idx = Geo.triangulate(piece)
            var t = 0
            while (t + 2 < idx.size) {
                val a = piece[idx[t]]; val b = piece[idx[t + 1]]; val c = piece[idx[t + 2]]
                floor.tri(P(a.x, a.y, top - depth(a.x)), P(b.x, b.y, top - depth(b.x)), P(c.x, c.y, top - depth(c.x)))
                t += 3
            }
        }
        meshes.add(floor.batch(Pool.mix(liner, 0xFFFFFFFF.toInt(), 0.12f), linerTex, if (linerTex == "b:mosaique") 0.4f else 0.6f, fx = 2))

        // -------------------------------------------------------------- murs extérieurs (semi-enterrée, hors-sol)
        if (top > 0.05f) {
            val outer = Geo.offsetPolygon(z.points, 0.25f)
            val m = Mesh()
            for (i in outer.indices) {
                val a = outer[i]; val b = outer[(i + 1) % outer.size]
                m.quad(floatArrayOf(a.x, 0f, a.y), floatArrayOf(b.x, 0f, b.y), floatArrayOf(b.x, top, b.y), floatArrayOf(a.x, top, a.y))
            }
            val wood = Pool.s(z, "structure", "liner") == "bois"
            meshes.add(m.batch(if (wood) 0xFF9A7452.toInt() else 0xFFD8D2C6.toInt(), if (wood) "b:bois_terrasse" else "b:beton", 1.2f))
        }

        // -------------------------------------------------------------- plage (anneau)
        val pl = Pool.plage(z)
        if (pl != "aucune" && z.border > 0.31f) {
            val (tex, col) = when (pl) {
                "bois" -> "b:bois_terrasse" to 0xFF9A7452.toInt()
                "composite" -> "b:composite" to 0xFF7A6E66.toInt()
                "carrelage" -> "b:carrelage" to 0xFFE6E0D6.toInt()
                "beton" -> "b:beton" to 0xFFC9C3B8.toInt()
                else -> "b:dalles" to 0xFFD8C7A8.toInt()
            }
            ring(Geo.offsetPolygon(z.points, z.border), Geo.offsetPolygon(z.points, 0.29f), if (top > 0.05f) 0f else -0.02f, top + 0.03f, col, tex, 1.2f, meshes)
        }
        // margelles
        ring(Geo.offsetPolygon(z.points, 0.3f), z.points, top - 0.01f, top + 0.05f, Pool.copingColor(z), Pool.copingTex(z), 0.9f, meshes, inner = true)

        // -------------------------------------------------------------- eau
        val w = Mesh()
        val idx = Geo.triangulate(z.points)
        var t = 0
        while (t + 2 < idx.size) {
            val a = z.points[idx[t]]; val b = z.points[idx[t + 1]]; val c = z.points[idx[t + 2]]
            w.tri(floatArrayOf(a.x, water, a.y), floatArrayOf(b.x, water, b.y), floatArrayOf(c.x, water, c.y))
            t += 3
        }
        val cover = Pool.s(z, "couverture", "aucune")
        val closed = Pool.b(z, "couverture_fermee") && cover != "aucune"
        meshes.add(w.batch(Pool.waterColor(z), "b:eau", 2.2f, 0.5f, fx = 1))

        // -------------------------------------------------------------- escalier et aménagements immergés
        val stepCol = Pool.mix(liner, WHITE, 0.55f)
        val pmin = depth(shallowX + dirIn * 0.05f)
        val floorShallow = top - pmin
        var stairs = Pool.s(z, "escalier", "roman")
        if (impl == "horssol" && stairs != "aucun") stairs = "echelle"
        val halfW = (maxY - minY) / 2f
        val midY = (minY + maxY) / 2f
        when (stairs) {
            "roman" -> {
                val romaine = Pool.shape(z) == "romaine"
                val r0 = if (romaine) min(Pool.width(z) * 0.32f, 1.3f) else min(1.2f, halfW * 0.9f)
                val cx = if (romaine) shallowX + dirIn * r0 else shallowX
                for (k in 0 until 3) {
                    val r = r0 * (1f - k * 0.3f)
                    val topStep = top - 0.25f - 0.25f * (2 - k)
                    if (topStep <= floorShallow + 0.05f) continue
                    bx(cx, midY, floorShallow, topStep, r * 2f, r * 2f, stepCol, cyl = true)
                }
            }
            "angle" -> {
                val r0 = min(1.2f, halfW * 0.9f)
                for (k in 0 until 3) {
                    val r = r0 * (1f - k * 0.3f)
                    val topStep = top - 0.25f - 0.25f * (2 - k)
                    if (topStep <= floorShallow + 0.05f) continue
                    bx(shallowX, minY, floorShallow, topStep, r * 2f, r * 2f, stepCol, cyl = true)
                }
            }
            "droit" -> for (k in 0 until 3) {
                val topStep = top - 0.25f * (k + 1)
                if (topStep <= floorShallow + 0.05f) continue
                bx(shallowX + dirIn * (0.35f * k + 0.175f), midY, floorShallow, topStep, 0.35f, maxY - minY, stepCol)
            }
            "echelle" -> {
                val lx = deepX - dirIn * 1.2f
                for (s in listOf(-0.25f, 0.25f)) {
                    bx(lx + s, maxY - 0.08f, water - 0.9f, top + 0.85f, 0.045f, 0.045f, INOX, cyl = true)
                    bx(lx + s, maxY + 0.12f, top + 0.82f, top + 0.88f, 0.045f, 0.4f, INOX)
                }
                for (k in 1..3) bx(lx, maxY - 0.12f, top - 0.25f * k - 0.02f, top - 0.25f * k, 0.5f, 0.12f, INOX)
            }
        }
        if (Pool.b(z, "banquette")) {
            bx((minX + maxX) / 2f, maxY - 0.22f, top - depth((minX + maxX) / 2f), top - 0.5f, (maxX - minX) * 0.5f, 0.45f, stepCol)
        }
        if (Pool.b(z, "plage_immergee")) {
            bx(shallowX + dirIn * 0.9f, midY, floorShallow, top - 0.2f, 1.8f, maxY - minY, Pool.mix(stepCol, 0xFFE3D3B0.toInt(), 0.3f))
        }
        if (Pool.b(z, "nage_cc")) {
            bx(deepX - dirIn * 0.02f, midY, water - 0.55f, water - 0.15f, 0.03f, 0.45f, WHITE)
            for (s in listOf(-0.1f, 0.1f)) bx(deepX - dirIn * 0.04f, midY + s, water - 0.33f, water - 0.27f, 0.05f, 0.06f, DARK, cyl = true)
        }
        // -------------------------------------------------------------- équipements (placés à la main ou automatiques)
        val lightMode = Pool.s(z, "eclairage", "blanc").let { if (it == "aucun") "blanc" else it }
        val palette = when (lightMode) {
            "bleu" -> listOf(floatArrayOf(0.25f, 0.55f, 1.4f))
            "couleur" -> listOf(floatArrayOf(0.4f, 0.4f, 1.6f), floatArrayOf(0.2f, 1.2f, 1.0f), floatArrayOf(1.2f, 0.3f, 1.1f))
            else -> listOf(floatArrayOf(1.2f, 1.15f, 1.0f))
        }
        var lightK = 0
        for ((ei, e) in Pool.equipment(z).withIndex()) {
            val sel = ei == selectedEquip
            val t = Pool.equipType(e.type)
            if (t.floor) {
                val fy = top - Pool.depthAt(z, e.x, minX, maxX)
                when (e.type) {
                    "bulles" -> {
                        bx(e.x, e.y, fy, fy + 0.02f, 0.6f, 0.6f, if (sel) HIGHLIGHT else Pool.mix(liner, WHITE, 0.7f), cyl = true)
                        for (k in 0 until 7) {
                            val a = k * 0.9f
                            val r = 0.12f + (k % 3) * 0.07f
                            val h = fy + 0.15f + ((k * 37) % 100) / 100f * (water - fy - 0.2f).coerceAtLeast(0.1f)
                            bx(e.x + cos(a) * r, e.y + sin(a) * r, h, h + 0.05f, 0.05f, 0.05f, WHITE, 0.55f, cyl = true)
                        }
                    }
                    else -> {
                        bx(e.x, e.y, fy, fy + 0.015f, 0.3f, 0.3f, if (sel) HIGHLIGHT else WHITE)
                        bx(e.x, e.y, fy + 0.01f, fy + 0.02f, 0.2f, 0.2f, DARK)
                    }
                }
                continue
            }
            val (q, n) = Pool.snapWall(local, e.x, e.y)
            val tan = Geo.deg(atan2(n.x, -n.y))
            val y = top - e.depth
            fun at(off: Float) = q + n * off
            when (e.type) {
                "jet" -> {
                    val c0 = at(0.012f)
                    bx(c0.x, c0.y, y - 0.045f, y + 0.045f, 0.09f, 0.025f, if (sel) HIGHLIGHT else INOX, rot = tan)
                    val c1 = at(0.028f)
                    bx(c1.x, c1.y, y - 0.018f, y + 0.018f, 0.036f, 0.012f, DARK, rot = tan)
                }
                "refoulement" -> {
                    val c0 = at(0.012f)
                    bx(c0.x, c0.y, y - 0.035f, y + 0.035f, 0.07f, 0.025f, if (sel) HIGHLIGHT else WHITE, rot = tan)
                    val c1 = at(0.026f)
                    bx(c1.x, c1.y, y - 0.012f, y + 0.012f, 0.024f, 0.01f, DARK, rot = tan)
                }
                "prise_balai" -> {
                    val c0 = at(0.012f)
                    bx(c0.x, c0.y, y - 0.04f, y + 0.04f, 0.08f, 0.025f, if (sel) HIGHLIGHT else WHITE, rot = tan)
                    val c1 = at(0.026f)
                    bx(c1.x, c1.y, y - 0.02f, y + 0.02f, 0.04f, 0.01f, 0xFF5A6066.toInt(), rot = tan)
                }
                "skimmer" -> {
                    val c0 = at(0.01f)
                    bx(c0.x, c0.y, top - 0.24f, top - 0.04f, 0.36f, 0.02f, if (sel) HIGHLIGHT else WHITE, rot = tan)
                    val c1 = at(0.022f)
                    bx(c1.x, c1.y, top - 0.2f, top - 0.08f, 0.28f, 0.01f, DARK, rot = tan)
                    val lid = at(-0.42f)
                    bx(lid.x, lid.y, top + 0.05f, top + 0.065f, 0.32f, 0.32f, 0xFFE9E6E0.toInt(), rot = tan)
                }
                "projecteur" -> {
                    val col = palette[lightK++ % palette.size]
                    val disc = 0xFF000000.toInt() or ((col[0] / 1.6f * 255).toInt().coerceIn(0, 255) shl 16) or ((col[1] / 1.6f * 255).toInt().coerceIn(0, 255) shl 8) or (col[2] / 1.6f * 255).toInt().coerceIn(0, 255)
                    val c0 = at(0.015f)
                    bx(c0.x, c0.y, y - 0.1f, y + 0.1f, 0.2f, 0.03f, if (sel) HIGHLIGHT else Pool.mix(disc, WHITE, 0.4f), rot = tan, emissive = !sel)
                    val lq = Pool.toPlan(cen.x, cen.y, ang, at(0.6f))
                    if (lights.size / 3 < 8) {
                        lights.add(lq.x); lights.add(y); lights.add(lq.y)
                        lightCols.add(col[0]); lightCols.add(col[1]); lightCols.add(col[2])
                    }
                }
            }
        }

        // -------------------------------------------------------------- toboggan
        val slide = Pool.s(z, "toboggan", "aucun")
        if (slide != "aucun") {
            val sg = if (Pool.s(z, "toboggan_cote", "droite") == "droite") 1f else -1f
            val sideY = if (sg > 0) maxY else minY
            val xE = deepX - dirIn * min(1.6f, (maxX - minX) * 0.3f)
            val col = Pool.s(z, "toboggan_couleur", "").toLongOrNull()?.toInt() ?: Pool.tobogganColors[0].second
            val path = ArrayList<FloatArray>() // (lx, ly, h)
            val entryH = water + 0.3f
            when (slide) {
                "droit" -> {
                    val len = 3.2f
                    val topH = top + 2.0f
                    for (i in 0..20) {
                        val u = i / 20f
                        val ly = sideY + sg * (len * (1f - u)) - sg * 0.55f * u
                        val h = entryH + (topH - entryH) * (1f - u).let { it * it * (3f - 2f * it) }
                        path.add(floatArrayOf(xE, ly, h))
                    }
                    ladder(P(xE, sideY + sg * (len + 0.45f), 0f), topH, ang + if (sg > 0) 0f else 180f, boxes)
                    bx(xE, sideY + sg * (len + 0.15f), topH - 0.05f, topH, 0.8f, 0.7f, DARK)
                }
                "courbe" -> {
                    val r = 2.2f
                    val yEnd = sideY + sg * 0.8f
                    val topH = top + 2.2f
                    val q = -dirIn
                    val cX = xE + q * r
                    val pts = ArrayList<FloatArray>()
                    for (i in 0..18) {
                        val th = (PI / 2 * (1 - i / 18.0)).toFloat() // π/2 → 0
                        pts.add(floatArrayOf(cX - q * r * cos(th), yEnd + sg * r * sin(th)))
                    }
                    pts.add(floatArrayOf(xE, sideY - sg * 0.55f))
                    val n = pts.size
                    for (i in 0 until n) {
                        val u = i / (n - 1f)
                        val h = entryH + (topH - entryH) * (1f - u).let { it * it * (3f - 2f * it) }
                        path.add(floatArrayOf(pts[i][0], pts[i][1], h))
                    }
                    val s0 = path.first()
                    bx(s0[0], s0[1], topH - 0.05f, topH, 0.8f, 0.8f, DARK)
                    ladder(P(s0[0] + q * 0.55f, s0[1], 0f), topH, ang + 90f, boxes)
                }
                else -> { // spirale
                    val rr = 1.1f
                    val cx = xE - dirIn * rr
                    val cy = sideY + sg * 1.7f
                    val topH = top + 2.6f
                    val turns = 1.25f
                    val m = 36
                    for (i in 0..m) {
                        val u = i / m.toFloat()
                        val psi = (2 * PI * turns * (1 - u)).toFloat()
                        path.add(floatArrayOf(cx + rr * cos(psi) * dirIn, cy + sg * rr * sin(psi), topH + (entryH + 0.25f - topH) * u))
                    }
                    val last = path.last()
                    for (i in 1..4) {
                        val u = i / 4f
                        path.add(floatArrayOf(last[0], last[1] + (sideY - sg * 0.55f - last[1]) * u, last[2] + (entryH - last[2]) * u))
                    }
                    bx(cx, cy, 0f, topH + 0.3f, 0.16f, 0.16f, DARK, cyl = true, shadow = true)
                    bx(cx, cy, topH - 0.05f, topH, 0.9f, 0.9f, DARK)
                    ladder(P(cx, cy + sg * 0.8f, 0f), topH, ang + if (sg > 0) 0f else 180f, boxes)
                }
            }
            // goulotte en U le long du chemin
            val chute = Mesh()
            val prof = 9
            val rad = 0.32f
            var prevRing: Array<FloatArray>? = null
            for (i in path.indices) {
                val c0 = path[i]
                val nx = path[min(i + 1, path.size - 1)]
                val pv = path[max(i - 1, 0)]
                var tx = nx[0] - pv[0]; var ty = nx[1] - pv[1]
                val tl = sqrt(tx * tx + ty * ty).coerceAtLeast(1e-4f)
                tx /= tl; ty /= tl
                // vecteur horizontal perpendiculaire (repère local)
                val sx = -ty; val sy = tx
                val ring = Array(prof) { k ->
                    val a = PI.toFloat() * k / (prof - 1)
                    val off = cos(a) * rad
                    val down = sin(a) * rad * 0.75f
                    P(c0[0] + sx * off, c0[1] + sy * off, c0[2] - down + 0.12f)
                }
                val pr = prevRing
                if (pr != null) for (k in 0 until prof - 1) chute.quad(pr[k], ring[k], ring[k + 1], pr[k + 1])
                prevRing = ring
            }
            meshes.add(chute.batch(col))
            // poteaux sous la goulotte
            if (slide != "spirale") {
                for (i in listOf(path.size / 4, path.size / 2, path.size * 3 / 4)) {
                    val c0 = path[i]
                    val inPool = Geo.pointInPolygon(Vec2(c0[0], c0[1]), local)
                    if (!inPool) bx(c0[0], c0[1], 0f, c0[2] - 0.15f, 0.07f, 0.07f, DARK, cyl = true, shadow = true)
                }
            }
        }

        // -------------------------------------------------------------- plongeoir
        if (Pool.b(z, "plongeoir")) {
            val out = if (shallowLeft) 1f else -1f // vers l'extérieur au grand bain
            bx(deepX + out * 0.75f, midY, top + 0.05f, top + 0.45f, 0.5f, 0.45f, WHITE, shadow = true)
            bx(deepX - out * 0.3f, midY, top + 0.45f, top + 0.51f, 1.9f, 0.5f, 0xFF2F7FD0.toInt(), shadow = true)
        }

        // -------------------------------------------------------------- cascade
        val casc = Pool.s(z, "cascade", "aucune")
        if (casc != "aucune") {
            val oppY = if (Pool.s(z, "toboggan_cote", "droite") == "droite") minY else maxY
            val sgo = if (oppY == minY) -1f else 1f
            val cxm = (minX + maxX) / 2f
            if (casc == "lame") {
                bx(cxm, oppY + sgo * 0.15f, top + 0.05f, top + 0.75f, 0.6f, 0.2f, INOX, shadow = true)
                bx(cxm, oppY - sgo * 0.12f, water, top + 0.62f, 0.5f, 0.02f, 0xFFBFE8F7.toInt(), alpha = 0.45f)
            } else {
                for (k in 0 until 5) bx(cxm + (k - 2) * 0.35f, oppY + sgo * (0.35f + (k % 2) * 0.2f), top, top + 0.5f + (k % 3) * 0.25f, 0.6f, 0.55f, 0xFF8C857C.toInt(), cyl = true, shadow = true)
                bx(cxm, oppY - sgo * 0.1f, water, top + 0.7f, 0.45f, 0.03f, 0xFFBFE8F7.toInt(), alpha = 0.45f)
            }
        }

        // -------------------------------------------------------------- spa débordant
        if (Pool.b(z, "spa")) {
            val sx = shallowX - dirIn * 1.05f
            val sy = minY - 1.05f + 0.6f
            bx(sx, sy, 0f, top + 0.45f, 2.0f, 2.0f, Pool.copingColor(z), cyl = true, shadow = true)
            bx(sx, sy, top + 0.45f, top + 0.46f, 1.7f, 1.7f, Pool.waterColor(z), alpha = 0.8f, cyl = true)
        }

        // -------------------------------------------------------------- couverture
        when (cover) {
            "volet", "rideau" -> {
                // coffre du volet (banc) au petit bain
                if (cover == "volet") bx(shallowX - dirIn * 0.32f, midY, top + 0.05f, top + 0.45f, 0.45f, maxY - minY + 0.4f, WHITE, shadow = true)
                if (closed) {
                    val m = Mesh()
                    var k = 0
                    while (k + 2 < idx.size) {
                        val a = z.points[idx[k]]; val b = z.points[idx[k + 1]]; val c = z.points[idx[k + 2]]
                        m.tri(floatArrayOf(a.x, water + 0.03f, a.y), floatArrayOf(b.x, water + 0.03f, b.y), floatArrayOf(c.x, water + 0.03f, c.y))
                        k += 3
                    }
                    meshes.add(m.batch(if (cover == "volet") 0xFFD9DCDF.toInt() else 0xFFE3D6BC.toInt(), "b:lambris", 0.6f))
                }
            }
            "bache" -> if (closed) {
                val o = Geo.offsetPolygon(z.points, 0.25f)
                val m = Mesh()
                val ii = Geo.triangulate(o)
                var k = 0
                while (k + 2 < ii.size) {
                    val a = o[ii[k]]; val b = o[ii[k + 1]]; val c = o[ii[k + 2]]
                    m.tri(floatArrayOf(a.x, top + 0.07f, a.y), floatArrayOf(b.x, top + 0.07f, b.y), floatArrayOf(c.x, top + 0.07f, c.y))
                    k += 3
                }
                meshes.add(m.batch(0xFF2E5A4C.toInt()))
            }
            "abri_bas", "abri_haut" -> {
                val hh = if (cover == "abri_haut") 2.4f else 0.9f
                val len = if (closed) (maxX - minX + 0.8f) else (maxX - minX + 0.8f) * 0.25f
                val x0 = if (closed) minX - 0.4f else (if (shallowLeft) maxX + 0.4f - len else minX - 0.4f)
                vault(::P, x0, x0 + len, minY - 0.4f, maxY + 0.4f, top + 0.05f, hh, meshes)
            }
        }

        // -------------------------------------------------------------- sécurité
        when (Pool.s(z, "securite", "alarme")) {
            "alarme" -> bx(deepX - dirIn * 0.3f, minY - 0.15f, top + 0.05f, top + 0.2f, 0.15f, 0.12f, WHITE)
            "barriere" -> {
                val fence = Geo.offsetPolygon(z.points, z.border + 0.6f)
                for (i in fence.indices) {
                    val a = fence[i]; val b = fence[(i + 1) % fence.size]
                    if (i == 0) continue // portillon
                    val mid = (a + b) * 0.5f
                    val angE = Math.toDegrees(atan2((b - a).y.toDouble(), (b - a).x.toDouble())).toFloat()
                    val len = a.dist(b)
                    boxes.add(Box3(box(a.x, 0.61f, a.y, angE, 0.05f, 1.22f, 0.05f), DARK, 1f, false))
                    boxes.add(Box3(box(mid.x, 0.64f, mid.y, angE, len, 1.12f, 0.015f), 0xFF9EC9DE.toInt(), 0.3f, false))
                    boxes.add(Box3(box(mid.x, 1.21f, mid.y, angE, len, 0.03f, 0.05f), DARK, 1f, false))
                }
            }
        }

        // -------------------------------------------------------------- douche, local technique, chauffage
        if (Pool.b(z, "douche")) {
            val dx = shallowX - dirIn * (z.border * 0.6f + 0.3f)
            bx(dx, maxY + 0.3f, 0f, 2.2f, 0.12f, 0.12f, DARK, shadow = true)
            bx(dx, maxY + 0.12f, 2.1f, 2.15f, 0.25f, 0.25f, INOX, cyl = true)
        }
        if (Pool.b(z, "local") || Pool.s(z, "chauffage", "aucun") == "pac") {
            val lxx = deepX + (if (shallowLeft) 1f else -1f) * (z.border + 1.3f)
            if (Pool.b(z, "local")) bx(lxx, minY - 0.2f, 0f, 1.2f, 1.5f, 1.2f, 0xFFB7AE9E.toInt(), shadow = true)
            if (Pool.s(z, "chauffage", "aucun") == "pac") bx(lxx, minY + 1.2f, 0f, 0.65f, 1.0f, 0.4f, 0xFF5A5E63.toInt(), shadow = true)
        }
        if (Pool.s(z, "chauffage", "aucun") == "solaire") {
            val lxx = deepX + (if (shallowLeft) 1f else -1f) * (z.border + 1.5f)
            bx(lxx, midY, 0f, 0.05f, 2.0f, 1.0f, 0xFF1E2A3A.toInt())
        }
    }

    /** Anneau entre deux polygones (plage, margelles), dessus + tranche extérieure (+ tranche intérieure). */
    private fun ring(outer: List<Vec2>, hole: List<Vec2>, y0: Float, y1: Float, color: Int, tex: String?, scale: Float, meshes: ArrayList<MeshBatch>, inner: Boolean = false) {
        if (outer.size < 3 || hole.size < 3) return
        val m = Mesh()
        val (poly, idx) = Geo.withHole(outer, hole)
        var t = 0
        while (t + 2 < idx.size) {
            val a = poly[idx[t]]; val b = poly[idx[t + 1]]; val c = poly[idx[t + 2]]
            m.tri(floatArrayOf(a.x, y1, a.y), floatArrayOf(b.x, y1, b.y), floatArrayOf(c.x, y1, c.y))
            t += 3
        }
        for (i in outer.indices) {
            val a = outer[i]; val b = outer[(i + 1) % outer.size]
            m.quad(floatArrayOf(a.x, y0, a.y), floatArrayOf(b.x, y0, b.y), floatArrayOf(b.x, y1, b.y), floatArrayOf(a.x, y1, a.y))
        }
        if (inner) for (i in hole.indices) {
            val a = hole[i]; val b = hole[(i + 1) % hole.size]
            m.quad(floatArrayOf(a.x, y0 - 0.06f, a.y), floatArrayOf(b.x, y0 - 0.06f, b.y), floatArrayOf(b.x, y1, b.y), floatArrayOf(a.x, y1, a.y))
        }
        meshes.add(m.batch(color, tex, scale))
    }

    /** Échelle d'accès (toboggan) : deux montants et des barreaux. */
    private fun ladder(base: FloatArray, h: Float, ang: Float, boxes: ArrayList<Box3>) {
        val a = Math.toRadians(ang.toDouble())
        val ux = cos(a).toFloat(); val uz = sin(a).toFloat()
        for (s in listOf(-0.22f, 0.22f)) {
            boxes.add(Box3(box(base[0] + ux * s, h / 2f, base[2] + uz * s, ang, 0.05f, h, 0.05f), DARK, 1f, false, shadow = true))
        }
        var y = 0.3f
        while (y < h) {
            boxes.add(Box3(box(base[0], y, base[2], ang, 0.44f, 0.04f, 0.06f), INOX, 1f, false))
            y += 0.3f
        }
    }

    /** Voûte (abri) transparente, avec arceaux. */
    private fun vault(P: (Float, Float, Float) -> FloatArray, x0: Float, x1: Float, y0: Float, y1: Float, base: Float, hh: Float, meshes: ArrayList<MeshBatch>) {
        val glass = Mesh()
        val ribs = Mesh()
        val n = 12
        val cy = (y0 + y1) / 2f
        val ry = (y1 - y0) / 2f
        fun pt(x: Float, k: Int): FloatArray {
            val a = PI.toFloat() * k / n
            return P(x, cy - cos(a) * ry, base + sin(a) * hh)
        }
        for (k in 0 until n) glass.quad(pt(x0, k), pt(x1, k), pt(x1, k + 1), pt(x0, k + 1))
        val segs = max(2, ((x1 - x0) / 1.5f).toInt())
        for (sIdx in 0..segs) {
            val x = x0 + (x1 - x0) * sIdx / segs
            for (k in 0 until n) ribs.quad(pt(x - 0.04f, k), pt(x + 0.04f, k), pt(x + 0.04f, k + 1), pt(x - 0.04f, k + 1))
        }
        meshes.add(glass.batch(0xFFCFE6F0.toInt(), alpha = 0.28f))
        meshes.add(ribs.batch(0xFFE9ECEE.toInt()))
    }
}
