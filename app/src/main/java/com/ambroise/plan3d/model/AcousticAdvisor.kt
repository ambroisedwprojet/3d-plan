package com.ambroise.plan3d.model

import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

/** Une proposition pour améliorer l'acoustique d'une pièce. */
class AcAction(
    val kind: String,
    val title: String,
    val detail: String,
    val comfort: String,
    /** 0 = agréable ou neutre, 1 = discret, 2 = prend de la place ou change la déco. */
    val comfortCost: Int,
    val priceLo: Int,
    val priceHi: Int,
    val add: List<Furniture> = emptyList(),
    /** Meubles déplacés : id → (nouveau centre, rotation). */
    val move: Map<Long, Pair<Vec2, Float>> = emptyMap()
) {
    var gain = 0
    var scoreAfter = 0
    var rtAfter = 0f
    var include = true
    val price: String get() = if (priceHi <= 0) "gratuit" else "${priceLo}–${priceHi} €"
}

class AcPlan(val actions: List<AcAction>, val before: AcResult, val after: AcResult) {
    val priceLo: Int get() = actions.filter { it.include }.sumOf { it.priceLo }
    val priceHi: Int get() = actions.filter { it.include }.sumOf { it.priceHi }
}

/**
 * Propositions d'aménagement pour l'acoustique, en gardant le confort :
 * passages d'au moins 90 cm, portes et fenêtres dégagées, rien entre le canapé et la télé.
 */
object AcousticAdvisor {

    private var tempId = -1000L
    private fun tid() = tempId--

    private fun f1(v: Float) = String.format(Locale.FRANCE, "%.1f", v)
    private fun f2(v: Float) = String.format(Locale.FRANCE, "%.2f", v)

    /** Nom parlant d'un mur : celui du canapé, de la télé, du lit, ou son orientation. */
    fun wallLabel(p: Project, e: AcEdge, furniture: List<Furniture>): String {
        fun against(vararg types: String) = furniture.any { f -> f.type in types && abs(e.depth(f.localToPlan(0f, -f.d / 2f))) < 0.35f && e.s(f.center) in 0f..e.len }
        if (against("canape", "canape_angle")) return "le mur derrière le canapé"
        if (against("tv", "meuble_tv", "ecran_projection")) return "le mur de la télé"
        if (against("lit", "tete_lit")) return "le mur derrière le lit"
        val out = e.n * -1f
        val bearing = ((Geo.deg(atan2(out.x, -out.y)) - p.north) % 360f + 360f) % 360f
        val dir = when {
            bearing < 45f || bearing >= 315f -> "nord"
            bearing < 135f -> "est"
            bearing < 225f -> "sud"
            else -> "ouest"
        }
        return "le mur $dir"
    }

    // ================================================================== place libre

    private val noBlock = setOf("tapis", "tapis_rond", "suspension", "nuage_acoustique", "ciel_etoile", "enceinte_plafond", "videoprojecteur")
    private val wallItems = setOf("panneau_acoustique", "tableau_acoustique", "panneau_tasseaux", "diffuseur", "enceinte_murale", "miroir_mural", "rideau", "ecran_projection")

    class Space(val r: AcRoom, val furniture: List<Furniture>) {
        val inRoom = Acoustics.furnitureIn(r, furniture)
        val obstacles: List<List<Vec2>> = inRoom.filter { it.type !in noBlock && it.elevation < 1.2f && it.type !in wallItems }.map { it.corners() }

        fun inside(cs: List<Vec2>): Boolean {
            for (i in cs.indices) {
                if (!r.inside(cs[i])) return false
                if (!r.inside((cs[i] + cs[(i + 1) % cs.size]) * 0.5f)) return false
            }
            return r.poly.none { q -> Geo.pointInPolygon(q, cs) }
        }

