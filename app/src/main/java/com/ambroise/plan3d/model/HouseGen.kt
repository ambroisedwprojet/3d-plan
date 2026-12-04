package com.ambroise.plan3d.model

import com.ambroise.plan3d.editor.EditorState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Pièce rectangulaire d'un plan généré (repère : x le long de la maison, y de la rue (0) vers le jardin). */
class GenRoom(val name: String, val kind: String, val level: Int, var x0: Float, var y0: Float, var x1: Float, var y1: Float) {
    val w: Float get() = x1 - x0
    val d: Float get() = y1 - y0
    val area: Float get() = w * d
    val center: Vec2 get() = Vec2((x0 + x1) / 2f, (y0 + y1) / 2f)
    fun inside(p: Vec2, m: Float = 0.01f) = p.x > x0 + m && p.x < x1 - m && p.y > y0 + m && p.y < y1 - m
}

/** Ouverture d'un plan généré : centre, orientation du mur (true = mur parallèle à x). */
class GenOpening(val level: Int, val p: Vec2, val alongX: Boolean, val type: OpeningType, val width: Float, val height: Float, val sill: Float, val a: GenRoom?, val b: GenRoom?)

/** Une variante de maison générée, prête à devenir un projet. */
class HouseVariant(val id: String, val title: String, val description: String, val project: Project, val score: Int, val notes: List<String>, val area: Float, val rooms: List<GenRoom>)

/**
 * Générateur de maisons : à partir d'un programme (chambres, surface, cuisine, home cinéma, extérieur…),
 * dessine trois variantes de plan (pièces rectangulaires, couloir, portes, fenêtres orientées), les meuble,
 * installe le home cinéma et aménage le terrain.
 */
object HouseGen {

    private const val DN = 3.3f     // bande côté rue (pièces d'eau, entrée)
    private const val C = 1.1f      // couloir
    private const val DS = 3.8f     // bande côté jardin (chambres)
    private const val H = 2.5f

    /**
     * Escalier choisi : type (droit, suspendu, quart tournant, hélicoïdal) et emplacement (entrée, séjour, couloir).
     * Dans un hall côté rue, il monte de la façade vers le couloir ; dans le séjour, il longe le pignon et monte vers le couloir.
     * À l'étage, un palier ouvert sur le couloir recouvre la trémie.
     */
    private class StairSpec(val type: String, val place: String) {
        val catalog = when (type) { "quart" -> "escalier_quart"; "helico" -> "escalier_helico"; "suspendu" -> "escalier_suspendu"; else -> "escalier_droit" }
        /** Largeur du hall (escalier + passage). */
        val hallW = when (type) { "quart" -> 3.1f; "helico" -> 2.8f; else -> 2.2f }
        val inLiving get() = place == "sejour"

        /** Escalier dans un hall côté rue [hx0, hx1] × [0, dn], contre le mur du fond (côté [atStart] = mur de gauche). */
        fun inStreetHall(level: Int, hx0: Float, hx1: Float, atStart: Boolean, dn: Float): GenRoom {
            val (w, y0, y1) = when (type) {
                "quart" -> Triple(1.9f, dn - 2.6f, dn)
                "helico" -> Triple(1.6f, dn - 0.45f - 1.6f, dn - 0.45f)
                else -> Triple(0.9f, 0.12f, dn)
            }
            val m = if (type == "helico") 0.2f else 0.12f
            val x0 = if (atStart) hx0 + m else hx1 - m - w
            return GenRoom("Escalier", "escalier", level, x0, y0, x0 + w, y1)
        }

        /** Escalier dans le séjour, contre le pignon x = [x0], côté jardin à partir de y = [y0] (bord du couloir). */
        fun inLivingRoom(level: Int, x0: Float, y0: Float): GenRoom = when (type) {
            "quart" -> GenRoom("Escalier", "escalier", level, x0 + 0.13f, y0, x0 + 2.03f, y0 + 2.6f)
            "helico" -> GenRoom("Escalier", "escalier", level, x0 + 0.2f, y0 + 0.35f, x0 + 1.8f, y0 + 1.95f)
            else -> GenRoom("Escalier", "escalier", level, x0 + 0.13f, y0, x0 + 1.03f, y0 + 3.2f)
        }

        /** Orientation du meuble : dans le séjour il monte vers -y, dans un hall côté rue vers +y. */
        fun rotation(): Float = if (type == "helico" || inLiving) 0f else 180f

        fun label(): String = HousePrompt.stairTypes.firstOrNull { it.first == type }?.second.orEmpty() + " " +
            (HousePrompt.stairPlaces.firstOrNull { it.first == place }?.second?.lowercase(Locale.FRANCE) ?: "")
    }

    private fun stairOf(prog: HouseProgram) = StairSpec(prog.stairType, prog.stairPlace)

    // ================================================================== besoins

    private class Cell(val name: String, val kind: String, val area: Float, val minW: Float, val flex: Float, val sub: Cell? = null, val subDepth: Float = 0f)

    private class Need(val prog: HouseProgram) {
        var day = 0f; var kitchen = 0f; var dining = 0f; var entry = 6f
        var suite = 0f; var shower = 0f; var dressing = 0f
        val bedrooms = ArrayList<Float>(); val baths = ArrayList<Float>()
        var wc = 0; val offices = ArrayList<Float>(); var laundry = 0f; var play = 0f; var pantry = 0f
        var cinemaW = 0f; var cinemaD = 0f
        var garageW = 0f
    }

    private fun need(p: HouseProgram, scale: Float = 1f): Need {
        val n = Need(p)
        val beds = p.bedrooms.coerceIn(0, 8)
        val hasSuite = p.suite && beds > 0
        n.day = if (p.openKitchen) 38f + 3f * beds else 24f + 2f * beds
        if (!p.openKitchen) { n.kitchen = 11f; n.dining = 10f + beds }
        if (hasSuite) { n.suite = 14f; n.shower = 5f; n.dressing = 4f }
        repeat(beds - if (hasSuite) 1 else 0) { n.bedrooms.add(11f) }
        repeat(p.bathrooms.coerceIn(0, 4).let { if (it == 0 && beds > 0 && (!hasSuite || p.kidsBathroom)) 1 else it }) { n.baths.add(6f) }
        n.wc = p.wc.coerceIn(0, 3)
        repeat(p.offices.coerceIn(0, 4)) { n.offices.add(9f) }
        if (p.laundry) n.laundry = 5f
        if (p.pantry) n.pantry = 4f
        if (p.entryHall) n.entry = 9f
        if (p.playroom) n.play = 12f
        if (p.cinema && !p.cinemaInLiving) {
            val rows = when { p.cinemaSeats <= 5 -> 1; p.cinemaSeats <= 10 -> 2; else -> 3 }
            n.cinemaW = when { p.cinemaSeats <= 3 -> 3.4f; p.cinemaSeats <= 5 -> 3.8f; else -> 4.2f }
            n.cinemaD = when (rows) { 1 -> 5.0f; 2 -> 6.6f; else -> 8.4f }
        }
        if (p.garage) n.garageW = if (p.doubleGarage) 6.0f else 3.3f
        // surface visée : séjour, chambres, bureau et salle à manger suivent l'échelle (trouvée par essais)
        n.day = (n.day * scale).coerceIn(22f, 95f)
        n.suite = if (n.suite > 0f) (n.suite * scale).coerceIn(11f, 26f) else 0f
        for (i in n.offices.indices) n.offices[i] = (n.offices[i] * scale).coerceIn(7f, 16f)
        n.dining = if (n.dining > 0f) (n.dining * scale).coerceIn(8f, 22f) else 0f
        for (i in n.bedrooms.indices) n.bedrooms[i] = (n.bedrooms[i] * scale).coerceIn(9f, 18f)
        return n
    }

    // ================================================================== mise en plan

    /** Segment de maison le long de x : soit une pièce sur toute la profondeur, soit deux bandes et un couloir. */
    private class Seg(val street: List<Cell>, val garden: List<Cell>, val full: Cell? = null, val corridor: String = "Couloir", val stairs: Boolean = false, val flex: Float = 1f)

    /** [anchor] = abscisse du hall d'escalier (ou de l'escalier du séjour) : sert à poser l'étage au-dessus. */
    private class Built(val rooms: ArrayList<GenRoom>, var length: Float, var stairs: GenRoom? = null, var hall: GenRoom? = null, var anchor: Float? = null)

    /** Hall d'escalier d'un segment à ce niveau : largeur et bande (true = côté rue). */
    private fun hallOf(s: Seg, level: Int, sp: StairSpec?): Pair<Float, Boolean> {
        if (sp == null || !s.stairs || s.street.isEmpty() || s.garden.isEmpty()) return 0f to true
        if (level == 0 && sp.inLiving) return 0f to true
        return sp.hallW to !(level > 0 && sp.inLiving)
    }

    private fun naturalWidth(s: Seg, D: Float, dn: Float, ds: Float, level: Int, sp: StairSpec?): Float {
        if (s.full != null) return max(s.full.minW, s.full.area / D)
        val (hw, street) = hallOf(s, level, sp)
        val entryHall = hw > 0f && street && level == 0 && sp?.place == "entree"
        val ws = s.street.filter { !(entryHall && it.kind == "entree") }.sumOf { max(it.minW, it.area / dn).toDouble() }.toFloat()
        val wg = s.garden.sumOf { max(it.minW, it.area / ds).toDouble() }.toFloat()
        return max(ws + (if (street) hw else 0f), wg + (if (street) 0f else hw))
    }

    private fun fill(cells: List<Cell>, length: Float, depth: Float): List<Float> {
        if (cells.isEmpty()) return emptyList()
        val w = cells.map { max(it.minW, it.area / depth) }.toMutableList()
        val extra = length - w.sum()
        val fx = cells.sumOf { it.flex.toDouble() }.toFloat()
        if (extra > 0f) for (i in w.indices) w[i] += extra * (if (fx > 0f) cells[i].flex / fx else 1f / w.size)
        else {
            val k = length / w.sum()
            for (i in w.indices) w[i] *= k
        }
        return w
    }

