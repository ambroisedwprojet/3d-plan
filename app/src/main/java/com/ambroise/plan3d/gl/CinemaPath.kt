package com.ambroise.plan3d.gl

import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.OpeningType
import com.ambroise.plan3d.model.Outdoor
import com.ambroise.plan3d.model.Project
import com.ambroise.plan3d.model.RoomDetector
import com.ambroise.plan3d.model.Vec2
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Position de caméra : œil, point visé (monde), angle de vue, fondu au noir (0 à 1). */
class Shot(val eye: FloatArray, val target: FloatArray, val fov: Float = 55f, val fade: Float = 0f)

/** Trajet de caméra : durée (s) et position à chaque instant. */
class CameraPlan(val duration: Float, val at: (Float) -> Shot)

/** Mouvements de caméra du mode cinéma. */
object CinemaPath {
    val paths = listOf(
        "libre" to "✋ Libre", "tour" to "🔄 Tour", "survol" to "🚁 Survol",
        "visite" to "🚶 Visite", "piscine" to "🏊 Vers la piscine", "immersif" to "🧭 Immersif"
    )

    private fun ease(t: Float): Float { val u = t.coerceIn(0f, 1f); return u * u * (3f - 2f * u) }
    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun lerp3(a: FloatArray, b: FloatArray, t: Float) = FloatArray(3) { a[it] + (b[it] - a[it]) * t }

    /** Vecteur du plan vers le sud (selon le nord du projet). */
    fun south(p: Project): Vec2 {
        val d = Outdoor.sunDirection(p.north, 180f, 0f)
        return Vec2(d[0], d[2])
    }

    fun plan(id: String, p: Project, eyeLevel: Float = 1.55f): CameraPlan? {
        val b = p.bounds() ?: return null
        val c = b.center
        val r = max(b.width, b.height) / 2f
        val y0 = p.level(p.activeLevel).elevation
        return when (id) {
            "tour" -> {
                val radius = r * 1.5f + 5f
                val h = max(4f, radius * 0.42f)
                val a0 = Math.toRadians((p.north + 200f).toDouble()).toFloat()
                CameraPlan(26f) { t ->
                    val a = a0 + (t / 26f) * 2f * PI.toFloat()
                    Shot(floatArrayOf(c.x + sin(a) * radius, h, c.y - cos(a) * radius), floatArrayOf(c.x, 1f, c.y), 50f)
                }
            }
            "survol" -> {
                val s = south(p)
                val start = floatArrayOf(c.x + s.x * (r + 9f), 2.2f, c.y + s.y * (r + 9f))
                val end = floatArrayOf(c.x - s.x * (r * 0.6f + 3f), r * 1.4f + 9f, c.y - s.y * (r * 0.6f + 3f))
                CameraPlan(16f) { t ->
                    val u = ease(t / 16f)
                    val e = lerp3(start, end, u)
                    e[1] = lerp(start[1], end[1], ease(min(1f, u * 1.4f)))
                    Shot(e, floatArrayOf(c.x - s.x * r * 0.3f * u, 0.8f * (1f - u), c.y - s.y * r * 0.3f * u), 52f)
                }
            }
            "piscine" -> {
                val pool = p.zones.firstOrNull { it.type == "piscine" && it.points.size >= 3 } ?: return null
                val pc = Geo.centroid(pool.points)
                val house = p.walls.takeIf { it.isNotEmpty() }?.let { ws -> com.ambroise.plan3d.model.Bounds.of(ws.flatMap { listOf(it.a, it.b) })?.center } ?: c
                var v = pc - house
                if (v.length() < 0.5f) v = south(p)
                v = v.normalized()
                val pr = (com.ambroise.plan3d.model.Bounds.of(pool.points)?.let { max(it.width, it.height) } ?: 6f) / 2f
                val side = v.perp()
                val start = floatArrayOf(house.x - v.x * (r * 0.5f + 2f), 7.5f, house.y - v.y * (r * 0.5f + 2f))
                val end = floatArrayOf(pc.x - v.x * (pr + 2.6f) + side.x * 1.2f, 1.25f, pc.y - v.y * (pr + 2.6f) + side.y * 1.2f)
                CameraPlan(14f) { t ->
                    val u = ease(t / 14f)
                    val e = lerp3(start, end, u)
                    val tg = lerp3(floatArrayOf(house.x, 0.5f, house.y), floatArrayOf(pc.x, -0.3f, pc.y), ease(min(1f, u * 1.3f)))
                    Shot(e, tg, lerp(52f, 60f, u))
                }
            }
            "visite" -> {
                val rooms = order(p.roomsOf(p.activeLevel))
                if (rooms.isEmpty()) return null
                val spin = 7f
                val move = 2.8f
                val doors = rooms.zipWithNext().map { (a, bb) -> door(p, a, bb) }
                val total = rooms.size * spin + (rooms.size - 1) * move
                val starts = rooms.map { it.points.firstOrNull() }
                CameraPlan(total) { t ->
                    var k = (t / (spin + move)).toInt().coerceIn(0, rooms.size - 1)
                    val local = t - k * (spin + move)
                    val eyeH = y0 + eyeLevel
                    val room = rooms[k]
                    val ce = room.centroid.let { if (Geo.pointInPolygon(it, room.points)) it else room.points.first() }
                    val baseYaw = startYaw(room, ce)
                    if (local <= spin || k == rooms.size - 1) {
                        val yaw = baseYaw + 150f * ease(min(local, spin) / spin)
                        val d = dirOf(yaw)
                        Shot(floatArrayOf(ce.x, eyeH, ce.y), floatArrayOf(ce.x + d.x * 3f, eyeH - 0.25f, ce.y + d.y * 3f), 72f)
                    } else {
                        val u = ((local - spin) / move).coerceIn(0f, 1f)
                        val next = rooms[k + 1]
                        val cn = next.centroid.let { if (Geo.pointInPolygon(it, next.points)) it else next.points.first() }
                        val dr = doors[k]
                        val endYaw = baseYaw + 150f
                        if (dr != null) {
                            // par la porte
                            val pos = if (u < 0.5f) ce + (dr - ce) * ease(u * 2f) else dr + (cn - dr) * ease(u * 2f - 1f)
                            val look = if (u < 0.5f) dr + (dr - ce).normalized() * 2f else cn + (cn - dr).normalized() * 2f
                            Shot(floatArrayOf(pos.x, eyeH, pos.y), floatArrayOf(look.x, eyeH - 0.2f, look.y), 72f)
                        } else {
                            // pas de porte commune : fondu au noir
                            val pos = if (u < 0.5f) ce else cn
                            val d = dirOf(if (u < 0.5f) endYaw else startYaw(next, cn))
                            Shot(floatArrayOf(pos.x, eyeH, pos.y), floatArrayOf(pos.x + d.x * 3f, eyeH - 0.25f, pos.y + d.y * 3f), 72f, 1f - abs(u * 2f - 1f))
                        }
                    }
                }
            }
            else -> null
        }
    }