        /** Meuble au sol : dans la pièce, sans chevaucher, portes dégagées ; [front] = zone à garder libre devant. */
        fun floorFits(f: Furniture, front: Float = 0f, margin: Float = 0.02f): Boolean {
            val cs = f.corners()
            if (!inside(cs)) return false
            val cm = listOf(f.localToPlan(-f.w / 2 - margin, -f.d / 2 - margin), f.localToPlan(f.w / 2 + margin, -f.d / 2 - margin),
                f.localToPlan(f.w / 2 + margin, f.d / 2 + margin), f.localToPlan(-f.w / 2 - margin, f.d / 2 + margin))
            if (obstacles.any { RoomPlanner.overlap(cm, it) }) return false
            if (r.doorZones.any { RoomPlanner.overlap(cm, it) }) return false
            if (r.windowZones.any { (z, sill) -> f.elevation + f.h > sill - 0.02f && f.elevation < sill + 1.5f && RoomPlanner.overlap(cm, z) }) return false
            if (front > 0f) {
                val zone = listOf(f.localToPlan(-f.w / 2, f.d / 2 + 0.02f), f.localToPlan(f.w / 2, f.d / 2 + 0.02f),
                    f.localToPlan(f.w / 2, f.d / 2 + front), f.localToPlan(-f.w / 2, f.d / 2 + front))
                if (obstacles.any { RoomPlanner.overlap(zone, it) }) return false
                if (zone.any { !r.inside(it) }) return false
            }
            return true
        }

        /** Morceaux libres d'un mur dans la bande de hauteur [y0, y1] (ouvertures et meubles collés exclus). */
        fun freeSpans(e: AcEdge, y0: Float, y1: Float, ignore: Set<String> = emptySet()): List<Pair<Float, Float>> {
            val blocks = ArrayList<Pair<Float, Float>>()
            for (o in e.openings) if (o.y1 > y0 && o.y0 < y1) blocks.add(o.s0 - (if (o.window) 0.08f else 0.15f) to o.s1 + (if (o.window) 0.08f else 0.15f))
            for (f in inRoom) {
                if (f.type in ignore) continue
                if (f.elevation + f.h < y0 || f.elevation > y1) continue
                val cs = f.corners()
                if (cs.none { abs(e.depth(it)) < 0.4f }) continue
                val ss = cs.map { e.s(it) }
                blocks.add(ss.minOrNull()!! - 0.05f to ss.maxOrNull()!! + 0.05f)
            }
            blocks.sortBy { it.first }
            val out = ArrayList<Pair<Float, Float>>()
            var cur = 0.1f
            for ((a, b) in blocks) {
                if (a > cur) out.add(cur to min(a, e.len - 0.1f))
                cur = max(cur, b)
            }
            if (cur < e.len - 0.1f) out.add(cur to e.len - 0.1f)
            return out.filter { it.second - it.first > 0.3f }
        }
    }

    fun wallPiece(type: String, e: AcEdge, s: Float, w: Float, h: Float, d: Float, elevation: Float, c1: Int, c2: Int, name: String? = null): Furniture {
        val c = e.at(s, d / 2f + 0.005f)
        return Furniture(tid(), type, c.x, c.y, e.facing, w, d, h, c1, c2, false, elevation, name = name)
    }

    // ================================================================== propositions

    private fun rugAction(p: Project, sp: Space, res: AcResult, set: RoomAcoustic): AcAction? {
        val r = sp.r
        if (sp.inRoom.any { (it.type == "tapis" || it.type == "tapis_rond") && it.w * it.d >= 2f }) return null
        if (Acoustics.materials(p, r, set).floor.alpha[3] > 0.3f) return null
        val sofa = sp.inRoom.firstOrNull { it.type == "canape" || it.type == "canape_angle" }
        val bed = sp.inRoom.firstOrNull { it.type == "lit" || it.type == "lit_simple" }
        val tv = sp.inRoom.firstOrNull { it.type == "tv" || it.type == "meuble_tv" }
        val sizes = listOf(3.0f to 2.0f, 2.4f to 1.7f, 2.0f to 1.4f, 1.6f to 1.2f)
        for ((w, d) in sizes) {
            if (w * d > r.area * 0.45f) continue
            val (c, rot) = when {
                bed != null -> bed.localToPlan(0f, bed.d * 0.2f) to bed.rotation
                sofa != null -> {
                    val front = sofa.localToPlan(0f, sofa.d / 2f)
                    val dist = if (tv != null) max(0.8f, (tv.center - front).dot(Vec2(-sofa.rad().let { kotlin.math.sin(it) }, kotlin.math.cos(sofa.rad()))) / 2f) else 0.9f
                    sofa.localToPlan(0f, sofa.d / 2f + min(dist, d / 2f + 0.1f) - 0.15f) to sofa.rotation
                }
                else -> r.centroid to Geo.deg(atan2(r.axisU.y, r.axisU.x))
            }
            val rug = Furniture(tid(), "tapis", c.x, c.y, rot, if (bed != null) max(w, bed.w + 0.8f) else w, d, 0.025f,
                0xFFB8A99A.toInt(), 0xFF8F7F70.toInt(), name = "Tapis épais")
            val cs = rug.corners()
            if (!sp.inside(cs)) continue
            if (r.doorZones.any { RoomPlanner.overlap(cs, it) }) continue
            return AcAction("tapis", "Un grand tapis épais", "${f1(rug.w)} × ${f1(rug.d)} m, à poils mi-longs ou bouclé, avec une sous-couche feutrée.",
                "Plus chaleureux sous les pieds", 0, 120, 350, listOf(rug))
        }
        return null
    }

