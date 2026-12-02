package com.ambroise.plan3d.gl

import com.ambroise.plan3d.model.Bounds
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.HomeCinema
import com.ambroise.plan3d.model.OpeningType
import com.ambroise.plan3d.model.Project
import com.ambroise.plan3d.model.RoomDetector
import com.ambroise.plan3d.model.Vec2
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Chapitre de la visite : titre à l'écran, phrase lue par la voix, type (pièce, home cinéma, jardin…). */
class TourChapter(val t0: Float, val t1: Float, val title: String, val subtitle: String, val speech: String, val kind: String)

class Tour(val plan: CameraPlan, val chapters: List<TourChapter>) {
    fun chapterAt(t: Float): TourChapter? = chapters.lastOrNull { t >= it.t0 && t < it.t1 }
}

/**
 * Visite automatique de toute la maison : vue de drone, descente vers la façade, entrée par la porte,
 * pièces de proche en proche par les portes (titres et voix), étage, sortie au jardin, piscine, envol final.
 */
object AutoTour {

    private class Key(val t: Float, val eye: FloatArray, val target: FloatArray, val fov: Float, val fade: Float = 0f, val cut: Boolean = false)

    private fun v3(p: Vec2, y: Float) = floatArrayOf(p.x, y, p.y)

    /** Point bien à l'intérieur de la pièce (le centre, ou le point le plus loin des murs pour une pièce en L). */
    /** Escaliers et trémies d'un niveau : on ne s'y arrête pas. */
    private var holes: Map<Int, List<List<Vec2>>> = emptyMap()

    private fun inside(face: RoomDetector.Face, li: Int = -1): Vec2 {
        val pts = face.points
        val avoid = holes[li] ?: emptyList()
        fun clearance(q: Vec2): Float {
            if (avoid.any { Geo.pointInPolygon(q, it) }) return -1f
            var d = pts.indices.minOf { Geo.distToSegment(q, pts[it], pts[(it + 1) % pts.size]) }
            for (h in avoid) d = min(d, h.indices.minOf { Geo.distToSegment(q, h[it], h[(it + 1) % h.size]) } + 0.15f)
            return d
        }
        val c = face.centroid
        if (Geo.pointInPolygon(c, pts) && clearance(c) > 0.6f) return c
        val b = Bounds.of(pts) ?: return c
        var best = c; var bd = if (Geo.pointInPolygon(c, pts)) clearance(c) else -1f
        for (i in 1..15) for (j in 1..15) {
            val q = Vec2(b.minX + b.width * i / 16f, b.minY + b.height * j / 16f)
            if (!Geo.pointInPolygon(q, pts)) continue
            val d = clearance(q)
            if (d > bd) { bd = d; best = q }
        }
        return best
    }

    /** Porte (ou baie) entre deux pièces d'un niveau. */
    private fun doorBetween(p: Project, li: Int, a: RoomDetector.Face, b: RoomDetector.Face): Vec2? {
        for (o in p.openingsOf(li)) {
            if (!(o.type == OpeningType.DOOR || (o.sill < 0.05f && o.width >= 0.8f))) continue
            val w = p.wallsOf(li).firstOrNull { it.id == o.wallId } ?: continue
            val c = w.a + (w.b - w.a) * o.t
            val n = w.dir.perp()
            val q1 = c + n * (w.thickness / 2f + 0.3f)
            val q2 = c - n * (w.thickness / 2f + 0.3f)
            if ((Geo.pointInPolygon(q1, a.points) && Geo.pointInPolygon(q2, b.points)) || (Geo.pointInPolygon(q2, a.points) && Geo.pointInPolygon(q1, b.points))) return c
        }
        return null
    }

    /** Ouvertures vers l'extérieur : (centre, direction vers dehors, pièce, est une porte). */
    private class Exit(val c: Vec2, val out: Vec2, val room: RoomDetector.Face, val door: Boolean, val width: Float)

