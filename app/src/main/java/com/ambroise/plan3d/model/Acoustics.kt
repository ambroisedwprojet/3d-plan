package com.ambroise.plan3d.model

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** Réglages acoustiques d'une pièce : usage, matériaux, mesure au micro. "auto" = déduit du plan. */
class RoomAcoustic(
    var key: String,
    var level: Int,
    var ax: Float,
    var ay: Float,
    var usage: String = "auto",
    var floor: String = "auto",
    var walls: String = "auto",
    var ceiling: String = "auto",
    /** Objets et déco non dessinés : 0 = peu, 1 = normal, 2 = beaucoup. */
    var clutter: Int = 1,
    var partitions: String = "auto",
    /** Correction issue d'une mesure au micro (temps mesuré / temps calculé). */
    var calib: Float = 1f,
    /** Temps de réverbération mesurés à 500, 1000 et 2000 Hz (0 = pas de mesure). */
    var measured: FloatArray = FloatArray(3)
) {
    fun copy() = RoomAcoustic(key, level, ax, ay, usage, floor, walls, ceiling, clutter, partitions, calib, measured.copyOf())
}

/** Matériau : coefficients d'absorption par bande d'octave (125 Hz à 4 kHz). */
class AcMaterial(val id: String, val label: String, val alpha: FloatArray)

/** Usage d'une pièce : temps de réverbération conseillé (moyenne 500 Hz–1 kHz) et niveau sonore typique. */
class AcUsage(val id: String, val label: String, val emoji: String, val lo: Float, val hi: Float, val level: Float)

/** Une ouverture le long d'un bord de pièce (abscisse s0..s1, hauteur y0..y1). */
class AcOpening(val id: Long, val s0: Float, val s1: Float, val y0: Float, val y1: Float, val window: Boolean) {
    val area: Float get() = (s1 - s0) * (y1 - y0)
}

/** Bord intérieur d'une pièce (côté pièce du mur), avec sa normale vers l'intérieur. */
class AcEdge(val index: Int, val a: Vec2, val b: Vec2, val n: Vec2, val wall: Wall?) {
    val len: Float = a.dist(b)
    val e: Vec2 = if (len > 1e-5f) (b - a) * (1f / len) else Vec2(1f, 0f)
    val openings = ArrayList<AcOpening>()
    fun s(p: Vec2): Float = (p - a).dot(e)
    fun depth(p: Vec2): Float = (p - a).dot(n)
    fun at(s: Float, inward: Float = 0f): Vec2 = a + e * s + n * inward
    /** Rotation d'un meuble dont la face avant regarde vers l'intérieur de la pièce. */
    val facing: Float get() = Geo.deg(atan2(-n.x, n.y))
}

/** Géométrie d'une pièce pour l'acoustique (polygone intérieur, bords, ouvertures, volume). */
class AcRoom(
    val face: RoomDetector.Face,
    val level: Int,
    val name: String,
    val poly: List<Vec2>,
    val edges: List<AcEdge>,
    val height: Float,
    val doorZones: List<List<Vec2>>,
    val windowZones: List<Pair<List<Vec2>, Float>>
) {
    val area: Float = abs(Geo.polygonArea(poly))
    val volume: Float = area * height
    val perimeter: Float = Geo.perimeter(poly)
    val centroid: Vec2 = Geo.centroid(poly).let { if (Geo.pointInPolygon(it, poly)) it else poly.first() }

    // repère des modes propres : axe du plus long bord
    val axisU: Vec2
    val axisV: Vec2
    val origin: Vec2
    val dimL: Float
    val dimW: Float
    /** Part du rectangle englobant occupée par la pièce (1 = rectangle). */
    val rectangularity: Float

    init {
        val longest = edges.maxByOrNull { it.len }
        axisU = longest?.e ?: Vec2(1f, 0f)
        axisV = axisU.perp()
        var u0 = Float.MAX_VALUE; var u1 = -Float.MAX_VALUE; var v0 = Float.MAX_VALUE; var v1 = -Float.MAX_VALUE
        for (p in poly) {
            val u = p.dot(axisU); val v = p.dot(axisV)
            u0 = min(u0, u); u1 = max(u1, u); v0 = min(v0, v); v1 = max(v1, v)
        }
        dimL = max(0.5f, u1 - u0)
        dimW = max(0.5f, v1 - v0)
        origin = axisU * u0 + axisV * v0
        rectangularity = (area / (dimL * dimW)).coerceIn(0f, 1f)
    }

    /** Coordonnées dans le repère des modes (0..L, 0..W). */
    fun local(p: Vec2): Vec2 = Vec2((p - origin).dot(axisU), (p - origin).dot(axisV))
    fun world(x: Float, y: Float): Vec2 = origin + axisU * x + axisV * y
    fun inside(p: Vec2): Boolean = Geo.pointInPolygon(p, poly)
}

/** Un problème ou un constat, du plus grave (2) au simple conseil (0). */
class AcIssue(val severity: Int, val title: String, val text: String)

/** Écho flottant possible entre deux murs nus et parallèles. */
class AcFlutter(val e1: Int, val e2: Int, val distance: Float, val bare1: Float, val bare2: Float)

/** Isolation vers une pièce voisine. */
class AcNeighbor(val name: String, val rw: Float, val heard: Float, val verdict: String, val withDoor: Boolean)

/** Mode propre (fréquence, ordre). */
class AcMode(val f: Float, val nx: Int, val ny: Int, val nz: Int) {
    val axial: Boolean get() = (if (nx > 0) 1 else 0) + (if (ny > 0) 1 else 0) + (if (nz > 0) 1 else 0) == 1
}

