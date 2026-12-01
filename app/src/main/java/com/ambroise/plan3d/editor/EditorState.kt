package com.ambroise.plan3d.editor

import com.ambroise.plan3d.model.Fixture
import com.ambroise.plan3d.model.FixtureCatalog
import com.ambroise.plan3d.model.Furniture
import com.ambroise.plan3d.model.FurnitureCatalog
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.History
import com.ambroise.plan3d.model.Mount
import com.ambroise.plan3d.model.Opening
import com.ambroise.plan3d.model.OpeningType
import com.ambroise.plan3d.model.Project
import com.ambroise.plan3d.model.ProjectJson
import com.ambroise.plan3d.model.RoomDetector
import com.ambroise.plan3d.model.Vec2
import com.ambroise.plan3d.model.Wall
import com.ambroise.plan3d.model.Zone
import com.ambroise.plan3d.model.Outdoor
import com.ambroise.plan3d.model.Bounds
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

sealed class Selection {
    object None : Selection()
    data class Furn(val id: Long) : Selection()
    data class WallSel(val id: Long) : Selection()
    data class OpeningSel(val id: Long) : Selection()
    data class Room(val key: String) : Selection()
    data class FixtureSel(val id: Long) : Selection()
    data class ZoneSel(val id: Long) : Selection()
}

enum class Tool(val label: String, val emoji: String) {
    SELECT("Sélection", "👆"),
    WALL("Mur", "🧱"),
    ROOM("Pièce", "⬛"),
    DOOR("Porte", "🚪"),
    WINDOW("Fenêtre", "🪟"),
    FURNITURE("Meuble", "🛋️"),
    FIXTURE("Élément", "🔌"),
    ZONE("Zone", "🌿"),
    ERASER("Gomme", "🧽"),
    MEASURE("Mesure", "📏")
}

class Snap(val p: Vec2, val kind: Int) {
    companion object {
        const val GRID = 0
        const val NODE = 1
        const val SEGMENT = 2
        const val ANGLE = 3
    }
}

/** État partagé de l'éditeur + toutes les opérations d'édition du plan. */
class EditorState(val project: Project) {
    var tool: Tool = Tool.WALL
        private set
    var selection: Selection = Selection.None
        private set
    var fingerDraw = false
    var snapping = true
    var pendingType = "canape"
    var pendingFixture = "prise"
    var showFixtures = true

    private val history = History()
    val changeListeners = ArrayList<() -> Unit>()
    val selectionListeners = ArrayList<() -> Unit>()
    val toolListeners = ArrayList<() -> Unit>()

    // ---------------------------------------------------------------- état

    fun checkpoint() {
        history.push(ProjectJson.toJson(project).toString())
    }

    fun changed() {
        project.revision++
        for (l in changeListeners) l()
    }

    fun select(s: Selection) {
        selection = s
        for (l in selectionListeners) l()
    }

    fun setTool(t: Tool) {
        tool = t
        for (l in toolListeners) l()
    }

    fun canUndo() = history.canUndo()
    fun canRedo() = history.canRedo()

    fun undo(): Boolean {
        val s = history.undo(ProjectJson.toJson(project).toString()) ?: return false
        project.loadFrom(ProjectJson.fromJson(JSONObject(s)))
        validateSelection()
        changed()
        return true
    }

    fun redo(): Boolean {
        val s = history.redo(ProjectJson.toJson(project).toString()) ?: return false
        project.loadFrom(ProjectJson.fromJson(JSONObject(s)))
        validateSelection()
        changed()
        return true
    }

    fun validateSelection() {
        val ok = when (val s = selection) {
            is Selection.Furn -> project.furn(s.id) != null
            is Selection.WallSel -> project.wall(s.id) != null
            is Selection.OpeningSel -> project.opening(s.id) != null
            is Selection.Room -> project.rooms().any { it.key == s.key }
            is Selection.FixtureSel -> project.fixture(s.id) != null
            is Selection.ZoneSel -> project.zone(s.id) != null
            Selection.None -> true
        }
        if (!ok) select(Selection.None)
    }

    fun selectedFurniture(): Furniture? = (selection as? Selection.Furn)?.let { project.furn(it.id) }
    fun selectedZone(): Zone? = (selection as? Selection.ZoneSel)?.let { project.zone(it.id) }

