package com.ambroise.plan3d.model

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Zone d'extérieur tracée sur le plan : terrain, terrasse, piscine, pelouse, massif, potager, allée, bassin, dalle.
 * depth = profondeur (piscine, bassin) ou épaisseur (dalle) ; height = surélévation (terrasse) ;
 * border = largeur de la plage autour d'une piscine ; alts = altitude de chaque sommet (terrain en pente).
 */
class Zone(
    val id: Long,
    var type: String,
    val points: MutableList<Vec2>,
    var material: String = "",
    var depth: Float = 0f,
    var height: Float = 0f,
    var shape: String = "rect",
    var border: Float = 0f,
    var stairs: Boolean = false,
    var name: String? = null,
    val alts: MutableList<Float> = ArrayList()
) {
    val area: Float get() = abs(Geo.polygonArea(points))
    val perimeter: Float get() = Geo.perimeter(points)
    fun copy() = Zone(id, type, points.map { Vec2(it.x, it.y) }.toMutableList(), material, depth, height, shape, border, stairs, name, alts.toMutableList())
    fun alt(i: Int): Float = alts.getOrElse(i) { 0f }
}

class ZoneType(val id: String, val label: String, val emoji: String, val color: Int, val materials: List<Pair<String, String>>, val tip: String)

object Outdoor {
    private fun c(v: Long) = v.toInt()

    val zoneTypes = listOf(
        ZoneType("terrain", "Terrain", "🗺️", c(0xFFDDE8C8), emptyList(), "Les limites de ton terrain (clôtures, distances, surface)."),
        ZoneType("terrasse", "Terrasse", "🪵", c(0xFFB08560),
            listOf("bois" to "Bois", "composite" to "Composite", "dalles" to "Dalles sur plots", "carrelage" to "Carrelage", "beton" to "Béton"), "Lames ou dalles comptées automatiquement."),
        ZoneType("piscine", "Piscine", "🏊", c(0xFF5DB4D8),
            listOf("dalles" to "Plage en dalles", "bois" to "Plage en bois", "composite" to "Plage composite"), "Rectangulaire, ronde ou haricot ; volume d'eau calculé."),
        ZoneType("pelouse", "Pelouse", "🌱", c(0xFF8CC063),
            listOf("semis" to "Semis", "rouleau" to "Gazon en rouleau", "synthetique" to "Gazon synthétique"), "Graines ou rouleaux et terre végétale."),
        ZoneType("massif", "Massif", "🌷", c(0xFF7A9A4A), emptyList(), "Plantes, terreau et paillage."),
        ZoneType("potager", "Potager", "🥕", c(0xFF8A6A48), emptyList(), "Carrés et rangs de culture."),
        ZoneType("allee", "Allée", "🛤️", c(0xFFD8CFBF),
            listOf("gravier" to "Gravier", "dalles" to "Dalles", "paves" to "Pavés", "beton" to "Béton désactivé"), "Gravier en tonnes, dalles ou pavés à l'unité."),
        ZoneType("bassin", "Bassin", "🐟", c(0xFF4F9FC0), emptyList(), "Bassin d'agrément : volume et bâche."),
        ZoneType("dalle", "Dalle béton", "⬜", c(0xFFC8C5BF), emptyList(), "Béton en m³ et sacs de ciment.")
    )

    fun zoneType(id: String) = zoneTypes.firstOrNull { it.id == id } ?: zoneTypes[1]

    fun defaults(z: Zone) {
        when (z.type) {
            "terrasse" -> { if (z.material.isEmpty()) z.material = "bois"; if (z.height == 0f) z.height = 0.1f }
            "piscine" -> { if (z.material.isEmpty()) z.material = "dalles"; if (z.depth == 0f) z.depth = 1.5f; if (z.border == 0f) z.border = 1.0f; z.stairs = true }
            "pelouse" -> if (z.material.isEmpty()) z.material = "semis"
            "allee" -> if (z.material.isEmpty()) z.material = "gravier"
            "bassin" -> if (z.depth == 0f) z.depth = 0.6f
            "dalle" -> if (z.depth == 0f) z.depth = 0.12f
        }
    }

