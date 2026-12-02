package com.ambroise.plan3d.model

import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/** Réglages du home cinéma d'une pièce. */
class CinemaSetup(
    var key: String,
    var level: Int,
    var ax: Float,
    var ay: Float,
    /** "dedie" (pièce dédiée) ou "salon" (on garde les meubles, le canapé sert de rang). */
    var mode: String = "dedie",
    /** "projecteur" ou "tv". */
    var display: String = "projecteur",
    /** Mur de l'écran (indice du bord), -1 = automatique. */
    var wall: Int = -1,
    /** Diagonale en pouces, 0 = automatique. */
    var diag: Float = 0f,
    /** "16:9" ou "2.35". */
    var aspect: String = "16:9",
    /** Angle de vision visé (degrés). */
    var angle: Int = 36,
    var layout: String = "5.1.2",
    var subs: Int = 1,
    /** "colonnes", "pieds" ou "encastrees". */
    var speakers: String = "colonnes",
    var rows: Int = 1,
    /** "fauteuils" ou "canape". */
    var seating: String = "fauteuils",
    var panels: Boolean = true,
    var traps: Boolean = true,
    var diffuser: Boolean = true,
    var cloud: Boolean = false,
    var rug: Boolean = true,
    var curtains: Boolean = true,
    var darkWalls: Boolean = true,
    var stars: Boolean = true,
    /** "essentiel", "confort" ou "premium". */
    var budget: String = "confort",
    /** Vidéoprojecteur choisi (id du catalogue), "" = le mieux adapté. */
    var projector: String = ""
) {
    fun copy(): CinemaSetup = fromJson(toJson())

    fun toJson(): JSONObject = JSONObject().apply {
        put("key", key); put("lvl", level); put("ax", ax.toDouble()); put("ay", ay.toDouble())
        put("mode", mode); put("display", display); put("wall", wall); put("diag", diag.toDouble()); put("aspect", aspect)
        put("angle", angle); put("layout", layout); put("subs", subs); put("speakers", speakers); put("rows", rows); put("seating", seating)
        put("panels", panels); put("traps", traps); put("diffuser", diffuser); put("cloud", cloud); put("rug", rug)
        put("curtains", curtains); put("dark", darkWalls); put("stars", stars); put("budget", budget); put("projector", projector)
    }

    companion object {
        fun fromJson(o: JSONObject) = CinemaSetup(
            o.optString("key", ""), o.optInt("lvl", 0), o.optDouble("ax", 0.0).toFloat(), o.optDouble("ay", 0.0).toFloat(),
            o.optString("mode", "dedie"), o.optString("display", "projecteur"), o.optInt("wall", -1), o.optDouble("diag", 0.0).toFloat(),
            o.optString("aspect", "16:9"), o.optInt("angle", 36), o.optString("layout", "5.1.2"), o.optInt("subs", 1),
            o.optString("speakers", "colonnes"), o.optInt("rows", 1), o.optString("seating", "fauteuils"),
            o.optBoolean("panels", true), o.optBoolean("traps", true), o.optBoolean("diffuser", true), o.optBoolean("cloud", false),
            o.optBoolean("rug", true), o.optBoolean("curtains", true), o.optBoolean("dark", true), o.optBoolean("stars", true),
            o.optString("budget", "confort"), o.optString("projector", "")
        )
    }
}

/** Vidéoprojecteur du catalogue (prix indicatifs relevés en décembre 2026). */
class Projector(
    val id: String,
    val name: String,
    val tech: String,
    val native4k: Boolean,
    val lumens: Int,
    val lumenNote: String,
    val tMin: Float,
    val tMax: Float,
    /** Décalage naturel du centre de l'image sous l'objectif (fraction de la hauteur d'image) au plafond. */
    val offset: Float,
    /** Décalage d'objectif vertical possible (fraction de la hauteur d'image). */
    val vShift: Float,
    val ust: Boolean,
    val minDiag: Int,
    val maxDiag: Int,
    val price: Int,
    val priceNote: String,
    /** Qualité d'image en pièce sombre, de 1 à 5. */
    val quality: Int,
    val lifestyle: Boolean,
    val pros: String,
    val cons: String
) {
    val throwText: String get() = if (ust) "ultra courte focale (${fmt2(tMin)}:1)" else if (tMax - tMin < 0.01f) "${fmt2(tMin)}:1" else "${fmt2(tMin)} à ${fmt2(tMax)}:1"
    private fun fmt2(v: Float) = String.format(Locale.FRANCE, "%.2f", v)
}

class ProjectorFit(
    val p: Projector,
    val feasible: Boolean,
    /** Distance objectif → écran (m). */
    val distance: Float,
    /** Hauteur de l'objectif (m). */
    val lensHeight: Float,
    /** Rallonge du support de plafond (m). */
    val drop: Float,
    /** Luminance estimée (foot-lamberts). */
    val fL: Float,
    val score: Float,
    val reasons: List<String>,
    val warnings: List<String>
) {
    val mountText: String get() = when {
        !feasible -> "ne convient pas à cette pièce"
        p.ust -> String.format(Locale.FRANCE, "posé sur un meuble bas, à environ %.0f cm du mur de l'écran", distance * 100f)
        else -> String.format(Locale.FRANCE, "au plafond, à %.1f m de l'écran", distance) +
            if (drop > 0.05f) String.format(Locale.FRANCE, " (rallonge de %.0f cm)", drop * 100f) else ""
    }
}

class Spk(
    val code: String,
    val label: String,
    val type: String,
    val pos: Vec2,
    val elevation: Float,
    val rotation: Float,
    /** Angle horizontal depuis la place principale (degrés, 0 = écran) et élévation. */
    val az: Float,
    val el: Float,
    val rec: String,
    val ok: Boolean,
    val dist: Float
)

class CinemaSeat(val pos: Vec2, val row: Int, val riser: Float)

class ShopItem(val group: String, val name: String, val spec: String, val qty: Int, val lo: Int, val hi: Int, val query: String, val furniture: Boolean)

class CinemaPlan(
    val edge: AcEdge,
    val toScreen: Vec2,
    val left: Vec2,
    val screenCenter: Vec2,
    val screenW: Float,
    val screenH: Float,
    val screenBottom: Float,
    val diagIn: Int,
    val viewAngle: Float,
    val seats: List<CinemaSeat>,
    val mlp: Vec2,
    val earHeight: Float,
    val rowDist: FloatArray,
    val risers: FloatArray,
    val speakers: List<Spk>,
    val subText: String,
    val subStd: Float,
    val subWorst: Float,
    val fits: List<ProjectorFit>,
    val chosen: ProjectorFit?,
    val items: List<Furniture>,
    val remove: List<Long>,
    val checks: List<AcIssue>,
    val shopping: List<ShopItem>,
    val wallColor: Int?,
    val depth: Float
) {
    val priceLo: Int get() = shopping.sumOf { it.lo }
    val priceHi: Int get() = shopping.sumOf { it.hi }
}

object HomeCinema {

    val layouts = listOf("2.1", "3.1", "5.1", "5.1.2", "5.1.4", "7.1", "7.1.2", "7.1.4")
    val budgets = listOf("essentiel" to "Essentiel", "confort" to "Confort", "premium" to "Haut de gamme")
    private val budgetMax = mapOf("essentiel" to 1500, "confort" to 3500, "premium" to 8000)

    /** Types posés par le configurateur (remplacés à chaque nouvelle installation). */
    val cinemaTypes = setOf(
        "ecran_projection", "videoprojecteur", "enceinte_colonne", "enceinte_biblio", "enceinte_centrale", "enceinte_murale",
        "enceinte_plafond", "caisson_basses", "fauteuil_cinema", "estrade", "ciel_etoile", "panneau_acoustique",
        "piege_basses", "diffuseur", "nuage_acoustique"
    )