    /** Type de zone à tracer avec l'outil Zone. */
    var pendingZone = "terrasse"

    /** Type des nouveaux murs (mur, clôture, muret, haie, soutènement). */
    var wallKind = "mur"

    /** Ajoute une zone rectangulaire (ou ronde / haricot pour une piscine) entre a et b. */
    fun addZone(a: Vec2, b: Vec2): Zone {
        val z = Zone(project.newId(), pendingZone, Outdoor.shapePoints("rect", a, b))
        Outdoor.defaults(z)
        if (z.type == "terrain") {
            project.zones.removeAll { it.type == "terrain" }
            project.zones.add(0, z)
        } else project.zones.add(z)
        return z
    }

    /** Zone sous le point (la plus petite qui le contient). */
    fun hitZone(p: Vec2): Zone? = project.zones.filter { Geo.pointInPolygon(p, it.points) }.minByOrNull { it.area }

    fun setZoneShape(z: Zone, shape: String) {
        val b = Bounds.of(z.points) ?: return
        z.shape = shape
        z.points.clear()
        z.points.addAll(Outdoor.shapePoints(shape, Vec2(b.minX, b.minY), Vec2(b.maxX, b.maxY)))
        z.alts.clear()
    }
    fun selectedWall(): Wall? = (selection as? Selection.WallSel)?.let { project.wall(it.id) }
    fun selectedOpening(): Opening? = (selection as? Selection.OpeningSel)?.let { project.opening(it.id) }
    fun selectedFixture(): Fixture? = (selection as? Selection.FixtureSel)?.let { project.fixture(it.id) }
    fun selectedRoom(): RoomDetector.Face? = (selection as? Selection.Room)?.let { s -> project.rooms().firstOrNull { it.key == s.key } }

    // ---------------------------------------------------------------- aimantation

    fun nodes(): List<Vec2> {
        val res = ArrayList<Vec2>()
        for (w in project.walls) for (q in arrayOf(w.a, w.b)) if (res.none { it.dist(q) < 0.01f }) res.add(q)
        return res
    }

    private fun roundTo(v: Float, step: Float): Float = (v / step).roundToInt() * step

    fun snapPoint(p: Vec2, tol: Float, ignore: Vec2? = null): Snap {
        if (!snapping) return Snap(p, Snap.GRID)
        var best: Vec2? = null
        var bd = tol
        for (q in nodes()) {
            if (ignore != null && q.dist(ignore) < 0.005f) continue
            val dd = q.dist(p)
            if (dd < bd) { bd = dd; best = q }
        }
        if (best != null) return Snap(best, Snap.NODE)
        var bestS: Vec2? = null
        bd = tol * 0.7f
        for (w in project.walls) {
            if (ignore != null && (w.a.dist(ignore) < 0.005f || w.b.dist(ignore) < 0.005f)) continue
            val c = Geo.closestOnSegment(p, w.a, w.b)
            val dd = c.dist(p)
            if (dd < bd) { bd = dd; bestS = c }
        }
        if (bestS != null) return Snap(bestS, Snap.SEGMENT)
        return Snap(Vec2(roundTo(p.x, 0.05f), roundTo(p.y, 0.05f)), Snap.GRID)
    }

    /** Aimantation de l'extrémité d'un trait : nœuds, murs, angles de 45°, alignements. */
    fun snapEnd(start: Vec2, p: Vec2, tol: Float): Snap {
        if (!snapping) return Snap(p, Snap.GRID)
        val s = snapPoint(p, tol)
        if (s.kind == Snap.NODE || s.kind == Snap.SEGMENT) return s
        val v = p - start
        val len = v.length()
        if (len < 1e-3f) return Snap(p, Snap.GRID)
        val ang = Geo.deg(atan2(v.y, v.x))
        val snapped = (ang / 45f).roundToInt() * 45f
        if (abs(ang - snapped) < 7f) {
            val r = Geo.rad(snapped)
            val l = roundTo(len, 0.01f)
            return Snap(Vec2(start.x + cos(r) * l, start.y + sin(r) * l), Snap.ANGLE)
        }
        var q = p
        for (n in nodes()) {
            if (abs(q.x - n.x) < tol * 0.6f) q = Vec2(n.x, q.y)
            if (abs(q.y - n.y) < tol * 0.6f) q = Vec2(q.x, n.y)
        }
        return Snap(q, Snap.GRID)
    }