    /** Pose les segments d'un niveau de x = 0 à x = longueur ; [target] = longueur imposée (étages alignés). */
    private fun layout(level: Int, segs: List<Seg>, D: Float, dn: Float, ds: Float, target: Float = 0f, hallStart: Boolean = false, sp: StairSpec? = null): Built {
        val nat = segs.map { naturalWidth(it, D, dn, ds, level, sp) }
        val widths = nat.toMutableList()
        val total = nat.sum()
        if (target > total + 0.05f) {
            val fx = segs.sumOf { it.flex.toDouble() }.toFloat()
            for (i in widths.indices) widths[i] += (target - total) * segs[i].flex / max(0.01f, fx)
        }
        val rooms = ArrayList<GenRoom>()
        var x = 0f
        var stairs: GenRoom? = null
        var hall: GenRoom? = null
        var anchor: Float? = null
        for ((i, s) in segs.withIndex()) {
            val L = widths[i]
            // escalier dans le séjour : contre le pignon du premier segment de séjour
            val living = level == 0 && sp != null && sp.inLiving && stairs == null &&
                (s.full?.kind == "sejour" || s.garden.any { it.kind == "sejour" })
            if (living && sp != null) { stairs = sp.inLivingRoom(level, x, dn + C); anchor = x }
            if (s.full != null) {
                rooms.add(GenRoom(s.full.name, s.full.kind, level, x, 0f, x + L, D))
            } else {
                val streetDepth = if (s.garden.isEmpty()) D else dn
                val gardenStart = if (s.street.isEmpty()) 0f else dn + C
                // hall d'escalier ouvert sur le couloir (côté rue, ou côté jardin à l'étage quand l'escalier est dans le séjour)
                val (hallW, hallStreet) = hallOf(s, level, sp)
                val streetHall = if (hallStreet) hallW else 0f
                val gardenHall = if (hallStreet) 0f else hallW
                // au rez-de-chaussée, le hall d'escalier peut être l'entrée
                val hallEntry = if (hallW > 0f && level == 0 && sp?.place == "entree") s.street.firstOrNull { it.kind == "entree" } else null
                val streetCells = if (hallEntry != null) s.street.filter { it !== hallEntry } else s.street
                var cx = if (hallStart) x + streetHall else x
                for ((c, w) in streetCells.zip(fill(streetCells, L - streetHall, streetDepth))) {
                    if (c.sub != null) {
                        rooms.add(GenRoom(c.sub.name, c.sub.kind, level, cx, 0f, cx + w, streetDepth - c.subDepth))
                        rooms.add(GenRoom(c.name, c.kind, level, cx, streetDepth - c.subDepth, cx + w, streetDepth))
                    } else rooms.add(GenRoom(c.name, c.kind, level, cx, 0f, cx + w, streetDepth))
                    cx += w
                }
                cx = if (hallStart) x + gardenHall else x
                for ((c, w) in s.garden.zip(fill(s.garden, L - gardenHall, D - gardenStart))) {
                    rooms.add(GenRoom(c.name, c.kind, level, cx, gardenStart, cx + w, D))
                    cx += w
                }
                if (s.street.isNotEmpty() && s.garden.isNotEmpty()) {
                    val kind = if (s.corridor == "Dégagement") "degagement" else if (s.corridor == "Palier") "palier" else "couloir"
                    val corr = GenRoom(s.corridor, kind, level, x, dn, x + L, dn + C)
                    rooms.add(corr)
                    if (hallW > 0f && sp != null) {
                        val hx0 = if (hallStart) x else x + L - hallW
                        val (hy0, hy1) = if (hallStreet) 0f to dn else (dn + C) to D
                        val h = if (hallEntry != null) GenRoom(hallEntry.name, hallEntry.kind, level, hx0, hy0, hx0 + hallW, hy1)
                            else GenRoom(s.corridor, kind, level, hx0, hy0, hx0 + hallW, hy1)
                        rooms.add(h)
                        hall = h
                        anchor = hx0
                        // escalier contre le mur du fond du hall : départ côté façade, arrivée sur le couloir (palier à l'étage)
                        stairs = if (hallStreet) sp.inStreetHall(level, hx0, hx0 + hallW, hallStart, dn) else sp.inLivingRoom(level, hx0, dn + C)
                    }
                }
            }
            x += L
        }
        // couloirs voisins dans la même bande : un seul couloir
        var merged = true
        while (merged) {
            merged = false
            loop@ for (a in rooms) for (b in rooms) {
                if (a === b || a.kind != b.kind || a.kind !in setOf("couloir", "palier")) continue
                if (abs(a.x1 - b.x0) < 0.02f && abs(a.y0 - b.y0) < 0.02f && abs(a.y1 - b.y1) < 0.02f) {
                    a.x1 = b.x1; rooms.remove(b); merged = true; break@loop
                }
            }
        }
        return Built(rooms, x, stairs, hall, anchor)
    }

    // ================================================================== variantes

    private fun bedroomCells(n: Need, from: Int = 0): List<Cell> = n.bedrooms.drop(from).mapIndexed { i, a -> Cell("Chambre ${i + from + 1}", "chambre", a, 2.8f, 1f) }

    private fun streetCells(n: Need, withEntry: Boolean, wcs: Int, baths: List<Float>, office: Boolean, laundry: Boolean): List<Cell> {
        val out = ArrayList<Cell>()
        if (withEntry) out.add(Cell("Entrée", "entree", n.entry, 1.8f, 0.6f))
        repeat(wcs) { out.add(Cell("WC", "wc", 1.0f * DN, 1.0f, 0f, Cell("Placard", "placard", 0f, 0f, 0f), 1.6f)) }
        for ((i, a) in baths.withIndex()) out.add(Cell(if (baths.size > 1) "Salle de bain ${i + 1}" else "Salle de bain", "sdb", a, 1.9f, 0.3f))
        if (withEntry && n.pantry > 0f) out.add(Cell("Cellier", "cellier", n.pantry, 1.4f, 0.8f))
        if (laundry && n.laundry > 0f) out.add(Cell("Buanderie", "buanderie", n.laundry, 1.6f, 0.8f))
        if (office) out.addAll(officeCells(n))
        return out
    }

    /** Un ou plusieurs bureaux (« Bureau 1 », « Bureau 2 »…). */
    private fun officeCells(n: Need): List<Cell> =
        n.offices.mapIndexed { i, a -> Cell(if (n.offices.size > 1) "Bureau ${i + 1}" else "Bureau", "bureau", a, 2.6f, 1f) }

    private fun suiteSeg(n: Need, viaDegagement: Boolean, upstairs: Boolean = false): Seg? {
        if (n.suite <= 0f) return null
        val street = listOf(Cell("Salle de douche", "douche", n.shower, 1.9f, 0.5f), Cell("Dressing", "dressing", n.dressing, 1.5f, 0.5f))
        return Seg(street, listOf(Cell("Suite parentale", "suite", n.suite, 3.3f, 1f)), corridor = if (viaDegagement) "Dégagement" else if (upstairs) "Palier" else "Couloir")
    }

    /** Équilibre les deux bandes en déplaçant bureau, salle de jeux (et chambres si permis) vers la bande la plus courte. */
    private fun balance(street: List<Cell>, garden: List<Cell>, movable: Set<String>, extraStreet: Float = 0f): Pair<List<Cell>, List<Cell>> {
        val st = street.toMutableList(); val ga = garden.toMutableList()
        fun w(c: Cell, d: Float) = max(c.minW, c.area / d)
        fun len(l: List<Cell>, d: Float) = l.sumOf { w(it, d).toDouble() }.toFloat()
        repeat(8) {
            val ls = len(st, DN) + extraStreet; val lg = len(ga, DS)
            val diff = abs(ls - lg)
            val streetLonger = ls > lg
            val from = if (streetLonger) st else ga
            val to = if (streetLonger) ga else st
            val dFrom = if (streetLonger) DN else DS
            val dTo = if (streetLonger) DS else DN
            val c = from.filter { it.kind in movable }.minByOrNull { abs(diff - w(it, dFrom) - w(it, dTo)) } ?: return st to ga
            if (abs(diff - w(c, dFrom) - w(c, dTo)) >= diff) return st to ga
            from.remove(c); to.add(c)
        }
        return st to ga
    }

    /** Pièces côté jardin à côté de l'entrée, au rez-de-chaussée d'une maison à étage. */
    private fun groundExtra(n: Need): List<Cell> = when {
        n.offices.isNotEmpty() -> officeCells(n)
        n.play > 0f -> listOf(Cell("Salle de jeux", "jeux", n.play, 2.8f, 1f))
        else -> listOf(Cell("Bureau", "bureau", 9f, 2.6f, 1f))
    }

    private fun daySeg(n: Need): Seg =
        if (n.kitchen > 0f) Seg(listOf(Cell("Cuisine", "cuisine", n.kitchen, 2.6f, 0.5f), Cell("Salle à manger", "repas", n.dining, 2.8f, 1f)), listOf(Cell("Séjour", "sejour", n.day, 4.0f, 1.5f)), corridor = "Couloir", flex = 2f)
        else Seg(emptyList(), emptyList(), full = Cell("Séjour cuisine", "sejour", n.day, 4.6f, 1.5f), flex = 2f)