    /** Catalogue : prix relevés début décembre 2026 chez des revendeurs français (indicatifs). */
    val projectors = listOf(
        Projector("tk705i", "BenQ TK705i", "DLP 4K (XPR), LED", false, 3000, "lumens ANSI", 1.0f, 1.3f, 0.5f, 0f, false, 40, 150, 999, "prix constaté", 2, true,
            "Google TV intégré, lumineux, silencieux", "pas de décalage d'objectif, noirs moyens"),
        Projector("tw7100", "Epson EH-TW7100", "3LCD 4K PRO-UHD, lampe", false, 3000, "lumens", 1.32f, 2.15f, 0f, 0.6f, false, 40, 300, 1160, "prix médian", 3, false,
            "pas d'effet arc-en-ciel, grand décalage d'objectif, image lumineuse", "lampe à changer (3 500 à 5 000 h), ventilateur audible"),
        Projector("h20pro", "XGIMI Horizon 20 Pro", "DLP 4K (XPR), triple laser RGB", false, 4100, "lumens ISO", 1.2f, 1.5f, 0f, 1.0f, false, 40, 300, 1590, "prix constaté", 3, true,
            "très lumineux, Dolby Vision, décalage d'objectif, Google TV", "zoom court (1,2 à 1,5), noirs moyens"),
        Projector("w2720i", "BenQ W2720i", "DLP 4K (XPR), 4 LED", false, 2500, "lumens ANSI", 1.0f, 1.3f, 0.5f, 0.05f, false, 40, 300, 1800, "prix constaté", 3, true,
            "couleurs calibrées d'usine, faible latence, silencieux", "pour pièce sombre, très peu de décalage d'objectif"),
        Projector("ls650", "Epson EH-LS650", "3LCD 4K PRO-UHD, laser, ultra courte focale", false, 3600, "lumens", 0.25f, 0.25f, 0f, 0f, true, 60, 120, 2250, "prix constaté", 2, true,
            "se pose devant le mur, rien au plafond, son Yamaha intégré", "image limitée à 120 pouces, écran anti-lumière conseillé"),
        Projector("vmmax", "Valerion VisionMaster Max", "DLP 4K (XPR), triple laser RGB", false, 3500, "lumens ISO", 0.9f, 1.5f, 0f, 1.0f, false, 40, 300, 2999, "prix constaté", 4, true,
            "iris dynamique et très bons contrastes, zoom et décalage motorisés, Dolby Vision", "effet arc-en-ciel possible chez les personnes sensibles"),
        Projector("h20max", "XGIMI Horizon 20 Max", "DLP 4K (XPR), triple laser RGB", false, 5700, "lumens ISO", 1.2f, 1.5f, 0f, 1.0f, false, 40, 300, 2999, "prix conseillé", 3, true,
            "le plus lumineux : idéal si la pièce n'est pas totalement sombre", "noirs moyens en pièce noire, zoom court"),
        Projector("px4pro", "Hisense PX4-Pro", "DLP 4K, triple laser, ultra courte focale", false, 3500, "lumens ANSI", 0.2f, 0.2f, 0f, 0f, true, 80, 200, 2999, "prix constaté", 3, true,
            "image géante à quelques centimètres du mur, son Devialet, très lumineux", "écran anti-lumière pour ultra courte focale indispensable"),
        Projector("ls9000", "Epson EH-LS9000", "3LCD 4K PRO-UHD, laser", false, 2200, "lumens", 1.35f, 2.84f, 0f, 0.96f, false, 50, 300, 3290, "prix constaté", 4, false,
            "zoom et décalage motorisés très larges, mémoires d'objectif, laser 20 000 h", "moins lumineux, pour salle sombre"),
        Projector("qb1000", "Epson EH-QB1000", "3LCD 4K PRO-UHD, laser", false, 3300, "lumens", 1.35f, 2.84f, 0f, 0.96f, false, 50, 300, 4990, "prix constaté", 4, false,
            "lumineux et précis, optique motorisée très souple, HDR10+", "encombrant"),
        Projector("nz500", "JVC DLA-NZ500", "D-ILA 4K natif, laser", true, 2000, "lumens", 1.34f, 2.14f, 0f, 0.7f, false, 60, 200, 5990, "prix constaté", 5, false,
            "vrai 4K natif, noirs exceptionnels, meilleur rendu cinéma", "prix, luminosité réservée à une salle noire"),
        Projector("bravia7", "Sony Bravia Projector 7", "SXRD 4K natif, laser", true, 2200, "lumens", 1.37f, 2.17f, 0f, 0.71f, false, 60, 300, 6699, "prix constaté", 5, false,
            "vrai 4K natif, rendu très naturel, faible latence", "prix")
    )

    fun projector(id: String): Projector? = projectors.firstOrNull { it.id == id }

    // ================================================================== géométrie

    private fun rotFacing(dir: Vec2): Float = Geo.deg(atan2(-dir.x, dir.y))

    private fun f1(v: Float) = String.format(Locale.FRANCE, "%.1f", v)
    private fun f2(v: Float) = String.format(Locale.FRANCE, "%.2f", v)

    /** Étendue latérale de la pièce (abscisses le long du mur d'écran) à une profondeur donnée. */
    fun spanAt(r: AcRoom, e: AcEdge, depth: Float): Pair<Float, Float> {
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        val n = r.poly.size
        for (i in 0 until n) {
            val a = r.poly[i]; val b = r.poly[(i + 1) % n]
            val da = e.depth(a) - depth; val db = e.depth(b) - depth
            if ((da <= 0f && db >= 0f) || (da >= 0f && db <= 0f)) {
                val t = if (abs(da - db) < 1e-5f) 0f else da / (da - db)
                val s = e.s(a + (b - a) * t)
                lo = min(lo, s); hi = max(hi, s)
            }
        }
        return if (lo > hi) 0f to e.len else lo to hi
    }

    fun roomDepth(r: AcRoom, e: AcEdge): Float = r.poly.maxOf { e.depth(it) }

    /** Point d'impact d'un rayon partant de [o] dans la direction [d] sur le contour de la pièce. */
    private fun hit(r: AcRoom, o: Vec2, d: Vec2): Pair<Float, AcEdge>? {
        var best = Float.MAX_VALUE; var be: AcEdge? = null
        for (e in r.edges) {
            val denom = d.dot(e.n)
            if (denom > -1e-4f) continue
            val t = -e.depth(o) / denom
            if (t <= 0.05f || t >= best) continue
            val s = e.s(o + d * t)
            if (s < -0.05f || s > e.len + 0.05f) continue
            best = t; be = e
        }
        return be?.let { best to it }
    }

    /** Choix automatique du mur de l'écran. */
    fun autoWall(r: AcRoom, set: CinemaSetup, furniture: List<Furniture>): AcEdge? {
        val inRoom = Acoustics.furnitureIn(r, furniture)
        if (set.wall in r.edges.indices && r.edges[set.wall].len >= 1.6f) return r.edges[set.wall]
        if (set.mode == "salon") {
            val tv = inRoom.firstOrNull { it.type == "tv" || it.type == "ecran_projection" || it.type == "meuble_tv" }
            if (tv != null) r.edges.minByOrNull { abs(it.depth(tv.center)) + if (it.s(tv.center) !in 0f..it.len) 5f else 0f }?.let { return it }
            val sofa = inRoom.firstOrNull { it.type == "canape" || it.type == "canape_angle" }
            if (sofa != null) {
                val front = Vec2(-kotlin.math.sin(sofa.rad()), kotlin.math.cos(sofa.rad()))
                r.edges.filter { it.len >= 1.6f }.minByOrNull { it.n.dot(front) + 0.05f * abs(it.depth(sofa.center) - 3f) }?.let { return it }
            }
        }
        return r.edges.filter { it.len >= 2.0f }.maxByOrNull { e ->
            val d = roomDepth(r, e)
            var s = -abs(d / e.len - 1.4f) * 2f + min(d, 6f) * 0.3f
            if (e.openings.any { !it.window }) s -= 2f
            s -= 0.7f * e.openings.count { it.window }
            s
        }
    }

    // ================================================================== calcul