    // ---------------------------------------------------------------- murs

    fun addWall(a0: Vec2, b0: Vec2, thickness: Float = 0.12f) {
        if (a0.dist(b0) < 0.05f) return
        splitWallsAt(a0)
        splitWallsAt(b0)
        val cuts = ArrayList<Float>()
        for (n in nodes()) {
            if (n.dist(a0) < 0.02f || n.dist(b0) < 0.02f) continue
            if (Geo.distToSegment(n, a0, b0) < 0.02f) cuts.add(Geo.projectT(n, a0, b0))
        }
        cuts.sort()
        val pts = ArrayList<Vec2>()
        pts.add(a0)
        for (t in cuts) pts.add(a0 + (b0 - a0) * t)
        pts.add(b0)
        for (i in 0 until pts.size - 1) {
            val a = pts[i]
            val b = pts[i + 1]
            if (a.dist(b) < 0.03f) continue
            val dup = project.walls.any {
                (it.a.dist(a) < 0.02f && it.b.dist(b) < 0.02f) || (it.a.dist(b) < 0.02f && it.b.dist(a) < 0.02f)
            }
            if (!dup) project.walls.add(Wall(project.newId(), a, b, if (wallKind == "haie") 0.6f else if (wallKind == "cloture" || wallKind == "garde_corps") 0.05f else if (wallKind == "muret" || wallKind == "soutenement") 0.2f else thickness, wallKind))
        }
    }

    fun splitWallsAt(p: Vec2) {
        for (w in project.walls.toList()) {
            if (w.a.dist(p) < 0.03f || w.b.dist(p) < 0.03f) continue
            if (Geo.distToSegment(p, w.a, w.b) > 0.02f) continue
            val oldB = w.b
            val len = w.a.dist(oldB)
            val split = Geo.projectT(p, w.a, oldB) * len
            val w2 = Wall(project.newId(), p, oldB, w.thickness, w.kind, w.height)
            w.b = p
            project.walls.add(w2)
            for (o in project.openings.filter { it.wallId == w.id }) {
                val pos = o.t * len
                if (pos <= split) {
                    o.t = pos / split
                } else {
                    o.wallId = w2.id
                    o.t = (pos - split) / (len - split)
                }
            }
        }
    }

    fun addRect(a: Vec2, b: Vec2) {
        val p1 = Vec2(minOf(a.x, b.x), minOf(a.y, b.y))
        val p3 = Vec2(maxOf(a.x, b.x), maxOf(a.y, b.y))
        val p2 = Vec2(p3.x, p1.y)
        val p4 = Vec2(p1.x, p3.y)
        addWall(p1, p2); addWall(p2, p3); addWall(p3, p4); addWall(p4, p1)
    }

    fun addPolygon(points: List<Vec2>) {
        for (i in points.indices) addWall(points[i], points[(i + 1) % points.size])
    }

    fun deleteWall(id: Long) {
        project.walls.removeAll { it.id == id }
        project.openings.removeAll { it.wallId == id }
    }

    /** Déplace toutes les extrémités de murs situées en [orig]. */
    fun moveNode(orig: Vec2, to: Vec2) {
        for (w in project.walls) {
            if (w.a.dist(orig) < 0.01f) w.a = to
            if (w.b.dist(orig) < 0.01f) w.b = to
        }
        val tiny = project.walls.filter { it.length < 0.03f }.map { it.id }
        for (id in tiny) deleteWall(id)
    }

    fun setWallLength(w: Wall, len: Float) {
        if (len < 0.05f) return
        val newB = w.a + w.dir * len
        moveNode(w.b, newB)
    }

    fun hitWall(p: Vec2, tol: Float): Wall? {
        var best: Wall? = null
        var bd = Float.MAX_VALUE
        for (w in project.walls) {
            val dd = Geo.distToSegment(p, w.a, w.b)
            if (dd <= maxOf(w.thickness / 2f, tol) && dd < bd) { bd = dd; best = w }
        }
        return best
    }