    /** Points d'une piscine (ou d'une forme) dans le rectangle [a, b]. */
    fun shapePoints(shape: String, a: Vec2, b: Vec2): MutableList<Vec2> {
        val x0 = min(a.x, b.x); val x1 = max(a.x, b.x)
        val y0 = min(a.y, b.y); val y1 = max(a.y, b.y)
        val cx = (x0 + x1) / 2f; val cy = (y0 + y1) / 2f
        val rx = (x1 - x0) / 2f; val ry = (y1 - y0) / 2f
        return when (shape) {
            "ronde" -> (0 until 32).map { i -> val t = 2 * PI * i / 32; Vec2(cx + (rx * cos(t)).toFloat(), cy + (ry * sin(t)).toFloat()) }.toMutableList()
            "haricot" -> (0 until 40).map { i ->
                val t = 2 * PI * i / 40
                // échancrure en haut au centre
                val dent = 0.34 * exp(-((t - 3 * PI / 2) * (t - 3 * PI / 2)) / 0.45)
                val r = 1.0 - dent
                Vec2(cx + (rx * r * cos(t)).toFloat(), cy + (ry * r * sin(t)).toFloat())
            }.toMutableList()
            else -> mutableListOf(Vec2(x0, y0), Vec2(x1, y0), Vec2(x1, y1), Vec2(x0, y1))
        }
    }

    // =========================================================== soleil

