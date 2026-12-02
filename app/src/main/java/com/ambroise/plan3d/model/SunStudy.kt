package com.ambroise.plan3d.model

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Étude d'ensoleillement le 21 du mois : heures de soleil direct sur le terrain (carte),
 * soleil qui entre par les fenêtres de chaque pièce, soleil sur l'eau de la piscine.
 */
object SunStudy {

    /** Carte : heures de soleil par case ; inside = case dans une pièce ou une piscine (non coloriée). */
    class Grid(val x0: Float, val y0: Float, val step: Float, val nx: Int, val ny: Int, val hours: FloatArray, val skip: BooleanArray) {
        fun center(i: Int, j: Int) = Vec2(x0 + (i + 0.5f) * step, y0 + (j + 0.5f) * step)
    }

    class Period(val name: String, val hours: Float, val from: Float?, val to: Float?, val count: Int = 0) {
        fun text(): String = if (hours <= 0f || from == null || to == null) "$name : pas de soleil direct"
            else "$name : ${Outdoor.hhmm(hours).replace(" h 00", " h")} de soleil, de ${Outdoor.hhmm(from)} à ${Outdoor.hhmm(to)}"
    }

    private class SunSample(val hour: Float, val dir: FloatArray, val elev: Float)

    private fun samples(p: Project, month: Int, stepH: Float): List<SunSample> {
        val out = ArrayList<SunSample>()
        var h = 3f
        while (h <= 23f) {
            val s = Outdoor.sun(p.latitude, p.longitude, month, 21, h)
            if (s[1] > 1f) out.add(SunSample(h, Outdoor.sunDirection(p.north, s[0], s[1]), s[1]))
            h += stepH
        }
        return out
    }

    fun grid(p: Project, month: Int, step: Float = 0.6f, margin: Float = 4f, stepH: Float = 0.5f): Grid? {
        val b = p.bounds() ?: return null
        val x0 = b.minX - margin
        val y0 = b.minY - margin
        val nx = ceil((b.width + 2 * margin) / step).toInt().coerceIn(1, 220)
        val ny = ceil((b.height + 2 * margin) / step).toInt().coerceIn(1, 220)
        val obs = Outdoor.obstacles(p)
        val sun = samples(p, month, stepH)
        val rooms = p.roomsOf(0)
        val pools = p.zones.filter { it.type == "piscine" || it.type == "bassin" }
        val hours = FloatArray(nx * ny)
        val skip = BooleanArray(nx * ny)
        for (j in 0 until ny) for (i in 0 until nx) {
            val c = Vec2(x0 + (i + 0.5f) * step, y0 + (j + 0.5f) * step)
            val k = j * nx + i
            if (rooms.any { Geo.pointInPolygon(c, it.points) } || pools.any { Geo.pointInPolygon(c, it.points) }) { skip[k] = true; continue }
            var hsum = 0f
            for (s in sun) if (!Outdoor.blocked(obs, c.x, 0.3f, c.y, s.dir[0], s.dir[1], s.dir[2])) hsum += stepH
            hours[k] = hsum
        }
        return Grid(x0, y0, step, nx, ny, hours, skip)
    }