    /** Les trois variantes de mise en plan (rez-de-chaussée et éventuel étage). */
    private fun variants(n: Need, p: HouseProgram): List<Triple<String, String, List<List<Seg>>>> {
        // largeur du hall d'escalier de l'étage, à compter côté rue (ou côté jardin quand l'escalier est dans le séjour)
        val hallExtra = stairOf(p).let { if (it.inLiving) -it.hallW else it.hallW }
        val out = ArrayList<Triple<String, String, List<List<Seg>>>>()
        val playCell = if (n.play > 0f) listOf(Cell("Salle de jeux", "jeux", n.play, 3.0f, 1f)) else emptyList()
        // à étage, la salle de jeux est au rez-de-chaussée quand il n'y a pas de bureau à y mettre
        val upPlay = if (n.offices.isEmpty() && n.play > 0f) emptyList() else playCell
        if (p.levels <= 1) {
            // 1. linéaire : jour | nuit | suite
            run {
                val segs = ArrayList<Seg>()
                segs.add(daySeg(n))
                val (st, ga) = balance(streetCells(n, true, max(1, n.wc).coerceAtMost(1), n.baths, true, true), bedroomCells(n) + playCell, setOf("bureau", "jeux"))
                segs.add(Seg(st, ga))
                suiteSeg(n, false)?.let { segs.add(it) }
                out.add(Triple("lineaire", "Plain-pied linéaire|La pièce de vie d'un côté, les chambres en enfilade côté jardin, la suite au bout.", listOf(segs)))
            }
            // 2. deux ailes : suite | jour | enfants
            run {
                val segs = ArrayList<Seg>()
                suiteSeg(n, true)?.let { segs.add(it) }
                segs.add(daySeg(n))
                val (st, ga) = balance(streetCells(n, true, max(1, n.wc).coerceAtMost(2), n.baths, true, true), bedroomCells(n) + playCell, setOf("bureau", "jeux"))
                segs.add(Seg(st, ga))
                out.add(Triple("ailes", "Deux ailes|Les parents d'un côté du séjour, les enfants de l'autre : plus d'intimité.", listOf(segs)))
            }
            // 3. compacte : chambres des deux côtés du couloir
            run {
                val segs = ArrayList<Seg>()
                segs.add(daySeg(n))
                val beds = bedroomCells(n)
                val half = beds.size / 2
                val (st, ga) = balance(streetCells(n, true, max(1, n.wc).coerceAtMost(1), n.baths, false, true) + beds.take(half),
                    beds.drop(half) + playCell + officeCells(n), setOf("bureau", "jeux"))
                segs.add(Seg(st, ga))
                suiteSeg(n, false)?.let { segs.add(it) }
                out.add(Triple("compacte", "Compacte|Des chambres des deux côtés du couloir : maison plus courte, moins de façade à chauffer.", listOf(segs)))
            }
        } else {
            // 1. étage classique : jour en bas, nuit en haut
            run {
                val l0 = listOf(daySeg(n), Seg(streetCells(n, true, 1, emptyList(), false, true), groundExtra(n), stairs = true))
                val up = ArrayList<Seg>()
                val (st, ga) = balance(n.baths.mapIndexed { i, a -> Cell(if (n.baths.size > 1) "Salle de bain ${i + 1}" else "Salle de bain", "sdb", a, 1.9f, 0.3f) } +
                    (if (n.wc > 1) listOf(Cell("WC", "wc", DN, 1.0f, 0f, Cell("Placard", "placard", 0f, 0f, 0f), 1.6f)) else emptyList()) +
                    listOf(Cell("Rangement", "placard", 3f, 1.2f, 1.5f)), bedroomCells(n) + upPlay, setOf("jeux", "chambre"), hallExtra)
                up.add(Seg(st, ga, corridor = "Palier", stairs = true))
                suiteSeg(n, false, true)?.let { up.add(0, it) }
                out.add(Triple("etage", "À étage|Pièces de vie au rez-de-chaussée, toutes les chambres à l'étage.", listOf(l0, up)))
            }
            // 2. suite au rez-de-chaussée
            run {
                val l0 = ArrayList<Seg>()
                l0.add(daySeg(n))
                l0.add(Seg(streetCells(n, true, 1, emptyList(), false, true), listOf(Cell("Chambre d'amis", "chambre", 10f, 2.8f, 1f)), stairs = true))
                suiteSeg(n, false)?.let { l0.add(it) }
                val (st, ga) = balance(n.baths.mapIndexed { i, a -> Cell(if (n.baths.size > 1) "Salle de bain ${i + 1}" else "Salle de bain", "sdb", a, 1.9f, 0.3f) } +
                    listOf(Cell("Rangement", "placard", 3f, 1.2f, 1.5f)) + officeCells(n),
                    bedroomCells(n).let { if (it.size > 1) it.dropLast(1) else it } + playCell, setOf("bureau", "jeux", "chambre"), hallExtra)
                val up = listOf(Seg(st, ga, corridor = "Palier", stairs = true))
                out.add(Triple("suite_rdc", "Suite au rez-de-chaussée|La suite parentale de plain-pied avec le séjour, les enfants à l'étage.", listOf(l0, up)))
            }
            // 3. compacte à étage
            run {
                val l0 = listOf(daySeg(n), Seg(streetCells(n, true, 1, emptyList(), false, true), groundExtra(n), stairs = true))
                val up = ArrayList<Seg>()
                val (st, ga) = balance(n.baths.mapIndexed { i, a -> Cell(if (n.baths.size > 1) "Salle de bain ${i + 1}" else "Salle de bain", "sdb", a, 1.9f, 0.3f) },
                    bedroomCells(n) + upPlay, setOf("chambre", "jeux"), hallExtra)
                up.add(Seg(st, ga, corridor = "Palier", stairs = true))
                suiteSeg(n, false, true)?.let { up.add(0, it) }
                out.add(Triple("compacte_etage", "Compacte à étage|Chambres des deux côtés du palier : la plus petite emprise au sol.", listOf(l0, up)))
            }
        }
        return out
    }

    // ================================================================== portes et fenêtres

    private fun shared(a: GenRoom, b: GenRoom): Triple<Boolean, Float, Pair<Float, Float>>? {
        val e = 0.02f
        if (abs(a.x1 - b.x0) < e || abs(b.x1 - a.x0) < e) {
            val x = if (abs(a.x1 - b.x0) < e) a.x1 else a.x0
            val lo = max(a.y0, b.y0); val hi = min(a.y1, b.y1)
            if (hi - lo > 0.05f) return Triple(false, x, lo to hi)
        }
        if (abs(a.y1 - b.y0) < e || abs(b.y1 - a.y0) < e) {
            val y = if (abs(a.y1 - b.y0) < e) a.y1 else a.y0
            val lo = max(a.x0, b.x0); val hi = min(a.x1, b.x1)
            if (hi - lo > 0.05f) return Triple(true, y, lo to hi)
        }
        return null
    }

    private val access = mapOf(
        "chambre" to listOf("couloir", "palier", "degagement", "entree", "sejour"),
        "bureau" to listOf("couloir", "entree", "palier", "sejour", "degagement"),
        "jeux" to listOf("couloir", "palier", "sejour", "entree"),
        "sdb" to listOf("couloir", "palier", "degagement", "entree"),
        "wc" to listOf("couloir", "entree", "palier", "degagement"),
        "buanderie" to listOf("couloir", "entree", "cuisine", "sejour"),
        "cellier" to listOf("cuisine", "sejour", "entree", "couloir"),
        "placard" to listOf("entree", "couloir", "palier", "buanderie", "chambre"),
        "douche" to listOf("suite", "couloir", "degagement"),
        "dressing" to listOf("suite", "couloir", "degagement"),
        "suite" to listOf("couloir", "degagement", "palier", "sejour"),
        "cuisine" to listOf("sejour", "entree", "couloir"),
        "cinema" to listOf("sejour", "entree", "couloir"),
        "garage" to listOf("buanderie", "entree", "placard", "cuisine", "couloir"),
        "degagement" to listOf("sejour", "couloir"),
        "couloir" to listOf("sejour", "entree"),
        "entree" to listOf("sejour"),
        "palier" to emptyList()
    )