    private fun exits(p: Project, li: Int, rooms: List<RoomDetector.Face>): List<Exit> {
        val out = ArrayList<Exit>()
        for (o in p.openingsOf(li)) {
            val passable = o.type == OpeningType.DOOR || (o.sill < 0.05f && o.width >= 0.8f)
            if (!passable) continue
            val w = p.wallsOf(li).firstOrNull { it.id == o.wallId } ?: continue
            val c = w.a + (w.b - w.a) * o.t
            val n = w.dir.perp()
            val q1 = c + n * (w.thickness / 2f + 0.3f)
            val q2 = c - n * (w.thickness / 2f + 0.3f)
            val r1 = rooms.firstOrNull { Geo.pointInPolygon(q1, it.points) }
            val r2 = rooms.firstOrNull { Geo.pointInPolygon(q2, it.points) }
            if (r1 != null && r2 == null) out.add(Exit(c, n * -1f, r1, o.type == OpeningType.DOOR, o.width))
            if (r2 != null && r1 == null) out.add(Exit(c, n, r2, o.type == OpeningType.DOOR, o.width))
        }
        return out
    }

    private fun bearingWord(p: Project, dir: Vec2): String {
        val b = ((Geo.deg(atan2(dir.x, -dir.y)) - p.north) % 360f + 360f) % 360f
        return listOf("au nord", "au nord-est", "à l'est", "au sud-est", "au sud", "au sud-ouest", "à l'ouest", "au nord-ouest")[(((b + 22.5f) % 360f) / 45f).toInt() % 8]
    }

    /** Description d'une pièce : surface, lumière, équipements. */
    private fun describe(p: Project, li: Int, face: RoomDetector.Face, name: String): Pair<String, String> {
        val area = face.area.toInt()
        val wins = HashSet<String>()
        var bay = false
        for (o in p.openingsOf(li)) {
            if (o.type != OpeningType.WINDOW) continue
            val w = p.wallsOf(li).firstOrNull { it.id == o.wallId } ?: continue
            val c = w.a + (w.b - w.a) * o.t
            val n = w.dir.perp()
            val qIn = if (Geo.pointInPolygon(c + n * 0.4f, face.points)) c + n * 0.4f else if (Geo.pointInPolygon(c - n * 0.4f, face.points)) c - n * 0.4f else continue
            val out = (c - qIn).normalized()
            wins.add(bearingWord(p, out))
            if (o.sill < 0.05f && o.width >= 1.8f) bay = true
        }
        val light = if (wins.isEmpty()) "" else (if (bay) "baies vitrées " else "fenêtres ") + wins.take(2).joinToString(" et ")
        val furn = p.furnitureOf(li).filter { Geo.pointInPolygon(it.center, face.points) }
        val extra = when {
            furn.any { it.type == "ecran_projection" } -> {
                val scr = furn.first { it.type == "ecran_projection" }
                val diag = HomeCinema.diagFromWidth(scr.w - 0.16f, "16:9").toInt()
                val spk = furn.count { it.type.startsWith("enceinte") }
                val seats = furn.count { it.type == "fauteuil_cinema" }
                "écran $diag pouces, $spk enceintes" + if (seats > 0) ", $seats fauteuils" else ""
            }
            furn.any { it.type == "ilot" } -> "îlot central"
            furn.any { it.type == "baignoire" } -> "baignoire"
            furn.any { it.type == "douche_italienne" } -> "douche à l'italienne"
            else -> ""
        }
        val sub = listOf("$area m²", light, extra).filter { it.isNotEmpty() }.joinToString(" · ")
        val speech = "$name. $area mètres carrés" + (if (light.isNotEmpty()) ", $light" else "") + (if (extra.isNotEmpty()) ", $extra" else "") + "."
        return sub to speech
    }

    /** Visite de toute la maison en [duration] secondes ; moins il y a de temps, moins on s'attarde (pièces secondaires survolées). */
    fun plan(p: Project, drone: Boolean, duration: Float): Tour? {
        for (detail in 2 downTo 0) {
            val (tour, need) = build(p, drone, duration, detail) ?: return null
            if (need <= duration * 0.7f || detail == 0) return tour
        }
        return null
    }

