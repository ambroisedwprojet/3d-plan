package com.ambroise.plan3d.model

import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Meuble à placer : type, dimensions (m) et nombre d'exemplaires (chaises, chevets). */
class PieceSpec(val type: String, var w: Float, var d: Float, var h: Float, var count: Int = 1)

/** Emplacement trouvé pour l'exemplaire [copy] du meuble n° [spec]. */
class Placement(val spec: Int, val copy: Int, val x: Float, val y: Float, val rotation: Float, val w: Float, val d: Float)

/**
 * Aménagement automatique d'une pièce : quels meubles selon le type de pièce et l'inspiration,
 * à quelle taille, et où les poser (contre les murs, sans se chevaucher, sans bloquer les portes
 * ni masquer les fenêtres avec un meuble haut ; table basse devant le canapé, chevets de part et d'autre du lit…).
 */
object RoomPlanner {

    // ------------------------------------------------------------------ quoi

    fun category(name: String, area: Float, types: Collection<String>): String {
        val n = name.lowercase(Locale.FRANCE)
        fun has(vararg k: String) = k.any { n.contains(it) }
        return when {
            has("enfant", "bébé", "bebe", "ado") -> "enfant"
            has("chambre", "suite", "parent") -> "chambre"
            has("salon", "séjour", "sejour", "living", "pièce de vie", "piece de vie") -> "salon"
            has("manger") -> "manger"
            has("cuisine") -> "cuisine"
            has("bureau") -> "bureau"
            has("bain", "sdb", "douche", "eau") -> "sdb"
            has("entrée", "entree", "couloir", "hall", "dégagement", "degagement") -> "entree"
            has("wc", "toilette") -> "wc"
            "lit" in types || "lit_simple" in types -> "chambre"
            "canape" in types || "canape_angle" in types -> "salon"
            "table" in types || "table_ronde" in types -> "manger"
            "bureau" in types -> "bureau"
            area >= 16f -> "salon"
            else -> "chambre"
        }
    }

    fun categoryLabel(cat: String): String = when (cat) {
        "salon" -> "salon"; "chambre" -> "chambre"; "enfant" -> "chambre d'enfant"; "manger" -> "salle à manger"
        "cuisine" -> "cuisine"; "bureau" -> "bureau"; "sdb" -> "salle de bain"; "entree" -> "entrée"; "wc" -> "WC"
        else -> "pièce"
    }

    /** Meubles de base d'un type de pièce (type, nombre). */
    fun essentials(cat: String, area: Float): List<Pair<String, Int>> = when (cat) {
        "salon" -> listOf("canape" to 1, "table_basse" to 1, "tapis" to 1, "meuble_tv" to 1, "fauteuil" to 1, "lampadaire" to 1, "plante" to 1)
        "chambre" -> listOf("lit" to 1, "chevet" to 2, "commode" to 1, "tapis" to 1, "plante" to 1) + (if (area > 12f) listOf("armoire" to 1) else emptyList())
        "enfant" -> listOf("lit_enfant" to 1, "commode" to 1, "bureau_enfant" to 1, "tapis" to 1, "coffre_jouets" to 1)
        "manger" -> listOf("table" to 1, "chaise" to (if (area > 14f) 6 else 4), "buffet" to 1, "suspension" to 1, "plante" to 1)
        "cuisine" -> if (area > 9f) listOf("table_ronde" to 1, "chaise" to 2, "plante" to 1) else listOf("plante" to 1)
        "bureau" -> listOf("bureau" to 1, "chaise_bureau" to 1, "bibliotheque" to 1, "lampadaire" to 1, "plante" to 1)
        "sdb" -> listOf("tapis" to 1, "plante" to 1)
        "entree" -> listOf("console" to 1, "banc_entree" to 1, "meuble_chaussures" to 1, "porte_manteau" to 1, "plante" to 1)
        else -> listOf("plante" to 1)
    }