class AcResult(
    val rt: FloatArray,
    val usage: AcUsage,
    val mid: Float,
    val c50: Float,
    val score: Int,
    val verdict: String,
    val issues: List<AcIssue>,
    val flutters: List<AcFlutter>,
    val neighbors: List<AcNeighbor>,
    val modes: List<AcMode>,
    val boomy: List<Float>,
    val schroeder: Float,
    val seat: Vec2?,
    val seatBass: Float,
    val absorption: FloatArray
) {
    fun rtText(): String = String.format(Locale.FRANCE, "%.2f s", mid)
}

object Acoustics {
    val bands = intArrayOf(125, 250, 500, 1000, 2000, 4000)
    val bandLabels = listOf("125", "250", "500", "1k", "2k", "4k")
    private const val C = 343f

    private fun fa(vararg v: Float) = v

    val floors = listOf(
        AcMaterial("parquet", "Parquet collé ou cloué", fa(0.15f, 0.11f, 0.10f, 0.07f, 0.06f, 0.07f)),
        AcMaterial("stratifie", "Parquet flottant, stratifié", fa(0.04f, 0.04f, 0.07f, 0.06f, 0.06f, 0.07f)),
        AcMaterial("carrelage", "Carrelage, pierre", fa(0.01f, 0.01f, 0.015f, 0.02f, 0.02f, 0.02f)),
        AcMaterial("beton", "Béton ciré", fa(0.01f, 0.01f, 0.02f, 0.02f, 0.02f, 0.02f)),
        AcMaterial("vinyle", "Vinyle, lino", fa(0.02f, 0.03f, 0.03f, 0.03f, 0.03f, 0.02f)),
        AcMaterial("moquette", "Moquette", fa(0.05f, 0.15f, 0.35f, 0.55f, 0.65f, 0.70f))
    )
    val wallMaterials = listOf(
        AcMaterial("placo", "Plaques de plâtre", fa(0.29f, 0.10f, 0.05f, 0.04f, 0.07f, 0.09f)),
        AcMaterial("platre", "Enduit sur maçonnerie", fa(0.013f, 0.015f, 0.02f, 0.03f, 0.04f, 0.05f)),
        AcMaterial("brique", "Brique apparente", fa(0.03f, 0.03f, 0.03f, 0.04f, 0.05f, 0.07f)),
        AcMaterial("pierre", "Pierre", fa(0.02f, 0.02f, 0.03f, 0.04f, 0.05f, 0.05f)),
        AcMaterial("beton", "Béton brut", fa(0.01f, 0.01f, 0.02f, 0.02f, 0.02f, 0.03f)),
        AcMaterial("bois", "Lambris bois", fa(0.28f, 0.22f, 0.17f, 0.09f, 0.10f, 0.11f)),
        AcMaterial("carrelage", "Carrelage mural", fa(0.01f, 0.01f, 0.01f, 0.02f, 0.02f, 0.02f))
    )
    val ceilings = listOf(
        AcMaterial("placo", "Plafond en plâtre", fa(0.20f, 0.10f, 0.05f, 0.04f, 0.07f, 0.09f)),
        AcMaterial("beton", "Dalle béton", fa(0.01f, 0.01f, 0.02f, 0.02f, 0.02f, 0.03f)),
        AcMaterial("bois", "Lambris bois", fa(0.28f, 0.22f, 0.17f, 0.09f, 0.10f, 0.11f)),
        AcMaterial("poutres", "Poutres apparentes", fa(0.15f, 0.12f, 0.10f, 0.10f, 0.10f, 0.10f)),
        AcMaterial("acoustique", "Plafond acoustique", fa(0.45f, 0.65f, 0.75f, 0.75f, 0.70f, 0.65f))
    )
    private val GLASS = fa(0.35f, 0.25f, 0.18f, 0.12f, 0.07f, 0.04f)
    private val DOOR = fa(0.14f, 0.10f, 0.06f, 0.08f, 0.10f, 0.10f)

    val usages = listOf(
        AcUsage("salon", "Salon", "🛋️", 0.4f, 0.6f, 75f),
        AcUsage("cinema", "Home cinéma", "🎬", 0.2f, 0.4f, 90f),
        AcUsage("chambre", "Chambre", "🛏️", 0.3f, 0.5f, 60f),
        AcUsage("bureau", "Bureau, visio", "💻", 0.3f, 0.5f, 65f),
        AcUsage("musique", "Musique", "🎸", 0.25f, 0.45f, 92f),
        AcUsage("repas", "Salle à manger", "🍽️", 0.4f, 0.6f, 75f),
        AcUsage("cuisine", "Cuisine", "🍳", 0.4f, 0.7f, 70f),
        AcUsage("sdb", "Salle de bain", "🛁", 0.5f, 0.9f, 65f),
        AcUsage("entree", "Entrée, couloir", "🚪", 0.5f, 0.9f, 65f)
    )

    fun usage(id: String): AcUsage = usages.firstOrNull { it.id == id } ?: usages[0]
    fun floorMat(id: String) = floors.firstOrNull { it.id == id } ?: floors[1]
    fun wallMat(id: String) = wallMaterials.firstOrNull { it.id == id } ?: wallMaterials[0]
    fun ceilingMat(id: String) = ceilings.firstOrNull { it.id == id } ?: ceilings[0]

    private fun norm(s: String) = FurnitureCatalog.norm(s)