    private fun doors(rooms: List<GenRoom>, stairs: List<GenRoom>, open: List<Pair<GenRoom, GenRoom>> = emptyList()): List<GenOpening> {
        val out = ArrayList<GenOpening>()
        val links = HashMap<GenRoom, MutableSet<GenRoom>>()
        fun link(a: GenRoom, b: GenRoom) { links.getOrPut(a) { HashSet() }.add(b); links.getOrPut(b) { HashSet() }.add(a) }
        // passages sans porte (hall d'escalier ouvert sur le couloir)
        for ((a, b) in open) link(a, b)
        fun addDoor(a: GenRoom, b: GenRoom, width: Float = 0.83f): Boolean {
            val sh = shared(a, b) ?: return false
            var (lo, hi) = sh.third
            // pas de porte contre l'escalier ni au bord de la trémie
            for (st in stairs) if (st.level == a.level) {
                val (s0, s1) = if (sh.first) {
                    if (abs(st.y0 - sh.second) > 0.25f && abs(st.y1 - sh.second) > 0.25f) continue
                    st.x0 to st.x1
                } else {
                    if (abs(st.x0 - sh.second) > 0.25f && abs(st.x1 - sh.second) > 0.25f) continue
                    st.y0 to st.y1
                }
                if (s0 < hi && s1 > lo) { if (s0 - lo >= hi - s1) hi = min(hi, s0) else lo = max(lo, s1) }
            }
            if (hi - lo < width + 0.2f) return false
            val room = if (a.kind in setOf("couloir", "palier", "degagement", "sejour", "entree")) b else a
            val pref = if (sh.first) room.x0 + 0.65f else (lo + hi) / 2f
            val c = pref.coerceIn(lo + width / 2f + 0.1f, hi - width / 2f - 0.1f)
            val pt = if (sh.first) Vec2(c, sh.second) else Vec2(sh.second, c)
            out.add(GenOpening(a.level, pt, sh.first, OpeningType.DOOR, width, 2.04f, 0f, a, b))
            link(a, b)
            return true
        }
        val byLevel = rooms.groupBy { it.level }
        for ((_, list) in byLevel) {
            for (r in list) {
                if (r.kind == "sejour" || r.kind == "escalier") continue
                val pref = access[r.kind] ?: continue
                for (k in pref) {
                    val nb = list.filter { it !== r && it.kind == k && shared(r, it)?.third?.let { s -> s.second - s.first >= 1.1f } == true }
                    if (nb.any { addDoor(r, it, if (k == "sejour" && r.kind in setOf("couloir", "degagement", "entree")) 0.93f else 0.83f) }) break
                }
            }
            // l'entrée ouvre aussi sur le couloir ; la cuisine fermée sur l'entrée
            for (r in list.filter { it.kind == "entree" }) list.firstOrNull { it.kind == "couloir" && shared(r, it) != null && links[r]?.contains(it) != true }?.let { addDoor(r, it, 0.93f) }
            // tout doit être accessible depuis l'entrée (ou le palier à l'étage)
            val start = list.firstOrNull { it.kind == "entree" } ?: list.firstOrNull { it.kind == "palier" } ?: list.firstOrNull()
            if (start != null) {
                repeat(4) {
                    val seen = HashSet<GenRoom>(); val q = ArrayDeque<GenRoom>(); q.add(start); seen.add(start)
                    while (q.isNotEmpty()) { val c = q.removeFirst(); for (nb in links[c] ?: emptySet<GenRoom>()) if (seen.add(nb)) q.add(nb) }
                    val lost = list.filter { it !in seen && it.kind != "escalier" }
                    if (lost.isEmpty()) return@repeat
                    val order = listOf("couloir", "palier", "degagement", "entree", "sejour", "repas", "cuisine", "buanderie", "cellier", "garage", "bureau", "jeux", "chambre", "suite", "sdb")
                    for (r in lost) seen.filter { s -> s.kind !in setOf("wc", "placard", "dressing", "douche", "escalier") && shared(r, s)?.third?.let { it.second - it.first >= 1.1f } == true }
                        .sortedBy { s -> order.indexOf(s.kind).let { if (it < 0) 99 else it } }.any { addDoor(r, it) }
                }
            }
        }
        return out
    }

    /** Parties d'un bord de pièce qui donnent sur l'extérieur. */
    private fun exterior(r: GenRoom, all: List<GenRoom>, edge: Int): List<Pair<Float, Float>> {
        // 0 = rue (y0), 1 = jardin (y1), 2 = pignon x0, 3 = pignon x1
        val alongX = edge < 2
        val coord = when (edge) { 0 -> r.y0; 1 -> r.y1; 2 -> r.x0; else -> r.x1 }
        var parts = listOf(if (alongX) r.x0 to r.x1 else r.y0 to r.y1)
        for (o in all) {
            if (o === r || o.level != r.level || o.kind == "escalier") continue
            val touches = when (edge) { 0 -> abs(o.y1 - coord) < 0.02f; 1 -> abs(o.y0 - coord) < 0.02f; 2 -> abs(o.x1 - coord) < 0.02f; else -> abs(o.x0 - coord) < 0.02f }
            if (!touches) continue
            val (lo, hi) = if (alongX) o.x0 to o.x1 else o.y0 to o.y1
            parts = parts.flatMap { (a, b) -> if (hi <= a || lo >= b) listOf(a to b) else listOfNotNull((a to lo).takeIf { lo > a + 0.05f }, (hi to b).takeIf { hi < b - 0.05f }) }
        }
        return parts.filter { it.second - it.first > 0.5f }
    }

    private fun windows(rooms: List<GenRoom>, doors: List<GenOpening>, stairs: List<GenRoom> = emptyList()): List<GenOpening> {
        val out = ArrayList<GenOpening>()
        fun free(level: Int, alongX: Boolean, coord: Float, c: Float, w: Float): Boolean =
            (doors + out).none { o -> o.level == level && o.alongX == alongX && abs((if (alongX) o.p.y else o.p.x) - coord) < 0.05f &&
                abs((if (alongX) o.p.x else o.p.y) - c) < (o.width + w) / 2f + 0.25f } &&
            // pas de fenêtre derrière l'escalier
            stairs.none { st -> st.level == level && (if (alongX) (abs(st.y0 - coord) < 0.35f || abs(st.y1 - coord) < 0.35f) && st.x0 < c + w / 2f && st.x1 > c - w / 2f
                else (abs(st.x0 - coord) < 0.35f || abs(st.x1 - coord) < 0.35f) && st.y0 < c + w / 2f && st.y1 > c - w / 2f) }
        fun put(r: GenRoom, edge: Int, width: Float, height: Float, sill: Float, count: Int = 1, type: OpeningType = OpeningType.WINDOW) {
            val alongX = edge < 2
            val coord = when (edge) { 0 -> r.y0; 1 -> r.y1; 2 -> r.x0; else -> r.x1 }
            for ((a, b) in exterior(r, rooms, edge).sortedByDescending { it.second - it.first }.take(1)) {
                val len = b - a
                val n = count.coerceAtMost(max(1, ((len - 0.3f) / (width + 0.6f)).toInt()))
                val w = min(width, len - 0.4f)
                if (w < 0.4f) continue
                for (k in 0 until n) {
                    val c = a + len * (k + 0.5f) / n
                    if (!free(r.level, alongX, coord, c, w)) continue
                    out.add(GenOpening(r.level, if (alongX) Vec2(c, coord) else Vec2(coord, c), alongX, type, w, height, sill, r, null))
                }
            }
        }
        for (r in rooms) when (r.kind) {
            "sejour" -> {
                put(r, 1, 2.4f, 2.15f, 0f, max(1, (r.w / 3.4f).toInt()))
                if (r.y0 < 0.01f) put(r, 0, 1.2f, 1.1f, 1.05f)
                put(r, 2, 1.2f, 1.35f, 0.9f); put(r, 3, 1.2f, 1.35f, 0.9f)
            }
            "chambre", "jeux", "bureau" -> { put(r, 1, 1.2f, 1.35f, 0.9f); put(r, 0, 1.2f, 1.35f, 0.9f); put(r, 2, 1.0f, 1.35f, 0.9f); put(r, 3, 1.0f, 1.35f, 0.9f) }
            "suite" -> { put(r, 1, 1.0f, 2.15f, 0f); put(r, 2, 1.2f, 1.35f, 0.9f); put(r, 3, 1.2f, 1.35f, 0.9f) }
            "cuisine" -> put(r, 0, 1.2f, 1.1f, 1.05f)
            "sdb", "douche" -> { put(r, 0, 0.6f, 0.6f, 1.5f); put(r, 2, 0.6f, 0.6f, 1.5f); put(r, 3, 0.6f, 0.6f, 1.5f) }
            "wc" -> put(r, 0, 0.4f, 0.5f, 1.6f)
            "buanderie" -> put(r, 0, 0.6f, 0.8f, 1.2f)
            "entree" -> {
                // entrée avec escalier : porte d'entrée dans la partie libre, à côté de l'escalier
                val st = stairs.firstOrNull { it.level == r.level && r.inside(it.center, 0f) }
                if (st != null) {
                    val (a, b) = if (st.x0 - r.x0 > r.x1 - st.x1) r.x0 to st.x0 else st.x1 to r.x1
                    val w = min(1.0f, b - a - 0.2f)
                    if (w >= 0.8f) out.add(GenOpening(r.level, Vec2((a + b) / 2f, r.y0), true, OpeningType.DOOR, w, 2.15f, 0f, r, null))
                } else put(r, 0, 1.0f, 2.15f, 0f, 1, OpeningType.DOOR)
            }
            "garage" -> put(r, 0, if (r.w > 5f) 4.8f else 2.4f, 2.0f, 0f, 1, OpeningType.DOOR)
            else -> {}
        }
        return out
    }

    // ================================================================== projet

    private fun northFor(garden: String): Float = ((180f - HousePrompt.bearing(garden)) % 360f + 360f) % 360f

    private class LevelResult(val rooms: List<GenRoom>, val stairs: GenRoom?, val length: Float)