    /** Meubles qui vont dans n'importe quelle pièce de vie. */
    private val decor = setOf("plante", "grande_plante", "cactus", "lampadaire", "lampadaire_arc", "tapis", "tapis_rond", "fauteuil", "pouf", "miroir_pied", "lampe_table")

    private val plausible = mapOf(
        "salon" to setOf("canape", "canape_angle", "table_basse", "table_basse_ronde", "meuble_tv", "tv", "console", "bibliotheque", "buffet", "vitrine", "etagere", "cheminee", "poele"),
        "chambre" to setOf("lit", "lit_simple", "chevet", "commode", "armoire", "dressing", "coiffeuse", "tete_lit", "bureau", "chaise_bureau", "banc", "coffre"),
        "enfant" to setOf("lit_enfant", "lit_simple", "lit_bebe", "lit_superpose", "commode", "commode_langer", "bureau_enfant", "coffre_jouets", "armoire", "etagere", "bibliotheque", "chaise_bureau"),
        "manger" to setOf("table", "table_ronde", "chaise", "banc", "buffet", "vitrine", "suspension", "console"),
        "cuisine" to setOf("table", "table_ronde", "chaise", "tabouret_bar", "suspension"),
        "bureau" to setOf("bureau", "bureau_angle", "chaise_bureau", "bibliotheque", "etagere", "caisson", "console", "canape"),
        "sdb" to setOf("colonne_sdb", "lavabo", "double_vasque"),
        "entree" to setOf("console", "banc_entree", "meuble_chaussures", "porte_manteau", "miroir_mural", "coffre", "banc")
    )

    /**
     * Liste des meubles proposés : ceux de base pour ce type de pièce et ceux repérés sur l'inspiration
     * (s'ils ont leur place ici), sans ceux déjà présents, dans la limite de la surface.
     */
    fun suggest(cat: String, area: Float, inspItems: List<String>, existing: Collection<String>): List<Pair<String, Int>> {
        val out = LinkedHashMap<String, Int>()
        val ok = (plausible[cat] ?: emptySet()) + decor
        for ((t, n) in essentials(cat, area)) if (t !in existing) out[t] = n
        for (t in inspItems) {
            if (t in existing || t in out || t !in ok) continue
            // un seul couchage, un seul canapé, une seule table principale
            if (t.startsWith("lit") && out.keys.any { it.startsWith("lit") }) continue
            if (t.startsWith("canape") && out.keys.any { it.startsWith("canape") }) continue
            out[t] = if (t == "chaise") 4 else 1
        }
        val max = (area / 2.4f).toInt().coerceIn(2, 9)
        return out.entries.take(max).map { it.key to it.value }
    }

    /** Dimensions conseillées [largeur, profondeur, hauteur], adaptées à la pièce. */
    fun sizeFor(type: String, room: List<Vec2>): FloatArray {
        val t = FurnitureCatalog.byId(type)
        var w = t.w
        var d = t.d
        val b = Bounds.of(room) ?: return floatArrayOf(w, d, t.h)
        val long = max(b.width, b.height)
        val short = min(b.width, b.height)
        when (type) {
            "canape" -> w = w.coerceAtMost(max(1.6f, long * 0.5f))
            "canape_angle" -> { w = w.coerceAtMost(max(2.0f, long * 0.6f)); d = d.coerceAtMost(max(1.4f, short * 0.55f)) }
            "tapis" -> { w = min(2.4f, short * 0.7f).coerceAtLeast(1.2f); d = min(1.7f, short * 0.5f).coerceAtLeast(0.8f) }
            "tapis_rond" -> { w = min(2.0f, short * 0.6f).coerceAtLeast(1.0f); d = w }
            "table" -> w = w.coerceAtMost(max(1.2f, long * 0.45f))
            "armoire", "dressing" -> w = w.coerceAtMost(max(0.8f, long * 0.35f))
            "lit" -> if (short < 2.8f) w = 1.4f
            "bibliotheque", "buffet" -> w = w.coerceAtMost(max(0.6f, long * 0.3f))
            else -> {}
        }
        return floatArrayOf(w, d, t.h)
    }