    /** Soleil qui entre par les fenêtres (et portes-fenêtres) de chaque pièce du niveau [li]. */
    fun rooms(p: Project, month: Int, li: Int = 0, stepH: Float = 0.25f): List<Period> {
        val obs = Outdoor.obstacles(p)
        val sun = samples(p, month, stepH)
        val out = ArrayList<Period>()
        val faces = p.roomsOf(li)
        val names = p.roomNamesOf(li)
        val walls = p.wallsOf(li)
        val y0 = p.level(li).elevation
        for (f in faces) {
            val wins = ArrayList<Triple<Vec2, Vec2, Float>>() // point dehors, normale vers l'extérieur, hauteur
            for (o in p.openingsOf(li)) {
                if (o.type == OpeningType.DOOR && o.height < 2.1f) continue
                val w = walls.firstOrNull { it.id == o.wallId } ?: continue
                val c = w.a + (w.b - w.a) * o.t
                if (f.points.indices.none { i -> Geo.distToSegment(c, f.points[i], f.points[(i + 1) % f.points.size]) < 0.1f }) continue
                var n = w.dir.perp()
                if (Geo.pointInPolygon(c + n * (w.thickness / 2f + 0.2f), f.points)) n = n * -1f
                if (faces.any { it !== f && Geo.pointInPolygon(c + n * (w.thickness / 2f + 0.2f), it.points) }) continue // fenêtre intérieure
                val start = c + n * (w.thickness / 2f + 0.06f)
                wins.add(Triple(start, n, y0 + (if (o.type == OpeningType.DOOR) o.height / 2f else o.sill + o.height / 2f)))
            }
            var total = 0f
            var from: Float? = null
            var to: Float? = null
            for (s in sun) {
                if (s.elev > 75f) continue
                val hl = sqrt(s.dir[0] * s.dir[0] + s.dir[2] * s.dir[2]).coerceAtLeast(1e-5f)
                val lit = wins.any { (start, n, h) ->
                    (n.x * s.dir[0] + n.y * s.dir[2]) / hl > 0.17f && !Outdoor.blocked(obs, start.x, h, start.y, s.dir[0], s.dir[1], s.dir[2])
                }
                if (lit) {
                    total += stepH
                    if (from == null) from = s.hour
                    to = s.hour
                }
            }
            out.add(Period(names[f.key] ?: "Pièce", total, from, to, wins.size))
        }
        return out
    }

    /** Soleil sur l'eau de chaque piscine (la majorité des points de la surface au soleil). */
    fun pools(p: Project, month: Int, stepH: Float = 0.25f): List<Period> {
        val obs = Outdoor.obstacles(p)
        val sun = samples(p, month, stepH)
        val out = ArrayList<Period>()
        for ((k, z) in p.zones.filter { it.type == "piscine" }.withIndex()) {
            if (z.points.size < 3) continue
            val c = Geo.centroid(z.points)
            val pts = listOf(c) + z.points.take(8).map { c + (it - c) * 0.6f }
            val y = Pool.waterY(z) + 0.05f
            var total = 0f
            var from: Float? = null
            var to: Float? = null
            for (s in sun) {
                val free = pts.count { !Outdoor.blocked(obs, it.x, y, it.y, s.dir[0], s.dir[1], s.dir[2]) }
                if (free * 2 > pts.size) {
                    total += stepH
                    if (from == null) from = s.hour
                    to = s.hour
                }
            }
            out.add(Period(z.name ?: "Piscine${if (k > 0) " ${k + 1}" else ""}", total, from, to))
        }
        return out
    }

    /** Couleur d'une case selon les heures de soleil (bleu → vert → jaune → rouge). */
    fun color(h: Float): Int {
        val stops = listOf(0f to 0xFF3B5BDB.toInt(), 2f to 0xFF22A6C9.toInt(), 4f to 0xFF3FBF6F.toInt(), 6f to 0xFFE8D33A.toInt(), 8f to 0xFFF08C2E.toInt(), 11f to 0xFFE03A2F.toInt())
        if (h <= stops.first().first) return stops.first().second
        for (i in 0 until stops.size - 1) {
            val (a, ca) = stops[i]
            val (b, cb) = stops[i + 1]
            if (h <= b) {
                val t = (h - a) / (b - a)
                fun ch(c: Int, s: Int) = (c shr s) and 0xFF
                fun mix(s: Int) = (ch(ca, s) + (ch(cb, s) - ch(ca, s)) * t).toInt()
                return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
            }
        }
        return stops.last().second
    }

    /** Tranches de la légende. */
    val legend = listOf(0f to "0 h", 2f to "2 h", 4f to "4 h", 6f to "6 h", 8f to "8 h", 11f to "11 h +")

    @Suppress("unused")
    private fun clamp(v: Float) = max(0f, min(1f, v))
}