    /** Construit le projet d'une variante. */
    private fun realize(prog: HouseProgram, n: Need, levels: List<List<Seg>>, id: String, title: String, desc: String): HouseVariant {
        val D = DN + C + DS
        val sp = stairOf(prog)
        val built = arrange(levels, D, sp)
        val L = built.maxOf { bl -> bl.rooms.maxOf { it.x1 } }
        val all = ArrayList<GenRoom>()
        built.forEach { all.addAll(it.rooms) }
        // escaliers : au bout du couloir du rez-de-chaussée, palier au même endroit à l'étage
        val stairs = built.getOrNull(0)?.stairs
        val stairsUp = if (levels.size > 1) stairs else null
        // avancées côté rue : home cinéma devant le séjour, garage après l'entrée
        val day = all.first { it.kind == "sejour" && it.level == 0 }
        val dayX0 = all.filter { it.level == 0 && (it.kind == "sejour" || it.kind == "cuisine") }.minOf { it.x0 }
        val dayX1 = all.filter { it.level == 0 && (it.kind == "sejour" || it.kind == "cuisine") }.maxOf { it.x1 }
        if (n.cinemaW > 0f) {
            val len = n.cinemaD
            val x1 = dayX1
            val x0 = x1 - len
            all.add(GenRoom("Home cinéma", "cinema", 0, x0, -n.cinemaW, x1, 0f))
        }
        if (n.garageW > 0f) {
            val entry = all.first { it.kind == "entree" }
            val x0 = entry.x1
            all.add(GenRoom("Garage", "garage", 0, x0, -6.0f, x0 + n.garageW, 0f))
        }
        val halls = built.mapNotNull { it.hall }
        // le hall d'escalier de l'étage est ouvert sur le palier ; celui du rez-de-chaussée est l'entrée, avec sa porte
        fun edgeY(h: GenRoom) = if (h.y0 < 0.01f) h.y1 else h.y0
        val open = halls.filter { it.kind != "entree" }.mapNotNull { h -> all.firstOrNull { c -> c !== h && c.level == h.level && c.kind in setOf("couloir", "palier", "degagement") &&
            (abs(c.y0 - edgeY(h)) < 0.02f || abs(c.y1 - edgeY(h)) < 0.02f) && c.x0 <= h.x0 + 0.05f && c.x1 >= h.x1 - 0.05f }?.let { h to it } }
        val dr = doors(all, built.mapNotNull { it.stairs }, open)
        val win = windows(all, dr, built.mapNotNull { it.stairs })
        val openings = dr + win

        // ------------------------------------------------ projet
        val p = Project(java.util.UUID.randomUUID().toString(), prog.name.ifBlank { "Maison ${prog.bedrooms} chambres" })
        p.wallHeight = H
        p.north = northFor(prog.garden)
        p.floorTexture = "b:parquet"
        p.floorColor = 0xFFC9A27E.toInt()
        p.ensureLevels()
        if (levels.size > 1) {
            p.levels[0].name = "Rez-de-chaussée"
            p.levels.add(LevelData("Étage", 0f, H))
            p.restack()
        }
        for (li in levels.indices) {
            p.switchLevel(li)
            val s = EditorState(p)
            s.wallKind = "mur"
            val lr = all.filter { it.level == li && it.kind != "escalier" }
            for (r in lr) s.addRect(Vec2(r.x0, r.y0), Vec2(r.x1, r.y1))
            // hall d'escalier : pas de mur entre le hall et le couloir
            for ((h, _) in open.filter { it.first.level == li }) {
                val y = edgeY(h)
                for (w in p.walls.toList()) {
                    if (abs(w.a.y - y) > 0.02f || abs(w.b.y - y) > 0.02f) continue
                    val lo = min(w.a.x, w.b.x); val hi = max(w.a.x, w.b.x)
                    if (hi <= h.x0 + 0.02f || lo >= h.x1 - 0.02f) continue
                    p.walls.remove(w)
                    if (lo < h.x0 - 0.02f) p.walls.add(Wall(p.newId(), Vec2(lo, y), Vec2(h.x0, y), w.thickness, w.kind, w.height))
                    if (hi > h.x1 + 0.02f) p.walls.add(Wall(p.newId(), Vec2(h.x1, y), Vec2(hi, y), w.thickness, w.kind, w.height))
                }
            }
            // murs extérieurs plus épais
            for (w in p.walls) {
                val m = (w.a + w.b) * 0.5f
                val nrm = w.dir.perp()
                val inA = lr.any { it.inside(m + nrm * 0.15f, -0.001f) }
                val inB = lr.any { it.inside(m - nrm * 0.15f, -0.001f) }
                w.thickness = if (inA && inB) 0.1f else 0.22f
            }
            for (o in openings.filter { it.level == li }) addOpening(p, o)
            // noms des pièces
            for (f in p.rooms()) (lr.filter { Geo.pointInPolygon(it.center, f.points) }.maxByOrNull { it.area }
                ?: lr.firstOrNull { it.inside(f.centroid, 0.05f) && Geo.pointInPolygon(f.centroid, f.points) })?.let { p.roomNames[f.key] = it.name }
        }
        p.switchLevel(0)
        // escalier (sa trémie s'ouvre à l'étage, dans le palier)
        if (stairsUp != null) {
            val st = FurnitureCatalog.byId(sp.catalog)
            val c = stairsUp.center
            val (fw, fd) = if (sp.type == "helico") min(stairsUp.w, stairsUp.d).let { it to it } else stairsUp.w to stairsUp.d
            p.furniture.add(Furniture(p.newId(), sp.catalog, c.x, c.y, sp.rotation(), fw, fd, H + 0.2f, st.color, st.color2))
        }
        // meubles, styles, home cinéma
        if (prog.furnish) for (li in levels.indices) { p.switchLevel(li); furnishLevel(p, prog, all.filter { it.level == li }, li) }
        p.switchLevel(0)
        styleRooms(p, prog, all, levels.size)
        // extérieur
        outdoors(p, prog, all, L, D, day)
        // les inspirations suivent le projet (écran Inspirations)
        for (gi in prog.inspirations) if (p.inspirations.none { it.id == gi.insp.id }) p.inspirations.add(gi.insp)
        p.revision++

        // ------------------------------------------------ note
        val hab = all.filter { it.kind !in setOf("garage", "escalier") }.sumOf { it.area.toDouble() }.toFloat()
        // le hall d'escalier compte à moitié : l'escalier est de toute façon nécessaire
        val corr = all.filter { it.kind in setOf("couloir", "palier", "degagement", "entree") }.sumOf { (if (halls.any { h -> h === it }) it.area * 0.5f else it.area).toDouble() }.toFloat()
        val notes = ArrayList<String>()
        var score = 100f
        if (prog.area > 0f) {
            val dev = abs(hab - prog.area) / prog.area
            score -= dev * 80f
            notes.add("${hab.toInt()} m² habitables (visés : ${prog.area.toInt()} m²)" + if (hab > prog.area * 1.1f) " : au plus juste pour toutes ces pièces" else "")
        } else notes.add("${hab.toInt()} m² habitables")
        val circ = corr / max(1f, hab)
        if (circ > 0.13f) score -= (circ - 0.13f) * 150f
        notes.add("Circulations : ${(circ * 100).toInt()} % de la surface")
        val sunny = all.filter { it.kind in setOf("chambre", "suite", "sejour") && abs(it.y1 - D) < 0.02f }.size
        val sunTotal = all.count { it.kind in setOf("chambre", "suite", "sejour") }
        notes.add("$sunny pièce${if (sunny > 1) "s" else ""} de vie sur $sunTotal côté jardin, ${HousePrompt.toward(prog.garden)}")
        score -= (sunTotal - sunny) * 3f
        val main = all.filter { it.level == 0 && it.kind != "garage" }
        val per = 2f * ((main.maxOf { it.x1 } - main.minOf { it.x0 }) + (main.maxOf { it.y1 } - main.minOf { it.y0 }))
        val compact = per * per / max(1f, main.sumOf { it.area.toDouble() }.toFloat())
        if (compact > 20f) score -= (compact - 20f) * 1.5f
        val cine = all.firstOrNull { it.kind == "cinema" }
        if (cine != null) {
            val nearBed = all.any { it.kind in setOf("chambre", "suite") && it.level == 0 && shared(it, cine) != null }
            if (nearBed) { score -= 10f; notes.add("⚠️ Home cinéma collé à une chambre") } else notes.add("Home cinéma isolé des chambres")
        }
        if (levels.size > 1) notes.add("${sp.label().trim().replaceFirstChar { it.titlecase(Locale.FRANCE) }}, arrivée sur le palier")
        if (prog.pool && prog.poolInfinity) notes.add("Piscine à débordement (aspect seulement : le bord n'est pas encore modélisé)")
        val day0 = all.first { it.kind == "sejour" }
        notes.add("Séjour ${day0.area.toInt()} m², baies côté jardin")
        if (prog.inspirations.isNotEmpty()) {
            val inside = prog.inspirations.count { it.target != "exterieur" }
            HouseInspi.exterior(prog.inspirations)?.let { notes.add("D'après tes inspis : " + it.describe()) }
            if (inside > 0) notes.add("$inside inspi${if (inside > 1) "s" else ""} d'intérieur appliquée${if (inside > 1) "s" else ""} aux pièces")
        }
        return HouseVariant(id, title, desc, p, score.toInt().coerceIn(0, 100), notes, hab, all)
    }

    /** Niveaux posés : l'étage, plus court, est placé pour que son palier passe au-dessus de l'escalier. */
    private fun arrange(levels: List<List<Seg>>, D: Float, sp: StairSpec? = null): List<Built> {
        if (levels.size == 1) return listOf(layout(0, levels[0], D, DN, DS))
        // escalier dans le séjour (contre le pignon de gauche) : le palier de l'étage commence au même pignon
        val up = if (sp?.inLiving == true) levels[1].sortedBy { if (it.stairs) 0 else 1 } else levels[1]
        // les deux halls d'escalier l'un au-dessus de l'autre, l'étage posé sur le rez-de-chaussée
        var best: Triple<Built, Built, Float>? = null
        var bestErr = Float.MAX_VALUE
        for (h0 in listOf(false, true)) for (h1 in listOf(false, true)) {
            if (sp?.inLiving == true && (h0 || !h1)) continue
            val b1 = layout(1, up, D, DN, DS, 0f, h1, sp)
            var target = b1.length
            for (k in 0 until 4) {
                val b0 = layout(0, levels[0], D, DN, DS, target, h0, sp)
                val a0 = b0.anchor; val a1 = b1.anchor
                val off = if (a0 != null && a1 != null) a0 - a1 else b0.length - b1.length
                val err = max(0f, -off) * 3f + max(0f, off + b1.length - b0.length) + (if (h0) 0.2f else 0f) + (if (h1) 0.1f else 0f) + (b0.length - layout(0, levels[0], D, DN, DS, 0f, h0, sp).length) * 0.3f
                if (err < bestErr) { bestErr = err; best = Triple(b0, b1, off) }
                if (off + b1.length <= b0.length + 0.01f || off < 0f) break
                target = off + b1.length
            }
        }
        val (b0, b1, off0) = best!!
        val off = off0.coerceIn(0f, max(0f, b0.length - b1.length))
        if (off > 0f) for (r in b1.rooms) { r.x0 += off; r.x1 += off }
        val st = b0.stairs
        return listOf(b0, Built(b1.rooms, b1.length + off, st?.let { GenRoom(it.name, it.kind, 1, it.x0, it.y0, it.x1, it.y1) }, b1.hall, b1.anchor?.plus(off)))
    }