    private fun curtainAction(p: Project, sp: Space): AcAction? {
        val r = sp.r
        val adds = ArrayList<Furniture>()
        for (e in r.edges) for (o in e.openings) {
            if (!o.window) continue
            val mid = e.at((o.s0 + o.s1) / 2f, 0.1f)
            if (sp.inRoom.any { it.type == "rideau" && it.center.dist(mid) < 0.6f + it.w / 2f }) continue
            val h = min(r.height - 0.05f, o.y1 + 0.25f)
            for (extra in floatArrayOf(0.5f, 0.2f)) {
                val w = o.s1 - o.s0 + extra
                val s = (o.s0 + o.s1) / 2f
                val spans = sp.freeSpans(e, 0f, h, setOf("radiateur"))
                // le rideau peut passer devant sa propre fenêtre : on vérifie seulement les autres obstacles
                val blocked = e.openings.any { it !== o && !(it.s1 < s - w / 2 || it.s0 > s + w / 2) } ||
                    sp.inRoom.any { f -> f.h + f.elevation > 1.0f && f.type !in wallItems && f.corners().any { abs(e.depth(it)) < 0.3f && e.s(it) in (s - w / 2)..(s + w / 2) } }
                if (blocked || s - w / 2 < 0f || s + w / 2 > e.len) continue
                if (spans.isEmpty() && e.len < w) continue
                adds.add(wallPiece("rideau", e, s, w, h, 0.12f, 0f, 0xFF5B6770.toInt(), 0xFF7A858D.toInt(), "Rideau épais"))
                break
            }
        }
        if (adds.isEmpty()) return null
        val n = adds.size
        return AcAction("rideaux", if (n == 1) "Un rideau épais à la fenêtre" else "Des rideaux épais aux $n fenêtres",
            "Velours ou lin lourd, plissés, du plafond au sol : ils absorbent bien plus qu'un voilage.",
            "Tirés le soir, ouverts le jour : la lumière reste", 0, 60 * n, 160 * n, adds)
    }

    /** Points du mur où le son de la télé rebondit vers le canapé (premières réflexions). */
    private fun reflectionS(e: AcEdge, src: Vec2, seat: Vec2): Float? {
        val ds = e.depth(src); val dm = e.depth(seat)
        if (ds <= 0.05f || dm <= 0.05f) return null
        val s = e.s(src) + (e.s(seat) - e.s(src)) * ds / (ds + dm)
        return if (s in 0.3f..(e.len - 0.3f)) s else null
    }