    private val tvSizes = intArrayOf(55, 65, 75, 77, 83, 85, 98, 100, 115)
    private val screenSizes = intArrayOf(80, 90, 92, 100, 106, 110, 120, 125, 135, 150, 160, 180, 200)

    fun ratio(aspect: String): Float = if (aspect == "2.35") 2.35f else 16f / 9f

    fun widthFromDiag(diag: Float, aspect: String): Float {
        val k = ratio(aspect)
        return diag * 0.0254f * k / sqrt(k * k + 1f)
    }

    fun diagFromWidth(w: Float, aspect: String): Float {
        val k = ratio(aspect)
        return w * sqrt(k * k + 1f) / k / 0.0254f
    }

    /** Hauteur de surélévation (estrade) nécessaire pour voir l'écran par-dessus le rang de devant. */
    fun riser(prevRiser: Float, dPrev: Float, d: Float, screenBottom: Float, eye: Float = 1.05f): Float {
        val need = (eye + prevRiser + 0.13f - screenBottom) * d / dPrev - eye + screenBottom
        val r = max(prevRiser + 0.15f, need)
        return (ceil(r / 0.05f) * 0.05f)
    }

    /** Fauteuils, enceintes, écran, traitement : tout le home cinéma de la pièce. */
    fun plan(p: Project, r: AcRoom, set: CinemaSetup, furniture: List<Furniture>): CinemaPlan? {
        val e = autoWall(r, set, furniture) ?: return null
        val H = r.height
        val inRoom = Acoustics.furnitureIn(r, furniture)
        val D = roomDepth(r, e)
        if (D < 2.4f) return null
        val f = e.n * -1f
        val left = Vec2(f.y, -f.x)
        val checks = ArrayList<AcIssue>()
        val items = ArrayList<Furniture>()
        var tid = -5000L
        fun piece(type: String, c: Vec2, rot: Float, w: Float, d: Float, h: Float, c1: Int, c2: Int, elev: Float, name: String): Furniture {
            val fu = Furniture(tid--, type, c.x, c.y, rot, w, d, h, c1, c2, false, elev, name = name)
            items.add(fu)
            return fu
        }

        // ------------------------------------------------------------ meubles retirés
        val remove = ArrayList<Long>()
        for (fu in inRoom) {
            if (fu.locked) continue
            if (fu.type in cinemaTypes) remove.add(fu.id)
            else if (set.mode == "dedie") remove.add(fu.id)
            else if (set.display == "projecteur" && fu.type == "tv") remove.add(fu.id)
        }
        val kept = inRoom.filter { it.id !in remove }

        // ------------------------------------------------------------ rangs et place principale
        val salonSofa = if (set.mode == "salon") kept.firstOrNull { it.type == "canape" || it.type == "canape_angle" } else null
        val recliner = set.seating == "fauteuils"
        val seatW = if (recliner) 0.85f else 0.7f
        val seatD = if (recliner) 1.0f else 0.95f
        val gap = if (recliner) 1.8f else 1.6f
        var rows = if (salonSofa != null) 1 else set.rows.coerceIn(1, 3)
        val lastMax = D - (seatD / 2f + 0.35f)
        var d0: Float
        val sc0 = e.len / 2f
        if (salonSofa != null) {
            d0 = e.depth(salonSofa.localToPlan(0f, salonSofa.d * 0.12f))
        } else {
            while (rows > 1 && lastMax - (rows - 1) * gap < 1.9f) rows--
            val angle = set.angle.coerceIn(25, 50)
            val wantW = if (set.diag > 0f) widthFromDiag(set.diag, set.aspect) else 0f
            val ideal = if (wantW > 0f) wantW / (2f * tan(Math.toRadians(angle / 2.0)).toFloat()) else if (rows == 1) max(2.0f, D * 0.62f) else 0f
            d0 = if (rows == 1) min(lastMax, ideal) else max(1.9f, min(lastMax - (rows - 1) * gap, if (ideal > 0f) ideal else max(2.4f, 0.5f * D)))
            if (lastMax < 1.8f) checks.add(AcIssue(2, "Pièce très courte", "Il reste moins de 1,8 m entre l'écran et le fond : le confort de vision sera limité."))
        }
        if (set.rows > rows && salonSofa == null) checks.add(AcIssue(1, "$rows rang${if (rows > 1) "s" else ""} au lieu de ${set.rows}", "La pièce n'est pas assez profonde pour plus de rangs avec ${if (recliner) "des fauteuils inclinables" else "des canapés"}."))
        val rowDist = FloatArray(rows) { d0 + it * gap }
        val mlpRow = (rows - 1) / 2
        val span0 = spanAt(r, e, rowDist[mlpRow])
        val sc = if (salonSofa != null) e.s(salonSofa.center) else ((span0.first + span0.second) / 2f).let { mid -> if (abs(mid - sc0) < 0.5f) sc0 else mid }
        val dM = rowDist[mlpRow]

        // ------------------------------------------------------------ écran
        val tv = set.display == "tv"
        val angleRad = Math.toRadians(set.angle.coerceIn(25, 50) / 2.0)
        var W = if (set.diag > 0f) widthFromDiag(set.diag, set.aspect) else 2f * dM * tan(angleRad).toFloat()
        val wallSpan = spanAt(r, e, 0.05f)
        val maxW = (wallSpan.second - wallSpan.first) - (if (tv) 0.3f else 0.9f)
        val k = ratio(set.aspect)
        val maxWH = (H - 0.75f) * k
        if (W > min(maxW, maxWH)) {
            if (set.diag > 0f) checks.add(AcIssue(1, "Écran réduit", "${set.diag.toInt()}\" ne tient pas sur ce mur (largeur ou hauteur sous plafond) : il est réduit."))
            W = min(maxW, maxWH)
        }
        var diag = diagFromWidth(W, set.aspect)
        val sizes = if (tv) tvSizes else screenSizes
        if (set.diag <= 0f) {
            diag = (sizes.filter { it <= diag + 2f }.maxOrNull() ?: sizes.first()).toFloat()
            W = widthFromDiag(diag, set.aspect)
        }
        val Hs = W / k
        var bottom = if (tv) 0.72f else if (rows > 1) 0.8f else 0.7f
        if (bottom + Hs > H - 0.12f) bottom = max(0.35f, H - 0.12f - Hs)
        val viewAngle = Geo.deg(2f * atan(W / 2f / dM))
        val scrC = e.at(sc, 0f)

        // ------------------------------------------------------------ fauteuils et estrades
        val seats = ArrayList<CinemaSeat>()
        val risers = FloatArray(rows)
        for (i in 1 until rows) risers[i] = riser(risers[i - 1], rowDist[i - 1], rowDist[i], bottom)
        val seatRot = rotFacing(f)
        var maxSeats = 0
        for (i in 0 until rows) {
            val depth = rowDist[i]
            val (lo, hi) = spanAt(r, e, depth)
            val usable = (hi - lo) - 0.6f
            val c = e.at(sc.coerceIn(lo + 0.6f, hi - 0.6f), depth)
            if (salonSofa != null) {
                seats.add(CinemaSeat(salonSofa.localToPlan(0f, salonSofa.d * 0.12f), 0, 0f))
                continue
            }
            if (recliner) {
                val n = (usable / seatW).toInt().coerceIn(1, 6)
                maxSeats = max(maxSeats, n)
                for (j in 0 until n) {
                    val off = (j - (n - 1) / 2f) * seatW
                    val pos = c + e.e * off
                    piece("fauteuil_cinema", pos, seatRot, seatW, seatD, 1.05f, 0xFF3A1F24.toInt(), 0xFF22191B.toInt(), risers[i], "Fauteuil de cinéma")
                    seats.add(CinemaSeat(pos, i, risers[i]))
                }
            } else {
                val w = min(2.8f, usable).coerceAtLeast(1.4f)
                piece("canape", c, seatRot, w, seatD, 0.85f, 0xFF3C3F46.toInt(), 0xFF555962.toInt(), risers[i], "Canapé")
                val n = max(1, (w / 0.75f).toInt())
                maxSeats = max(maxSeats, n)
                for (j in 0 until n) seats.add(CinemaSeat(c + e.e * ((j - (n - 1) / 2f) * 0.75f), i, risers[i]))
            }
            if (i > 0) {
                val front = depth - seatD / 2f - 0.35f
                val back = if (i == rows - 1) D - 0.02f else rowDist[i + 1] - seatD / 2f - 0.35f
                val rw = min(hi - lo - 0.1f, (if (recliner) maxSeats * seatW else 2.8f) + 0.4f)
                val rc = e.at(sc.coerceIn(lo + rw / 2f, hi - rw / 2f), (front + back) / 2f)
                piece("estrade", rc, seatRot, rw, back - front, risers[i], 0xFF2E2A2E.toInt(), 0xFF6E6A70.toInt(), 0f, "Estrade du rang ${i + 1}")
                if (H - risers[i] < 2.05f) checks.add(AcIssue(1, "Peu de hauteur sur l'estrade", "Au rang ${i + 1}, il reste ${f2(H - risers[i])} m sous plafond debout."))
            }
        }
        if (risers.size > 1 && risers.last() > 0.6f) checks.add(AcIssue(1, "Estrade haute", "Le dernier rang doit être surélevé de ${(risers.last() * 100).toInt()} cm : remonte l'écran ou réduis le nombre de rangs."))
        val mlp = if (salonSofa != null) seats.first().pos else e.at(sc, dM)
        val ear = 1.05f + risers[mlpRow]

        // ------------------------------------------------------------ meuble bas et écran
        val tvStand = kept.firstOrNull { it.type == "meuble_tv" }
        val standH = if (tv) 0.5f else 0.45f
        if (tvStand == null) piece("meuble_tv", e.at(sc, 0.22f), e.facing, min(1.8f, max(1.2f, W * 0.6f)), 0.42f, standH, 0xFF2B2B2E.toInt(), 0xFF3A3A3E.toInt(), 0f, "Meuble bas")
        if (tv) piece("tv", e.at(sc, 0.12f), e.facing, W, 0.25f, Hs + 0.1f, 0xFF111111.toInt(), 0xFF2A2A2A.toInt(), bottom - 0.1f, "Télévision ${diag.toInt()}\"")
        else piece("ecran_projection", e.at(sc, 0.035f), e.facing, W + 0.16f, 0.06f, Hs + 0.16f, 0xFF141414.toInt(), 0xFFF2F2F0.toInt(), bottom - 0.08f, "Écran ${diag.toInt()}\"")

        // ------------------------------------------------------------ enceintes
        val spks = ArrayList<Spk>()
        val dark = 0xFF2B2522.toInt(); val grille = 0xFF1A1A1A.toInt()
        val hasC = set.layout != "2.1"
        val surround = set.layout.startsWith("5") || set.layout.startsWith("7")
        val seven = set.layout.startsWith("7")
        val heights = when { set.layout.endsWith(".4") -> 4; set.layout.endsWith(".2") && set.layout.count { it == '.' } == 2 -> 2; else -> 0 }
        fun az(pos: Vec2): Float {
            val v = pos - mlp
            return Geo.deg(atan2(v.dot(left), v.dot(f)))
        }
        fun addSpk(code: String, label: String, type: String, pos: Vec2, elev: Float, h: Float, w: Float, d: Float, rec: String, okFn: (Float, Float) -> Boolean, c1: Int = dark, c2: Int = grille) {
            val a = az(pos)
            val horiz = pos.dist(mlp)
            val el = Geo.deg(atan2(elev + h / 2f - ear, horiz))
            val dirToMlp = (mlp - pos).normalized()
            val rot = when (type) { "enceinte_plafond" -> seatRot; "caisson_basses" -> if (e.depth(pos) > D * 0.7f) seatRot + 180f else e.facing; else -> rotFacing(dirToMlp) }
            spks.add(Spk(code, label, type, pos, elev, rot, a, el, rec, okFn(abs(a), el), sqrt(horiz * horiz + (elev + h / 2f - ear) * (elev + h / 2f - ear))))
            piece(type, pos, rot, w, d, h, c1, c2, elev, label)
        }
        val (spanLo, spanHi) = spanAt(r, e, 0.45f)
        val halfRoom = min(sc - spanLo, spanHi - sc) - 0.2f
        val frontDepth = when (set.speakers) { "pieds" -> 0.55f; "encastrees" -> 0.08f; else -> 0.45f }
        val halfScreen = Geo.deg(atan(W / 2f / max(0.5f, dM - frontDepth)))
        val wantLR = min(30f, max(22f, halfScreen + 5f))
        var lat = (dM - frontDepth) * tan(Math.toRadians(wantLR.toDouble())).toFloat()
        lat = max(lat, W / 2f + (if (tv) 0.2f else 0.22f))
        lat = min(lat, halfRoom)
        if (salonSofa != null) lat = min(lat, halfRoom)
        for (side in listOf(1f, -1f)) {
            val pos = mlp + f * (dM - frontDepth) + left * (lat * side)
            val code = if (side > 0) "L" else "R"
            val label = if (side > 0) "Avant gauche" else "Avant droite"
            when (set.speakers) {
                "pieds" -> addSpk(code, label, "enceinte_biblio", pos, 0f, 1.0f, 0.22f, 0.28f, "22 à 30°", { a, _ -> a in 20f..32f })
                "encastrees" -> addSpk(code, label, "enceinte_murale", pos, ear - 0.2f, 0.4f, 0.24f, 0.1f, "22 à 30°", { a, _ -> a in 20f..32f })
                else -> addSpk(code, label, "enceinte_colonne", pos, 0f, 1.05f, 0.22f, 0.3f, "22 à 30°", { a, _ -> a in 20f..32f })
            }
        }
        if (hasC) addSpk("C", "Centrale", "enceinte_centrale", mlp + f * (dM - 0.3f), standH, 0.2f, 0.55f, 0.25f, "sous l'écran, face à toi", { a, _ -> a < 4f })
        val surroundElev = max(ear + 0.35f, 1.05f + risers.last() + 0.35f).coerceAtMost(H - 0.45f)
        fun wallSpeaker(code: String, label: String, angle: Float, rec: String, ok: (Float, Float) -> Boolean) {
            val rad = Math.toRadians(angle.toDouble())
            val dir = (f * kotlin.math.cos(rad).toFloat() + left * kotlin.math.sin(rad).toFloat()).normalized()
            val h = hit(r, mlp, dir) ?: return
            var pos = mlp + dir * (h.first - 0.09f)
            val ed = h.second
            // évite fenêtres et portes : glisse le long du mur, du côté qui garde le meilleur angle
            var s = ed.s(pos)
            for (o in ed.openings) if (s in (o.s0 - 0.15f)..(o.s1 + 0.15f) && o.y1 > surroundElev - 0.1f && o.y0 < surroundElev + 0.4f) {
                val opts = listOf(o.s0 - 0.2f, o.s1 + 0.2f).filter { it in 0.15f..(ed.len - 0.15f) }
                s = opts.minByOrNull { c -> abs(abs(az(ed.at(c, 0.09f))) - abs(angle)) } ?: s
            }
            pos = ed.at(s.coerceIn(0.15f, ed.len - 0.15f), 0.09f)
            addSpk(code, label, "enceinte_murale", pos, surroundElev, 0.3f, 0.2f, 0.14f, rec, ok)
        }
        if (surround) {
            val sideA = if (seven) 100f else 110f
            val rec = if (seven) "90 à 110°" else "100 à 120°"
            val lo = if (seven) 85f else 95f
            val hi = if (seven) 118f else 125f
            wallSpeaker("SL", "Surround gauche", sideA, rec) { a, _ -> a in lo..hi }
            wallSpeaker("SR", "Surround droite", -sideA, rec) { a, _ -> a in lo..hi }
            if (seven) {
                wallSpeaker("SBL", "Arrière gauche", 142f, "135 à 150°") { a, _ -> a in 125f..160f }
                wallSpeaker("SBR", "Arrière droite", -142f, "135 à 150°") { a, _ -> a in 125f..160f }
            }
        }
        if (heights > 0) {
            val up = H - ear
            val ceilLat = min(lat * 0.9f, halfRoom - 0.1f)
            val cEl = H - 0.04f
            fun inRoom(pt: Vec2) = r.inside(pt) && e.depth(pt) < D - 0.3f && e.depth(pt) > 0.3f
            if (heights == 2) {
                for (side in listOf(1f, -1f)) {
                    val pos = mlp + f * 0.15f + left * (ceilLat * side)
                    if (inRoom(pos)) addSpk(if (side > 0) "TML" else "TMR", if (side > 0) "Plafond gauche" else "Plafond droite", "enceinte_plafond", pos, cEl, 0.04f, 0.24f, 0.24f,
                        "au-dessus, élévation 65 à 100°", { _, el -> el >= 60f }, 0xFFE8E8E6.toInt(), 0xFFF5F5F3.toInt())
                }
            } else {
                for (side in listOf(1f, -1f)) for (front in listOf(true, false)) {
                    var fwd = if (front) up else -up
                    if (!front) fwd = max(fwd, -(D - dM - 0.35f))
                    val pos = mlp + f * fwd + left * (ceilLat * side)
                    if (!inRoom(pos)) continue
                    val code = (if (front) "TF" else "TR") + (if (side > 0) "L" else "R")
                    val label = (if (front) "Plafond avant " else "Plafond arrière ") + (if (side > 0) "gauche" else "droite")
                    addSpk(code, label, "enceinte_plafond", pos, cEl, 0.04f, 0.24f, 0.24f, "élévation 30 à 55°", { _, el -> el in 28f..58f }, 0xFFE8E8E6.toInt(), 0xFFF5F5F3.toInt())
                }
            }
        }

        // ------------------------------------------------------------ caissons : simulation des positions
        val ms = Acoustics.modes(r, 200f)
        val t125 = 0.5f
        val evalSeats = if (seats.isNotEmpty()) seats else listOf(CinemaSeat(mlp, 0, 0f))
        val (bLo, bHi) = spanAt(r, e, 0.3f)
        val cand = LinkedHashMap<String, List<Vec2>>()
        val fl = e.at(bLo + 0.3f, 0.3f); val fr = e.at(bHi - 0.3f, 0.3f)
        val fm = e.at(sc, 0.3f)
        val q1 = e.at(sc - (bHi - bLo) / 4f, 0.3f); val q3 = e.at(sc + (bHi - bLo) / 4f, 0.3f)
        val (mLo, mHi) = spanAt(r, e, dM)
        val sideL = e.at(mLo + 0.3f, dM); val sideR = e.at(mHi - 0.3f, dM)
        val (kLo, kHi) = spanAt(r, e, D - 0.3f)
        val back = e.at(((kLo + kHi) / 2f), D - 0.3f)
        if (set.subs <= 1) {
            cand["dans l'angle avant gauche"] = listOf(fl); cand["dans l'angle avant droit"] = listOf(fr)
            cand["au milieu du mur de l'écran"] = listOf(fm); cand["au quart du mur de l'écran"] = listOf(q1)
            cand["contre le mur de côté"] = listOf(sideL)
        } else {
            cand["aux quarts du mur de l'écran"] = listOf(q1, q3); cand["dans les deux angles avant"] = listOf(fl, fr)
            cand["au milieu des murs de côté"] = listOf(sideL, sideR); cand["devant et derrière"] = listOf(fm, back)
        }
        // place libre pour un caisson près du point visé (sans chevaucher enceintes, meubles ni portes)
        val subSpace = AcousticAdvisor.Space(r, kept + items)
        fun freeSub(pt: Vec2, taken: List<Vec2>): Vec2? {
            val dpt = e.depth(pt)
            val along = if (dpt < 0.6f || dpt > D - 0.6f) e.e else f
            for (shift in floatArrayOf(0f, 0.35f, -0.35f, 0.6f, -0.6f, 0.9f, -0.9f, 1.2f, -1.2f)) {
                val q = pt + along * shift
                val fu = Furniture(-1, "caisson_basses", q.x, q.y, e.facing, 0.42f, 0.47f, 0.45f, 0, 0)
                if (taken.any { it.dist(q) < 0.6f }) continue
                if (subSpace.floorFits(fu)) return q
            }
            return null
        }
        var bestSub: Pair<String, List<Vec2>>? = null; var bestStd = Float.MAX_VALUE; var worstStd = 0f
        for ((name, raw) in cand) {
            val pts = ArrayList<Vec2>()
            for (pt in raw) pts.add(freeSub(pt, pts) ?: break)
            if (pts.size < raw.size) continue
            val vals = evalSeats.map { s -> Acoustics.irregularity(Acoustics.bassResponse(r, pts, pts.map { 0.25f }, s.pos, 1.05f + s.riser, t125, ms)) }
            val m = vals.average().toFloat()
            if (m < bestStd) { bestStd = m; bestSub = name to pts }
            worstStd = max(worstStd, m)
        }
        val subPts = bestSub?.second ?: listOf(fl)
        for ((i, pt) in subPts.withIndex()) {
            addSpk("SW${i + 1}", if (subPts.size > 1) "Caisson ${i + 1}" else "Caisson de basses", "caisson_basses", pt, 0f, 0.45f, 0.4f, 0.45f, "position la plus régulière", { _, _ -> true }, 0xFF1E1E1E.toInt(), 0xFF0E0E0E.toInt())
        }
        val subText = bestSub?.first ?: "dans un angle avant"

        // ------------------------------------------------------------ vidéoprojecteurs
        val windows = r.edges.sumOf { ed -> ed.openings.count { it.window } }
        val ambient = windows > 0 && (!set.curtains || set.mode == "salon")
        val fits = if (tv) emptyList() else projectors.map { fit(it, W, Hs, bottom, H, D, dM, rowDist, risers, set, ambient) }.sortedByDescending { it.score }
        val chosen = if (tv) null else fits.firstOrNull { it.p.id == set.projector && it.feasible } ?: fits.firstOrNull { it.feasible }
        if (chosen != null) {
            val pj = chosen.p
            if (pj.ust) piece("videoprojecteur", e.at(sc, chosen.distance + 0.17f), e.facing, 0.55f, 0.35f, 0.14f, 0xFF2A2C30.toInt(), 0xFF0E1420.toInt(), standH, pj.name)
            else piece("videoprojecteur", e.at(sc, chosen.distance + 0.2f), e.facing + 180f, 0.45f, 0.42f, 0.15f + (H - chosen.lensHeight - 0.08f).coerceIn(0.02f, 1.2f),
                0xFF2A2C30.toInt(), 0xFF0E1420.toInt(), chosen.lensHeight - 0.07f, pj.name)
        } else if (!tv) checks.add(AcIssue(2, "Aucun vidéoprojecteur ne convient", "Avec ce recul, aucun modèle du catalogue n'atteint cette taille d'écran : choisis un écran plus petit ou une ultra courte focale."))

        // ------------------------------------------------------------ traitement acoustique
        val sp = AcousticAdvisor.Space(r, kept + items)
        val fronts = spks.filter { it.code in setOf("L", "C", "R") }
        if (set.panels) {
            for (side in r.edges) {
                if (abs(side.n.dot(f)) > 0.35f) continue
                val ss = fronts.mapNotNull { s -> val ds = side.depth(s.pos); val dm = side.depth(mlp); if (ds > 0.05f && dm > 0.05f) side.s(s.pos) + (side.s(mlp) - side.s(s.pos)) * ds / (ds + dm) else null }
                if (ss.isEmpty()) continue
                val a = ss.minOrNull()!! - 0.3f; val b = ss.maxOrNull()!! + 0.3f
                val spans = sp.freeSpans(side, ear - 0.5f, ear + 0.6f)
                val n = ((b - a) / 0.62f).toInt().coerceIn(1, 3)
                for (k2 in 0 until n) {
                    val s = (a + b) / 2f + (k2 - (n - 1) / 2f) * 0.62f
                    if (spans.none { s - 0.3f >= it.first && s + 0.3f <= it.second }) continue
                    val c = side.at(s, 0.03f)
                    piece("panneau_acoustique", c, side.facing, 0.6f, 0.05f, 1.2f, 0xFF4F5D63.toInt(), 0xFF3A464B.toInt(), (ear - 0.5f).coerceAtLeast(0.3f), "Panneau (1re réflexion)")
                }
            }
        }
        if (set.cloud && H >= 2.3f && !(set.stars && set.mode == "dedie")) {
            val pts = fronts.map { s -> s.pos + (mlp - s.pos) * ((H - 0.9f) / ((H - 0.9f) + (H - ear))) }
            if (pts.isNotEmpty()) {
                val c = Vec2(pts.map { it.x }.average().toFloat(), pts.map { it.y }.average().toFloat())
                piece("nuage_acoustique", c, seatRot, 1.2f, 1.8f, 0.2f, 0xFF3A3F45.toInt(), 0xFF9A9A9A.toInt(), H - 0.2f, "Nuage acoustique")
            }
        }
        if (set.traps) {
            val n = r.poly.size
            var count = 0
            for (i in 0 until n) {
                val cur = r.poly[i]
                val a = (r.poly[(i - 1 + n) % n] - cur).normalized(); val b = (r.poly[(i + 1) % n] - cur).normalized()
                if (abs(a.dot(b)) > 0.3f) continue
                val bis = (a + b).normalized()
                val pos = cur + bis * 0.29f
                if (!r.inside(pos)) continue
                val fu = Furniture(-1, "piege_basses", pos.x, pos.y, rotFacing(bis) + 45f, 0.4f, 0.4f, min(2.0f, H - 0.1f), 0xFF2A2E33.toInt(), 0xFF1E2226.toInt())
                if (!AcousticAdvisor.Space(r, kept + items).floorFits(fu)) continue
                piece("piege_basses", pos, fu.rotation, 0.4f, 0.4f, fu.h, 0xFF2A2E33.toInt(), 0xFF1E2226.toInt(), 0f, "Piège à basses")
                if (++count >= 4) break
            }
        }
        if (set.diffuser) {
            val backDist = D - rowDist.last()
            val (lo2, hi2) = spanAt(r, e, D - 0.1f)
            val bEdge = r.edges.minByOrNull { abs(it.n.dot(f) - 1f) + abs(it.depth(e.at(sc, D - 0.05f))) }
            if (bEdge != null && bEdge.n.dot(f) > 0.8f) {
                val s = bEdge.s(e.at(sc.coerceIn(lo2 + 0.4f, hi2 - 0.4f), D))
                val spans = AcousticAdvisor.Space(r, kept + items).freeSpans(bEdge, ear + risers.last() - 0.35f, ear + risers.last() + 0.35f)
                if (spans.any { s - 0.31f >= it.first && s + 0.31f <= it.second }) {
                    if (backDist >= 1.2f) piece("diffuseur", bEdge.at(s, 0.08f), bEdge.facing, 0.6f, 0.15f, 0.6f, 0xFFC49A6C.toInt(), 0xFF8A6440.toInt(), ear + risers.last() - 0.3f, "Diffuseur arrière")
                    else piece("panneau_acoustique", bEdge.at(s, 0.03f), bEdge.facing, 0.6f, 0.05f, 1.2f, 0xFF4F5D63.toInt(), 0xFF3A464B.toInt(), ear + risers.last() - 0.6f, "Panneau arrière")
                }
            }
        }
        val floorHard = kept.none { (it.type == "tapis" || it.type == "tapis_rond") && it.w * it.d > 2f }
        if (set.rug && floorHard) {
            val a = 0.6f; val b = (rowDist[0] + 0.2f).coerceAtMost(D - 0.3f)
            val (lo3, hi3) = spanAt(r, e, (a + b) / 2f)
            val w = min(hi3 - lo3 - 0.4f, max(2.0f, W + 0.8f))
            if (b - a > 0.8f && w > 1.2f) piece("tapis", e.at(sc.coerceIn(lo3 + w / 2f, hi3 - w / 2f), (a + b) / 2f), seatRot, w, b - a, 0.025f, 0xFF2A2830.toInt(), 0xFF1C1A20.toInt(), 0f, "Tapis épais")
        }
        if (set.curtains) {
            for (ed in r.edges) for (o in ed.openings) {
                if (!o.window) continue
                val mid = ed.at((o.s0 + o.s1) / 2f, 0.1f)
                if (kept.any { it.type == "rideau" && it.center.dist(mid) < 0.6f + it.w / 2f }) continue
                val w = min(o.s1 - o.s0 + 0.4f, ed.len - 0.1f)
                val h = min(H - 0.05f, o.y1 + 0.25f)
                val c = ed.at(((o.s0 + o.s1) / 2f).coerceIn(w / 2f, ed.len - w / 2f), 0.07f)
                piece("rideau", c, ed.facing, w, 0.12f, h, 0xFF1E2228.toInt(), 0xFF2C3138.toInt(), 0f, "Rideau occultant")
            }
        }
        if (set.stars && salonSofa == null) {
            val (lo4, hi4) = spanAt(r, e, dM)
            val w = min(hi4 - lo4 - 0.6f, max(2.4f, maxSeats * seatW + 1.2f))
            val a = max(0.4f, rowDist.first() - 1.6f); val b = min(D - 0.4f, rowDist.last() + 0.6f)
            if (w > 1f && b - a > 1f) piece("ciel_etoile", e.at(sc.coerceIn(lo4 + w / 2f, hi4 - w / 2f), (a + b) / 2f), seatRot, w, b - a, 0.025f, 0xFF0D1220.toInt(), 0xFFFFFFFF.toInt(), H - 0.03f, "Ciel étoilé")
        }

        // ------------------------------------------------------------ vérifications
        val rec = if (set.angle >= 40) "40° (cinéma)" else if (set.angle >= 36) "36° (immersion)" else "30° (confort)"
        checks.add(AcIssue(0, "Écran ${diag.toInt()}\" à ${f1(dM)} m", "Il occupe ${viewAngle.toInt()}° de ton champ de vision (visé : $rec). ${f2(W)} × ${f2(Hs)} m, bas de l'image à ${(bottom * 100).toInt()} cm."))
        for (s in spks) if (!s.ok) checks.add(AcIssue(1, "${s.label} hors de la zone conseillée",
            "Elle est à ${abs(s.az).toInt()}°" + (if (s.type == "enceinte_plafond") " (élévation ${s.el.toInt()}°)" else "") + " au lieu de ${s.rec} : la pièce ne permet pas mieux."))
        if (rows > 1) checks.add(AcIssue(0, "Estrades", (1 until rows).joinToString(" · ") { "rang ${it + 1} : ${(risers[it] * 100).toInt()} cm" } + " pour voir tout l'écran au-dessus des têtes."))
        if (bestSub != null && worstStd > bestStd + 0.8f) checks.add(AcIssue(0, "Caisson placé ${bestSub.first}",
            "La simulation donne des basses plus régulières aux places assises (±${f1(bestStd)} dB contre ±${f1(worstStd)} dB à la pire position testée)."))
        chosen?.warnings?.forEach { checks.add(AcIssue(1, "Vidéoprojecteur", it)) }
        val rear = D - rowDist.last()
        if (rear < 0.5f) checks.add(AcIssue(1, "Dernier rang collé au mur", "Les basses s'y accumulent : laisse si possible 50 cm derrière les têtes."))

        // ------------------------------------------------------------ liste d'achats
        val shopping = shopping(set, items, spks, chosen, diag.toInt(), W, Hs, r, ambient, maxSeats, rows, D)
        val wallColor = if (set.darkWalls && set.mode == "dedie") 0xFF2B2C31.toInt() else null
        return CinemaPlan(e, f, left, scrC, W, Hs, bottom, diag.toInt(), viewAngle, seats, mlp, ear, rowDist, risers, spks, subText,
            if (bestStd == Float.MAX_VALUE) 0f else bestStd, worstStd, fits, chosen, items, remove, checks, shopping, wallColor, D)
    }