    // ---------------------------------------------------------------- ouvertures

    fun openingSpan(o: Opening): Pair<Vec2, Vec2>? {
        val w = project.wall(o.wallId) ?: return null
        val len = w.length
        val c = o.t * len
        val dir = w.dir
        return Pair(w.a + dir * (c - o.width / 2f), w.a + dir * (c + o.width / 2f))
    }

    fun addOpening(type: OpeningType, p: Vec2, tol: Float): Opening? {
        val w = hitWall(p, tol) ?: return null
        val len = w.length
        val width = if (type == OpeningType.DOOR) 0.83f else minOf(1.2f, len - 0.2f)
        if (width < 0.3f || len < width + 0.05f) return null
        val hw = width / 2f / len
        val margin = 0.02f / len
        val t = Geo.projectT(p, w.a, w.b).coerceIn(hw + margin, 1f - hw - margin)
        val o = Opening(
            project.newId(), w.id, t, width,
            if (type == OpeningType.DOOR) 2.04f else 1.25f,
            if (type == OpeningType.DOOR) 0f else 0.9f,
            type
        )
        project.openings.add(o)
        return o
    }

    fun clampOpening(o: Opening) {
        val w = project.wall(o.wallId) ?: return
        val len = w.length
        if (len <= 0.06f) return
        o.width = o.width.coerceIn(0.2f, len - 0.04f)
        val hw = o.width / 2f / len
        o.t = o.t.coerceIn(hw, 1f - hw)
        o.height = o.height.coerceIn(0.2f, project.wallHeight)
        o.sill = o.sill.coerceIn(0f, maxOf(0f, project.wallHeight - o.height))
    }

    fun hitOpening(p: Vec2, tol: Float): Opening? {
        for (o in project.openings) {
            val span = openingSpan(o) ?: continue
            val w = project.wall(o.wallId) ?: continue
            if (Geo.distToSegment(p, span.first, span.second) <= maxOf(tol, w.thickness)) return o
        }
        return null
    }

    // ---------------------------------------------------------------- meubles

    /** Fabrique optionnelle (meubles de « Mes meubles », couleurs du style choisi…). */
    var furnitureFactory: ((String, Vec2, Long) -> Furniture?)? = null

    fun addFurniture(typeId: String, p: Vec2): Furniture {
        val f = furnitureFactory?.invoke(typeId, p, project.newId()) ?: run {
            val t = FurnitureCatalog.byId(typeId)
            Furniture(project.newId(), t.id, p.x, p.y, 0f, t.w, t.d, t.h, t.color, t.color2, false, t.elevation)
        }
        project.furniture.add(f)
        if (snapping) snapFurnitureToWall(f, 0.4f)
        return f
    }

    /** Colle le dos du meuble contre le mur le plus proche. */
    fun snapFurnitureToWall(f: Furniture, maxGap: Float): Boolean {
        var best: Wall? = null
        var bestC: Vec2? = null
        var bd = Float.MAX_VALUE
        for (w in project.walls) {
            val c = Geo.closestOnSegment(f.center, w.a, w.b)
            val dd = c.dist(f.center)
            if (dd < bd) { bd = dd; best = w; bestC = c }
        }
        val w = best ?: return false
        val c = bestC ?: return false
        val gap = bd - w.thickness / 2f - f.d / 2f
        if (gap > maxGap || gap < -f.d * 0.6f) return false
        var n = (f.center - c).normalized()
        if (n.length() < 0.5f) n = w.dir.perp()
        f.rotation = Geo.deg(atan2(-n.x, n.y))
        val pos = c + n * (w.thickness / 2f + f.d / 2f + 0.005f)
        f.x = pos.x
        f.y = pos.y
        return true
    }

    fun hitFurniture(p: Vec2, margin: Float = 0f): Furniture? {
        for (i in project.furniture.indices.reversed()) {
            val f = project.furniture[i]
            if (f.contains(p, margin)) return f
        }
        return null
    }

    fun duplicateFurniture(f: Furniture): Furniture {
        val c = f.copy(project.newId())
        c.x += 0.3f
        c.y += 0.3f
        c.locked = false
        project.furniture.add(c)
        return c
    }