    private fun panelActions(p: Project, sp: Space, res: AcResult): List<AcAction> {
        val r = sp.r
        val out = ArrayList<AcAction>()
        val seat = res.seat
        val tv = sp.inRoom.firstOrNull { it.type == "tv" || it.type == "meuble_tv" || it.type == "ecran_projection" }
        val flutterEdges = res.flutters.map { f -> if (f.bare1 >= f.bare2) f.e1 else f.e2 }.toSet()
        val tried = HashSet<Int>()
        val order = r.edges.sortedByDescending { e ->
            (if (e.index in flutterEdges) 10f else 0f) + Acoustics.bareFraction(e, sp.inRoom) * e.len
        }
        for (e in order) {
            if (out.size >= 3) break
            if (e.len < 1.0f || !tried.add(e.index)) continue
            val y0 = 0.95f; val h = 0.7f
            val spans = sp.freeSpans(e, y0 - 0.05f, y0 + h + 0.05f)
            if (spans.isEmpty()) continue
            // vise le point de réflexion télé → canapé, sinon le milieu du plus grand espace libre
            val target = if (seat != null && tv != null) reflectionS(e, tv.center, seat) else null
            val span = spans.maxByOrNull { sp0 -> (sp0.second - sp0.first) + if (target != null && target in sp0.first..sp0.second) 5f else 0f } ?: continue
            val avail = span.second - span.first
            val two = avail >= 2.3f
            val pw = if (avail >= 1.1f) 1.0f else if (avail >= 0.7f) 0.6f else continue
            val total = if (two) pw * 2 + 0.15f else pw
            val center = (target ?: (span.first + span.second) / 2f).coerceIn(span.first + total / 2f, span.second - total / 2f)
            val adds = ArrayList<Furniture>()
            val ph = if (pw >= 1f) h else 0.6f
            if (two) {
                adds.add(wallPiece("tableau_acoustique", e, center - (pw + 0.15f) / 2f, pw, ph, 0.04f, y0, 0xFF8FA39B.toInt(), 0xFFB9925F.toInt(), "Tableau acoustique"))
                adds.add(wallPiece("tableau_acoustique", e, center + (pw + 0.15f) / 2f, pw, ph, 0.04f, y0, 0xFFA39B8F.toInt(), 0xFFB9925F.toInt(), "Tableau acoustique"))
            } else adds.add(wallPiece("tableau_acoustique", e, center, pw, ph, 0.04f, y0, 0xFF8FA39B.toInt(), 0xFFB9925F.toInt(), "Tableau acoustique"))
            val where = wallLabel(p, e, sp.inRoom)
            val why = when {
                e.index in flutterEdges -> "Casse l'écho entre ce mur et celui d'en face."
                target != null -> "Placé là où le son de la télé rebondit vers le canapé."
                else -> "Absorbe le médium et l'aigu, là où les voix rebondissent."
            }
            out.add(AcAction("panneaux", "${adds.size} tableau${if (adds.size > 1) "x" else ""} acoustique${if (adds.size > 1) "s" else ""} sur $where",
                "$why ${f1(pw)} × ${f1(ph)} m, 4 cm d'épaisseur, toile imprimée au motif de ton choix.",
                "Décoratif, à hauteur des yeux", 0, 90 * adds.size, 180 * adds.size, adds))
        }
        return out
    }

    private fun bookshelfAction(p: Project, sp: Space, res: AcResult): AcAction? {
        val r = sp.r
        val flutterEdges = res.flutters.flatMap { listOf(it.e1, it.e2) }.toSet()
        var best: Pair<Furniture, AcEdge>? = null
        var bestScore = -1f
        for (e in r.edges) {
            if (e.len < 1.4f) continue
            for (w in floatArrayOf(1.6f, 1.2f, 0.8f)) {
                var s = w / 2f + 0.15f
                while (s <= e.len - w / 2f - 0.15f) {
                    val c = e.at(s, 0.18f)
                    val f = Furniture(tid(), "bibliotheque", c.x, c.y, e.facing, w, 0.35f, min(2.0f, r.height - 0.3f), 0xFFE8E2D6.toInt(), 0xFFF2EEE8.toInt(), name = "Bibliothèque")
                    if (sp.floorFits(f, front = 0.9f)) {
                        val score = w + (if (e.index in flutterEdges) 3f else 0f) - abs(s - e.len / 2f) * 0.2f
                        if (score > bestScore) { bestScore = score; best = f to e }
                    }
                    s += 0.2f
                }
                if (best != null) break
            }
        }
        val (f, e) = best ?: return null
        return AcAction("bibliotheque", "Une bibliothèque remplie sur ${wallLabel(p, e, sp.inRoom)}",
            "${f1(f.w)} m de large, 35 cm de profondeur : les livres de tailles différentes absorbent et éparpillent le son.",
            "Du rangement en plus, 90 cm de passage gardés devant", 1, 120, 400, listOf(f))
    }

