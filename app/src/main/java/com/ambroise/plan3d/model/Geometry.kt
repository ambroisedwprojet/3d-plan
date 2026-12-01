package com.ambroise.plan3d.model

import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/** Point / vecteur du plan, en mètres. x vers la droite, y vers le bas du plan. */
data class Vec2(val x: Float, val y: Float) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(s: Float) = Vec2(x * s, y * s)
    fun dot(o: Vec2) = x * o.x + y * o.y
    fun cross(o: Vec2) = x * o.y - y * o.x
    fun length() = sqrt(x * x + y * y)
    fun dist(o: Vec2) = hypot(x - o.x, y - o.y)
    fun normalized(): Vec2 {
        val l = length()
        return if (l < 1e-6f) Vec2(0f, 0f) else Vec2(x / l, y / l)
    }
    fun perp() = Vec2(-y, x)
}

data class Bounds(val minX: Float, val minY: Float, val maxX: Float, val maxY: Float) {
    val width: Float get() = maxX - minX
    val height: Float get() = maxY - minY
    val center: Vec2 get() = Vec2((minX + maxX) / 2f, (minY + maxY) / 2f)

    fun include(p: Vec2): Bounds = Bounds(minOf(minX, p.x), minOf(minY, p.y), maxOf(maxX, p.x), maxOf(maxY, p.y))

    companion object {
        fun of(points: List<Vec2>): Bounds? {
            if (points.isEmpty()) return null
            var b = Bounds(points[0].x, points[0].y, points[0].x, points[0].y)
            for (p in points) b = b.include(p)
            return b
        }
    }
}

object Geo {
    /** Aire signée (formule du lacet). */
    fun polygonArea(p: List<Vec2>): Float {
        var a = 0f
        for (i in p.indices) {
            val j = (i + 1) % p.size
            a += p[i].x * p[j].y - p[j].x * p[i].y
        }
        return a / 2f
    }

    fun perimeter(p: List<Vec2>): Float {
        var s = 0f
        for (i in p.indices) s += p[i].dist(p[(i + 1) % p.size])
        return s
    }

    fun centroid(p: List<Vec2>): Vec2 {
        val a = polygonArea(p)
        if (abs(a) < 1e-6f || p.isEmpty()) {
            var sx = 0f
            var sy = 0f
            for (q in p) { sx += q.x; sy += q.y }
            val n = maxOf(1, p.size)
            return Vec2(sx / n, sy / n)
        }
        var cx = 0f
        var cy = 0f
        for (i in p.indices) {
            val j = (i + 1) % p.size
            val f = p[i].x * p[j].y - p[j].x * p[i].y
            cx += (p[i].x + p[j].x) * f
            cy += (p[i].y + p[j].y) * f
        }
        return Vec2(cx / (6f * a), cy / (6f * a))
    }