    /** Adéquation d'un vidéoprojecteur à la pièce et à l'écran. */
    fun fit(pj: Projector, W: Float, Hs: Float, bottom: Float, H: Float, D: Float, dM: Float, rowDist: FloatArray, risers: FloatArray, set: CinemaSetup, ambient: Boolean): ProjectorFit {
        val reasons = ArrayList<String>()
        val warnings = ArrayList<String>()
        val diag = diagFromWidth(W, "16:9")
        var feasible = diag in pj.minDiag.toFloat()..(pj.maxDiag + 1f)
        var distance: Float
        var lens: Float
        var drop = 0f
        if (!feasible) warnings.add("image possible de ${pj.minDiag} à ${pj.maxDiag} pouces")
        if (pj.ust) {
            distance = max(0.05f, pj.tMin * W - 0.25f)
            lens = 0.6f
            reasons.add("se pose sous l'écran, rien à fixer au plafond")
        } else {
            val lo = max(pj.tMin * W, 1.2f)
            val hi = min(pj.tMax * W, D - 0.35f)
            if (lo > hi) {
                feasible = false
                if (pj.tMin * W > D - 0.35f) warnings.add(String.format(Locale.FRANCE, "il faudrait au moins %.1f m de recul", pj.tMin * W))
                else warnings.add("trop près de l'écran même au zoom maximal")
                distance = lo
            } else {
                distance = (dM + 0.6f).coerceIn(lo, hi)
                if (pj.tMax > pj.tMin + 0.05f) reasons.add(String.format(Locale.FRANCE, "se place entre %.1f et %.1f m de l'écran", lo, hi))
            }
            // hauteur de l'objectif et décalage
            val top = H - 0.16f
            val center = bottom + Hs / 2f
            val natural = top - pj.offset * Hs
            val excess = natural - center - pj.vShift * Hs
            if (excess > 0f) drop = excess
            lens = top - drop
            if (drop > 0.8f) warnings.add(String.format(Locale.FRANCE, "potence de %.0f cm nécessaire (peu de décalage d'objectif)", drop * 100f))
            // faisceau au-dessus des têtes
            for (i in rowDist.indices) {
                val d = rowDist[i]
                if (d >= distance) continue
                val beam = bottom + (lens - bottom) * d / distance
                if (beam < 1.18f + risers[i] + 0.03f) { warnings.add("le rang ${i + 1} coupe le bas de l'image : monte l'écran ou recule le projecteur"); break }
            }
        }
        val area = W * Hs * 10.764f
        val fL = pj.lumens * 0.65f / max(1f, area)
        var score = pj.quality * 10f
        when {
            fL < 14f -> { score -= 25f; warnings.add(String.format(Locale.FRANCE, "image un peu sombre sur cette taille (≈ %.0f fL)", fL)) }
            fL < 22f -> score += 4f
            else -> { score += 10f; reasons.add("lumineux sur cette taille d'écran") }
        }
        if (ambient) {
            if (fL < 30f) { score -= 10f; warnings.add("la pièce n'est pas totalement sombre : il manque de luminosité en journée") }
            else { score += 8f; reasons.add("tient une pièce pas tout à fait sombre") }
        }
        val cap = budgetMax[set.budget] ?: 3500
        if (pj.price > cap) score -= 30f * (pj.price.toFloat() / cap - 1f) + 10f
        else score += 8f * (pj.price.toFloat() / cap)
        if (set.mode == "salon" && pj.lifestyle) { score += 5f; reasons.add("applications intégrées, pratique au salon") }
        if (set.mode == "dedie" && pj.native4k) { score += 6f; reasons.add("vrai 4K natif") }
        if (pj.ust) score += if (set.mode == "salon" || D < 3.5f) 6f else -15f
        if (!feasible) score -= 1000f
        return ProjectorFit(pj, feasible, distance, lens, drop, fL, score, reasons, warnings)
    }