    private fun build(p: Project, drone: Boolean, duration: Float, detail: Int): Pair<Tour, Float>? {
        holes = p.levels.indices.associateWith { li ->
            (p.furnitureOf(li) + (if (li > 0) p.furnitureOf(li - 1) else emptyList())).filter { it.type.startsWith("escalier") }.map { it.corners() }
        }
        val keys = ArrayList<Key>()
        val chapters = ArrayList<Triple<Float, Int, Triple<String, String, String>>>() // (temps, index de clé, titre/sous-titre/voix) + type
        val kinds = ArrayList<String>()
        var t = 0f
        val eyeIn = if (drone) 2.05f else 1.6f
        val fovIn = if (drone) 74f else 66f
        fun key(dt: Float, eye: FloatArray, target: FloatArray, fov: Float, fade: Float = 0f, cut: Boolean = false) { t += dt; keys.add(Key(t, eye, target, fov, fade, cut)) }
        fun chapter(title: String, sub: String, speech: String, kind: String) { chapters.add(Triple(t, keys.size, Triple(title, sub, speech))); kinds.add(kind) }

        val houseWalls = p.walls.filter { it.kind == "mur" }.flatMap { listOf(it.a, it.b) } + p.levels.indices.filter { it != p.activeLevel }.flatMap { li -> p.wallsOf(li).filter { it.kind == "mur" }.flatMap { listOf(it.a, it.b) } }
        val hb = Bounds.of(houseWalls) ?: p.bounds() ?: return null
        val c = hb.center
        val r = max(hb.width, hb.height) / 2f
        val south = CinemaPath.south(p)
        val street = south * -1f
        val y0 = p.level(0).elevation
        val levelsWithRooms = p.levels.indices.filter { p.roomsOf(it).isNotEmpty() }
        val totalArea = levelsWithRooms.sumOf { li -> p.roomsOf(li).sumOf { it.area.toDouble() } }.toFloat()
        val roomCount = levelsWithRooms.sumOf { p.roomsOf(it).size }

        // 1. vue de drone : arc au-dessus de la maison, côté rue
        val R = r * 1.3f + 9f
        val hA = if (drone) R * 0.75f else R * 0.55f
        val a0 = atan2(street.y, street.x) - 1.1f
        val arc = if (detail == 0) 2 else 4
        for (k in 0..arc) {
            val a = a0 + k * 1.6f / arc
            val e = floatArrayOf(c.x + cos(a) * R, y0 + hA - k * 0.6f, c.y + sin(a) * R)
            if (k == 0) keys.add(Key(0f, e, floatArrayOf(c.x, y0 + 1f, c.y), 50f, 1f)) else key(8f / arc, e, floatArrayOf(c.x, y0 + 1f, c.y), 50f, 0f)
        }
        chapters.add(Triple(0f, 0, Triple(p.name, if (roomCount > 0) "${totalArea.toInt()} m² · $roomCount pièces" else "Le jardin", "Bienvenue. Voici ${p.name.lowercase(Locale.FRANCE)}" + if (roomCount > 0) ", ${totalArea.toInt()} mètres carrés." else ".")))
        kinds.add("arrivee")

        val rooms0 = p.roomsOf(0)
        val ex0 = exits(p, 0, rooms0)
        val front = ex0.filter { it.door }.maxByOrNull { it.out.dot(street) + (if (it.width < 1.6f) 0.5f else 0f) } ?: ex0.maxByOrNull { it.out.dot(street) }
        val garden = ex0.filter { it !== front }.maxByOrNull { it.out.dot(south) * 2f + it.room.area / 40f + if (!it.door) 0.3f else 0f }

        if (front != null && rooms0.isNotEmpty()) {
            // 2. descente vers la façade et entrée
            val outPt = front.c + front.out * 6f
            val doorY = y0 + 1.5f
            key(4f, v3(outPt, y0 + if (drone) 3.4f else 1.7f), v3(front.c, doorY), 56f)
            key(2.5f, v3(front.c + front.out * 1.4f, y0 + if (drone) 2.2f else 1.65f), v3(front.c - front.out * 2f, y0 + 1.4f), 60f)
            key(1.6f, v3(front.c - front.out * 0.6f, y0 + eyeIn), v3(front.c - front.out * 3f, y0 + eyeIn - 0.35f), fovIn)

            // 3. pièces de proche en proche (parcours en profondeur par les portes)
            for ((idx, li) in levelsWithRooms.withIndex()) {
                val rooms = p.roomsOf(li)
                val names = p.roomNamesOf(li)
                val ly = p.level(li).elevation
                val graph = HashMap<String, MutableList<Pair<RoomDetector.Face, Vec2>>>()
                for (i in rooms.indices) for (j in i + 1 until rooms.size) {
                    val d = doorBetween(p, li, rooms[i], rooms[j]) ?: continue
                    graph.getOrPut(rooms[i].key) { ArrayList() }.add(rooms[j] to d)
                    graph.getOrPut(rooms[j].key) { ArrayList() }.add(rooms[i] to d)
                }
                val start = if (li == 0) front.room else {
                    // arrivée de l'escalier : la pièce au-dessus de l'escalier, sinon le palier
                    val st = p.furnitureOf(levelsWithRooms[idx - 1]).firstOrNull { it.type.startsWith("escalier") }
                    rooms.firstOrNull { f -> st != null && Geo.pointInPolygon(st.center, f.points) } ?: rooms.firstOrNull { (names[it.key] ?: "").lowercase(Locale.FRANCE).let { n -> n.contains("palier") || n.contains("couloir") } } ?: rooms.maxByOrNull { it.area }!!
                }
                if (li != 0) {
                    // changement d'étage : fondu
                    val s = inside(start, li)
                    key(1.2f, keys.last().eye, keys.last().target, fovIn, 1f)
                    key(0.2f, v3(s, ly + eyeIn), v3(s + Vec2(1f, 0f), ly + eyeIn - 0.3f), fovIn, 1f, cut = true)
                    chapter(p.level(li).name, "", "Montons à l'${p.level(li).name.lowercase(Locale.FRANCE)}.", "etage")
                    key(1.2f, v3(s, ly + eyeIn), v3(s + Vec2(1f, 0f), ly + eyeIn - 0.3f), fovIn, 0f)
                }
                val visited = HashSet<String>()
                var cur = start
                var curPos = Vec2(keys.last().eye[0], keys.last().eye[2])
                // ordre de visite : parcours en profondeur, grandes pièces d'abord
                val order = ArrayList<RoomDetector.Face>()
                fun dfs(f: RoomDetector.Face) {
                    if (!visited.add(f.key)) return
                    order.add(f)
                    for ((nb, _) in (graph[f.key] ?: emptyList<Pair<RoomDetector.Face, Vec2>>()).sortedByDescending { it.first.area }) dfs(nb)
                }
                dfs(start)
                rooms.filter { it.key !in visited }.sortedByDescending { it.area }.forEach { dfs(it) }
                fun path(a: RoomDetector.Face, b: RoomDetector.Face): List<Pair<RoomDetector.Face, Vec2>>? {
                    val prev = HashMap<String, Pair<RoomDetector.Face, Pair<RoomDetector.Face, Vec2>>>()
                    val q = ArrayDeque<RoomDetector.Face>(); q.add(a)
                    val seen = HashSet<String>(); seen.add(a.key)
                    while (q.isNotEmpty()) {
                        val x = q.removeFirst()
                        if (x.key == b.key) break
                        for ((nb, d) in graph[x.key] ?: emptyList<Pair<RoomDetector.Face, Vec2>>()) if (seen.add(nb.key)) { prev[nb.key] = x to (nb to d); q.add(nb) }
                    }
                    if (b.key != a.key && b.key !in prev) return null
                    val out = ArrayList<Pair<RoomDetector.Face, Vec2>>()
                    var k = b.key
                    while (k != a.key) { val (pf, step) = prev[k]!!; out.add(0, step); k = pf.key }
                    return out
                }
                // visite courte : on ne s'arrête que dans les pièces principales
                val secondary = listOf("douche", "bain", "dressing", "buanderie", "wc", "garage", "cellier", "placard", "rangement", "palier", "couloir", "dégagement", "entrée")
                fun keep(f: RoomDetector.Face): Boolean {
                    if (f.key == start.key || detail >= 2) return true
                    val nm = (names[f.key] ?: "").lowercase(Locale.FRANCE)
                    val cine = p.furnitureOf(li).any { it.type == "ecran_projection" && Geo.pointInPolygon(it.center, f.points) }
                    if (cine) return true
                    if (secondary.any { nm.contains(it) }) return false
                    return detail == 1 || f.area >= 12f
                }
                val route = order.filter { keep(it) }
                for (f in route) {
                    val name = names[f.key] ?: "Pièce"
                    val small = f.area < 3.2f || name.lowercase(Locale.FRANCE).let { it.contains("placard") || it.contains("rangement") || it.contains("palier") || it.contains("couloir") || it.contains("dégagement") }
                    if (f.key != cur.key) {
                        val steps = path(cur, f)
                        if (steps == null) {
                            // pas de porte : fondu
                            val s = inside(f, li)
                            key(0.8f, keys.last().eye, keys.last().target, fovIn, 1f)
                            key(0.2f, v3(s, ly + eyeIn), v3(s + Vec2(0f, 1f), ly + eyeIn - 0.3f), fovIn, 1f, cut = true)
                            key(0.8f, v3(s, ly + eyeIn), v3(s + Vec2(0f, 1f), ly + eyeIn - 0.3f), fovIn, 0f)
                            curPos = s
                        } else for ((room, door) in steps) {
                            val dir = (door - curPos).let { if (it.length() < 0.05f) Vec2(1f, 0f) else it.normalized() }
                            key(max(0.9f, curPos.dist(door) / 1.3f), v3(door - dir * 0.4f, ly + eyeIn), v3(door + dir * 3f, ly + eyeIn - 0.3f), fovIn)
                            val ce = inside(room, li)
                            val d2 = (ce - door).let { if (it.length() < 0.05f) dir else it.normalized() }
                            val stopAt = if (room.key == f.key) ce else door + d2 * min(1.2f, door.dist(ce))
                            key(max(0.8f, door.dist(stopAt) / 1.3f), v3(stopAt, ly + eyeIn), v3(stopAt + d2 * 3f, ly + eyeIn - 0.35f), fovIn)
                            curPos = stopAt
                        }
                        cur = f
                    }
                    if (small && (f.key != start.key || li != 0)) continue
                    // tour de la pièce : regard qui balaie 140°
                    val ce = curPos
                    val far = f.points.maxByOrNull { it.dist(ce) } ?: ce
                    val base = atan2(far.y - ce.y, far.x - ce.x) - 1.2f
                    val (sub, speech) = describe(p, li, f, name)
                    val isCinema = p.furnitureOf(li).any { it.type == "ecran_projection" && Geo.pointInPolygon(it.center, f.points) }
                    chapter(name, sub, speech, if (isCinema) "cinema" else "piece")
                    val spin = (if (f.area > 25f) 5.5f else 4f) * (if (detail == 2) 1f else 0.7f)
                    val turns = if (detail == 2) 3 else 2
                    for (k in 1..turns) {
                        val a = base + k * 2.4f / turns
                        key(spin / turns, v3(ce, ly + eyeIn), floatArrayOf(ce.x + cos(a) * 3f, ly + eyeIn - (if (drone) 0.6f else 0.3f), ce.y + sin(a) * 3f), fovIn)
                    }
                    if (isCinema) {
                        // séance : on s'assoit face à l'écran
                        val scr = p.furnitureOf(li).first { it.type == "ecran_projection" && Geo.pointInPolygon(it.center, f.points) }
                        val front2 = Vec2(-sin(scr.rad()), cos(scr.rad()))
                        val seat = p.furnitureOf(li).filter { it.type == "fauteuil_cinema" || it.type.startsWith("canape") }.minByOrNull { abs((it.center - scr.center).dot(Vec2(front2.y, -front2.x))) + 0.2f * it.center.dist(scr.center) }
                        val sp = seat?.localToPlan(0f, -seat.d * 0.1f) ?: (scr.center + front2 * 3f)
                        val ey = ly + (seat?.elevation ?: 0f) + 1.12f
                        key(2.2f, v3(sp, ey), floatArrayOf(scr.x, ly + scr.elevation + scr.h / 2f, scr.y), 58f)
                        key(4.5f, v3(sp, ey), floatArrayOf(scr.x, ly + scr.elevation + scr.h / 2f, scr.y), 56f)
                        curPos = sp
                    }
                }
            }

            // 4. sortie au jardin
            if (garden != null) {
                val gy = p.level(0).elevation
                val s = inside(garden.room, 0)
                key(0.8f, keys.last().eye, keys.last().target, fovIn, 1f)
                key(0.2f, v3(s, gy + eyeIn), v3(garden.c, gy + eyeIn - 0.2f), fovIn, 1f, cut = true)
                key(0.8f, v3(s, gy + eyeIn), v3(garden.c, gy + eyeIn - 0.2f), fovIn, 0f)
                chapter("Le jardin", "", "Et maintenant, le jardin.", "jardin")
                key(2.2f, v3(garden.c - garden.out * 0.5f, gy + eyeIn), v3(garden.c + garden.out * 4f, gy + 1.2f), fovIn)
                val gOut = garden.c + garden.out * 6.5f
                key(3f, v3(gOut, gy + if (drone) 3f else 1.7f), v3(gOut + garden.out * 4f, gy + 0.8f), 60f)
                // demi-tour : regarder la maison
                key(3.2f, v3(gOut + garden.out * 1.5f, gy + if (drone) 3.4f else 1.75f), v3(garden.c - garden.out * 2f, gy + 2f), 58f)
            }
        }
        // 5. piscine puis envol
        val pool = p.zones.firstOrNull { it.type == "piscine" && it.points.size >= 3 }
        if (pool != null) {
            val pc = Geo.centroid(pool.points)
            val pr = (Bounds.of(pool.points)?.let { max(it.width, it.height) } ?: 6f) / 2f + 2.5f
            chapter("La piscine", String.format(Locale.FRANCE, "%.0f m²", pool.area), "La piscine, ${pool.area.toInt()} mètres carrés.", "piscine")
            val a1 = atan2(-south.y, -south.x)
            for (k in 0..3) {
                val a = a1 + k * 0.55f
                key(if (k == 0) 3.5f else 2.2f, floatArrayOf(pc.x + cos(a) * pr, y0 + if (drone) 3.5f else 1.7f, pc.y + sin(a) * pr), floatArrayOf(pc.x, y0 - 0.2f, pc.y), 60f)
            }
        }
        chapter("", "", "", "fin")
        key(6f, floatArrayOf(c.x + south.x * (R * 0.9f), y0 + hA * 1.1f, c.y + south.y * (R * 0.9f)), floatArrayOf(c.x, y0 + 1f, c.y), 50f)
        key(1.5f, keys.last().eye, keys.last().target, 50f, 1f)

        // durée voulue : on raccourcit surtout les arrêts, les déplacements gardent une vitesse raisonnable
        val n = keys.size
        val dt = FloatArray(n) { i -> if (i == 0) 0f else keys[i].t - keys[i - 1].t }
        val minT = FloatArray(n) { i ->
            if (i == 0 || keys[i].cut) 0f else {
                val a = keys[i - 1]; val b = keys[i]
                val d = sqrt((0..2).sumOf { ((b.eye[it] - a.eye[it]) * (b.eye[it] - a.eye[it])).toDouble() }).toFloat()
                val aerial = min(a.eye[1], b.eye[1]) - y0 > 3.8f || max(a.eye[1], b.eye[1]) - y0 > 6f
                val ang = angle(a, b)
                // vitesse de marche (ou de vol), rotation du regard, fondus
                maxOf(d / (if (aerial) 11f else if (drone) 2.6f else 2.1f), ang / 1.5f, abs(b.fade - a.fade) * 0.6f)
            }
        }
        val need = minT.sum()
        fun total(k: Float) = (0 until n).sumOf { max(minT[it], dt[it] * k).toDouble() }.toFloat()
        val scaled = FloatArray(n)
        if (total(0f) >= duration) {
            // trop court : tout accélère un peu, les arrêts restent visibles
            for (i in 0 until n) scaled[i] = minT[i] + 0.25f * dt[i]
            val f = duration / max(0.1f, scaled.sum())
            for (i in 0 until n) scaled[i] *= f
        } else {
            var lo = 0f; var hi = 1f
            while (total(hi) < duration) hi *= 2f
            repeat(40) { val m = (lo + hi) / 2f; if (total(m) < duration) lo = m else hi = m }
            for (i in 0 until n) scaled[i] = max(minT[i], dt[i] * hi)
            val f = duration / max(0.1f, scaled.sum())
            for (i in 0 until n) scaled[i] *= f
        }
        val times = FloatArray(n)
        for (i in 1 until n) times[i] = times[i - 1] + scaled[i]
        val ks = keys.mapIndexed { i, it -> Key(times[i], it.eye, it.target, it.fov, it.fade, it.cut) }
        val totalT = ks.last().t
        // un chapitre commence à la dernière clé posée avant lui
        fun startOf(i: Int) = times[(chapters[i].second - 1).coerceIn(0, n - 1)]
        val chs = chapters.mapIndexed { i, (_, _, txt) ->
            val t0 = startOf(i)
            val t1 = if (i + 1 < chapters.size) startOf(i + 1) else totalT
            TourChapter(t0, max(t0 + 0.01f, t1), txt.first, txt.second, txt.third, kinds[i])
        }.filter { it.kind == "fin" || it.title.isNotEmpty() }
        val camera = CameraPlan(totalT) { tt -> sample(ks, tt) }
        return Tour(camera, chs) to need
    }