    /**
     * Position du soleil : (azimut depuis le nord, sens horaire ; hauteur), en degrés.
     * month 1..12, jour du mois, heure légale française (été : UTC+2, hiver : UTC+1).
     */
    fun sun(lat: Float, lon: Float, month: Int, day: Int, hour: Float): FloatArray {
        val dim = intArrayOf(31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
        var n = day
        for (m in 0 until (month - 1).coerceIn(0, 11)) n += dim[m]
        val summer = month in 4..10
        val utc = hour - if (summer) 2f else 1f
        val g = 2 * PI / 365.0 * (n - 1 + (utc - 12) / 24.0)
        val eqt = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) - 0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
        val decl = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) - 0.006758 * cos(2 * g) + 0.000907 * sin(2 * g) - 0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
        val tst = utc * 60.0 + eqt + 4.0 * lon
        val ha = Math.toRadians(tst / 4.0 - 180.0)
        val phi = Math.toRadians(lat.toDouble())
        val cosZen = (sin(phi) * sin(decl) + cos(phi) * cos(decl) * cos(ha)).coerceIn(-1.0, 1.0)
        val zen = acos(cosZen)
        val elev = 90.0 - Math.toDegrees(zen)
        var az = Math.toDegrees(atan2(sin(ha), cos(ha) * sin(phi) - tan(decl) * cos(phi))) + 180.0
        az = (az + 360.0) % 360.0
        return floatArrayOf(az.toFloat(), elev.toFloat())
    }

    /** Direction (monde x, y, z) vers le soleil ; north = angle du nord depuis le haut de l'écran, sens horaire. */
    fun sunDirection(north: Float, az: Float, elev: Float): FloatArray {
        val th = Math.toRadians((north + az).toDouble())
        val e = Math.toRadians(elev.toDouble())
        return floatArrayOf((sin(th) * cos(e)).toFloat(), sin(e).toFloat(), (-cos(th) * cos(e)).toFloat())
    }

    /** Heures de lever et de coucher (heure légale), ou null s'il n'y a pas de nuit/jour. */
    fun sunriseSunset(lat: Float, lon: Float, month: Int, day: Int): Pair<Float, Float>? {
        var rise: Float? = null
        var set: Float? = null
        var prev = sun(lat, lon, month, day, 0f)[1]
        var h = 0.1f
        while (h <= 24f) {
            val e = sun(lat, lon, month, day, h)[1]
            if (prev <= 0f && e > 0f && rise == null) rise = h
            if (prev > 0f && e <= 0f) set = h
            prev = e
            h += 0.1f
        }
        return if (rise != null && set != null) rise to set else null
    }

    fun hhmm(h: Float): String {
        val m = (h * 60f).toInt()
        return String.format(Locale.FRANCE, "%d h %02d", m / 60, m % 60)
    }

    fun compass(az: Float): String {
        val names = listOf("nord", "nord-est", "est", "sud-est", "sud", "sud-ouest", "ouest", "nord-ouest")
        return names[(((az + 22.5f) % 360f + 360f) % 360f / 45f).toInt().coerceIn(0, 7)]
    }

    /** Obstacle simple : boîte orientée (centre, demi-largeurs, angle, bas, haut). */
    private class Obstacle(val cx: Float, val cz: Float, val hx: Float, val hz: Float, val ang: Float, val y0: Float, val y1: Float)

    private fun obstacles(p: Project): List<Obstacle> {
        val out = ArrayList<Obstacle>()
        for (w in p.walls) {
            val h = wallHeight(p, w)
            if (h < 0.05f) continue
            val m = (w.a + w.b) * 0.5f
            out.add(Obstacle(m.x, m.y, w.length / 2f, w.thickness / 2f + if (w.kind == "haie") 0.25f else 0f, atan2(w.dir.y, w.dir.x), 0f, h))
        }
        for (f in p.furniture) {
            if (f.h < 0.3f) continue
            out.add(Obstacle(f.x, f.y, f.w / 2f, f.d / 2f, f.rad(), f.elevation + if (f.type.startsWith("arbre")) f.h * 0.38f else 0f, f.elevation + f.h))
        }
        return out
    }

    private fun blocked(o: List<Obstacle>, px: Float, py: Float, pz: Float, dx: Float, dy: Float, dz: Float): Boolean {
        for (b in o) {
            val c = cos(-b.ang); val s = sin(-b.ang)
            val rx = px - b.cx; val rz = pz - b.cz
            val lx = rx * c - rz * s; val lz = rx * s + rz * c
            val ldx = dx * c - dz * s; val ldz = dx * s + dz * c
            var t0 = 0.05f; var t1 = 200f
            val oo = floatArrayOf(lx, py, lz); val dd = floatArrayOf(ldx, dy, ldz)
            val lo = floatArrayOf(-b.hx, b.y0, -b.hz); val hi = floatArrayOf(b.hx, b.y1, b.hz)
            var hit = true
            for (a in 0..2) {
                if (abs(dd[a]) < 1e-7f) { if (oo[a] < lo[a] || oo[a] > hi[a]) { hit = false; break } }
                else {
                    var ta = (lo[a] - oo[a]) / dd[a]; var tb = (hi[a] - oo[a]) / dd[a]
                    if (ta > tb) { val t = ta; ta = tb; tb = t }
                    t0 = max(t0, ta); t1 = min(t1, tb)
                    if (t0 > t1) { hit = false; break }
                }
            }
            if (hit) return true
        }
        return false
    }

    /** Heures de soleil direct en un point du plan (à 50 cm du sol), le 21 du mois donné. */
    fun sunHours(p: Project, pt: Vec2, month: Int): Float {
        val obs = obstacles(p)
        var hours = 0f
        var h = 4f
        while (h <= 22f) {
            val s = sun(p.latitude, p.longitude, month, 21, h)
            if (s[1] > 1f) {
                val d = sunDirection(p.north, s[0], s[1])
                if (!blocked(obs, pt.x, 0.5f, pt.y, d[0], d[1], d[2])) hours += 0.25f
            }
            h += 0.25f
        }
        return hours
    }

    fun wallHeight(p: Project, w: Wall): Float = when {
        w.height > 0f -> w.height
        w.kind == "cloture" -> 1.5f
        w.kind == "muret" -> 0.8f
        w.kind == "haie" -> 1.8f
        w.kind == "soutenement" -> 1.0f
        w.kind == "garde_corps" -> 1.0f
        else -> p.wallHeight
    }

    // =========================================================== quantités et budget

    class Line(val group: String, val label: String, val qty: Float, val unit: String, val priceKey: String?, val unitPrice: Float) {
        val total: Float get() = qty * unitPrice
    }

    /** Prix indicatifs (matériaux seuls, € TTC), modifiables dans le projet. */
    val defaultPrices = linkedMapOf(
        "terrasse_bois" to ("Terrasse bois (lames + lambourdes), m²" to 45f),
        "terrasse_composite" to ("Terrasse composite (lames + lambourdes), m²" to 60f),
        "terrasse_dalles" to ("Dalles sur plots, m²" to 45f),
        "terrasse_carrelage" to ("Carrelage extérieur, m²" to 35f),
        "beton_m3" to ("Béton prêt à l'emploi, m³" to 160f),
        "gravier_t" to ("Gravier, tonne" to 45f),
        "dalles_m2" to ("Dalles d'allée, m²" to 30f),
        "paves_m2" to ("Pavés, m²" to 35f),
        "geotextile_m2" to ("Géotextile, m²" to 1f),
        "bordure_m" to ("Bordure, mètre" to 6f),
        "gazon_semis_m2" to ("Gazon semé (graines + terre), m²" to 2f),
        "gazon_rouleau_m2" to ("Gazon en rouleau, m²" to 7f),
        "gazon_synth_m2" to ("Gazon synthétique, m²" to 25f),
        "terre_m3" to ("Terre végétale, m³" to 35f),
        "terreau_m3" to ("Terreau / compost, m³" to 60f),
        "plante" to ("Plante de massif, unité" to 6f),
        "haie_plant" to ("Plant de haie, unité" to 12f),
        "arbre" to ("Arbre, unité" to 80f),
        "arbuste" to ("Arbuste, unité" to 20f),
        "cloture_m" to ("Clôture (panneaux + poteaux), mètre" to 45f),
        "muret_m2" to ("Muret (blocs + enduit), m²" to 60f),
        "soutenement_m2" to ("Mur de soutènement, m²" to 120f),
        "piscine_m2" to ("Piscine (kit, par m² de bassin)" to 450f),
        "margelle_m" to ("Margelles, mètre" to 40f),
        "plage_m2" to ("Plage de piscine, m²" to 45f),
        "bache_m2" to ("Bâche de bassin, m²" to 8f),
        "eau_m3" to ("Eau du réseau, m³" to 4.5f),
        "spa" to ("Spa, unité" to 5000f),
        "abri" to ("Abri de jardin, unité" to 1200f),
        "pergola" to ("Pergola, unité" to 1500f),
        "carport" to ("Carport, unité" to 2000f),
        "barbecue" to ("Barbecue, unité" to 300f),
        "cuisine_ete" to ("Cuisine d'été, unité" to 2500f),
        "portail" to ("Portail, unité" to 900f),
        "borne" to ("Borne lumineuse, unité" to 45f),
        "arroseur" to ("Arroseur / goutteur, unité" to 15f),
        "mobilier_ext" to ("Mobilier de jardin, unité" to 150f)
    )

    fun price(p: Project, key: String): Float = p.prices[key] ?: defaultPrices[key]?.second ?: 0f

    private fun f1(v: Float) = String.format(Locale.FRANCE, "%.1f", v)

    fun quantities(p: Project, only: Zone? = null): List<Line> {
        val out = ArrayList<Line>()
        fun add(group: String, label: String, qty: Float, unit: String, key: String?) {
            if (qty <= 0f) return
            out.add(Line(group, label, qty, unit, key, if (key != null) price(p, key) else 0f))
        }
        for (z in if (only != null) listOf(only) else p.zones) {
            val a = z.area
            val per = z.perimeter
            val name = z.name ?: zoneType(z.type).label
            when (z.type) {
                "terrasse" -> {
                    when (z.material) {
                        "bois", "composite" -> {
                            add(name, "Surface ${if (z.material == "bois") "bois" else "composite"}", a, "m²", "terrasse_${z.material}")
                            val lames = ceil(a / (0.145f * 2.4f) * 1.1f)
                            add(name, "Lames 14,5 cm × 2,40 m (+10 % de chutes)", lames, "u", null)
                            add(name, "Lambourdes (entraxe 40 cm)", ceil(a / 0.4f), "m", null)
                            add(name, "Plots réglables (≈ 3 par m²)", ceil(a * 3f), "u", null)
                        }
                        "dalles" -> {
                            add(name, "Dalles 60 × 60 (+5 %)", ceil(a / 0.36f * 1.05f), "u", null)
                            add(name, "Surface dalles sur plots", a, "m²", "terrasse_dalles")
                            add(name, "Plots (≈ 4 par m²)", ceil(a * 4f), "u", null)
                        }
                        "carrelage" -> {
                            add(name, "Carrelage (+10 %)", a * 1.1f, "m²", "terrasse_carrelage")
                            add(name, "Dalle béton support 12 cm", a * 0.12f, "m³", "beton_m3")
                        }
                        else -> add(name, "Béton 12 cm", a * 0.12f, "m³", "beton_m3")
                    }
                }
                "piscine" -> {
                    val vol = a * z.depth
                    add(name, "Bassin", a, "m²", "piscine_m2")
                    add(name, "Volume d'eau", vol * 1000f, "L", null)
                    add(name, "Eau pour le remplissage", vol, "m³", "eau_m3")
                    add(name, "Terre à excaver (bassin + 30 cm)", Geo.polygonArea(Geo.offsetPolygon(z.points, 0.3f)).let { abs(it) } * (z.depth + 0.2f), "m³", null)
                    add(name, "Margelles", per, "m", "margelle_m")
                    if (z.border > 0f) {
                        val ring = abs(Geo.polygonArea(Geo.offsetPolygon(z.points, z.border))) - a
                        add(name, "Plage (${z.border.let { Geo.length(it) }})", ring, "m²", "plage_m2")
                    }
                }
                "pelouse" -> when (z.material) {
                    "rouleau" -> { add(name, "Gazon en rouleau (+5 %)", a * 1.05f, "m²", "gazon_rouleau_m2"); add(name, "Terre végétale 10 cm", a * 0.1f, "m³", "terre_m3") }
                    "synthetique" -> add(name, "Gazon synthétique (+5 %)", a * 1.05f, "m²", "gazon_synth_m2")
                    else -> { add(name, "Semis (graines 35 g/m²)", a, "m²", "gazon_semis_m2"); add(name, "Graines", a * 0.035f, "kg", null); add(name, "Terre végétale 10 cm", a * 0.1f, "m³", "terre_m3") }
                }
                "massif" -> {
                    add(name, "Plantes (≈ 5 par m²)", ceil(a * 5f), "u", "plante")
                    add(name, "Terreau 20 cm", a * 0.2f, "m³", "terreau_m3")
                    add(name, "Paillage 7 cm", a * 0.07f, "m³", null)
                    add(name, "Bordure", per, "m", "bordure_m")
                }
                "potager" -> {
                    add(name, "Terreau / compost 25 cm", a * 0.25f, "m³", "terreau_m3")
                    add(name, "Bordures de carrés", per, "m", "bordure_m")
                }
                "allee" -> {
                    when (z.material) {
                        "gravier" -> {
                            add(name, "Gravier 5 cm (1,6 t/m³)", a * 0.05f * 1.6f, "t", "gravier_t")
                            add(name, "Géotextile", a * 1.1f, "m²", "geotextile_m2")
                        }
                        "dalles" -> add(name, "Dalles (+5 %)", a * 1.05f, "m²", "dalles_m2")
                        "paves" -> add(name, "Pavés (+5 %)", a * 1.05f, "m²", "paves_m2")
                        else -> add(name, "Béton désactivé 10 cm", a * 0.1f, "m³", "beton_m3")
                    }
                    add(name, "Lit de pose / sable 4 cm (1,5 t/m³)", if (z.material == "gravier") 0f else a * 0.04f * 1.5f, "t", null)
                    add(name, "Bordures", per, "m", "bordure_m")
                }
                "bassin" -> {
                    val vol = a * z.depth
                    add(name, "Volume d'eau", vol * 1000f, "L", null)
                    add(name, "Bâche (débord compris)", (sqrt(a) + 2 * z.depth + 0.6f).let { it * it }, "m²", "bache_m2")
                }
                "dalle" -> {
                    val vol = a * z.depth
                    add(name, "Béton", vol, "m³", "beton_m3")
                    add(name, "Ou ciment en sacs de 35 kg (350 kg/m³)", ceil(vol * 350f / 35f), "sacs", null)
                    add(name, "Treillis soudé", a * 1.1f, "m²", null)
                }
                "terrain" -> {
                    add(name, "Surface du terrain", a, "m²", null)
                    if (z.alts.any { abs(it) > 0.01f }) {
                        val (cut, fill) = earthworks(z)
                        add(name, "Terre à enlever (déblai)", cut, "m³", null)
                        add(name, "Terre à apporter (remblai)", fill, "m³", "terre_m3")
                    }
                }
            }
        }
        if (only != null) return out
        // Clôtures, murets, haies, soutènements
        val byKind = p.walls.filter { it.kind != "mur" && it.kind != "garde_corps" }.groupBy { it.kind }
        for ((kind, ws) in byKind) {
            val len = ws.sumOf { it.length.toDouble() }.toFloat()
            val h = ws.map { wallHeight(p, it) }.average().toFloat()
            when (kind) {
                "cloture" -> { add("Clôtures", "Clôture h ${Geo.length(h)}", len, "m", "cloture_m"); add("Clôtures", "Poteaux (tous les 2,5 m)", ceil(len / 2.5f) + ws.size, "u", null) }
                "muret" -> { add("Murets", "Muret h ${Geo.length(h)}", len * h, "m²", "muret_m2"); add("Murets", "Blocs 50 × 20 cm", ceil(len * h / 0.1f), "u", null) }
                "haie" -> add("Haies", "Plants de haie (1 tous les 60 cm)", ceil(len / 0.6f), "u", "haie_plant")
                "soutenement" -> add("Soutènement", "Mur de soutènement h ${Geo.length(h)}", len * h, "m²", "soutenement_m2")
            }
        }
        // Équipements et végétaux posés comme meubles
        val keyOf = mapOf(
            "arbre" to "arbre", "arbre_fruitier" to "arbre", "arbuste" to "arbuste", "haie_bloc" to "haie_plant", "spa" to "spa", "abri_jardin" to "abri",
            "pergola" to "pergola", "carport" to "carport", "barbecue" to "barbecue", "cuisine_ete" to "cuisine_ete", "portail" to "portail",
            "borne_lumineuse" to "borne", "spot_jardin" to "borne", "applique_ext" to "borne", "arroseur" to "arroseur", "goutte_a_goutte" to "arroseur",
            "table_jardin" to "mobilier_ext", "chaise_jardin" to "mobilier_ext", "salon_jardin" to "mobilier_ext", "bain_soleil" to "mobilier_ext",
            "parasol" to "mobilier_ext", "jardiniere" to "mobilier_ext", "trampoline" to "mobilier_ext"
        )
        val counts = p.furniture.mapNotNull { keyOf[it.type]?.let { k -> k to it.type } }.groupBy { it.second }
        for ((type, list) in counts) {
            val key = keyOf[type] ?: continue
            add("Équipements et plantations", FurnitureCatalog.byId(type).label, list.size.toFloat(), "u", key)
        }
        return out
    }

    /** Déblai et remblai (m³) d'un terrain en pente par rapport au niveau 0 (terrasse, maison). */
    fun earthworks(z: Zone): Pair<Float, Float> {
        val idx = Geo.triangulate(z.points)
        var cut = 0f
        var fill = 0f
        var i = 0
        while (i + 2 < idx.size) {
            val a = z.points[idx[i]]; val b = z.points[idx[i + 1]]; val c = z.points[idx[i + 2]]
            val area = abs((b - a).cross(c - a)) / 2f
            val h = (z.alt(idx[i]) + z.alt(idx[i + 1]) + z.alt(idx[i + 2])) / 3f
            if (h > 0f) cut += area * h else fill += area * -h
            i += 3
        }
        return cut to fill
    }

    // =========================================================== urbanisme (indicatif)

    fun reminders(p: Project): List<String> {
        val out = ArrayList<String>()
        for (z in p.zones) when (z.type) {
            "piscine" -> {
                val a = z.area
                out.add("🏊 Piscine de ${f1(a)} m² : " + when {
                    a <= 10f -> "pas de démarche (sauf secteur protégé), si elle n'a pas d'abri de plus de 1,80 m."
                    a <= 100f -> "déclaration préalable en mairie (permis de construire si un abri dépasse 1,80 m de haut)."
                    else -> "permis de construire."
                })
                out.add("🔒 Piscine enterrée : un dispositif de sécurité normalisé est obligatoire (barrière, alarme, couverture ou abri).")
            }
            "terrasse" -> if (z.height > 0.6f) out.add("🪵 Terrasse surélevée de plus de 60 cm : elle compte comme une construction (déclaration préalable au-delà de 5 m²).")
        }
        for (f in p.furniture) {
            val a = f.w * f.d
            when (f.type) {
                "abri_jardin", "carport", "pergola" -> out.add("${FurnitureCatalog.byId(f.type).emoji} ${FurnitureCatalog.labelOf(f)} de ${f1(a)} m² d'emprise : " + when {
                    a <= 5f -> "pas de démarche (sauf secteur protégé)."
                    a <= 20f -> "déclaration préalable."
                    else -> "permis de construire au-delà de 20 m² (jusqu'à 40 m² en déclaration préalable en zone urbaine d'un PLU, si elle prolonge la maison)."
                })
            }
        }
        if (p.walls.any { it.kind == "cloture" }) out.add("🚧 Clôture : déclaration préalable si ta commune l'exige (souvent le cas) ; hauteur maximale fixée par le PLU.")
        if (p.walls.any { it.kind != "haie" && wallHeight(p, it) > 2f && it.kind != "mur" }) out.add("🧱 Mur de plus de 2 m de haut : déclaration préalable.")
        // Distances des plantations à la limite du terrain (Code civil, art. 671)
        val terrain = p.zones.firstOrNull { it.type == "terrain" }
        if (terrain != null && terrain.points.size >= 3) {
            for (f in p.furniture) {
                if (f.type !in setOf("arbre", "arbre_fruitier", "arbuste", "haie_bloc")) continue
                var dmin = Float.MAX_VALUE
                for (i in terrain.points.indices) dmin = min(dmin, Geo.distToSegment(f.center, terrain.points[i], terrain.points[(i + 1) % terrain.points.size]))
                val need = if (f.h > 2f) 2f else 0.5f
                if (dmin < need) out.add("🌳 ${FurnitureCatalog.labelOf(f)} à ${Geo.length(dmin)} de la limite : une plantation de plus de 2 m de haut doit être à 2 m au moins (50 cm en dessous de 2 m), sauf règle locale.")
            }
        }
        if (out.isNotEmpty()) out.add("ℹ️ Rappels indicatifs : vérifie toujours le PLU et les démarches auprès de ta mairie (secteur protégé, lotissement, taxe d'aménagement).")
        return out
    }
}