    // ================================================================== liste d'achats

    private fun tier(set: CinemaSetup) = when (set.budget) { "essentiel" -> 0; "premium" -> 2; else -> 1 }

    private fun range(set: CinemaSetup, vararg v: Int): Pair<Int, Int> {
        val t = tier(set)
        return v[t * 2] to v[t * 2 + 1]
    }

    fun channels(layout: String): Int {
        val parts = layout.split('.')
        val base = parts[0].toIntOrNull() ?: 5
        val top = parts.getOrNull(2)?.toIntOrNull() ?: 0
        return base + top
    }

    private fun shopping(set: CinemaSetup, items: List<Furniture>, spks: List<Spk>, chosen: ProjectorFit?, diag: Int, W: Float, Hs: Float,
                         r: AcRoom, ambient: Boolean, seats: Int, rows: Int, D: Float): List<ShopItem> {
        val out = ArrayList<ShopItem>()
        fun add(g: String, name: String, spec: String, qty: Int, lh: Pair<Int, Int>, query: String, furn: Boolean = false) =
            out.add(ShopItem(g, name, spec, qty, lh.first * qty, lh.second * qty, query, furn))
        val tv = set.display == "tv"
        // image
        if (tv) add("Image", "Télévision ${diag}\"", "4K HDR, idéalement OLED ou Mini-LED", 1, when {
            diag <= 65 -> range(set, 600, 1000, 1000, 1800, 1800, 3000)
            diag <= 77 -> range(set, 900, 1500, 1500, 2800, 2800, 4500)
            diag <= 85 -> range(set, 1200, 2000, 2000, 3500, 3500, 6000)
            else -> range(set, 2000, 3500, 3500, 6000, 6000, 12000)
        }, "télévision $diag pouces 4K")
        else {
            chosen?.let { add("Image", it.p.name, it.p.tech + " · " + it.mountText, 1, it.p.price to it.p.price, it.p.name + " vidéoprojecteur") }
            val alr = chosen?.p?.ust == true || ambient
            add("Image", "Écran ${diag}\" ${if (set.aspect == "2.35") "2,35:1" else "16:9"}", (if (chosen?.p?.ust == true) "toile anti-lumière pour ultra courte focale" else if (alr) "toile anti-lumière (ALR), cadre fixe" else "toile blanche mate gain 1.0, cadre fixe") +
                String.format(Locale.FRANCE, " · image %.2f × %.2f m", W, Hs), 1,
                if (alr) range(set, 500, 900, 900, 1600, 1600, 3500) else range(set, 200, 450, 450, 1000, 1000, 2500),
                "écran de projection cadre fixe $diag pouces " + if (alr) "ALR" else "16:9")
            if (chosen != null && !chosen.p.ust) add("Image", "Support de plafond", if (chosen.drop > 0.05f) String.format(Locale.FRANCE, "avec rallonge de %.0f cm", chosen.drop * 100f) else "réglable, fixation béton ou placo renforcé", 1,
                40 to 120, "support plafond vidéoprojecteur")
            val hdmi = chosen?.let { ceil((it.distance + 2.5f) / 5f).toInt() * 5 } ?: 10
            add("Image", "Câble HDMI 2.1 fibre optique", "$hdmi m, 48 Gb/s (4K 120 Hz, HDR)", 1, (if (hdmi <= 10) 40 else 60) to (if (hdmi <= 10) 90 else 140), "câble HDMI 2.1 fibre optique $hdmi m")
        }
        // son
        val ch = channels(set.layout)
        add("Son", "Ampli home cinéma ${set.layout}", "$ch canaux amplifiés, Dolby Atmos/DTS:X, correction de pièce (Audyssey, Dirac ou YPAO)", 1,
            if (ch <= 7) range(set, 400, 700, 700, 1300, 1300, 3000) else range(set, 900, 1400, 1400, 2500, 2500, 5000),
            "ampli home cinéma $ch canaux dolby atmos")
        val fronts = spks.firstOrNull { it.code == "L" }?.type
        when (fronts) {
            "enceinte_colonne" -> add("Son", "Paire d'enceintes colonnes", "avant gauche et droite", 1, range(set, 400, 900, 900, 2500, 2500, 6000), "paire enceintes colonnes home cinéma")
            "enceinte_biblio" -> add("Son", "Paire d'enceintes compactes + pieds", "avant gauche et droite, pieds de 60 cm", 1, range(set, 300, 600, 600, 1500, 1500, 4000), "paire enceintes bibliothèque pieds")
            else -> add("Son", "Paire d'enceintes murales ou encastrables", "avant gauche et droite", 1, range(set, 250, 500, 500, 1200, 1200, 3000), "enceintes encastrables murales home cinéma")
        }
        if (spks.any { it.code == "C" }) add("Son", "Enceinte centrale", "pour les dialogues, assortie aux enceintes avant", 1, range(set, 150, 350, 350, 900, 900, 2000), "enceinte centrale home cinéma")
        val surr = spks.count { it.code.startsWith("S") && !it.code.startsWith("SW") }
        if (surr > 0) add("Son", "Enceintes surround murales", "$surr enceintes, fixées à ${(spks.first { it.code.startsWith("S") && !it.code.startsWith("SW") }.elevation * 100).toInt()} cm", surr / 2,
            range(set, 150, 400, 400, 900, 900, 2000), "paire enceintes surround murales")
        val tops = spks.count { it.type == "enceinte_plafond" }
        if (tops > 0) add("Son", "Enceintes de plafond Dolby Atmos", "$tops enceintes encastrables ou en saillie", tops / 2, range(set, 150, 400, 400, 1000, 1000, 2500), "enceintes plafond encastrables dolby atmos")
        val subs = spks.count { it.type == "caisson_basses" }
        add("Son", "Caisson de basses", if (subs > 1) "$subs caissons, placés pour des basses régulières" else "placé là où les basses sont les plus régulières", subs,
            range(set, 300, 600, 700, 1500, 1500, 4000), "caisson de basses home cinéma")
        val cable = ceil(spks.filter { it.type != "caisson_basses" }.sumOf { (it.dist + 3.0) * 1.2 } / 10.0).toInt() * 10
        add("Son", "Câble haut-parleur", "$cable m, 2 × 2,5 mm² (+ câble caisson)", 1, cable * 2 to cable * 4, "câble haut-parleur 2x2,5 mm²")
        // confort
        val fauteuils = items.count { it.type == "fauteuil_cinema" }
        if (fauteuils > 0) add("Confort", "Fauteuils de cinéma inclinables", "$fauteuils places, relax électrique, porte-gobelets", fauteuils, range(set, 300, 600, 500, 900, 900, 2000), "fauteuil cinéma relax électrique", true)
        val canapes = items.count { it.type == "canape" }
        if (canapes > 0) add("Confort", "Canapé de cinéma relax", "$canapes canapé(s) de ${f1(items.first { it.type == "canape" }.w)} m", canapes, range(set, 700, 1200, 1200, 2500, 2500, 5000), "canapé relax électrique home cinéma", true)
        for (es in items.filter { it.type == "estrade" }) add("Confort", "Estrade (rang surélevé)", String.format(Locale.FRANCE, "%.1f × %.1f m, %.0f cm de haut : ossature bois, OSB 18 mm, moquette", es.w, es.d, es.h * 100), 1,
            range(set, 150, 350, 300, 600, 600, 1500), "estrade home cinéma kit", true)
        items.firstOrNull { it.type == "tapis" }?.let { add("Confort", "Tapis épais ou moquette", String.format(Locale.FRANCE, "%.1f × %.1f m, foncé", it.w, it.d), 1, range(set, 120, 300, 250, 600, 600, 1500), "tapis épais foncé ${(it.w * 100).toInt()}x${(it.d * 100).toInt()}", true) }
        if (items.any { it.type == "meuble_tv" }) add("Confort", "Meuble bas", "pour l'enceinte centrale et l'ampli, ${(items.first { it.type == "meuble_tv" }.w * 100).toInt()} cm", 1, range(set, 80, 200, 200, 500, 500, 1200), "meuble tv bas noir", true)
        // acoustique
        val pan = items.count { it.type == "panneau_acoustique" }
        if (pan > 0) add("Acoustique", "Panneaux acoustiques", "$pan panneaux de 60 × 120 cm, 5 cm d'épaisseur", pan, range(set, 45, 90, 70, 140, 120, 250), "panneau acoustique 60x120 5 cm", true)
        val traps = items.count { it.type == "piege_basses" }
        if (traps > 0) add("Acoustique", "Pièges à basses d'angle", "$traps colonnes pour les coins", traps, range(set, 90, 180, 150, 300, 300, 600), "piège à basses angle bass trap", true)
        if (items.any { it.type == "diffuseur" }) add("Acoustique", "Diffuseur arrière", "60 × 60 cm, bois", 1, range(set, 80, 180, 150, 300, 300, 700), "diffuseur acoustique bois skyline", true)
        if (items.any { it.type == "nuage_acoustique" }) add("Acoustique", "Nuage acoustique", "120 × 180 cm au plafond", 1, range(set, 150, 300, 250, 500, 500, 1000), "nuage acoustique plafond suspendu", true)
        // ambiance
        val curtains = items.count { it.type == "rideau" }
        if (curtains > 0) add("Ambiance", "Rideaux occultants", "$curtains fenêtre(s), velours noir, du plafond au sol", curtains, range(set, 50, 120, 100, 250, 250, 600), "rideau occultant velours noir", true)
        items.firstOrNull { it.type == "ciel_etoile" }?.let { add("Ambiance", "Ciel étoilé", String.format(Locale.FRANCE, "%.1f × %.1f m, fibre optique", it.w, it.d), 1, range(set, 100, 250, 400, 900, 900, 2500), "kit ciel étoilé fibre optique plafond", true) }
        if (set.darkWalls && set.mode == "dedie") {
            val area = r.perimeter * r.height
            val liters = ceil(area * 2f / 10f / 2.5f).toInt() * 2.5f
            add("Ambiance", "Peinture mate foncée", String.format(Locale.FRANCE, "%.1f L pour 2 couches (%.0f m² de murs), gris anthracite ou bleu nuit", liters, area), 1,
                (liters * 8).toInt() to (liters * 18).toInt(), "peinture mate anthracite murs", true)
        }
        return out
    }