    // ------------------------------------------------------------------ où

    private class Box(val x: Float, val y: Float, val rot: Float, val w: Float, val d: Float, val type: String) {
        private val r = Geo.rad(rot)
        val c = cos(r)
        val s = sin(r)
        val center get() = Vec2(x, y)
        fun toPlan(lx: Float, ly: Float) = Vec2(x + lx * c - ly * s, y + lx * s + ly * c)
        fun corners(m: Float = 0f) = listOf(toPlan(-w / 2 - m, -d / 2 - m), toPlan(w / 2 + m, -d / 2 - m), toPlan(w / 2 + m, d / 2 + m), toPlan(-w / 2 - m, d / 2 + m))
        val front get() = Vec2(-s, c)
        val right get() = Vec2(c, s)
        fun contains(p: Vec2): Boolean {
            val dx = p.x - x
            val dy = p.y - y
            val lx = dx * c + dy * s
            val ly = -dx * s + dy * c
            return abs(lx) < w / 2 - 0.01f && abs(ly) < d / 2 - 0.01f
        }
    }

    private fun project(poly: List<Vec2>, axis: Vec2): Pair<Float, Float> {
        var lo = Float.MAX_VALUE
        var hi = -Float.MAX_VALUE
        for (p in poly) { val v = p.dot(axis); if (v < lo) lo = v; if (v > hi) hi = v }
        return lo to hi
    }

    /** Deux polygones convexes se chevauchent-ils ? (axes séparateurs) */
    fun overlap(a: List<Vec2>, b: List<Vec2>): Boolean {
        for (poly in listOf(a, b)) for (i in poly.indices) {
            val axis = (poly[(i + 1) % poly.size] - poly[i]).perp()
            if (axis.length() < 1e-6f) continue
            val (a0, a1) = project(a, axis)
            val (b0, b1) = project(b, axis)
            if (a1 <= b0 || b1 <= a0) return false
        }
        return true
    }

    private val noBlock = setOf("tapis", "tapis_rond", "suspension")
    private fun isRug(t: String) = t == "tapis" || t == "tapis_rond"

    private val centerWall = setOf("lit", "canape", "canape_angle", "buffet", "console", "double_vasque", "lavabo", "banc_entree", "coiffeuse", "bureau", "bureau_enfant", "banc", "meuble_tv", "cheminee", "poele")
    private val cornerWall = setOf(
        "armoire", "dressing", "bibliotheque", "vitrine", "commode", "commode_langer", "colonne_sdb", "meuble_chaussures", "porte_manteau",
        "etagere", "coffre", "coffre_jouets", "lit_simple", "lit_enfant", "lit_bebe", "lit_superpose", "bureau_angle", "caisson", "frigo", "tete_lit"
    )
    private val priority = listOf(
        "lit", "lit_simple", "lit_enfant", "lit_bebe", "lit_superpose", "chevet",
        "canape_angle", "canape", "table_basse", "table_basse_ronde", "table", "table_ronde", "chaise", "ilot", "tabouret_bar",
        "bureau", "bureau_angle", "bureau_enfant", "chaise_bureau", "meuble_tv", "armoire", "dressing", "bibliotheque", "buffet", "vitrine", "commode",
        "commode_langer", "console", "double_vasque", "lavabo", "colonne_sdb", "meuble_chaussures", "banc_entree", "porte_manteau",
        "coiffeuse", "etagere", "coffre", "coffre_jouets", "banc", "tapis", "tapis_rond",
        "fauteuil", "pouf", "lampadaire", "lampadaire_arc", "lampe_table",
        "suspension", "miroir_pied", "plante", "grande_plante", "cactus"
    )