    fun hitRoom(p: Vec2): RoomDetector.Face? =
        project.rooms().filter { Geo.pointInPolygon(p, it.points) }.minByOrNull { it.area }

    /** Supprime l'élément sous le point (élément technique, meuble, ouverture puis mur). */
    fun eraseAt(p: Vec2, tol: Float): Boolean {
        if (showFixtures) hitFixture(p, tol)?.let { f -> project.fixtures.remove(f); return true }
        hitFurniture(p)?.let { f -> project.furniture.remove(f); return true }
        hitOpening(p, tol)?.let { o -> project.openings.remove(o); return true }
        hitWall(p, tol)?.let { w -> deleteWall(w.id); return true }
        hitZone(p)?.takeIf { it.type != "terrain" }?.let { z -> project.zones.remove(z); return true }
        return false
    }

    // ---------------------------------------------------------------- éléments techniques

    /** Pose un élément : sur le mur le plus proche (face intérieure), au plafond ou au sol. */
    fun addFixture(typeId: String, p: Vec2): Fixture {
        val t = FixtureCatalog.byId(typeId)
        val z = when (t.mount) {
            Mount.CEILING -> project.wallHeight - t.h / 2f
            Mount.FLOOR -> project.wallHeight / 2f
            Mount.WALL -> t.z
        }
        val h = if (t.mount == Mount.FLOOR) project.wallHeight else t.h
        val f = Fixture(project.newId(), t.id, p.x, p.y, z, t.w, h, t.d, 0f, t.mount)
        if (t.mount == Mount.WALL) snapFixtureToWall(f, 2f)
        project.fixtures.add(f)
        return f
    }

    /** Colle un élément mural contre la face du mur la plus proche, tourné vers la pièce. */
    fun snapFixtureToWall(f: Fixture, maxDist: Float): Boolean {
        var best: Wall? = null
        var bestC: Vec2? = null
        var bd = Float.MAX_VALUE
        for (w in project.walls) {
            val c = Geo.closestOnSegment(f.pos, w.a, w.b)
            val dd = c.dist(f.pos)
            if (dd < bd) { bd = dd; best = w; bestC = c }
        }
        val w = best ?: return false
        val c = bestC ?: return false
        if (bd > maxDist) return false
        var n = (f.pos - c).normalized()
        if (n.length() < 0.5f) n = w.dir.perp()
        val pos = c + n * (w.thickness / 2f)
        f.x = pos.x
        f.y = pos.y
        f.rotation = Geo.deg(atan2(-n.x, n.y))
        return true
    }

    fun hitFixture(p: Vec2, tol: Float): Fixture? {
        var best: Fixture? = null
        var bd = Float.MAX_VALUE
        for (f in project.fixtures) {
            val inside = Geo.pointInPolygon(p, f.footprint())
            val center = f.localToPlan(0f, if (f.mount == Mount.WALL) f.d / 2f else 0f)
            val dd = if (inside) 0f else center.dist(p)
            if (dd <= maxOf(tol * 1.4f, 0.08f) && dd < bd) { bd = dd; best = f }
        }
        return best
    }

    /** Meuble qui cache cet élément (prise, radiateur…), s'il y en a un. */
    fun hiddenBy(fx: Fixture): Furniture? {
        if (fx.mount != Mount.WALL || fx.type !in FixtureCatalog.mustStayFree) return null
        val bottom = fx.z - fx.h / 2f
        val top = fx.z + fx.h / 2f
        for (f in project.furniture) {
            if (f.type == "tapis") continue
            if (bottom > f.elevation + f.h || top < f.elevation) continue
            for (k in -2..2) {
                val probe = fx.localToPlan(fx.w / 2f * k / 2f, 0.06f)
                if (f.contains(probe, 0.03f)) return f
            }
        }
        return null
    }

    fun hiddenFixtures(): Map<Long, Furniture> {
        val m = HashMap<Long, Furniture>()
        for (fx in project.fixtures) hiddenBy(fx)?.let { m[fx.id] = it }
        return m
    }

    /** Point libre à droite du contenu existant, pour poser une nouvelle pièce. */
    fun freeOrigin(): Vec2 {
        val b = project.bounds() ?: return Vec2(0f, 0f)
        return Vec2(b.maxX + 1f, b.minY)
    }
}