    /** Angle (radians) entre deux directions de regard. */
    private fun angle(a: Key, b: Key): Float {
        val u = FloatArray(3) { a.target[it] - a.eye[it] }; val v = FloatArray(3) { b.target[it] - b.eye[it] }
        val nu = sqrt(u.sumOf { (it * it).toDouble() }).toFloat(); val nv = sqrt(v.sumOf { (it * it).toDouble() }).toFloat()
        if (nu < 1e-4f || nv < 1e-4f) return 0f
        val c = ((u[0] * v[0] + u[1] * v[1] + u[2] * v[2]) / (nu * nv)).coerceIn(-1f, 1f)
        return kotlin.math.acos(c)
    }

    /** Interpolation de Catmull-Rom entre les clés (sans mélange de part et d'autre d'une coupe). */
    private fun sample(ks: List<Key>, t: Float): Shot {
        if (t <= ks.first().t) return Shot(ks.first().eye, ks.first().target, ks.first().fov, ks.first().fade)
        if (t >= ks.last().t) return Shot(ks.last().eye, ks.last().target, ks.last().fov, ks.last().fade)
        var i = 0
        while (i < ks.size - 2 && ks[i + 1].t <= t) i++
        val a = ks[i]; val b = ks[i + 1]
        val u = ((t - a.t) / max(1e-4f, b.t - a.t)).coerceIn(0f, 1f)
        val fade = a.fade + (b.fade - a.fade) * u
        if (b.cut) return Shot(if (u < 0.5f) a.eye else b.eye, if (u < 0.5f) a.target else b.target, a.fov, fade)
        val p0 = if (i > 0 && !a.cut) ks[i - 1] else a
        val p3 = if (i + 2 < ks.size && !ks[i + 2].cut) ks[i + 2] else b
        fun cr(x0: Float, x1: Float, x2: Float, x3: Float): Float {
            val u2 = u * u; val u3 = u2 * u
            return 0.5f * ((2f * x1) + (-x0 + x2) * u + (2f * x0 - 5f * x1 + 4f * x2 - x3) * u2 + (-x0 + 3f * x1 - 3f * x2 + x3) * u3)
        }
        val eye = FloatArray(3) { cr(p0.eye[it], a.eye[it], b.eye[it], p3.eye[it]) }
        val tg = FloatArray(3) { cr(p0.target[it], a.target[it], b.target[it], p3.target[it]) }
        return Shot(eye, tg, a.fov + (b.fov - a.fov) * u, fade)
    }
}