    private fun dirOf(yawDeg: Float): Vec2 {
        val a = Math.toRadians(yawDeg.toDouble())
        return Vec2(cos(a).toFloat(), sin(a).toFloat())
    }

    /** Regarder d'abord vers le point le plus éloigné de la pièce. */
    private fun startYaw(room: RoomDetector.Face, c: Vec2): Float {
        val far = room.points.maxByOrNull { it.dist(c) } ?: return 0f
        val d = far - c
        return Geo.deg(kotlin.math.atan2(d.y, d.x)) - 75f
    }

    /** Ordre de visite : de la plus grande pièce, de proche en proche. */
    fun order(rooms: List<RoomDetector.Face>): List<RoomDetector.Face> {
        if (rooms.isEmpty()) return rooms
        val left = rooms.toMutableList()
        val out = ArrayList<RoomDetector.Face>()
        var cur = left.maxByOrNull { it.area }!!
        left.remove(cur)
        out.add(cur)
        while (left.isNotEmpty()) {
            val nxt = left.minByOrNull { it.centroid.dist(cur.centroid) }!!
            left.remove(nxt)
            out.add(nxt)
            cur = nxt
        }
        return out
    }

    /** Porte entre deux pièces (son centre), s'il y en a une. */
    fun door(p: Project, a: RoomDetector.Face, b: RoomDetector.Face): Vec2? {
        for (o in p.openingsOf(p.activeLevel)) {
            if (o.type != OpeningType.DOOR) continue
            val w = p.wallsOf(p.activeLevel).firstOrNull { it.id == o.wallId } ?: continue
            val c = w.a + (w.b - w.a) * o.t
            val n = w.dir.perp()
            val q1 = c + n * (w.thickness / 2f + 0.3f)
            val q2 = c - n * (w.thickness / 2f + 0.3f)
            if ((Geo.pointInPolygon(q1, a.points) && Geo.pointInPolygon(q2, b.points)) || (Geo.pointInPolygon(q2, a.points) && Geo.pointInPolygon(q1, b.points))) return c
        }
        return null
    }

    /** Point de départ de la vue immersive : centre de la plus grande pièce, à hauteur d'yeux. */
    fun immersiveStart(p: Project, room: Int = 0): Pair<FloatArray, String>? {
        val rooms = order(p.roomsOf(p.activeLevel))
        if (rooms.isEmpty()) {
            val b = p.bounds() ?: return null
            return floatArrayOf(b.center.x, 1.55f, b.center.y) to "Projet"
        }
        val f = rooms[((room % rooms.size) + rooms.size) % rooms.size]
        val c = f.centroid.let { if (Geo.pointInPolygon(it, f.points)) it else f.points.first() }
        return floatArrayOf(c.x, p.level(p.activeLevel).elevation + 1.55f, c.y) to p.roomName(f)
    }

    fun roomCount(p: Project) = p.roomsOf(p.activeLevel).size
}