    /** Liens de recherche pour un article de la liste. */
    fun shopLinks(item: ShopItem): List<Pair<String, String>> {
        val q = URLEncoder.encode(item.query, "UTF-8")
        val out = ArrayList<Pair<String, String>>()
        out.add("Google Shopping" to "https://www.google.com/search?tbm=shop&q=$q")
        out.add("Amazon" to "https://www.amazon.fr/s?k=$q")
        if (item.furniture) out.add("IKEA" to "https://www.ikea.com/fr/fr/search/?q=$q")
        else out.add("Fnac" to "https://www.fnac.com/SearchResult/ResultList.aspx?Search=$q")
        out.add("Leboncoin" to "https://www.leboncoin.fr/recherche?text=$q")
        return out
    }

    /** Liste d'achats en texte (à partager). */
    fun shoppingText(roomName: String, plan: CinemaPlan): String {
        val sb = StringBuilder("🎬 Home cinéma · $roomName\n")
        for ((g, list) in plan.shopping.groupBy { it.group }) {
            sb.append("\n").append(g.uppercase(Locale.FRANCE)).append("\n")
            for (it in list) sb.append("• ").append(if (it.qty > 1) "${it.qty} × " else "").append(it.name).append(" — ").append(it.spec)
                .append(" (").append(it.lo).append("–").append(it.hi).append(" €)\n")
        }
        sb.append("\nTotal indicatif : ${plan.priceLo}–${plan.priceHi} €\nPrix indicatifs (vidéoprojecteurs relevés en décembre 2026), à vérifier au moment d'acheter.")
        return sb.toString()
    }
}