    fun pointInPolygon(pt: Vec2, poly: List<Vec2>): Boolean {
        var inside = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[j]
            if ((a.y > pt.y) != (b.y > pt.y)) {
                val x = (b.x - a.x) * (pt.y - a.y) / (b.y - a.y) + a.x
                if (pt.x < x) inside = !inside
            }
            j = i
        }
        return inside
    }

    /** Paramètre t de la projection de p sur la droite (a,b) ; 0 en a, 1 en b. */
    fun projectT(p: Vec2, a: Vec2, b: Vec2): Float {
        val ab = b - a
        val l2 = ab.dot(ab)
        if (l2 < 1e-9f) return 0f
        return (p - a).dot(ab) / l2
    }

    fun closestOnSegment(p: Vec2, a: Vec2, b: Vec2): Vec2 {
        val t = projectT(p, a, b).coerceIn(0f, 1f)
        return a + (b - a) * t
    }

    fun distToSegment(p: Vec2, a: Vec2, b: Vec2): Float = p.dist(closestOnSegment(p, a, b))

    fun pointInTriangle(p: Vec2, a: Vec2, b: Vec2, c: Vec2): Boolean {
        val d1 = (b - a).cross(p - a)
        val d2 = (c - b).cross(p - b)
        val d3 = (a - c).cross(p - c)
        val hasNeg = d1 < 0f || d2 < 0f || d3 < 0f
        val hasPos = d1 > 0f || d2 > 0f || d3 > 0f
        return !(hasNeg && hasPos)
    }

    /** Triangulation par oreilles. Renvoie des indices dans la liste d'origine. */
    fun triangulate(poly: List<Vec2>): List<Int> {
        val clean = ArrayList<Int>()
        for (i in poly.indices) {
            if (clean.isEmpty() || poly[clean.last()].dist(poly[i]) > 1e-4f) clean.add(i)
        }
        if (clean.size > 1 && poly[clean.first()].dist(poly[clean.last()]) < 1e-4f) clean.removeAt(clean.size - 1)
        if (clean.size < 3) return emptyList()
        val idx = ArrayList(clean)
        if (polygonArea(idx.map { poly[it] }) < 0f) idx.reverse()
        val out = ArrayList<Int>()
        var guard = 0
        while (idx.size > 3 && guard < 5000) {
            guard++
            var found = false
            for (i in idx.indices) {
                val i0 = idx[(i - 1 + idx.size) % idx.size]
                val i1 = idx[i]
                val i2 = idx[(i + 1) % idx.size]
                val a = poly[i0]
                val b = poly[i1]
                val c = poly[i2]
                if ((b - a).cross(c - b) <= 1e-7f) continue
                var inside = false
                for (j in idx) {
                    if (j == i0 || j == i1 || j == i2) continue
                    val q = poly[j]
                    if (q.dist(a) < 1e-4f || q.dist(b) < 1e-4f || q.dist(c) < 1e-4f) continue
                    if (pointInTriangle(q, a, b, c)) { inside = true; break }
                }
                if (inside) continue
                out.add(i0); out.add(i1); out.add(i2)
                idx.removeAt(i)
                found = true
                break
            }
            if (!found) break
        }
        if (idx.size == 3) { out.add(idx[0]); out.add(idx[1]); out.add(idx[2]) }
        return out
    }

    /**
     * Polygone avec un trou (trémie d'escalier) : le trou est relié au contour par un pont,
     * ce qui donne un polygone simple à trianguler. Renvoie (points, indices des triangles).
     */
    fun withHole(outer: List<Vec2>, hole: List<Vec2>): Pair<List<Vec2>, List<Int>> {
        if (outer.size < 3 || hole.size < 3) return outer to triangulate(outer)
        // orientations opposées
        val o = if (polygonArea(outer) > 0f) outer else outer.reversed()
        val h = if (polygonArea(hole) > 0f) hole.reversed() else hole
        var bi = 0
        var bj = 0
        var bd = Float.MAX_VALUE
        for (i in o.indices) for (j in h.indices) {
            val d = o[i].dist(h[j])
            if (d < bd) { bd = d; bi = i; bj = j }
        }
        val merged = ArrayList<Vec2>()
        for (k in 0..bi) merged.add(o[k])
        for (k in 0..h.size) merged.add(h[(bj + k) % h.size])
        for (k in bi until o.size) merged.add(o[k])
        // petit décalage du pont pour éviter les arêtes confondues
        val idx = triangulate(merged)
        return if (idx.size >= 3) merged to idx else outer to triangulate(outer)
    }

    /** Décale un polygone vers l'extérieur de [dist] (pour poser des murs autour d'une surface scannée). */
    fun offsetPolygon(pts: List<Vec2>, dist: Float): List<Vec2> {
        val n = pts.size
        if (n < 3) return pts
        val sign = if (polygonArea(pts) > 0f) 1f else -1f
        fun outN(a: Vec2, b: Vec2): Vec2 {
            val d = (b - a).normalized()
            return Vec2(d.y, -d.x) * sign
        }
        return List(n) { i ->
            val prev = pts[(i - 1 + n) % n]
            val cur = pts[i]
            val next = pts[(i + 1) % n]
            val n1 = outN(prev, cur)
            val n2 = outN(cur, next)
            val bis = n1 + n2
            val bl = bis.length()
            if (bl < 1e-4f) cur + n1 * dist
            else {
                val bn = bis * (1f / bl)
                val cosHalf = bn.dot(n1).coerceAtLeast(0.25f)
                cur + bn * (dist / cosHalf)
            }
        }
    }

    fun deg(r: Float): Float = Math.toDegrees(r.toDouble()).toFloat()
    fun rad(d: Float): Float = Math.toRadians(d.toDouble()).toFloat()

    fun normDeg(d: Float): Float {
        var a = d % 360f
        if (a > 180f) a -= 360f
        if (a < -180f) a += 360f
        return a
    }

    /** Longueur affichée en centimètres. */
    fun length(m: Float): String = String.format(Locale.FRANCE, "%.0f cm", m * 100f)
    fun cm(m: Float): String = String.format(Locale.FRANCE, "%.0f", m * 100f)
    fun area(a: Float): String = String.format(Locale.FRANCE, "%.1f m²", a)
}