    /** Surface habitable d'une mise en plan (sans la construire). */
    private fun measure(levels: List<List<Seg>>, n: Need, sp: StairSpec?): Float {
        val rooms = arrange(levels, DN + C + DS, sp).flatMap { it.rooms }
        return rooms.filter { it.kind != "escalier" }.sumOf { it.area.toDouble() }.toFloat() + n.cinemaW * n.cinemaD
    }

    private fun addOpening(p: Project, o: GenOpening) {
        val w = p.walls.filter { w -> Geo.distToSegment(o.p, w.a, w.b) < 0.03f && (if (o.alongX) abs(w.dir.y) < 0.05f else abs(w.dir.x) < 0.05f) }
            .maxByOrNull { it.length } ?: return
        val len = w.length
        val width = min(o.width, len - 0.12f)
        if (width < 0.35f) return
        val hw = width / 2f / len
        val t = Geo.projectT(o.p, w.a, w.b).coerceIn(hw + 0.02f / len, 1f - hw - 0.02f / len)
        p.openings.add(Opening(p.newId(), w.id, t, width, o.height, o.sill, o.type))
    }

    // ================================================================== meubles

    /** Style de la maison : celui choisi, sinon le plus proche des inspirations intérieures. */
    private fun look(prog: HouseProgram): Look? =
        StylePresets.byId(prog.style.ifEmpty { HouseInspi.presetOf(prog.inspirations) ?: "" })?.let { RoomLooks.fromPreset(it) }

    /** Ambiance d'une pièce : ses inspirations (ou celles de toute la maison), sinon le style. */
    private fun lookFor(prog: HouseProgram, kind: String): Look? = HouseInspi.lookFor(prog.inspirations, kind) ?: look(prog)

    /** Meubles prévus + meubles repérés dans les inspirations de la pièce. */
    private fun withExtras(prog: HouseProgram, kind: String, specs: List<Pair<String, Int>>): List<Pair<String, Int>> =
        specs + HouseInspi.extraItems(prog.inspirations, kind, specs.map { it.first }).map { it to 1 }

    private fun specsFor(kind: String, r: GenRoom, prog: HouseProgram): List<Pair<String, Int>> = when (kind) {
        "chambre" -> listOf("lit" to 1, "chevet" to 2, "commode" to 1, "tapis" to 1, "plante" to 1) + if (r.area > 11.5f) listOf("armoire" to 1) else emptyList()
        "suite" -> listOf("lit" to 1, "chevet" to 2, "commode" to 1, "tapis" to 1, "fauteuil" to 1, "plante" to 1)
        "bureau" -> listOf("bureau" to 1, "chaise_bureau" to 1, "bibliotheque" to 1, "lampadaire" to 1, "plante" to 1)
        "jeux" -> listOf("tapis" to 1, "coffre_jouets" to 1, "bibliotheque" to 1, "pouf" to 2)
        "sdb" -> listOf((if (r.area >= 5.5f) "baignoire" else "douche_italienne") to 1, (if (r.area >= 7f) "double_vasque" else "lavabo") to 1, "seche_serviettes" to 1, "plante" to 1)
        "douche" -> listOf("douche_italienne" to 1, "double_vasque" to 1, "seche_serviettes" to 1)
        "wc" -> listOf("wc" to 1)
        "dressing" -> listOf("dressing" to 1)
        "buanderie" -> listOf("lave_linge" to 1, "seche_linge" to 1, "etagere" to 1)
        "cellier" -> listOf("etagere" to 2)
        "entree" -> listOf("console" to 1, "porte_manteau" to 1) + (if (prog.entryHall) listOf("armoire" to 1) else emptyList()) + if (r.area > 6.5f) listOf("banc_entree" to 1) else emptyList()
        "cuisine" -> listOf("table_ronde" to 1, "chaise" to 2)
        else -> emptyList()
    }

    private fun color(type: String, lk: Look?, k: Int): Pair<Int, Int> {
        val t = FurnitureCatalog.byId(type)
        return if (lk != null) RoomLooks.colorFor(type, lk, k) else t.color to t.color2
    }

    private fun place(p: Project, poly: List<Vec2>, li: Int, specs: List<Pair<String, Int>>, lk: Look?) {
        if (specs.isEmpty() || poly.size < 3) return
        val ps = specs.map { (t, c) -> val s = RoomPlanner.sizeFor(t, poly); PieceSpec(t, s[0], s[1], s[2], c) }
        val pb = Bounds.of(poly)
        val existing = p.furnitureOf(li).filter { f ->
            Geo.pointInPolygon(f.center, poly) || (pb != null && Bounds.of(f.corners())?.let { fb -> fb.minX < pb.maxX - 0.05f && fb.maxX > pb.minX + 0.05f && fb.minY < pb.maxY - 0.05f && fb.maxY > pb.minY + 0.05f } == true)
        }
        var k = 0
        for (q in RoomPlanner.layout(poly, p.wallsOf(li), p.openingsOf(li), existing, ps)) {
            val sp = ps[q.spec]
            val cat = FurnitureCatalog.byId(sp.type)
            val (c1, c2) = color(sp.type, lk, k++)
            p.furniture.add(Furniture(p.newId(), sp.type, q.x, q.y, q.rotation, q.w, q.d, sp.h, c1, c2, false, cat.elevation))
        }
    }

    private fun rect(x0: Float, y0: Float, x1: Float, y1: Float) = listOf(Vec2(x0, y0), Vec2(x1, y0), Vec2(x1, y1), Vec2(x0, y1))

    private fun furnishLevel(p: Project, prog: HouseProgram, rooms: List<GenRoom>, li: Int) {
        for (r in rooms) {
            val lk = lookFor(prog, r.kind)
            when (r.kind) {
                "sejour" -> furnishDay(p, prog, r, li, lk)
                "cuisine" -> { kitchenRun(p, r, li, true, lookFor(prog, "cuisine")); place(p, rect(r.x0, r.y0 + 1.0f, r.x1, r.y1), li, withExtras(prog, "cuisine", specsFor("cuisine", r, prog)), lk) }
                "cinema", "couloir", "palier", "degagement", "placard", "garage", "escalier" -> {}
                else -> place(p, rect(r.x0, r.y0, r.x1, r.y1), li, withExtras(prog, r.kind, specsFor(r.kind, r, prog)), lk)
            }
        }
        // home cinéma dédié
        rooms.firstOrNull { it.kind == "cinema" }?.let { cr -> installCinema(p, prog, cr, li, false) }
    }

    /** Pièce de vie : cuisine côté rue, salle à manger, salon côté jardin. */
    private fun furnishDay(p: Project, prog: HouseProgram, r: GenRoom, li: Int, lk: Look?) {
        val open = r.y0 < 0.01f && prog.openKitchen
        if (open && r.d > 6f) {
            // cuisine le long de la façade rue, repas au milieu, salon côté jardin
            val kd = 2.6f
            val dd = min(2.8f, (r.d - kd) * 0.45f)
            kitchenRun(p, r, li, prog.island, lookFor(prog, "cuisine"))
            place(p, rect(r.x0, r.y0 + kd, r.x1, r.y0 + kd + dd), li, listOf("table" to 1, "chaise" to 6, "suspension" to 1), lk)
            place(p, rect(r.x0, r.y0 + kd + dd, r.x1, r.y1), li, withExtras(prog, "sejour", listOf("canape" to 1, "table_basse" to 1, "tapis" to 1, "meuble_tv" to 1, "fauteuil" to 1, "lampadaire" to 1, "plante" to 1) + stove(prog)), lk)
        } else {
            place(p, rect(r.x0, r.y0, r.x1, r.y1), li, withExtras(prog, "sejour", listOf("canape" to 1, "table_basse" to 1, "tapis" to 1, "meuble_tv" to 1, "fauteuil" to 1, "table" to 1, "chaise" to 4, "plante" to 1) + stove(prog)), lk)
        }
        if (prog.cinema && prog.cinemaInLiving) installCinema(p, prog, r, li, true)
    }

    /** Poêle à bois demandé : posé en tête, avant le canapé, pour être sûr d'avoir sa place. */
    private fun stove(prog: HouseProgram): List<Pair<String, Int>> = if (prog.stove) listOf("poele" to 1) else emptyList()

    /** Façade décrite en mots → couleur et texture (null si rien de reconnu). */
    fun facadeOf(text: String): Pair<Int, String?>? {
        val t = FurnitureCatalog.norm(text)
        return when {
            t.contains("brul") || t.contains("shou sugi") || t.contains("noir") && t.contains("bois") -> 0xFF2B2622.toInt() to "b:bois"
            t.contains("bois") || t.contains("bardage") -> 0xFFA67C52.toInt() to "b:bois"
            t.contains("pierre") -> 0xFFCBBFA8.toInt() to "b:pierre"
            t.contains("brique") -> 0xFFA5573E.toInt() to "b:brique"
            t.contains("beton") -> 0xFFB5B2AC.toInt() to "b:beton"
            t.contains("blanc") || t.contains("enduit") -> 0xFFF2EFE8.toInt() to null
            else -> null
        }
    }

    /** Meubles de cuisine le long du mur côté rue (évier sous la fenêtre). */
    private fun kitchenRun(p: Project, r: GenRoom, li: Int, island: Boolean, lk: Look?) {
        val run = min(3.6f, r.w - 1.4f).coerceAtLeast(1.6f)
        val cx = r.x0 + 0.7f + run / 2f + 0.1f
        val y = r.y0 + 0.11f + 0.3f
        val cu = FurnitureCatalog.byId("cuisine")
        val (c1, c2) = color("cuisine", lk, 0)
        p.furniture.add(Furniture(p.newId(), "cuisine", cx, y, 0f, run, 0.6f, cu.h, c1, c2, false, cu.elevation))
        val fr = FurnitureCatalog.byId("frigo")
        p.furniture.add(Furniture(p.newId(), "frigo", cx + run / 2f + 0.36f, r.y0 + 0.11f + 0.35f, 0f, 0.6f, 0.65f, fr.h, fr.color, fr.color2, false, fr.elevation))
        if (island && r.w > 4.6f) {
            val il = FurnitureCatalog.byId("ilot")
            p.furniture.add(Furniture(p.newId(), "ilot", cx, r.y0 + 1.9f, 0f, min(2.0f, run), 0.9f, il.h, c1, c2, false, il.elevation))
        }
    }