    /** Usage déduit du nom de la pièce et de ses meubles. */
    fun autoUsage(name: String, area: Float, types: Collection<String>): String {
        val n = norm(name)
        if (n.contains("cinema") || n.contains("home") || n.contains("projection") || "ecran_projection" in types || "fauteuil_cinema" in types) return "cinema"
        if (n.contains("musique") || n.contains("studio") || n.contains("piano")) return "musique"
        return when (RoomPlanner.category(name, area, types)) {
            "salon" -> "salon"
            "chambre", "enfant" -> "chambre"
            "manger" -> "repas"
            "cuisine" -> "cuisine"
            "bureau" -> "bureau"
            "sdb", "wc" -> "sdb"
            "entree" -> "entree"
            else -> "salon"
        }
    }

    // ================================================================== géométrie

    /** Polygone intérieur, bords et ouvertures d'une pièce. */
    fun room(p: Project, face: RoomDetector.Face, li: Int): AcRoom {
        val walls = p.wallsOf(li)
        val ops = p.openingsOf(li)
        val pts = face.points
        val touching = walls.filter { w -> pts.any { Geo.distToSegment(it, w.a, w.b) < 0.05f } }
        val half = (touching.maxOfOrNull { it.thickness } ?: 0.12f) / 2f
        val inner = Geo.offsetPolygon(pts, -half)
        val poly = if (inner.size == pts.size && abs(Geo.polygonArea(inner)) > 0.3f) inner else pts
        val edges = ArrayList<AcEdge>()
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[(i + 1) % poly.size]
            val oa = pts[i % pts.size]
            val ob = pts[(i + 1) % pts.size]
            val mid = (oa + ob) * 0.5f
            val dir = (ob - oa).normalized()
            val wall = walls.filter { w -> w.kind == "mur" || w.kind == "garde_corps" }
                .filter { w -> abs(w.dir.cross(dir)) < 0.05f && Geo.distToSegment(mid, w.a, w.b) < 0.06f }
                .minByOrNull { Geo.distToSegment(mid, it.a, it.b) }
            var n = (b - a).normalized().perp()
            if (!Geo.pointInPolygon((a + b) * 0.5f + n * 0.05f, poly)) n = n * -1f
            edges.add(AcEdge(i, a, b, n, wall))
        }
        // ouvertures : rattachées au bord le plus proche
        val doorZones = ArrayList<List<Vec2>>()
        val windowZones = ArrayList<Pair<List<Vec2>, Float>>()
        val H = p.levelHeight(li)
        for (o in ops) {
            val w = walls.firstOrNull { it.id == o.wallId } ?: continue
            val c = w.a + (w.b - w.a) * o.t
            val ed = edges.minByOrNull { abs(it.depth(c)) + if (it.s(c) < -0.1f || it.s(c) > it.len + 0.1f) 10f else 0f } ?: continue
            if (abs(ed.depth(c)) > w.thickness / 2f + 0.12f || ed.s(c) < -0.1f || ed.s(c) > ed.len + 0.1f) continue
            if (abs(w.dir.cross(ed.e)) > 0.1f) continue
            val s = ed.s(c)
            val door = o.type == OpeningType.DOOR
            val y0 = if (door) 0f else o.sill
            val y1 = min(H, y0 + o.height)
            ed.openings.add(AcOpening(o.id, (s - o.width / 2f).coerceAtLeast(0f), (s + o.width / 2f).coerceAtMost(ed.len), y0, y1, !door))
            val depth = if (door) 0.95f else 0.55f
            val extra = if (door) 0.12f else 0.05f
            val a0 = ed.at(s - o.width / 2 - extra, -0.2f)
            val a1 = ed.at(s + o.width / 2 + extra, -0.2f)
            val zone = listOf(a0, a1, ed.at(s + o.width / 2 + extra, depth), ed.at(s - o.width / 2 - extra, depth))
            if (door) doorZones.add(zone) else windowZones.add(zone to o.sill)
        }
        return AcRoom(face, li, p.roomNamesOf(li)[face.key] ?: "Pièce", poly, edges, H, doorZones, windowZones)
    }

    /** Meubles de la pièce (centre dans le polygone, ou collés au bord). */
    fun furnitureIn(r: AcRoom, list: List<Furniture>): List<Furniture> =
        list.filter { f -> r.inside(f.center) || r.edges.any { e -> abs(e.depth(f.center)) < 0.25f && e.s(f.center) in 0f..e.len && Geo.pointInPolygon(f.center + e.n * 0.3f, r.poly) } }

    // ================================================================== absorption

    private val SEAT = fa(0.35f, 0.55f, 0.75f, 0.85f, 0.90f, 0.90f)
    private val BED = fa(0.15f, 0.30f, 0.50f, 0.60f, 0.65f, 0.65f)
    private val RUG = fa(0.02f, 0.06f, 0.14f, 0.37f, 0.60f, 0.65f)
    private val RUG_THICK = fa(0.08f, 0.24f, 0.57f, 0.69f, 0.71f, 0.73f)
    private val CURTAIN = fa(0.14f, 0.35f, 0.55f, 0.72f, 0.70f, 0.65f)
    private val BOOKS = fa(0.10f, 0.20f, 0.30f, 0.35f, 0.35f, 0.35f)
    private val WARDROBE = fa(0.12f, 0.10f, 0.08f, 0.08f, 0.08f, 0.08f)
    private val CLOTHES = fa(0.10f, 0.20f, 0.35f, 0.45f, 0.50f, 0.50f)
    private val UPHOLSTERED = fa(0.10f, 0.25f, 0.45f, 0.60f, 0.60f, 0.60f)
    private val PLANT = fa(0.02f, 0.04f, 0.08f, 0.12f, 0.15f, 0.18f)
    private val PANEL = fa(0.25f, 0.75f, 1.0f, 1.0f, 0.95f, 0.90f)
    private val ART_PANEL = fa(0.15f, 0.55f, 0.90f, 1.0f, 0.95f, 0.90f)
    private val SLATS = fa(0.15f, 0.40f, 0.80f, 0.85f, 0.75f, 0.60f)
    private val TRAP = fa(0.85f, 0.95f, 1.0f, 1.0f, 1.0f, 1.0f)
    private val DIFFUSER = fa(0.10f, 0.15f, 0.20f, 0.20f, 0.15f, 0.15f)
    private val CLOUD = fa(0.40f, 0.80f, 1.0f, 1.0f, 1.0f, 1.0f)
    private val STARS = fa(0.15f, 0.40f, 0.70f, 0.80f, 0.80f, 0.75f)
    private val RISER = fa(0.25f, 0.25f, 0.35f, 0.50f, 0.60f, 0.65f)
    private val SCREEN = fa(0.05f, 0.08f, 0.10f, 0.15f, 0.20f, 0.25f)
    private val HARD = fa(0.03f, 0.03f, 0.04f, 0.04f, 0.04f, 0.04f)
    private val CLUTTER = fa(0.03f, 0.06f, 0.10f, 0.12f, 0.12f, 0.12f)

    /** Types de meubles qui cassent les échos (absorbent ou diffusent) quand ils couvrent un mur. */
    val treatsWall = setOf(
        "bibliotheque", "etagere", "rideau", "panneau_acoustique", "tableau_acoustique", "panneau_tasseaux",
        "diffuseur", "piege_basses", "tete_lit", "dressing", "armoire", "canape", "canape_angle", "lit", "grande_plante"
    )

    /** Surface d'absorption équivalente (m²) d'un meuble, par bande. */
    fun absorptionOf(f: Furniture): FloatArray {
        val w = f.w; val d = f.d; val h = f.h
        fun k(c: FloatArray, s: Float) = FloatArray(6) { c[it] * s }
        return when (f.type) {
            "canape" -> k(SEAT, max(1f, w / 0.65f))
            "canape_angle" -> k(SEAT, max(2f, (w + d) / 0.7f))
            "fauteuil", "fauteuil_cinema" -> k(SEAT, if (f.type == "fauteuil_cinema") 1.15f else 1f)
            "pouf" -> k(SEAT, 0.4f)
            "lit", "lit_simple", "lit_enfant", "lit_superpose", "lit_bebe" -> k(BED, w * d * (if (f.type == "lit_superpose") 1.8f else 1f))
            "tapis", "tapis_rond" -> k(if (h >= 0.02f) RUG_THICK else RUG, w * d * (if (f.type == "tapis_rond") 0.785f else 1f))
            "rideau" -> k(CURTAIN, w * h * 0.8f)
            "bibliotheque" -> k(BOOKS, w * h)
            "etagere" -> k(BOOKS, w * h * 0.5f)
            "armoire" -> k(WARDROBE, w * h)
            "dressing" -> k(CLOTHES, w * h)
            "tete_lit" -> k(UPHOLSTERED, w * h)
            "plante", "cactus" -> PLANT.copyOf()
            "grande_plante" -> k(PLANT, 2.5f)
            "panneau_acoustique" -> k(PANEL, w * h)
            "tableau_acoustique" -> k(ART_PANEL, w * h)
            "panneau_tasseaux" -> k(SLATS, w * h)
            "piege_basses" -> k(TRAP, h * w * 1.2f)
            "diffuseur" -> k(DIFFUSER, w * h)
            "nuage_acoustique" -> k(CLOUD, w * d)
            "ciel_etoile" -> k(STARS, w * d)
            "estrade" -> k(RISER, w * d)
            "ecran_projection" -> k(SCREEN, w * h)
            else -> k(HARD, (w * d + w * h) * 0.5f)
        }
    }

    // ================================================================== analyse

    class Mats(val floor: AcMaterial, val wallsFor: (AcEdge) -> AcMaterial, val ceiling: AcMaterial)

    /** Matériaux réellement utilisés (réglages, sinon déduits du sol et des murs dessinés). */
    fun materials(p: Project, r: AcRoom, set: RoomAcoustic): Mats {
        val st = p.styleOf(r.face, r.level)
        val floorTex = p.floorFinish(st).texture
        val floor = if (set.floor != "auto") floorMat(set.floor) else floorMat(when (floorTex) {
            "b:parquet", "b:parquet_fonce", "b:chevron", "b:bois", "b:bois_terrasse" -> "parquet"
            "b:carrelage", "b:marbre", "b:terrazzo", "b:carreaux_ciment", "b:zellige", "b:mosaique", "b:dalles", "b:pierre" -> "carrelage"
            "b:beton" -> "beton"
            "b:composite" -> "vinyle"
            else -> "stratifie"
        })
        val wallTex = p.wallFinish(st).texture
        val fixed: AcMaterial? = when {
            set.walls != "auto" -> wallMat(set.walls)
            wallTex == "b:brique" -> wallMat("brique")
            wallTex == "b:pierre" -> wallMat("pierre")
            wallTex == "b:lambris" -> wallMat("bois")
            wallTex == "b:carrelage" || wallTex == "b:zellige" || wallTex == "b:mosaique" -> wallMat("carrelage")
            wallTex == "b:beton" -> wallMat("beton")
            else -> null
        }
        val ceiling = ceilingMat(if (set.ceiling == "auto") "placo" else set.ceiling)
        return Mats(floor, { e -> fixed ?: if ((e.wall?.thickness ?: 0.1f) > 0.16f) wallMat("platre") else wallMat("placo") }, ceiling)
    }

    /** Coefficient d'atténuation de l'air (m⁻¹, 20 °C, 50 %) par bande. */
    private val AIR = fa(0.0001f, 0.0003f, 0.0006f, 0.0011f, 0.0023f, 0.0068f)

    /** Absorption totale (m²) et surface totale par bande. */
    fun absorption(p: Project, r: AcRoom, set: RoomAcoustic, furniture: List<Furniture>): Pair<FloatArray, Float> {
        val m = materials(p, r, set)
        val A = FloatArray(6)
        val rugs = furniture.filter { it.type == "tapis" || it.type == "tapis_rond" }.sumOf { (it.w * it.d).toDouble() }.toFloat()
        val floorArea = max(0f, r.area - rugs)
        var total = r.area * 2f
        for (b in 0 until 6) A[b] += floorArea * m.floor.alpha[b] + r.area * m.ceiling.alpha[b]
        for (e in r.edges) {
            val wallArea = e.len * r.height
            total += wallArea
            var open = 0f
            for (o in e.openings) {
                open += o.area
                val c = if (o.window) GLASS else DOOR
                for (b in 0 until 6) A[b] += o.area * c[b]
            }
            val mat = m.wallsFor(e)
            for (b in 0 until 6) A[b] += max(0f, wallArea - open) * mat.alpha[b]
        }
        for (f in furniture) {
            val a = absorptionOf(f)
            for (b in 0 until 6) A[b] += a[b]
        }
        val clutter = when (set.clutter) { 0 -> 0.5f; 2 -> 1.6f; else -> 1f }
        for (b in 0 until 6) A[b] += r.area * CLUTTER[b] * clutter
        return A to total
    }

    /** Temps de réverbération par bande (formule d'Eyring), corrigé par la mesure éventuelle. */
    fun reverb(p: Project, r: AcRoom, set: RoomAcoustic, furniture: List<Furniture>): FloatArray {
        val (A, S) = absorption(p, r, set, furniture)
        val V = max(1f, r.volume)
        return FloatArray(6) { b ->
            val am = (A[b] / S).coerceIn(0.01f, 0.95f)
            val eq = -S * ln(1f - am) + 4f * AIR[b] * V
            (0.161f * V / eq * set.calib).coerceIn(0.05f, 6f)
        }
    }

    /** Clarté des voix C50 (dB) d'après le temps de réverbération (théorie statistique). */
    fun c50(t: Float): Float = (10.0 * log10(exp(0.69 / max(0.05f, t)) - 1.0)).toFloat()

    // ================================================================== modes et basses

    fun modes(r: AcRoom, fmax: Float = 300f): List<AcMode> {
        val out = ArrayList<AcMode>()
        val L = r.dimL; val W = r.dimW; val H = r.height
        val nxMax = (2f * fmax * L / C).toInt() + 1
        val nyMax = (2f * fmax * W / C).toInt() + 1
        val nzMax = (2f * fmax * H / C).toInt() + 1
        for (nx in 0..nxMax) for (ny in 0..nyMax) for (nz in 0..nzMax) {
            if (nx == 0 && ny == 0 && nz == 0) continue
            val f = C / 2f * sqrt((nx / L).pow(2) + (ny / W).pow(2) + (nz / H).pow(2))
            if (f <= fmax) out.add(AcMode(f, nx, ny, nz))
        }
        return out.sortedBy { it.f }
    }

    val bassFreqs: FloatArray = FloatArray(56) { (20.0 * 2.0.pow(it / 18.0)).toFloat() }

    /**
     * Réponse dans le grave (dB) au point [rcv] (hauteur [rz]) pour des sources aux points [src] (hauteurs [sz]),
     * par somme des modes d'une pièce rectangulaire équivalente.
     */
    fun bassResponse(r: AcRoom, src: List<Vec2>, sz: List<Float>, rcv: Vec2, rz: Float, t125: Float, ms: List<AcMode>): FloatArray {
        val L = r.dimL; val W = r.dimW; val H = r.height
        val pr = r.local(rcv)
        val ls = src.map { r.local(it) }
        val delta = 6.91f / max(0.15f, t125)
        val out = FloatArray(bassFreqs.size)
        // composantes communes : ψ(r) et somme des ψ(s) pour chaque mode
        val wts = FloatArray(ms.size + 1)
        val f2n = FloatArray(ms.size + 1)
        // mode (0,0,0) : effet de « chambre de pression »
        wts[0] = src.size.toFloat(); f2n[0] = 0f
        for ((i, m) in ms.withIndex()) {
            val psiR = cos(PI * m.nx * pr.x / L) * cos(PI * m.ny * pr.y / W) * cos(PI * m.nz * rz / H)
            var psiS = 0.0
            for ((k, s) in ls.withIndex()) psiS += cos(PI * m.nx * s.x / L) * cos(PI * m.ny * s.y / W) * cos(PI * m.nz * sz[k] / H)
            val eps = (if (m.nx > 0) 2 else 1) * (if (m.ny > 0) 2 else 1) * (if (m.nz > 0) 2 else 1)
            wts[i + 1] = (eps * psiR * psiS).toFloat()
            f2n[i + 1] = m.f * m.f
        }
        for ((j, f) in bassFreqs.withIndex()) {
            var re = 0.0; var im = 0.0
            val f2 = f * f
            val damp = f * delta / PI.toFloat()
            for (i in wts.indices) {
                if (wts[i] == 0f) continue
                val dr = (f2 - f2n[i]).toDouble()
                val di = -damp.toDouble()
                val den = dr * dr + di * di
                re += wts[i] * dr / den
                im += wts[i] * -di / den
            }
            // pondération 1/f pour une source à débit constant, puis niveau
            val mag = sqrt(re * re + im * im) * f
            out[j] = (20.0 * log10(max(1e-12, mag))).toFloat()
        }
        return out
    }

    /** Irrégularité des basses (écart type en dB entre 30 et 120 Hz, lissé au 1/6 d'octave). */
    fun irregularity(resp: FloatArray): Float {
        val idx = bassFreqs.indices.filter { bassFreqs[it] in 30f..120f }
        if (idx.isEmpty()) return 0f
        // lissage (moyenne glissante sur 3 points ≈ 1/6 d'octave)
        val sm = idx.map { i -> (resp[max(0, i - 1)] + resp[i] + resp[min(resp.size - 1, i + 1)]) / 3f }
        val mean = sm.average().toFloat()
        return sqrt(sm.sumOf { ((it - mean) * (it - mean)).toDouble() } / sm.size).toFloat()
    }

    class BassGrid(val x0: Float, val y0: Float, val step: Float, val nx: Int, val ny: Int, val values: FloatArray, val skip: BooleanArray)

    /** Carte de régularité des basses à hauteur d'oreille assise, pour des sources données. */
    fun bassMap(r: AcRoom, src: List<Vec2>, sz: List<Float>, t125: Float, step: Float = 0.3f, ear: Float = 1.1f): BassGrid {
        val b = Bounds.of(r.poly) ?: return BassGrid(0f, 0f, step, 0, 0, FloatArray(0), BooleanArray(0))
        val nx = max(1, (b.width / step).toInt())
        val ny = max(1, (b.height / step).toInt())
        val ms = modes(r, 200f)
        val v = FloatArray(nx * ny)
        val skip = BooleanArray(nx * ny)
        for (j in 0 until ny) for (i in 0 until nx) {
            val p = Vec2(b.minX + (i + 0.5f) * step, b.minY + (j + 0.5f) * step)
            val k = j * nx + i
            if (!r.inside(p)) { skip[k] = true; continue }
            v[k] = irregularity(bassResponse(r, src, sz, p, ear, t125, ms))
        }
        return BassGrid(b.minX, b.minY, step, nx, ny, v, skip)
    }

    /** Couleur d'une case de la carte des basses (vert = régulier, rouge = bosses et trous). */
    fun bassColor(stdDb: Float): Int = when {
        stdDb < 3.5f -> 0xFF3FAE6A.toInt()
        stdDb < 5f -> 0xFF9CCB4A.toInt()
        stdDb < 6.5f -> 0xFFF0C33C.toInt()
        stdDb < 8f -> 0xFFF08A3C.toInt()
        else -> 0xFFE0473C.toInt()
    }

    val bassLegend = listOf(3f to "Régulier", 4.5f to "Bon", 6f to "Moyen", 7.5f to "Bosses", 9f to "Très inégal")

    /** Place d'écoute principale : le canapé (ou le fauteuil, le lit), sinon le centre de la pièce. */
    fun mainSeat(r: AcRoom, furniture: List<Furniture>): Vec2? {
        val s = furniture.firstOrNull { it.type == "fauteuil_cinema" }
            ?: furniture.firstOrNull { it.type == "canape" || it.type == "canape_angle" }
            ?: furniture.firstOrNull { it.type == "fauteuil" }
            ?: furniture.firstOrNull { it.type == "lit" || it.type == "lit_simple" }
            ?: return null
        return if (s.type.startsWith("lit")) s.center else s.localToPlan(0f, s.d * 0.12f)
    }

    /** Source principale des basses : caisson, enceintes, télévision ou meuble TV. */
    fun mainSources(r: AcRoom, furniture: List<Furniture>): Pair<List<Vec2>, List<Float>> {
        val subs = furniture.filter { it.type == "caisson_basses" }
        if (subs.isNotEmpty()) return subs.map { it.center } to subs.map { 0.25f }
        val spk = furniture.filter { it.type == "enceinte_colonne" || it.type == "enceinte_biblio" }
        if (spk.isNotEmpty()) return spk.map { it.center } to spk.map { 0.5f }
        val tv = furniture.firstOrNull { it.type == "tv" || it.type == "meuble_tv" || it.type == "ecran_projection" }
        if (tv != null) return listOf(tv.center) to listOf(0.6f)
        return emptyList<Vec2>() to emptyList()
    }

    // ================================================================== échos et isolation

    /** Part nue (0..1) d'un bord entre 0,9 et 1,8 m : ni ouverture habillée, ni meuble qui absorbe ou diffuse. */
    fun bareFraction(e: AcEdge, furniture: List<Furniture>): Float {
        if (e.len < 0.3f) return 0f
        val covered = ArrayList<Pair<Float, Float>>()
        for (f in furniture) {
            if (f.type !in treatsWall) continue
            if (f.elevation > 1.8f || f.elevation + f.h < 0.9f) continue
            val cs = f.corners()
            if (cs.none { abs(e.depth(it)) < 0.45f }) continue
            val ss = cs.map { e.s(it) }
            covered.add(max(0f, ss.minOrNull()!!) to min(e.len, ss.maxOrNull()!!))
        }
        val merged = covered.filter { it.second > it.first }.sortedBy { it.first }
        var len = 0f; var cur0 = -1f; var cur1 = -1f
        for ((a, b) in merged) {
            if (a > cur1) { if (cur1 > cur0) len += cur1 - cur0; cur0 = a; cur1 = b } else cur1 = max(cur1, b)
        }
        if (cur1 > cur0) len += cur1 - cur0
        return (1f - len / e.len).coerceIn(0f, 1f)
    }

    fun flutters(r: AcRoom, furniture: List<Furniture>): List<AcFlutter> {
        val out = ArrayList<AcFlutter>()
        for (i in r.edges.indices) for (j in i + 1 until r.edges.size) {
            val a = r.edges[i]; val b = r.edges[j]
            if (a.len < 1.2f || b.len < 1.2f) continue
            if (a.n.dot(b.n) > -0.97f) continue
            // recouvrement des deux murs l'un en face de l'autre
            val s0 = max(0f, min(a.s(b.a), a.s(b.b)))
            val s1 = min(a.len, max(a.s(b.a), a.s(b.b)))
            if (s1 - s0 < 1f) continue
            val d = a.depth(b.a)
            if (d < 1.5f) continue
            val b1 = bareFraction(a, furniture); val b2 = bareFraction(b, furniture)
            if (b1 >= 0.6f && b2 >= 0.6f) out.add(AcFlutter(i, j, d, b1, b2))
        }
        return out
    }

    /** Indice d'affaiblissement (dB) d'un mur intérieur, d'après son épaisseur ou le réglage. */
    fun wallRw(w: Wall?, set: RoomAcoustic): Float = when (set.partitions) {
        "legere" -> 36f
        "isolee" -> 45f
        "brique" -> 44f
        "beton" -> 55f
        else -> {
            val t = w?.thickness ?: 0.1f
            when {
                t < 0.085f -> 33f
                t < 0.13f -> 38f
                t < 0.2f -> 44f
                t < 0.3f -> 51f
                else -> 56f
            }
        }
    }

    fun neighbors(p: Project, r: AcRoom, set: RoomAcoustic, source: Float): List<AcNeighbor> {
        val out = ArrayList<AcNeighbor>()
        val faces = p.roomsOf(r.level).filter { it.key != r.face.key }
        val names = p.roomNamesOf(r.level)
        for (o in faces) {
            var area = 0f; var weighted = 0.0; var door = false
            for (e in r.edges) {
                for (k in o.points.indices) {
                    val c = o.points[k]; val d = o.points[(k + 1) % o.points.size]
                    if (abs((d - c).normalized().cross(e.e)) > 0.05f) continue
                    if (abs(e.depth(c)) > 0.45f || abs(e.depth(d)) > 0.45f) continue
                    val s0 = max(0f, min(e.s(c), e.s(d))); val s1 = min(e.len, max(e.s(c), e.s(d)))
                    if (s1 - s0 < 0.3f) continue
                    val wallArea = (s1 - s0) * r.height
                    var doorArea = 0f
                    for (op in e.openings) if (!op.window && op.s1 > s0 && op.s0 < s1) { doorArea += op.area; door = true }
                    val rw = wallRw(e.wall, set)
                    weighted += (wallArea - doorArea) * 10.0.pow(-rw / 10.0) + doorArea * 10.0.pow(-20.0 / 10.0)
                    area += wallArea
                }
            }
            if (area < 0.5f) continue
            val rw = (-10.0 * log10(weighted / area)).toFloat()
            val heard = source - rw
            val verdict = when {
                heard < 25f -> "quasi inaudible"
                heard < 35f -> "à peine audible"
                heard < 45f -> "audible"
                else -> "très audible"
            }
            out.add(AcNeighbor(names[o.key] ?: "Pièce voisine", rw, heard, verdict, door))
        }
        return out.sortedByDescending { it.heard }
    }

    // ================================================================== bilan

    fun settingsFor(p: Project, face: RoomDetector.Face, li: Int): RoomAcoustic =
        p.acousticOf(face, li)?.copy() ?: RoomAcoustic(face.key, li, face.centroid.x, face.centroid.y)

    fun usageFor(p: Project, r: AcRoom, set: RoomAcoustic, furniture: List<Furniture>): AcUsage =
        usage(if (set.usage == "auto") autoUsage(r.name, r.area, furniture.map { it.type }) else set.usage)

    private fun f1(v: Float) = String.format(Locale.FRANCE, "%.1f", v)
    private fun f2(v: Float) = String.format(Locale.FRANCE, "%.2f", v)

    /** Analyse complète d'une pièce avec la liste de meubles donnée. */
    fun analyze(p: Project, r: AcRoom, set: RoomAcoustic, furniture: List<Furniture>, withNeighbors: Boolean = true): AcResult {
        val inRoom = furnitureIn(r, furniture)
        val us = usageFor(p, r, set, inRoom)
        val rt = reverb(p, r, set, inRoom)
        val mid = (rt[2] + rt[3]) / 2f
        val (A, _) = absorption(p, r, set, inRoom)
        val issues = ArrayList<AcIssue>()

        // réverbération
        var score = 100f
        when {
            mid > us.hi -> {
                val over = mid / us.hi - 1f
                score -= min(70f, over * 110f)
                issues.add(AcIssue(if (over > 0.3f) 2 else 1, "La pièce résonne",
                    "Le son traîne ${f2(mid)} s (idéal pour ${us.label.lowercase(Locale.FRANCE)} : ${f1(us.lo)} à ${f1(us.hi)} s). " +
                        if (us.id == "cinema") "Les dialogues perdent en netteté et les effets se mélangent." else "Les voix se mélangent et le bruit monte vite quand on est plusieurs."))
            }
            mid < us.lo * 0.85f -> {
                score -= min(40f, (1f - mid / us.lo) * 90f)
                issues.add(AcIssue(1, "Pièce un peu sourde", "Le son s'éteint en ${f2(mid)} s : c'est très calme, mais un peu « étouffé ». Évite d'ajouter encore des tissus."))
            }
            else -> issues.add(AcIssue(0, "Réverbération bien dosée", "${f2(mid)} s, dans la plage idéale (${f1(us.lo)} à ${f1(us.hi)} s)."))
        }
        // équilibre grave / aigu
        val bass = rt[0] / max(0.05f, mid)
        val lim = if (us.id == "cinema" || us.id == "musique") 1.3f else 1.5f
        if (bass > lim) {
            score -= min(20f, (bass - lim) * 30f)
            issues.add(AcIssue(1, "Les basses traînent", "Dans le grave, le son dure ${f2(rt[0])} s, ${f1(bass)} fois plus qu'au médium : les basses « bourdonnent ». Les tissus n'y peuvent presque rien : il faut des pièges à basses ou des panneaux épais."))
        }
        val treble = (rt[4] + rt[5]) / 2f / max(0.05f, mid)
        if (treble < 0.65f && mid < us.hi) {
            score -= min(12f, (0.65f - treble) * 60f)
            issues.add(AcIssue(0, "Aigus très absorbés", "Les aigus s'éteignent bien plus vite que le reste : son un peu terne. Préfère des panneaux épais ou des diffuseurs aux tissus fins."))
        }
        // échos flottants
        val fl = flutters(r, inRoom)
        if (fl.isNotEmpty() && mid > 0.35f) {
            score -= min(20f, 10f * fl.size)
            for (f in fl.take(2)) issues.add(AcIssue(1, "Écho flottant possible",
                "Deux murs nus se font face à ${f1(f.distance)} m : un claquement de mains y « ricoche ». Un panneau, une bibliothèque ou un rideau sur l'un des deux suffit."))
        }
        val rugs = inRoom.filter { it.type == "tapis" || it.type == "tapis_rond" }.sumOf { (it.w * it.d).toDouble() }.toFloat()
        val m = materials(p, r, set)
        if (m.floor.alpha[3] < 0.1f && m.ceiling.alpha[3] < 0.1f && rugs < r.area * 0.2f && mid > us.hi) {
            score -= 5f
            issues.add(AcIssue(0, "Sol et plafond durs", "Le sol et le plafond renvoient tout le son : un grand tapis épais est le geste le plus simple."))
        }
        // modes propres
        val ms = modes(r, 300f)
        val axial = ms.filter { it.axial && it.f < 150f }
        val boomy = ArrayList<Float>()
        for (i in axial.indices) for (j in i + 1 until axial.size) {
            val a = axial[i]; val b = axial[j]
            val sameDim = (a.nx > 0) == (b.nx > 0) && (a.ny > 0) == (b.ny > 0)
            if (!sameDim && abs(a.f - b.f) / a.f < 0.04f) boomy.add((a.f + b.f) / 2f)
        }
        val schroeder = 2000f * sqrt(max(0.1f, rt[0]) / max(1f, r.volume))
        val seat = mainSeat(r, inRoom)
        var seatBass = 0f
        val (srcs, sz) = mainSources(r, inRoom)
        if (seat != null && srcs.isNotEmpty() && (us.id == "cinema" || us.id == "musique" || us.id == "salon")) {
            seatBass = irregularity(bassResponse(r, srcs, sz, seat, 1.1f, rt[0], modes(r, 200f)))
            if (seatBass > 6.5f) {
                score -= min(15f, (seatBass - 6.5f) * 5f)
                issues.add(AcIssue(1, "Basses inégales à ta place", "Au canapé, les basses varient beaucoup d'une note à l'autre (±${f1(seatBass)} dB) : certaines « boument », d'autres disparaissent. Voir la carte des basses."))
            }
        }
        if (boomy.isNotEmpty() && (us.id == "cinema" || us.id == "musique")) {
            score -= min(8f, boomy.size * 4f)
            issues.add(AcIssue(0, "Résonances renforcées", "Deux dimensions de la pièce résonnent ensemble vers " + boomy.distinct().take(3).joinToString(", ") { "${it.toInt()} Hz" } + "."))
        }
        if (r.rectangularity < 0.8f) issues.add(AcIssue(0, "Pièce non rectangulaire", "Le calcul des basses est approché pour cette forme de pièce (bonne nouvelle : les formes irrégulières répartissent mieux les basses)."))
        // isolation
        val nb = if (withNeighbors) neighbors(p, r, set, us.level) else emptyList()
        for (n in nb) {
            val sensitive = norm(n.name).let { it.contains("chambre") || it.contains("bureau") || it.contains("enfant") }
            if (sensitive && n.heard >= 35f) issues.add(AcIssue(1, "On t'entendra depuis : ${n.name}",
                "Environ ${n.heard.toInt()} dB de l'autre côté (${n.verdict})" + (if (n.withDoor) ", la porte est le point faible" else "") + "."))
        }
        val c = c50(mid)
        val sc = score.toInt().coerceIn(0, 100)
        val verdict = when {
            sc >= 85 -> "Excellente"
            sc >= 70 -> "Bonne"
            sc >= 55 -> "Correcte"
            sc >= 40 -> "À améliorer"
            else -> "Mauvaise"
        }
        return AcResult(rt, us, mid, c, sc, verdict, issues.sortedByDescending { it.severity }, fl, nb, ms, boomy.distinct(), schroeder, seat, seatBass, A)
    }

    fun clarityText(c50: Float): String = when {
        c50 >= 6f -> "très claire"
        c50 >= 3f -> "claire"
        c50 >= 0f -> "correcte"
        else -> "brouillée"
    }
}