    /**
     * Place les meubles [specs] dans la pièce [room] (contour des murs, axes) en tenant compte des murs,
     * portes, fenêtres et des meubles [existing] qui restent en place.
     */
    fun layout(room: List<Vec2>, walls: List<Wall>, openings: List<Opening>, existing: List<Furniture>, specs: List<PieceSpec>): List<Placement> {
        if (room.size < 3) return emptyList()
        val half = (walls.filter { w -> room.any { Geo.distToSegment(it, w.a, w.b) < 0.05f } }.maxOfOrNull { it.thickness } ?: 0.12f) / 2f
        val inner = Geo.offsetPolygon(room, -half)
        val centroid = Geo.centroid(inner).let { if (Geo.pointInPolygon(it, inner)) it else inner.first() }

        // portes : zone de passage côté pièce ; fenêtres : à garder dégagées des meubles hauts
        val doorZones = ArrayList<List<Vec2>>()
        val windowZones = ArrayList<Pair<List<Vec2>, Float>>()
        for (o in openings) {
            val w = walls.firstOrNull { it.id == o.wallId } ?: continue
            val c = w.a + (w.b - w.a) * o.t
            if (room.indices.none { i -> Geo.distToSegment(c, room[i], room[(i + 1) % room.size]) < 0.1f }) continue
            val e = w.dir
            var n = e.perp()
            if (!Geo.pointInPolygon(c + n * (half + 0.15f), inner)) n = n * -1f
            val depth = if (o.type == OpeningType.DOOR) 0.95f else 0.55f
            val extra = if (o.type == OpeningType.DOOR) 0.12f else 0.05f
            val a0 = c + e * (-o.width / 2 - extra)
            val a1 = c + e * (o.width / 2 + extra)
            val zone = listOf(a0 - n * 0.2f, a1 - n * 0.2f, a1 + n * (half + depth), a0 + n * (half + depth))
            if (o.type == OpeningType.DOOR) doorZones.add(zone) else windowZones.add(zone to o.sill)
        }

        val obstacles = ArrayList<List<Vec2>>()
        val anchors = ArrayList<Box>()
        for (f in existing) {
            anchors.add(Box(f.x, f.y, f.rotation, f.w, f.d, f.type))
            if (f.type !in noBlock && f.elevation < 1.2f) obstacles.add(f.corners())
        }

        fun fits(bx: Box, h: Float, blocking: Boolean = true, margin: Float = 0.02f): Boolean {
            val cs = bx.corners()
            for (i in 0..3) {
                if (!Geo.pointInPolygon(cs[i], inner)) return false
                val m = (cs[i] + cs[(i + 1) % 4]) * 0.5f
                if (!Geo.pointInPolygon(m, inner)) return false
            }
            if (inner.any { bx.contains(it) }) return false
            if (!blocking) return true
            val cm = bx.corners(margin)
            for (o in obstacles) if (overlap(cm, o)) return false
            for (z in doorZones) if (overlap(cm, z)) return false
            for ((z, sill) in windowZones) if (h > sill - 0.02f && overlap(cm, z)) return false
            return true
        }

        fun find(vararg types: String): Box? {
            for (t in types) anchors.lastOrNull { it.type == t }?.let { return it }
            return null
        }

        fun rotFacing(n: Vec2) = Geo.deg(atan2(-n.x, n.y))

        /** Contre un mur : mode 0 = centré, 1 = vers un angle, 2 = n'importe où. */
        fun againstWall(sp: PieceSpec, mode: Int): Box? {
            var best: Box? = null
            var bestScore = -Float.MAX_VALUE
            val sofa = if (sp.type == "meuble_tv") find("canape", "canape_angle") else null
            for (i in inner.indices) {
                val a = inner[i]
                val b = inner[(i + 1) % inner.size]
                val len = a.dist(b)
                if (len < sp.w + 0.04f) continue
                val e = (b - a) * (1f / len)
                var n = e.perp()
                val mid = (a + b) * 0.5f
                if (!Geo.pointInPolygon(mid + n * 0.05f, inner)) n = n * -1f
                val rot = rotFacing(n)
                val edgeDoor = doorZones.any { z -> z.any { p -> Geo.distToSegment(p, a, b) < 0.25f } }
                val edgeWindow = windowZones.any { (z, _) -> z.any { p -> Geo.distToSegment(p, a, b) < 0.25f } }
                val positions = ArrayList<Float>()
                var s = sp.w / 2 + 0.02f
                while (s <= len - sp.w / 2 - 0.02f + 1e-4f) { positions.add(s); s += 0.1f }
                positions.add(len / 2)
                for (pos in positions) {
                    val c = a + e * pos + n * (sp.d / 2 + 0.015f)
                    val bx = Box(c.x, c.y, rot, sp.w, sp.d, sp.type)
                    if (!fits(bx, sp.h)) continue
                    var score = when (mode) {
                        0 -> -abs(pos - len / 2) + 0.3f * len
                        1 -> -min(pos - sp.w / 2, len - pos - sp.w / 2) + 0.05f * len
                        else -> -0.5f * abs(pos - len / 2)
                    }
                    if (edgeDoor) score -= 1.5f
                    if (edgeWindow && (sp.type.startsWith("bureau") || sp.type == "coiffeuse")) score += 1.2f
                    if (edgeWindow && sp.type == "lit") score -= 0.4f
                    if (sofa != null) {
                        score += 3f * max(0f, -n.dot(sofa.front))
                        score -= 0.8f * abs((c - sofa.center).dot(sofa.right))
                    }
                    if (score > bestScore) { bestScore = score; best = bx }
                }
            }
            return best
        }

        fun freeSpot(sp: PieceSpec, margin: Float = 0.02f): Box? {
            val b = Bounds.of(inner) ?: return null
            val cands = ArrayList<Vec2>()
            var y = b.minY + 0.1f
            while (y < b.maxY) { var x = b.minX + 0.1f; while (x < b.maxX) { cands.add(Vec2(x, y)); x += 0.15f }; y += 0.15f }
            cands.sortBy { it.dist(centroid) }
            val edgeAngle = run {
                var bi = 0; var bl = 0f
                for (i in inner.indices) { val l = inner[i].dist(inner[(i + 1) % inner.size]); if (l > bl) { bl = l; bi = i } }
                val d = inner[(bi + 1) % inner.size] - inner[bi]
                Geo.deg(atan2(d.y, d.x))
            }
            for (p in cands) for (r in floatArrayOf(edgeAngle, edgeAngle + 90f)) {
                val bx = Box(p.x, p.y, r, sp.w, sp.d, sp.type)
                if (fits(bx, sp.h, true, margin)) return bx
            }
            return null
        }

        fun corner(sp: PieceSpec): Box? {
            val list = ArrayList<Box>()
            for (i in inner.indices) {
                val v = inner[i]
                val a = (inner[(i - 1 + inner.size) % inner.size] - v).normalized()
                val b = (inner[(i + 1) % inner.size] - v).normalized()
                if (!Geo.pointInPolygon(v + (a + b).normalized() * 0.1f, inner)) continue // angle rentrant
                // dos contre le mur (v → précédent), un côté contre l'autre mur
                list.add(Box(0f, 0f, 0f, 0f, 0f, sp.type).let {
                    val c = v + a * (sp.w / 2 + 0.03f) + b * (sp.d / 2 + 0.03f)
                    Box(c.x, c.y, rotFacing(b), sp.w, sp.d, sp.type)
                })
                val c2 = v + b * (sp.w / 2 + 0.03f) + a * (sp.d / 2 + 0.03f)
                list.add(Box(c2.x, c2.y, rotFacing(a), sp.w, sp.d, sp.type))
            }
            return list.filter { fits(it, sp.h) }.maxByOrNull { bx -> (doorZones.minOfOrNull { z -> z.minOf { it.dist(bx.center) } } ?: 10f) + bx.center.dist(centroid) * 0.1f }
        }

        fun tryBox(sp: PieceSpec, c: Vec2, rot: Float, blocking: Boolean = true): Box? {
            val bx = Box(c.x, c.y, rot, sp.w, sp.d, sp.type)
            return if (fits(bx, sp.h, blocking)) bx else null
        }

        val out = ArrayList<Placement>()
        fun register(sp: PieceSpec, bx: Box?): Box? {
            if (bx == null) return null
            anchors.add(bx)
            if (sp.type !in noBlock) obstacles.add(bx.corners())
            return bx
        }
        val order = specs.indices.sortedBy { i -> priority.indexOf(specs[i].type).let { if (it < 0) 999 else it } }
        for (si in order) {
            val sp = specs[si]
            val boxes = ArrayList<Box?>()
            when (sp.type) {
                "chaise", "tabouret_bar" -> {
                    val table = find("table", "table_ronde", "ilot", "table_jardin")
                    if (table == null) {
                        repeat(sp.count) { boxes.add(againstWall(sp, 2) ?: freeSpot(sp)) }
                    } else if (table.type == "table_ronde") {
                        val r = max(table.w, table.d) / 2f + sp.d / 2f - 0.05f
                        for (k in 0 until sp.count) {
                            val ang = Math.toRadians((table.rot + 90f + k * 360f / sp.count).toDouble())
                            val dir = Vec2(cos(ang).toFloat(), sin(ang).toFloat())
                            val c = table.center + dir * r
                            boxes.add(tryBox(sp, c, Geo.deg(atan2(dir.x, -dir.y)), false))
                        }
                    } else {
                        val long = table.w >= table.d
                        val along = if (long) table.w else table.d
                        val front = (sp.count + 1) / 2
                        val back = sp.count - front
                        for ((side, k) in listOf(1 to front, -1 to back)) {
                            if (k == 0) continue
                            val step = min(0.65f, along / k)
                            for (j in 0 until k) {
                                val off = (j - (k - 1) / 2f) * step
                                val across = (if (long) table.d else table.w) / 2f + sp.d / 2f - 0.08f
                                val c = if (long) table.toPlan(off, side * across) else table.toPlan(side * across, off)
                                val face = if (long) (if (side > 0) table.rot + 180f else table.rot) else (if (side > 0) table.rot + 90f else table.rot - 90f)
                                boxes.add(tryBox(sp, c, face, false))
                            }
                        }
                    }
                }
                else -> for (k in 0 until sp.count) {
                    val bx: Box? = when (sp.type) {
                        "table_basse", "table_basse_ronde", "pouf" -> {
                            val sofa = find("canape", "canape_angle", "salon_jardin")
                            val tb = if (sp.type == "pouf") find("table_basse", "table_basse_ronde") else null
                            when {
                                tb != null -> tryBox(sp, tb.center + tb.right * (tb.w / 2 + sp.w / 2 + 0.3f), tb.rot) ?: tryBox(sp, tb.center - tb.right * (tb.w / 2 + sp.w / 2 + 0.3f), tb.rot)
                                sofa != null -> tryBox(sp, sofa.center + sofa.front * (sofa.d / 2 + 0.42f + sp.d / 2), sofa.rot)
                                else -> null
                            } ?: freeSpot(sp)
                        }
                        "tapis", "tapis_rond" -> {
                            val bed = find("lit", "lit_simple", "lit_enfant")
                            val table = find("table", "table_ronde")
                            val tb = find("table_basse", "table_basse_ronde")
                            val sofa = find("canape", "canape_angle")
                            val (c, rot) = when {
                                bed != null -> (bed.center + bed.front * (bed.d * 0.22f)) to bed.rot
                                table != null -> table.center to table.rot
                                tb != null && sofa != null -> ((tb.center + (sofa.center + sofa.front * (sofa.d / 2))) * 0.5f) to sofa.rot
                                tb != null -> tb.center to tb.rot
                                sofa != null -> (sofa.center + sofa.front * (sofa.d / 2 + 0.3f)) to sofa.rot
                                else -> centroid to 0f
                            }
                            var w = sp.w
                            var d = sp.d
                            if (bed != null && sp.type == "tapis") { w = max(w, bed.w + 0.7f); d = min(max(d, bed.d * 0.6f), 2.4f) }
                            if (table != null && bed == null && sp.type == "tapis") { w = table.w + 1.2f; d = table.d + 1.2f }
                            var found: Box? = null
                            repeat(8) {
                                if (found == null) {
                                    val bx = Box(c.x, c.y, rot, w, d, sp.type)
                                    if (fits(bx, 0f, false)) found = bx else { w *= 0.88f; d *= 0.88f }
                                }
                            }
                            found
                        }
                        "fauteuil" -> run {
                            val sofa = find("canape", "canape_angle")
                            val tb = find("table_basse", "table_basse_ronde")
                            if (sofa != null) {
                                val base = tb?.center ?: (sofa.center + sofa.front * (sofa.d / 2 + 0.6f))
                                val half0 = (tb?.w ?: 0.6f) / 2f
                                var b: Box? = null
                                for (side in intArrayOf(1, -1)) {
                                    if (b != null) break
                                    b = tryBox(sp, base + sofa.right * (side * (half0 + 0.45f + sp.w / 2)), sofa.rot + 90f * side)
                                }
                                b
                            } else null
                        } ?: corner(sp) ?: againstWall(sp, 1)
                        "chevet" -> {
                            val bed = find("lit", "lit_simple", "lit_enfant")
                            if (bed != null) {
                                val sides = if (k % 2 == 0) intArrayOf(-1, 1) else intArrayOf(1, -1)
                                var b: Box? = null
                                for (side in sides) {
                                    if (b != null) break
                                    b = tryBox(sp, bed.toPlan(side * (bed.w / 2 + sp.w / 2 + 0.03f), -bed.d / 2 + sp.d / 2 + 0.01f), bed.rot)
                                }
                                b
                            } else againstWall(sp, 1)
                        }
                        "chaise_bureau" -> find("bureau", "bureau_angle", "bureau_enfant", "coiffeuse")?.let { desk ->
                            tryBox(sp, desk.toPlan(0f, desk.d / 2 + sp.d / 2 - 0.12f), desk.rot + 180f, false)
                        } ?: freeSpot(sp)
                        "lampadaire", "lampadaire_arc" -> {
                            val sofa = find("canape", "canape_angle", "lit")
                            var b: Box? = null
                            if (sofa != null) for (side in intArrayOf(1, -1)) {
                                if (b != null) break
                                b = tryBox(sp, sofa.toPlan(side * (sofa.w / 2 + sp.w / 2 + 0.08f), -sofa.d / 2 + sp.d / 2 + 0.05f), sofa.rot)
                            }
                            b ?: corner(sp)
                        }
                        "suspension" -> {
                            val t = find("table", "table_ronde", "table_basse", "lit")
                            val c = t?.center ?: centroid
                            Box(c.x, c.y, t?.rot ?: 0f, sp.w, sp.d, sp.type)
                        }
                        "plante", "grande_plante", "cactus", "miroir_pied", "lampe_table" -> corner(sp)
                        "table", "table_ronde" -> freeSpot(sp, 0.65f) ?: freeSpot(sp, 0.3f) ?: freeSpot(sp)
                        in centerWall -> againstWall(sp, 0)
                        in cornerWall -> againstWall(sp, 1)
                        else -> againstWall(sp, 2)
                    } ?: againstWall(sp, 2) ?: freeSpot(sp)
                    boxes.add(register(sp, bx))
                }
            }
            if (sp.type == "chaise" || sp.type == "tabouret_bar") for (bx in boxes) register(sp, bx)
            for ((k, bx) in boxes.withIndex()) {
                if (bx == null) continue
                out.add(Placement(si, k, bx.x, bx.y, Geo.normDeg(bx.rot), bx.w, bx.d))
            }
        }
        return out
    }

    /** Meubles d'un niveau dont le centre est dans la pièce. */
    fun furnitureIn(room: List<Vec2>, list: List<Furniture>): List<Furniture> = list.filter { Geo.pointInPolygon(it.center, room) }

    /** Nombre de places conseillé autour d'une table. */
    fun seats(tableW: Float): Int = (2 * ceil((tableW / 0.6f).toDouble()).toInt()).coerceIn(2, 8)
}