    private fun installCinema(p: Project, prog: HouseProgram, r: GenRoom, li: Int, inLiving: Boolean) {
        val face = p.roomsOf(li).firstOrNull { r.inside(it.centroid, 0.05f) } ?: return
        val rows = when { prog.cinemaSeats <= 5 -> 1; prog.cinemaSeats <= 10 -> 2; else -> 3 }
        val set = CinemaSetup(face.key, li, face.centroid.x, face.centroid.y, mode = if (inLiving) "salon" else "dedie", diag = prog.cinemaScreen.toFloat(),
            layout = prog.cinemaLayout, rows = rows, budget = prog.cinemaBudget, angle = if (inLiving) 30 else 36,
            darkWalls = !inLiving, stars = !inLiving)
        val ar = Acoustics.room(p, face, li)
        val plan = HomeCinema.plan(p, ar, set, p.furnitureOf(li)) ?: return
        p.furniture.removeAll { it.id in plan.remove }
        for (it in plan.items) p.furniture.add(it.copy(p.newId()))
        plan.wallColor?.let { wc -> p.setStyle(face, li, RoomStyle("", li, 0f, 0f, "Home cinéma", null, wc, null, 0.5f, 0xFF2A2830.toInt(), null, 0.6f)) }
        p.setCinema(face, li, set)
    }

    private fun styleRooms(p: Project, prog: HouseProgram, rooms: List<GenRoom>, levels: Int) {
        for (li in 0 until levels) {
            p.switchLevel(li)
            for (face in p.rooms()) {
                val r = rooms.filter { it.level == li && Geo.pointInPolygon(it.center, face.points) }.maxByOrNull { it.area }
                    ?: rooms.firstOrNull { it.level == li && it.inside(face.centroid, 0.05f) } ?: continue
                if (p.styleOf(face, li) != null) continue
                val own = HouseInspi.lookFor(prog.inspirations, r.kind)
                val lk = own ?: look(prog)
                val src = if (own != null) "insp:" + HouseInspi.forKind(prog.inspirations, r.kind).joinToString(",") { it.id } else "preset:${prog.style}"
                val st = when (r.kind) {
                    // pièces d'eau : carrelage, aux couleurs de leurs propres inspirations s'il y en a
                    "sdb", "douche", "wc" -> if (own != null && HouseInspi.hasOwn(prog.inspirations, r.kind))
                        RoomStyle("", li, 0f, 0f, own.label, src, own.wall ?: 0xFFF4F2EE.toInt(), "b:carrelage", 1.2f, own.floor ?: 0xFFD9D4CC.toInt(), own.floorTexture ?: "b:carrelage", 1.2f)
                        else RoomStyle("", li, 0f, 0f, "Pièce d'eau", null, 0xFFF4F2EE.toInt(), "b:carrelage", 1.2f, 0xFFD9D4CC.toInt(), "b:carrelage", 1.2f)
                    "buanderie", "cellier", "placard" -> RoomStyle("", li, 0f, 0f, "", null, null, null, 0.5f, 0xFFA3A19E.toInt(), "b:carrelage", 1.2f)
                    "garage" -> RoomStyle("", li, 0f, 0f, "Garage", null, 0xFFE4E1DB.toInt(), null, 0.5f, 0xFFA3A19E.toInt(), "b:beton", 2f)
                    "cinema" -> null
                    else -> if (lk != null) RoomStyle("", li, 0f, 0f, lk.label, src, lk.wall, null, 0.5f, lk.floor, lk.floorTexture, 1.4f) else null
                }
                if (st != null) p.setStyle(face, li, st)
            }
        }
        p.switchLevel(0)
    }

    // ================================================================== extérieur

    private fun minus(a: FloatArray, b: FloatArray): List<FloatArray> {
        // a, b = [x0, y0, x1, y1]
        if (b[2] <= a[0] || b[0] >= a[2] || b[3] <= a[1] || b[1] >= a[3]) return listOf(a)
        val out = ArrayList<FloatArray>()
        if (b[1] > a[1]) out.add(floatArrayOf(a[0], a[1], a[2], b[1]))
        if (b[3] < a[3]) out.add(floatArrayOf(a[0], b[3], a[2], a[3]))
        val y0 = max(a[1], b[1]); val y1 = min(a[3], b[3])
        if (b[0] > a[0]) out.add(floatArrayOf(a[0], y0, b[0], y1))
        if (b[2] < a[2]) out.add(floatArrayOf(b[2], y0, a[2], y1))
        return out.filter { (it[2] - it[0]) > 0.6f && (it[3] - it[1]) > 0.6f }
    }