    private fun slatsAction(p: Project, sp: Space): AcAction? {
        val r = sp.r
        val h = min(2.4f, r.height - 0.1f)
        var best: Pair<Furniture, AcEdge>? = null
        var bestLen = 0f
        for (e in r.edges) {
            val spans = sp.freeSpans(e, 1.0f, h, setOf("canape", "canape_angle", "meuble_tv", "commode", "buffet", "console", "lit", "tete_lit"))
            for ((a, b) in spans) {
                val len = b - a
                if (len < 1.2f || len <= bestLen) continue
                // vérifie qu'aucune ouverture ne coupe le bas du panneau
                val w = if (len >= 2.5f) 2.4f else 1.2f
                val s = (a + b) / 2f
                if (e.openings.any { it.s1 > s - w / 2 && it.s0 < s + w / 2 }) continue
                bestLen = len
                best = wallPiece("panneau_tasseaux", e, s, w, h, 0.03f, 0f, 0xFFB0835A.toInt(), 0xFF1F1F1F.toInt(), "Panneau de tasseaux") to e
            }
        }
        val (f, e) = best ?: return null
        val n = (f.w / 0.6f).toInt()
        return AcAction("tasseaux", "Des tasseaux de bois sur ${wallLabel(p, e, sp.inRoom)}",
            "${f1(f.w)} m de lames de bois sur feutre noir : absorbe et donne un son chaleureux.",
            "Change la déco (bois au mur)", 1, 150 * n / 2, 300 * n / 2, listOf(f))
    }

    private fun cloudAction(sp: Space, res: AcResult): AcAction? {
        val r = sp.r
        if (r.height < 2.35f) return null
        if (sp.inRoom.any { it.type == "nuage_acoustique" }) return null
        val target = res.seat ?: sp.inRoom.firstOrNull { it.type == "table" || it.type == "table_ronde" }?.center ?: r.centroid
        for (size in floatArrayOf(1.2f, 0.9f)) {
            val f = Furniture(tid(), "nuage_acoustique", target.x, target.y, Geo.deg(atan2(r.axisU.y, r.axisU.x)), size, size, 0.2f,
                0xFFEDEBE6.toInt(), 0xFF9A9A9A.toInt(), false, r.height - 0.2f, name = "Nuage acoustique")
            if (!sp.inside(f.corners())) continue
            if (sp.inRoom.any { it.type == "suspension" && f.contains(it.center, 0.2f) }) continue
            return AcAction("nuage", "Un nuage acoustique au plafond", "${f1(size)} × ${f1(size)} m suspendu à 15 cm du plafond, au-dessus de ${if (res.seat != null) "la place principale" else "la pièce"}.",
                "Discret, rien ne change au sol", 0, 150, 350, listOf(f))
        }
        return null
    }

    private fun trapsAction(sp: Space, res: AcResult): AcAction? {
        val r = sp.r
        val lim = if (res.usage.id == "cinema" || res.usage.id == "musique") 1.3f else 1.5f
        if (res.rt[0] / max(0.05f, res.mid) <= lim && res.seatBass < 6f && !(res.boomy.isNotEmpty() && res.usage.id in setOf("cinema", "musique"))) return null
        val adds = ArrayList<Furniture>()
        val n = r.poly.size
        val corners = ArrayList<Pair<Vec2, Vec2>>()
        for (i in 0 until n) {
            val prev = r.poly[(i - 1 + n) % n]; val cur = r.poly[i]; val next = r.poly[(i + 1) % n]
            val a = (prev - cur).normalized(); val b = (next - cur).normalized()
            if (abs(a.dot(b)) > 0.3f) continue
            val bis = (a + b).normalized()
            if (!r.inside(cur + bis * 0.3f)) continue
            corners.add(cur to bis)
        }
        val src = Acoustics.mainSources(r, sp.inRoom).first.firstOrNull()
        val sorted = if (src != null) corners.sortedBy { it.first.dist(src) } else corners
        for ((c, bis) in sorted) {
            if (adds.size >= 2) break
            val pos = c + bis * 0.29f
            val f = Furniture(tid(), "piege_basses", pos.x, pos.y, Geo.deg(atan2(-bis.x, bis.y)) + 45f, 0.4f, 0.4f, min(2.0f, r.height - 0.1f),
                0xFF3D4449.toInt(), 0xFF2A2F33.toInt(), name = "Piège à basses")
            if (!sp.floorFits(f)) continue
            if (adds.any { it.center.dist(pos) < 0.8f }) continue
            adds.add(f)
        }
        if (adds.isEmpty()) return null
        return AcAction("pieges", "${adds.size} piège${if (adds.size > 1) "s" else ""} à basses dans les angles",
            "Colonnes absorbantes de 40 cm dans les coins, là où les basses s'accumulent le plus.",
            "Prend un peu de place dans les angles", 1, 100 * adds.size, 250 * adds.size, adds)
    }

