package com.ambroise.plan3d.model

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class OpeningType { DOOR, WINDOW }

/** Mur ; kind = mur, cloture, muret, haie ou soutenement (extérieur) ; height = 0 → hauteur du projet ou par défaut du type. */
class Wall(val id: Long, var a: Vec2, var b: Vec2, var thickness: Float = 0.12f, var kind: String = "mur", var height: Float = 0f) {
    val length: Float get() = a.dist(b)
    val dir: Vec2 get() = (b - a).normalized()
    fun copy() = Wall(id, a, b, thickness, kind, height)
}

/** Porte ou fenêtre posée sur un mur. t = position du centre le long du mur (0..1). */
class Opening(
    val id: Long,
    var wallId: Long,
    var t: Float,
    var width: Float,
    var height: Float,
    var sill: Float,
    var type: OpeningType
) {
    fun copy() = Opening(id, wallId, t, width, height, sill, type)
}

/**
 * Meuble. (x, y) = centre au sol dans le plan, rotation en degrés.
 * Repère local : x = largeur, y du plan = profondeur (-d/2 = dos, +d/2 = face avant).
 */
class Furniture(
    val id: Long,
    var type: String,
    var x: Float,
    var y: Float,
    var rotation: Float,
    var w: Float,
    var d: Float,
    var h: Float,
    var color: Int,
    var color2: Int,
    var locked: Boolean = false,
    var elevation: Float = 0f,
    var texture: String? = null,
    var texScale: Float = 0.5f,
    var name: String? = null,
    var model: String? = null,
    var texColor: Int = 0
) {
    val center: Vec2 get() = Vec2(x, y)

    fun rad(): Float = Math.toRadians(rotation.toDouble()).toFloat()

    fun localToPlan(lx: Float, ly: Float): Vec2 {
        val r = rad()
        val c = cos(r)
        val s = sin(r)
        return Vec2(x + lx * c - ly * s, y + lx * s + ly * c)
    }

    fun planToLocal(p: Vec2): Vec2 {
        val r = rad()
        val c = cos(r)
        val s = sin(r)
        val dx = p.x - x
        val dy = p.y - y
        return Vec2(dx * c + dy * s, -dx * s + dy * c)
    }

    fun contains(p: Vec2, margin: Float = 0f): Boolean {
        val l = planToLocal(p)
        return abs(l.x) <= w / 2f + margin && abs(l.y) <= d / 2f + margin
    }

    fun corners(): List<Vec2> = listOf(
        localToPlan(-w / 2f, -d / 2f), localToPlan(w / 2f, -d / 2f),
        localToPlan(w / 2f, d / 2f), localToPlan(-w / 2f, d / 2f)
    )

    fun copy(newId: Long = id) = Furniture(newId, type, x, y, rotation, w, d, h, color, color2, locked, elevation, texture, texScale, name, model, texColor)
}

class Project(var id: String, var name: String) {
    val walls = ArrayList<Wall>()
    val openings = ArrayList<Opening>()
    val furniture = ArrayList<Furniture>()
    val fixtures = ArrayList<Fixture>()
    val inspirations = ArrayList<Inspiration>()
    val palette = ArrayList<Int>()
    val roomNames = HashMap<String, String>()
    val zones = ArrayList<Zone>()
    val prices = HashMap<String, Float>()
    /** "interieur" ou "exterieur". */
    var kind = "interieur"
    /** Angle du nord depuis le haut du plan, sens horaire (degrés). */
    var north = 0f
    var latitude = 46.5f
    var longitude = 2.5f
    var sunMonth = 6
    var sunHour = 15f
    var wallHeight = 2.5f
    var wallColor = 0xFFF2EEE8.toInt()
    var floorColor = 0xFFC9A27E.toInt()
    var floorTexture: String? = null
    var floorTexScale = 0.6f
    var wallTexture: String? = null
    var wallTexScale = 0.5f
    var created = System.currentTimeMillis()
    var modified = created
    var nextId = 1L

    /** Incrémenté à chaque modification (sert de cache). */
    var revision = 0

    private var roomsCache: List<RoomDetector.Face>? = null
    private var roomsRev = -1

    fun newId(): Long = nextId++

    fun wall(id: Long): Wall? = walls.firstOrNull { it.id == id }
    fun opening(id: Long): Opening? = openings.firstOrNull { it.id == id }
    fun furn(id: Long): Furniture? = furniture.firstOrNull { it.id == id }
    fun fixture(id: Long): Fixture? = fixtures.firstOrNull { it.id == id }
    fun zone(id: Long): Zone? = zones.firstOrNull { it.id == id }
    val exterior: Boolean get() = kind == "exterieur"

    fun rooms(): List<RoomDetector.Face> {
        val cached = roomsCache
        if (cached != null && roomsRev == revision) return cached
        val r = RoomDetector.detect(walls.filter { it.kind == "mur" })
        roomsCache = r
        roomsRev = revision
        return r
    }

    fun roomName(face: RoomDetector.Face): String = roomNames[face.key] ?: "Pièce"

    fun bounds(): Bounds? {
        val pts = ArrayList<Vec2>()
        for (w in walls) { pts.add(w.a); pts.add(w.b) }
        for (f in furniture) pts.addAll(f.corners())
        for (f in fixtures) pts.add(f.pos)
        for (z in zones) pts.addAll(if (z.type == "piscine" && z.border > 0f) Geo.offsetPolygon(z.points, z.border) else z.points)
        return Bounds.of(pts)
    }

    fun totalArea(): Float = rooms().sumOf { it.area.toDouble() }.toFloat()

    fun loadFrom(o: Project) {
        name = o.name
        walls.clear(); walls.addAll(o.walls)
        openings.clear(); openings.addAll(o.openings)
        furniture.clear(); furniture.addAll(o.furniture)
        fixtures.clear(); fixtures.addAll(o.fixtures)
        inspirations.clear(); inspirations.addAll(o.inspirations)
        palette.clear(); palette.addAll(o.palette)
        roomNames.clear(); roomNames.putAll(o.roomNames)
        zones.clear(); zones.addAll(o.zones)
        prices.clear(); prices.putAll(o.prices)
        kind = o.kind
        north = o.north
        latitude = o.latitude
        longitude = o.longitude
        sunMonth = o.sunMonth
        sunHour = o.sunHour
        wallHeight = o.wallHeight
        wallColor = o.wallColor
        floorColor = o.floorColor
        floorTexture = o.floorTexture
        floorTexScale = o.floorTexScale
        wallTexture = o.wallTexture
        wallTexScale = o.wallTexScale
        nextId = maxOf(nextId, o.nextId)
        revision++
    }
}