    private fun outdoors(p: Project, prog: HouseProgram, rooms: List<GenRoom>, L: Float, D: Float, day: GenRoom) {
        val s = EditorState(p)
        val ext = HouseInspi.exterior(prog.inspirations)
        if (ext != null) {
            p.facadeColor = ext.facadeColor
            p.facadeTexture = ext.facadeTexture
            p.frameColor = ext.frameColor
        }
        if (prog.facadeText.isNotEmpty() && ext?.facadeTexture == null && ext?.facadeColor == null) facadeOf(prog.facadeText)?.let { (c, tx) -> p.facadeColor = c; p.facadeTexture = tx }
        val g0 = rooms.filter { it.level == 0 }
        val hx0 = g0.minOf { it.x0 }; val hx1 = g0.maxOf { it.x1 }
        val front = -(g0.minOf { it.y0 }) + 5f
        val back = 12f + if (prog.pool) prog.poolD + 3f else 0f
        var px0 = hx0 - 4f; var px1 = hx1 + 4f
        var py0 = -front; var py1 = D + back
        if (prog.plotW > 0f && prog.plotD > 0f) {
            val extraW = prog.plotW - (px1 - px0)
            px0 -= extraW / 2f; px1 += extraW / 2f
            py1 = py0 + prog.plotD
        }
        if (px1 - px0 < 10f) { val c = (px0 + px1) / 2f; px0 = c - 5f; px1 = c + 5f }
        s.pendingZone = "terrain"; s.addZone(Vec2(px0, py0), Vec2(px1, py1))
        // terrasse devant le séjour
        var terrace: FloatArray? = null
        if (prog.terrace) {
            val tw = min(day.w + 1f, 8f)
            val tc = day.center.x
            terrace = floatArrayOf(tc - tw / 2f, D + 0.12f, tc + tw / 2f, D + 3.6f)
            s.pendingZone = "terrasse"; s.addZone(Vec2(terrace[0], terrace[1]), Vec2(terrace[2], terrace[3]))
            ext?.terrace?.let { m -> p.zones.lastOrNull { it.type == "terrasse" }?.material = m }
            when (prog.terraceMaterial) { "bois" -> "bois"; "pierre" -> "dalles"; "carrelage" -> "carrelage"; else -> null }
                ?.let { m -> p.zones.lastOrNull { it.type == "terrasse" }?.material = m }
            if (prog.furnish) {
                val tj = FurnitureCatalog.byId("table_jardin")
                p.furniture.add(Furniture(p.newId(), "table_jardin", tc + tw / 4f, D + 1.9f, 0f, tj.w, tj.d, tj.h, tj.color, tj.color2))
                val sj = FurnitureCatalog.byId("salon_jardin")
                p.furniture.add(Furniture(p.newId(), "salon_jardin", tc - tw / 4f, D + 2.9f, 180f, sj.w, sj.d, sj.h, sj.color, sj.color2))
            }
        }
        // piscine
        var pool: FloatArray? = null
        if (prog.pool) {
            val pw = prog.poolW; val pd = prog.poolD
            val pc = day.center.x.coerceIn(px0 + pw / 2f + 2f, px1 - pw / 2f - 2f)
            val y0 = (terrace?.get(3) ?: D) + 2.2f
            if (y0 + pd + 1.5f < py1) {
                s.pendingZone = "piscine"; s.addZone(Vec2(pc - pw / 2f, y0), Vec2(pc + pw / 2f, y0 + pd))
                ext?.poolColor?.let { c -> p.zones.lastOrNull { it.type == "piscine" }?.props?.set("couleur", (c.toLong() and 0xFFFFFFFFL).toString()) }
                pool = floatArrayOf(pc - pw / 2f - 1.1f, y0 - 1.1f, pc + pw / 2f + 1.1f, y0 + pd + 1.1f)
                if (prog.furnish) {
                    val bs = FurnitureCatalog.byId("bain_soleil")
                    for (k in 0..1) p.furniture.add(Furniture(p.newId(), "bain_soleil", pc - pw / 2f - 2.2f + k * 0.9f, y0 + pd / 2f, 0f, bs.w, bs.d, bs.h, bs.color, bs.color2))
                }
            }
        }
        // pelouse : le jardin moins la terrasse et la piscine
        if (prog.lawn) {
            var parts = listOf(floatArrayOf(px0 + 0.3f, D + 0.12f, px1 - 0.3f, py1 - 0.3f))
            terrace?.let { t -> parts = parts.flatMap { minus(it, t) } }
            pool?.let { t -> parts = parts.flatMap { minus(it, t) } }
            s.pendingZone = "pelouse"
            for (r in parts) s.addZone(Vec2(r[0], r[1]), Vec2(r[2], r[3]))
        }
        // allées : vers la porte d'entrée et vers le garage
        val entry = g0.firstOrNull { it.kind == "entree" }
        if (prog.driveway && entry != null) {
            s.pendingZone = "allee"
            val ex = entry.center.x
            s.addZone(Vec2(ex - 0.6f, py0), Vec2(ex + 0.6f, entry.y0 - 0.12f))
            g0.firstOrNull { it.kind == "garage" }?.let { gg -> s.addZone(Vec2(gg.x0 + 0.2f, py0), Vec2(gg.x1 - 0.2f, gg.y0 - 0.12f)) }
        }
        if (prog.vegetable) { s.pendingZone = "potager"; s.addZone(Vec2(px1 - 5.5f, py1 - 4.5f), Vec2(px1 - 1.0f, py1 - 1.0f)) }
        // haie ou clôture, avec un portail sur la rue
        val fence = if (prog.fence.isNotEmpty() && ext?.hedge != null) (if (ext.hedge) "haie" else "cloture") else prog.fence
        if (fence.isNotEmpty()) {
            s.wallKind = fence
            s.addWall(Vec2(px0, py0), Vec2(px0, py1)); s.addWall(Vec2(px0, py1), Vec2(px1, py1)); s.addWall(Vec2(px1, py1), Vec2(px1, py0))
            val gate = (g0.firstOrNull { it.kind == "garage" }?.center?.x ?: entry?.center?.x ?: (px0 + px1) / 2f)
            val gw = if (g0.any { it.kind == "garage" }) 4f else 1.4f
            s.wallKind = "cloture"
            if (gate - gw / 2f > px0 + 0.3f) s.addWall(Vec2(px0, py0), Vec2(gate - gw / 2f, py0))
            if (gate + gw / 2f < px1 - 0.3f) s.addWall(Vec2(gate + gw / 2f, py0), Vec2(px1, py0))
            s.wallKind = "mur"
            if (prog.furnish) { val pt = FurnitureCatalog.byId("portail"); p.furniture.add(Furniture(p.newId(), "portail", gate, py0, 0f, gw, pt.d, pt.h, pt.color, pt.color2)) }
        }
        if (prog.furnish) {
            if (prog.sauna) {
                // au fond du jardin, au milieu (décalé si le potager occupe le coin droit)
                val sa = FurnitureCatalog.byId("sauna")
                val x = (px0 + px1) / 2f - if (prog.vegetable) 1.5f else 0f
                p.furniture.add(Furniture(p.newId(), "sauna", x, py1 - 1.8f, 180f, sa.w, sa.d, sa.h, sa.color, sa.color2))
            }
            if (prog.shed) { val a = FurnitureCatalog.byId("abri_jardin"); p.furniture.add(Furniture(p.newId(), "abri_jardin", px0 + 2.2f, py1 - 1.9f, 180f, a.w, a.d, a.h, a.color, a.color2)) }
            if (prog.carport) {
                val c = FurnitureCatalog.byId("carport")
                val x = if (g0.any { it.kind == "garage" }) hx1 + 2.2f else hx1 - 1.8f
                if (x + 1.7f < px1) p.furniture.add(Furniture(p.newId(), "carport", x, py0 + 3.2f, 0f, c.w, c.d, c.h, c.color, c.color2))
            }
            if (prog.trees || ext?.trees == true) {
                val tr = FurnitureCatalog.byId("arbre_fruitier")
                for ((k, x) in listOf(px0 + 3f, px1 - 3f).withIndex()) {
                    val y = py1 - 3f - k * 2.5f
                    if (pool == null || y < pool[1] - 2f || y > pool[3] + 2f || x < pool[0] - 2f || x > pool[2] + 2f)
                        p.furniture.add(Furniture(p.newId(), "arbre_fruitier", x, y, 0f, tr.w, tr.d, tr.h, tr.color, tr.color2))
                }
            }
            // mobilier de jardin repéré dans les inspirations : de part et d'autre de la terrasse
            if (ext != null && ext.items.isNotEmpty()) {
                val taken = ArrayList<FloatArray>()
                terrace?.let { taken.add(it) }
                pool?.let { taken.add(it) }
                val ty = (terrace?.let { (it[1] + it[3]) / 2f } ?: (D + 2f))
                var lx = (terrace?.get(0) ?: day.center.x) - 1.2f
                var rx = (terrace?.get(2) ?: day.center.x) + 1.2f
                for (t in ext.items) {
                    val ft = FurnitureCatalog.byId(t)
                    if (ft.id != t) continue
                    for (side in 0..1) {
                        val x = if (side == 0) lx - ft.w / 2f else rx + ft.w / 2f
                        val r = floatArrayOf(x - ft.w / 2f, ty - ft.d / 2f, x + ft.w / 2f, ty + ft.d / 2f)
                        if (r[0] < px0 + 0.5f || r[2] > px1 - 0.5f || r[1] < D + 0.2f || r[3] > py1 - 0.5f) continue
                        if (taken.any { o -> r[0] < o[2] && r[2] > o[0] && r[1] < o[3] && r[3] > o[1] }) continue
                        p.furniture.add(Furniture(p.newId(), t, x, ty, 0f, ft.w, ft.d, ft.h, ft.color, ft.color2, false, ft.elevation))
                        taken.add(r)
                        if (side == 0) lx = r[0] - 0.8f else rx = r[2] + 0.8f
                        break
                    }
                }
            }
        }
    }

    // ================================================================== entrée

    /** Les trois variantes, de la mieux notée à la moins bien notée. */
    fun generate(prog: HouseProgram): List<HouseVariant> {
        val count = variants(need(prog), prog).size
        val out = ArrayList<HouseVariant>()
        for (i in 0 until count) {
            // échelle des pièces ajustée pour approcher la surface visée
            var scale = when (prog.budget) { "econome" -> 0.9f; "luxe" -> 1.1f; else -> 1f }
            var n = need(prog, scale)
            if (prog.area > 0f) for (k in 0 until 5) {
                val hab = measure(variants(n, prog)[i].third, n, stairOf(prog))
                val r = prog.area / max(1f, hab)
                if (abs(r - 1f) < 0.03f) break
                scale = (scale * (1f + (r - 1f) * 1.1f)).coerceIn(0.5f, 2.2f)
                n = need(prog, scale)
            }
            val (id, td, levels) = variants(n, prog)[i]
            val (title, desc) = td.split('|').let { it[0] to it.getOrElse(1) { "" } }
            try { out.add(realize(prog, n, levels, id, title, desc)) } catch (e: Exception) { e.printStackTrace() }
        }
        return out.sortedByDescending { it.score + preference(prog, it.id) }
    }

    /** Bonus de classement pour les variantes qui suivent les envies (suite au rez-de-chaussée, budget…). */
    private fun preference(prog: HouseProgram, id: String): Int {
        var b = 0
        if (prog.levels >= 2 && prog.suite && prog.suiteLevel == 0 && id == "suite_rdc") b += 15
        if (prog.levels >= 2 && prog.suite && prog.suiteLevel == 1 && id != "suite_rdc") b += 15
        if (prog.levels >= 2 && prog.kidsLevel == 0 && id == "suite_rdc") b -= 15
        if (prog.budget == "econome" && id.startsWith("compacte")) b += 15
        return b
    }

    /** Remeuble une pièce (meubles non verrouillés remplacés), avec une variante de disposition. */
    fun refurnish(p: Project, face: RoomDetector.Face, li: Int, seed: Int): Int {
        val inRoom = RoomPlanner.furnitureIn(face.points, p.furnitureOf(li)).filter { !it.locked && it.type !in HomeCinema.cinemaTypes && !it.type.startsWith("escalier") }
        val name = p.roomName(face)
        val cat = RoomPlanner.category(name, face.area, inRoom.map { it.type })
        val types = inRoom.map { it.type }.distinct()
        val base = if (types.isNotEmpty()) types.map { t -> t to inRoom.count { it.type == t } } else RoomPlanner.essentials(cat, face.area)
        val rnd = java.util.Random(seed.toLong() * 7919L + face.key.hashCode())
        val specs = base.toMutableList()
        // variantes : canapé d'angle ou droit, ordre de pose différent
        for (i in specs.indices) {
            val (t, c) = specs[i]
            if (t == "canape" && rnd.nextBoolean() && face.area > 18f) specs[i] = "canape_angle" to c
            else if (t == "canape_angle" && rnd.nextBoolean()) specs[i] = "canape" to c
            else if (t == "table" && rnd.nextInt(3) == 0) specs[i] = "table_ronde" to c
        }
        val keepColors = inRoom.associate { it.type to (it.color to it.color2) }
        p.furniture.removeAll { f -> inRoom.any { it.id == f.id } }
        val head = specs.take(2)
        val tail = specs.drop(2).shuffled(rnd)
        val ps = (head + tail).map { (t, c) -> val s = RoomPlanner.sizeFor(t, face.points); PieceSpec(t, s[0], s[1], s[2], c) }
        val existing = RoomPlanner.furnitureIn(face.points, p.furnitureOf(li))
        var n = 0
        for (q in RoomPlanner.layout(face.points, p.wallsOf(li), p.openingsOf(li), existing, ps)) {
            val sp = ps[q.spec]
            val cat2 = FurnitureCatalog.byId(sp.type)
            val (c1, c2) = keepColors[sp.type] ?: (cat2.color to cat2.color2)
            p.furniture.add(Furniture(p.newId(), sp.type, q.x, q.y, q.rotation, q.w, q.d, sp.h, c1, c2, false, cat2.elevation))
            n++
        }
        p.revision++
        return n
    }

    fun describe(v: HouseVariant): String = String.format(Locale.FRANCE, "%s · %.0f m² · note %d/100", v.title, v.area, v.score)

    @Suppress("unused")
    private fun ceilTo(v: Float, step: Float) = ceil(v / step) * step
}