    private fun moveSeatAction(sp: Space, res: AcResult): AcAction? {
        val r = sp.r
        if (res.seatBass < 5f) return null
        val sofa = sp.inRoom.firstOrNull { it.type == "canape" || it.type == "canape_angle" || it.type == "fauteuil_cinema" } ?: return null
        val (srcs, sz) = Acoustics.mainSources(r, sp.inRoom)
        if (srcs.isEmpty()) return null
        val ms = Acoustics.modes(r, 200f)
        val others = Space(r, sp.furniture.filter { it.id != sofa.id && !(it.type == "table_basse" && it.center.dist(sofa.center) < 2f) })
        val fwd = Vec2(-kotlin.math.sin(sofa.rad()), kotlin.math.cos(sofa.rad()))
        var best: Furniture? = null
        var bestStd = res.seatBass
        var off = -0.6f
        while (off <= 0.61f) {
            if (abs(off) > 0.05f) {
                val m = sofa.copy(sofa.id)
                m.x = sofa.x + fwd.x * off; m.y = sofa.y + fwd.y * off
                if (others.floorFits(m)) {
                    val seat = m.localToPlan(0f, m.d * 0.12f)
                    val std = Acoustics.irregularity(Acoustics.bassResponse(r, srcs, sz, seat, 1.1f, res.rt[0], ms))
                    if (std < bestStd - 1f) { bestStd = std; best = m }
                }
            }
            off += 0.1f
        }
        val m = best ?: return null
        val d = (m.center - sofa.center).dot(fwd)
        val cm = abs(d * 100f).toInt()
        return AcAction("deplacer", (if (d > 0) "Avancer" else "Reculer") + " le canapé de $cm cm",
            "Les basses y sont plus régulières : ±${f1(bestStd)} dB au lieu de ±${f1(res.seatBass)} dB.",
            "Le canapé bouge de $cm cm", 1, 0, 0, move = mapOf(sofa.id to (m.center to m.rotation)))
    }

    private fun headboardAction(sp: Space, res: AcResult): AcAction? {
        if (res.usage.id != "chambre") return null
        val bed = sp.inRoom.firstOrNull { it.type == "lit" || it.type == "lit_simple" } ?: return null
        if (sp.inRoom.any { it.type == "tete_lit" }) return null
        val c = bed.localToPlan(0f, -bed.d / 2f - 0.05f)
        val f = Furniture(tid(), "tete_lit", c.x, c.y, bed.rotation, bed.w + 0.2f, 0.08f, 1.2f, 0xFF8C8F8A.toInt(), 0xFF6E716C.toInt(), name = "Tête de lit capitonnée")
        return AcAction("tete_lit", "Une tête de lit capitonnée", "En tissu épais, ${f1(f.w)} m de large : absorbe derrière la tête, là où l'on parle.",
            "Confortable pour lire au lit", 0, 150, 400, listOf(f))
    }

    private fun plantAction(sp: Space): AcAction? {
        val r = sp.r
        val n = r.poly.size
        for (i in 0 until n) {
            val cur = r.poly[i]
            val bis = ((r.poly[(i - 1 + n) % n] - cur).normalized() + (r.poly[(i + 1) % n] - cur).normalized()).normalized()
            val pos = cur + bis * 0.6f
            val f = Furniture(tid(), "grande_plante", pos.x, pos.y, 0f, 0.8f, 0.8f, 1.9f, 0xFFE8E2D6.toInt(), 0xFF4E7A4A.toInt(), name = "Grande plante")
            if (sp.floorFits(f)) return AcAction("plante", "Une grande plante dans un angle", "Le feuillage éparpille un peu le son et casse les angles nus.",
                "Agréable, apporte de la vie", 0, 40, 120, listOf(f))
        }
        return null
    }

