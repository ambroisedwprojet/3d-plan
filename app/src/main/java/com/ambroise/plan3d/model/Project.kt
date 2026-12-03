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
    var type: OpeningType,
    /** Volets : "" (aucun), "roulant" ou "battants". */
    var shutter: String = ""
) {
    fun copy() = Opening(id, wallId, t, width, height, sill, type, shutter)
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

/**
 * Niveau (rez-de-chaussée, étage, mezzanine) : altitude du sol et hauteur sous plafond.
 * Les murs, ouvertures, meubles et éléments du niveau actif vivent dans les listes du projet ;
 * ceux des autres niveaux sont rangés ici.
 */
class LevelData(var name: String, var elevation: Float, var height: Float) {
    val walls = ArrayList<Wall>()
    val openings = ArrayList<Opening>()
    val furniture = ArrayList<Furniture>()
    val fixtures = ArrayList<Fixture>()
    val roomNames = HashMap<String, String>()
}

class Project(var id: String, var name: String) {
    val levels = ArrayList<LevelData>()
    var activeLevel = 0
    val walls = ArrayList<Wall>()
    val openings = ArrayList<Opening>()
    val furniture = ArrayList<Furniture>()
    val fixtures = ArrayList<Fixture>()
    val inspirations = ArrayList<Inspiration>()
    val palette = ArrayList<Int>()
    val roomNames = HashMap<String, String>()
    val zones = ArrayList<Zone>()
    /** Habillage propre à certaines pièces (tous niveaux). */
    val roomStyles = ArrayList<RoomStyle>()
    /** Réglages acoustiques par pièce (tous niveaux). */
    val acoustics = ArrayList<RoomAcoustic>()
    /** Configurations de home cinéma par pièce (tous niveaux). */
    val cinemas = ArrayList<CinemaSetup>()
    val prices = HashMap<String, Float>()
    /** "interieur" ou "exterieur". */
    var kind = "interieur"
    /** Angle du nord depuis le haut du plan, sens horaire (degrés). */
    var north = 0f
    /** Fermeture des volets (0 = ouverts, 1 = fermés), réglée dans le mode cinéma. */
    var shutterClose = 0f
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
    /** Façade : couleur et matière du côté extérieur des murs (null = comme les murs intérieurs). */
    var facadeColor: Int? = null
    var facadeTexture: String? = null
    /** Menuiseries (cadres des fenêtres et des portes), null = blanc. */
    var frameColor: Int? = null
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

    fun ensureLevels() {
        if (levels.isEmpty()) levels.add(LevelData("Rez-de-chaussée", 0f, wallHeight))
        activeLevel = activeLevel.coerceIn(0, levels.size - 1)
    }

    fun level(i: Int = activeLevel): LevelData { ensureLevels(); return levels[i.coerceIn(0, levels.size - 1)] }
    fun levelHeight(i: Int): Float = if (i == activeLevel) wallHeight else level(i).height
    fun wallsOf(i: Int): List<Wall> = if (i == activeLevel) walls else level(i).walls
    fun openingsOf(i: Int): List<Opening> = if (i == activeLevel) openings else level(i).openings
    fun furnitureOf(i: Int): List<Furniture> = if (i == activeLevel) furniture else level(i).furniture
    fun fixturesOf(i: Int): List<Fixture> = if (i == activeLevel) fixtures else level(i).fixtures
    fun roomNamesOf(i: Int): Map<String, String> = if (i == activeLevel) roomNames else level(i).roomNames

    /** Pièces d'un niveau (garde-corps compris, pour les mezzanines). */
    fun roomsOf(i: Int): List<RoomDetector.Face> =
        if (i == activeLevel) rooms() else RoomDetector.detect(level(i).walls.filter { it.kind == "mur" || it.kind == "garde_corps" })

    /** Change de niveau actif : range le niveau courant, sort le nouveau. */
    fun switchLevel(i: Int) {
        ensureLevels()
        if (i == activeLevel || i !in levels.indices) return
        val cur = levels[activeLevel]
        cur.walls.clear(); cur.walls.addAll(walls)
        cur.openings.clear(); cur.openings.addAll(openings)
        cur.furniture.clear(); cur.furniture.addAll(furniture)
        cur.fixtures.clear(); cur.fixtures.addAll(fixtures)
        cur.roomNames.clear(); cur.roomNames.putAll(roomNames)
        cur.height = wallHeight
        val nx = levels[i]
        walls.clear(); walls.addAll(nx.walls); nx.walls.clear()
        openings.clear(); openings.addAll(nx.openings); nx.openings.clear()
        furniture.clear(); furniture.addAll(nx.furniture); nx.furniture.clear()
        fixtures.clear(); fixtures.addAll(nx.fixtures); nx.fixtures.clear()
        roomNames.clear(); roomNames.putAll(nx.roomNames); nx.roomNames.clear()
        wallHeight = nx.height
        activeLevel = i
        revision++
    }

    /** Recalcule l'altitude des niveaux empilés (dalle de 20 cm), sauf les mezzanines (altitude libre). */
    fun restack() {
        ensureLevels()
        var base = 0
        for (i in 1 until levels.size) {
            if (levels[i].name.startsWith("Mezzanine")) continue
            levels[i].elevation = levels[base].elevation + levelHeight(base) + 0.2f
            base = i
        }
    }
    val exterior: Boolean get() = kind == "exterieur"

    fun rooms(): List<RoomDetector.Face> {
        val cached = roomsCache
        if (cached != null && roomsRev == revision) return cached
        val r = RoomDetector.detect(walls.filter { it.kind == "mur" || it.kind == "garde_corps" })
        roomsCache = r
        roomsRev = revision
        return r
    }

    fun roomName(face: RoomDetector.Face): String = roomNames[face.key] ?: "Pièce"

    /** Style propre à une pièce du niveau [li], s'il y en a un. */
    fun styleOf(face: RoomDetector.Face, li: Int = activeLevel): RoomStyle? =
        roomStyles.firstOrNull { it.level == li && it.key == face.key }
            ?: roomStyles.firstOrNull { it.level == li && Geo.pointInPolygon(Vec2(it.ax, it.ay), face.points) && roomsOf(li).none { f -> f.key == it.key } }

    /** Remplace (ou retire, si [st] est nul) le style d'une pièce. */
    fun setStyle(face: RoomDetector.Face, li: Int, st: RoomStyle?) {
        styleOf(face, li)?.let { roomStyles.remove(it) }
        if (st != null) {
            val c = face.centroid
            val anchor = if (Geo.pointInPolygon(c, face.points)) c else face.points.first()
            st.key = face.key; st.level = li; st.ax = anchor.x; st.ay = anchor.y
            roomStyles.add(st)
        }
        revision++
    }

    private fun anchored(key: String, li: Int, ax: Float, ay: Float, face: RoomDetector.Face, level: Int): Boolean =
        li == level && (key == face.key || (Geo.pointInPolygon(Vec2(ax, ay), face.points) && roomsOf(level).none { f -> f.key == key }))

    fun acousticOf(face: RoomDetector.Face, li: Int = activeLevel): RoomAcoustic? =
        acoustics.firstOrNull { it.level == li && it.key == face.key } ?: acoustics.firstOrNull { anchored(it.key, it.level, it.ax, it.ay, face, li) }

    fun setAcoustic(face: RoomDetector.Face, li: Int, a: RoomAcoustic?) {
        acousticOf(face, li)?.let { acoustics.remove(it) }
        if (a != null) {
            val c = face.centroid
            val anchor = if (Geo.pointInPolygon(c, face.points)) c else face.points.first()
            a.key = face.key; a.level = li; a.ax = anchor.x; a.ay = anchor.y
            acoustics.add(a)
        }
        revision++
    }

    fun cinemaOf(face: RoomDetector.Face, li: Int = activeLevel): CinemaSetup? =
        cinemas.firstOrNull { it.level == li && it.key == face.key } ?: cinemas.firstOrNull { anchored(it.key, it.level, it.ax, it.ay, face, li) }

    fun setCinema(face: RoomDetector.Face, li: Int, c: CinemaSetup?) {
        cinemaOf(face, li)?.let { cinemas.remove(it) }
        if (c != null) {
            val ce = face.centroid
            val anchor = if (Geo.pointInPolygon(ce, face.points)) ce else face.points.first()
            c.key = face.key; c.level = li; c.ax = anchor.x; c.ay = anchor.y
            cinemas.add(c)
        }
        revision++
    }

    /** Sol d'une pièce : celui de son style, sinon celui du projet. */
    fun floorFinish(st: RoomStyle?): Finish =
        if (st != null && st.hasFloor) Finish(st.floorColor ?: floorColor, st.floorTexture, if (st.floorTexture != null) st.floorTexScale else floorTexScale)
        else Finish(floorColor, floorTexture, floorTexScale)

    /** Murs (côté pièce) : ceux de son style, sinon ceux du projet. */
    val hasFacade: Boolean get() = facadeColor != null || facadeTexture != null

    fun facadeFinish(): Finish = Finish(facadeColor ?: wallColor, facadeTexture, if (facadeTexture != null) 0.9f else wallTexScale)

    fun wallFinish(st: RoomStyle?): Finish =
        if (st != null && st.hasWalls) Finish(st.wallColor ?: wallColor, st.wallTexture, if (st.wallTexture != null) st.wallTexScale else wallTexScale)
        else Finish(wallColor, wallTexture, wallTexScale)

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
        shutterClose = o.shutterClose
        roomStyles.clear(); roomStyles.addAll(o.roomStyles)
        acoustics.clear(); acoustics.addAll(o.acoustics)
        cinemas.clear(); cinemas.addAll(o.cinemas)
        levels.clear(); levels.addAll(o.levels)
        activeLevel = o.activeLevel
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