    fun candidates(p: Project, r: AcRoom, set: RoomAcoustic, cur: List<Furniture>, res: AcResult, done: Set<String>): List<AcAction> {
        val sp = Space(r, cur)
        val out = ArrayList<AcAction>()
        val tooDead = res.mid < res.usage.lo * 0.9f
        if (!tooDead) {
            if ("tapis" !in done) rugAction(p, sp, res, set)?.let { out.add(it) }
            if ("rideaux" !in done) curtainAction(p, sp)?.let { out.add(it) }
            if (done.count { it == "panneaux" } < 4) out.addAll(panelActions(p, sp, res))
            if ("bibliotheque" !in done) bookshelfAction(p, sp, res)?.let { out.add(it) }
            if ("tasseaux" !in done) slatsAction(p, sp)?.let { out.add(it) }
            if ("nuage" !in done) cloudAction(sp, res)?.let { out.add(it) }
            if ("tete_lit" !in done) headboardAction(sp, res)?.let { out.add(it) }
            if ("plante" !in done) plantAction(sp)?.let { out.add(it) }
        }
        if ("pieges" !in done) trapsAction(sp, res)?.let { out.add(it) }
        if ("deplacer" !in done) moveSeatAction(sp, res)?.let { out.add(it) }
        return out
    }

    /** Meubles après les actions (ajouts et déplacements). */
    fun furnitureAfter(base: List<Furniture>, actions: List<AcAction>): List<Furniture> {
        val moves = HashMap<Long, Pair<Vec2, Float>>()
        for (a in actions) if (a.include) moves.putAll(a.move)
        val out = ArrayList<Furniture>()
        for (f in base) {
            val m = moves[f.id]
            if (m == null) out.add(f) else out.add(f.copy(f.id).apply { x = m.first.x; y = m.first.y; rotation = m.second })
        }
        for (a in actions) if (a.include) out.addAll(a.add)
        return out
    }

    private fun goodEnough(res: AcResult): Boolean =
        res.score >= 82 && res.issues.none { it.severity >= 2 } && res.mid <= res.usage.hi * 1.05f

    /** Plan d'amélioration : [mode] "min" (le moins de changements) ou "best" (le meilleur résultat). */
    fun plan(p: Project, r: AcRoom, set: RoomAcoustic, mode: String): AcPlan {
        val base = p.furnitureOf(r.level)
        val before = Acoustics.analyze(p, r, set, base)
        var cur: List<Furniture> = base
        var now = Acoustics.analyze(p, r, set, cur, withNeighbors = false)
        val picked = ArrayList<AcAction>()
        val done = ArrayList<String>()
        val steps = if (mode == "min") 5 else 9
        repeat(steps) {
            if (mode == "min" && goodEnough(now)) return@repeat
            val cands = candidates(p, r, set, cur, now, done.toSet())
            var best: AcAction? = null
            var bestVal = -Float.MAX_VALUE
            for (a in cands) {
                val after = Acoustics.analyze(p, r, set, furnitureAfter(cur, listOf(a)), withNeighbors = false)
                a.gain = after.score - now.score
                a.scoreAfter = after.score
                a.rtAfter = after.mid
                val price = (a.priceLo + a.priceHi) / 2f
                val v = if (mode == "min") a.gain / (1f + 0.6f * a.comfortCost + price / 400f) else a.gain - 1.5f * a.comfortCost - price / 1500f
                if (a.gain >= (if (mode == "min") 2 else 1) && v > bestVal) { bestVal = v; best = a }
            }
            val b = best ?: return@repeat
            picked.add(b)
            done.add(b.kind)
            cur = furnitureAfter(cur, listOf(b))
            now = Acoustics.analyze(p, r, set, cur, withNeighbors = false)
        }
        val after = Acoustics.analyze(p, r, set, cur)
        return AcPlan(picked, before, after)
    }

    /** Applique les propositions retenues au projet (nouveaux identifiants, déplacements). */
    fun apply(p: Project, actions: List<AcAction>): Int {
        var n = 0
        for (a in actions) {
            if (!a.include) continue
            for ((id, m) in a.move) p.furn(id)?.let { it.x = m.first.x; it.y = m.first.y; it.rotation = m.second; n++ }
            for (f in a.add) { p.furniture.add(f.copy(p.newId())); n++ }
        }
        if (n > 0) p.revision++
        return n
    }

    fun summary(plan: AcPlan): String {
        val b = plan.before; val a = plan.after
        return "${f2(b.mid)} s → ${f2(a.mid)} s · note ${b.score} → ${a.score}/100"
    }
}
