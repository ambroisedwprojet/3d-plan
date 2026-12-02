package com.ambroise.plan3d.model

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Piscine conçue de A à Z : forme, dimensions, profondeur, implantation, revêtement et couleur,
 * margelles, plage, escalier, banquette, plage immergée, toboggan, plongeoir, cascade, nage à contre-courant,
 * spa, éclairage, couverture, sécurité, chauffage, traitement, douche, local technique.
 * Les réglages sont rangés dans Zone.props ; la forme est régénérée dans un repère local
 * (centre, angle) où la longueur suit l'axe x et le petit bain est du côté -x.
 */
object Pool {
    private fun c(v: Long) = v.toInt()

    class Choice(val id: String, val label: String, val emoji: String = "")

    val shapes = listOf(
        Choice("rect", "Rectangle", "▭"), Choice("ovale", "Ovale", "⬭"), Choice("ronde", "Ronde", "◯"),
        Choice("haricot", "Haricot", "🫘"), Choice("L", "En L", "⌐"), Choice("romaine", "Romaine", "⌓"),
        Choice("couloir", "Couloir de nage", "🏊"), Choice("libre", "Libre (sur le plan)", "✏️")
    )
    val implantations = listOf(Choice("enterree", "Enterrée", "⬇️"), Choice("semi", "Semi-enterrée", "↕️"), Choice("horssol", "Hors-sol", "⬆️"))
    val structures = listOf(
        Choice("liner", "Kit + liner"), Choice("coque", "Coque polyester"), Choice("beton", "Béton maçonné"),
        Choice("bois", "Bois"), Choice("naturelle", "Baignade naturelle")
    )
    val revetements = listOf(
        Choice("liner", "Liner uni"), Choice("liner3d", "Liner 3D antidérapant"), Choice("mosaique", "Mosaïque de verre"),
        Choice("carrelage", "Carrelage"), Choice("enduit", "Enduit minéral"), Choice("gelcoat", "Gelcoat (coque)")
    )
    val colors = listOf(
        "Blanc" to c(0xFFF2F4F5), "Bleu clair" to c(0xFFA9D6EE), "Bleu adriatique" to c(0xFF4A9BD1),
        "Bleu France" to c(0xFF2E5FA8), "Vert caraïbe" to c(0xFF6CC5B8), "Sable" to c(0xFFE3D3B0),
        "Gris clair" to c(0xFFC9CDD1), "Gris anthracite" to c(0xFF4A4F55), "Noir" to c(0xFF23262A)
    )
    val profils = listOf(Choice("plat", "Fond plat"), Choice("pente", "Pente douce"), Choice("fosse", "Fosse à plongeon"))
    val bords = listOf(Choice("skimmer", "Skimmers (classique)"), Choice("miroir", "Miroir (eau à ras)"), Choice("debordement", "À débordement"))
    val margelles = listOf(
        Choice("pierre", "Pierre reconstituée"), Choice("travertin", "Travertin"), Choice("granit", "Granit gris"),
        Choice("bois", "Bois"), Choice("composite", "Composite"), Choice("carrelage", "Carrelage")
    )
    val plages = listOf(
        Choice("dalles", "Dalles"), Choice("bois", "Bois"), Choice("composite", "Composite"),
        Choice("carrelage", "Carrelage"), Choice("beton", "Béton désactivé"), Choice("aucune", "Pas de plage")
    )
    val escaliers = listOf(
        Choice("roman", "Romain"), Choice("droit", "Droit (toute largeur)"), Choice("angle", "D'angle"),
        Choice("echelle", "Échelle"), Choice("aucun", "Aucun")
    )
    val toboggans = listOf(Choice("aucun", "Aucun"), Choice("droit", "Droit"), Choice("courbe", "Courbe"), Choice("spirale", "Spirale"))
    val tobogganColors = listOf("Bleu" to c(0xFF2F7FD0), "Jaune" to c(0xFFF2C230), "Rouge" to c(0xFFD9443B), "Vert" to c(0xFF3FAE5A), "Blanc" to c(0xFFF4F4F2), "Orange" to c(0xFFF08A2A))
    val cascades = listOf(Choice("aucune", "Aucune"), Choice("lame", "Lame d'eau inox"), Choice("rocher", "Rocher"))
    val eclairages = listOf(Choice("aucun", "Aucun"), Choice("blanc", "LED blanches"), Choice("bleu", "LED bleues"), Choice("couleur", "LED multicolores"))
    val couvertures = listOf(
        Choice("aucune", "Aucune"), Choice("bache", "Bâche à barres"), Choice("volet", "Volet roulant"),
        Choice("abri_bas", "Abri bas"), Choice("abri_haut", "Abri haut"), Choice("rideau", "Couverture à lames")
    )
    val securites = listOf(Choice("alarme", "Alarme"), Choice("barriere", "Barrière"), Choice("couverture", "Couverture de sécurité"), Choice("abri", "Abri"))
    val chauffages = listOf(Choice("aucun", "Aucun"), Choice("pac", "Pompe à chaleur"), Choice("solaire", "Solaire"), Choice("echangeur", "Échangeur (chaudière)"))
    val traitements = listOf(Choice("chlore", "Chlore"), Choice("sel", "Électrolyse au sel"), Choice("brome", "Brome"), Choice("uv", "UV + peu de chlore"), Choice("naturel", "Filtration naturelle (plantes)"))

    // ------------------------------------------------------------------ accès aux réglages

    fun s(z: Zone, k: String, def: String): String = z.props[k] ?: def
    fun f(z: Zone, k: String, def: Float): Float = z.props[k]?.toFloatOrNull() ?: def
    fun b(z: Zone, k: String): Boolean = z.props[k] == "1"
    fun set(z: Zone, k: String, v: Any) { z.props[k] = if (v is Boolean) (if (v) "1" else "0") else if (v is Float) String.format(Locale.ROOT, "%.3f", v) else v.toString() }

    fun shape(z: Zone) = s(z, "forme", if (z.shape in setOf("rect", "ronde", "haricot")) z.shape else "libre")
    fun length(z: Zone) = f(z, "L", 8f)
    fun width(z: Zone) = f(z, "W", 4f)
    fun angle(z: Zone) = f(z, "angle", 0f)
    fun pmin(z: Zone) = f(z, "pmin", 1.0f)
    fun pmax(z: Zone) = f(z, "pmax", 1.8f)
    fun profil(z: Zone) = s(z, "profil", "pente")
    fun implantation(z: Zone) = s(z, "implantation", "enterree")
    fun bord(z: Zone) = s(z, "bord", "skimmer")
    fun linerColor(z: Zone): Int = z.props["couleur"]?.toLongOrNull()?.toInt() ?: colors[1].second
    fun plage(z: Zone) = if (z.border <= 0.01f) "aucune" else (z.material.ifEmpty { "dalles" })

    /** Hauteur du haut du bassin (sous la margelle) par rapport au sol. */
    fun topY(z: Zone): Float = when (implantation(z)) { "semi" -> 0.6f; "horssol" -> 1.2f; else -> 0f }

    /** Niveau de l'eau. */
    fun waterY(z: Zone): Float = topY(z) + when (bord(z)) { "miroir", "debordement" -> 0.04f; else -> -0.12f }

    /** Couleur de l'eau vue du dessus (selon le revêtement). */
    fun waterColor(z: Zone): Int {
        val l = linerColor(z)
        val nat = s(z, "structure", "liner") == "naturelle"
        return mix(l, if (nat) c(0xFF3F8F72) else c(0xFF27A3D6), if (nat) 0.6f else 0.42f)
    }

    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(v: Int, s: Int) = (v shr s) and 0xFF
        return (0xFF shl 24) or
            ((ch(a, 16) * (1 - t) + ch(b, 16) * t).toInt() shl 16) or
            ((ch(a, 8) * (1 - t) + ch(b, 8) * t).toInt() shl 8) or
            (ch(a, 0) * (1 - t) + ch(b, 0) * t).toInt()
    }

    fun copingColor(z: Zone): Int = when (s(z, "margelle", "pierre")) {
        "travertin" -> c(0xFFDCCDB0); "granit" -> c(0xFF8E8E8E); "bois" -> c(0xFF9A7452)
        "composite" -> c(0xFF6E625A); "carrelage" -> c(0xFFE9E6E0); else -> c(0xFFE8DFCC)
    }

    fun copingTex(z: Zone): String? = when (s(z, "margelle", "pierre")) {
        "travertin" -> "b:dalles"; "bois" -> "b:bois_terrasse"; "composite" -> "b:composite"; "carrelage" -> "b:carrelage"; "granit", "pierre" -> "b:beton"; else -> null
    }

    fun linerTex(z: Zone): String? = when (s(z, "revetement", "liner")) {
        "mosaique" -> "b:mosaique"; "carrelage" -> "b:carrelage"; "enduit" -> "b:beton"; "liner3d" -> "b:lin"; else -> null
    }

    /** Valeurs par défaut d'une nouvelle piscine ; reprend aussi les anciennes piscines (forme, profondeur, escalier). */
    fun init(z: Zone) {
        if (z.props.containsKey("v")) return
        val bb = Bounds.of(z.points)
        if (z.points.size >= 3 && bb != null) {
            set(z, "forme", if (z.shape in setOf("rect", "ronde", "haricot")) z.shape else "libre")
            set(z, "L", maxOf(bb.width, bb.height))
            set(z, "W", minOf(bb.width, bb.height))
            set(z, "angle", if (bb.height > bb.width) 90f else 0f)
            set(z, "cx", bb.center.x); set(z, "cy", bb.center.y)
        }
        val d = if (z.depth > 0f) z.depth else 1.4f
        set(z, "pmin", minOf(d, 1.0f)); set(z, "pmax", maxOf(d, 1.6f))
        set(z, "profil", "pente")
        set(z, "implantation", "enterree")
        set(z, "structure", "liner"); set(z, "revetement", "liner"); set(z, "couleur", colors[1].second.toLong() and 0xFFFFFFFFL)
        set(z, "bord", "skimmer")
        set(z, "margelle", "pierre")
        set(z, "escalier", if (z.stairs) "roman" else "aucun")
        set(z, "toboggan", "aucun"); set(z, "toboggan_couleur", tobogganColors[0].second.toLong() and 0xFFFFFFFFL); set(z, "toboggan_cote", "droite")
        set(z, "cascade", "aucune"); set(z, "eclairage", "blanc"); set(z, "couverture", "aucune"); set(z, "securite", "alarme")
        set(z, "chauffage", "aucun"); set(z, "traitement", "sel")
        if (z.border <= 0f) z.border = 1.0f
        if (z.material.isEmpty()) z.material = "dalles"
        set(z, "v", 1)
        updateDepth(z)
    }

    fun updateDepth(z: Zone) { z.depth = volume(z) / max(0.01f, z.area) }

    /** Recalcule le contour d'après la forme, les dimensions et l'angle. */
    fun regenerate(z: Zone) {
        val sh = shape(z)
        if (sh == "libre") { updateDepth(z); return }
        val l = length(z)
        val w = if (sh == "ronde") l else width(z)
        val local = localShape(sh, l, w)
        val cx = f(z, "cx", Geo.centroid(z.points).x)
        val cy = f(z, "cy", Geo.centroid(z.points).y)
        z.points.clear()
        for (q in local) z.points.add(toPlan(cx, cy, angle(z), q))
        z.shape = if (sh in setOf("rect", "ronde", "haricot")) sh else "libre"
        z.alts.clear()
        updateDepth(z)
    }

    fun localShape(sh: String, l: Float, w: Float): List<Vec2> {
        val hx = l / 2f
        val hy = w / 2f
        return when (sh) {
            "ronde", "ovale" -> (0 until 40).map { i -> val t = 2 * PI * i / 40; Vec2((hx * cos(t)).toFloat(), (hy * sin(t)).toFloat()) }
            "haricot" -> (0 until 44).map { i ->
                val t = 2 * PI * i / 44
                val dent = 0.34 * exp(-((t - 3 * PI / 2) * (t - 3 * PI / 2)) / 0.45)
                val r = 1.0 - dent
                Vec2((hx * r * cos(t)).toFloat(), (hy * r * sin(t)).toFloat())
            }
            "L" -> listOf(Vec2(-hx, -hy), Vec2(hx, -hy), Vec2(hx, -hy + w * 0.58f), Vec2(-hx + l * 0.35f, -hy + w * 0.58f), Vec2(-hx + l * 0.35f, hy), Vec2(-hx, hy))
            "romaine" -> {
                val r = min(w * 0.32f, 1.3f)
                val pts = ArrayList<Vec2>()
                pts.add(Vec2(-hx + r, -hy)); pts.add(Vec2(hx, -hy)); pts.add(Vec2(hx, hy)); pts.add(Vec2(-hx + r, hy))
                // demi-cercle au milieu du petit côté (escalier romain)
                pts.add(Vec2(-hx + r, r))
                for (i in 1 until 12) {
                    val t = PI / 2 + PI * i / 12
                    pts.add(Vec2((-hx + r + r * cos(t)).toFloat(), (r * sin(t)).toFloat()))
                }
                pts.add(Vec2(-hx + r, -r))
                pts
            }
            else -> listOf(Vec2(-hx, -hy), Vec2(hx, -hy), Vec2(hx, hy), Vec2(-hx, hy))
        }
    }

    fun toPlan(cx: Float, cy: Float, angDeg: Float, q: Vec2): Vec2 {
        val a = Math.toRadians(angDeg.toDouble())
        val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
        return Vec2(cx + q.x * ca - q.y * sa, cy + q.x * sa + q.y * ca)
    }

    fun center(z: Zone): Vec2 = if (shape(z) == "libre") Geo.centroid(z.points) else Vec2(f(z, "cx", 0f), f(z, "cy", 0f))

    /** Repère local de la piscine : (centre, angle) ; pour une forme libre, axes du plan. */
    fun frame(z: Zone): Pair<Vec2, Float> = if (shape(z) == "libre") Geo.centroid(z.points) to 0f else center(z) to angle(z)

    fun toLocal(z: Zone, p: Vec2): Vec2 {
        val (c, ang) = frame(z)
        val a = Math.toRadians(-ang.toDouble())
        val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
        val d = p - c
        return Vec2(d.x * ca - d.y * sa, d.x * sa + d.y * ca)
    }

    fun localToPlan(z: Zone, q: Vec2): Vec2 { val (c, ang) = frame(z); return toPlan(c.x, c.y, ang, q) }

    fun localPoints(z: Zone): List<Vec2> = z.points.map { toLocal(z, it) }

    /** Profondeur (m) à l'abscisse locale x. */
    fun depthAt(z: Zone, x: Float, minX: Float, maxX: Float): Float {
        if (implantation(z) == "horssol") return max(0.6f, topY(z) - 0.1f)
        val a = pmin(z)
        val bb = pmax(z)
        var u = ((x - minX) / max(0.01f, maxX - minX)).coerceIn(0f, 1f)
        if (s(z, "sens", "gauche") == "droite") u = 1f - u
        return when (profil(z)) {
            "plat" -> bb
            "fosse" -> when {
                u < 0.5f -> a
                u < 0.72f -> a + (bb - a) * (u - 0.5f) / 0.22f
                else -> bb
            }
            else -> a + (bb - a) * u
        }
    }

    /** Volume d'eau (m³), par échantillonnage du fond. */
    fun volume(z: Zone): Float {
        val pts = localPoints(z)
        if (pts.size < 3) return 0f
        val minX = pts.minOf { it.x }; val maxX = pts.maxOf { it.x }
        val minY = pts.minOf { it.y }; val maxY = pts.maxOf { it.y }
        val step = max(0.05f, max(maxX - minX, maxY - minY) / 120f)
        var v = 0.0
        val waterDrop = topY(z) - waterY(z)
        var x = minX + step / 2f
        while (x < maxX) {
            val d = depthAt(z, x, minX, maxX) - waterDrop
            var y = minY + step / 2f
            while (y < maxY) {
                if (Geo.pointInPolygon(Vec2(x, y), pts)) v += step * step * max(0f, d)
                y += step
            }
            x += step
        }
        return v.toFloat()
    }

    // ------------------------------------------------------------------ chiffres utiles

    /** Débit de filtration conseillé (m³/h) : tout le volume filtré en 4 h 30 environ. */
    fun filtration(z: Zone) = volume(z) / 4.5f

    /** Puissance de pompe à chaleur indicative (kW) pour prolonger la saison. */
    fun heatPump(z: Zone) = volume(z) / 5f

    /** Sel au premier remplissage (kg) pour 4 g/L. */
    fun salt(z: Zone) = volume(z) * 4f

    /** Lignes de budget et de quantités propres à la piscine (prix indicatifs en €). */
    fun budget(z: Zone): List<Triple<String, Float, String>> {
        val out = ArrayList<Triple<String, Float, String>>()
        val a = z.area
        val per = z.perimeter
        val perM2 = when (s(z, "structure", "liner")) { "coque" -> 650f; "beton" -> 900f; "bois" -> 500f; "naturelle" -> 700f; else -> 450f }
        out.add(Triple("Bassin ${structures.firstOrNull { it.id == s(z, "structure", "liner") }?.label?.lowercase() ?: ""} (${f1(a)} m²)", a * perM2, "piscine_m2"))
        when (s(z, "revetement", "liner")) {
            "mosaique" -> out.add(Triple("Mosaïque de verre (fond + parois)", (a + per * (pmin(z) + pmax(z)) / 2f) * 90f, ""))
            "carrelage" -> out.add(Triple("Carrelage piscine (fond + parois)", (a + per * (pmin(z) + pmax(z)) / 2f) * 55f, ""))
            "liner3d" -> out.add(Triple("Supplément liner 3D", a * 15f, ""))
        }
        if (bord(z) == "miroir") out.add(Triple("Bassin miroir (goulotte, bac tampon)", 6000f, ""))
        if (bord(z) == "debordement") out.add(Triple("Débordement (goulotte, bac tampon)", 9000f, ""))
        out.add(Triple("Margelles ${margelles.firstOrNull { it.id == s(z, "margelle", "pierre") }?.label?.lowercase()} (${f1(per)} m)", per * (if (s(z, "margelle", "pierre") == "granit") 70f else 40f), "margelle_m"))
        if (z.border > 0f) {
            val ring = abs(Geo.polygonArea(Geo.offsetPolygon(z.points, z.border))) - a
            out.add(Triple("Plage ${plages.firstOrNull { it.id == plage(z) }?.label?.lowercase()} (${f1(ring)} m²)", ring * 45f, "plage_m2"))
        }
        when (s(z, "escalier", "roman")) { "roman" -> out.add(Triple("Escalier romain", 900f, "")); "droit" -> out.add(Triple("Escalier droit", 1100f, "")); "angle" -> out.add(Triple("Escalier d'angle", 700f, "")); "echelle" -> out.add(Triple("Échelle inox", 300f, "")) }
        if (b(z, "banquette")) out.add(Triple("Banquette immergée", 800f, ""))
        if (b(z, "plage_immergee")) out.add(Triple("Plage immergée", 1500f, ""))
        when (s(z, "toboggan", "aucun")) { "droit" -> out.add(Triple("Toboggan droit", 1500f, "")); "courbe" -> out.add(Triple("Toboggan courbe", 2800f, "")); "spirale" -> out.add(Triple("Toboggan en spirale", 4500f, "")) }
        if (b(z, "plongeoir")) out.add(Triple("Plongeoir", 900f, ""))
        when (s(z, "cascade", "aucune")) { "lame" -> out.add(Triple("Lame d'eau inox", 700f, "")); "rocher" -> out.add(Triple("Cascade rocher", 1200f, "")) }
        if (b(z, "nage_cc")) out.add(Triple("Nage à contre-courant", 1800f, ""))
        if (b(z, "spa")) out.add(Triple("Spa débordant", 7000f, ""))
        val eq = equipment(z)
        val jets = eq.count { it.type == "jet" }
        if (jets > 0) out.add(Triple("Jets de massage × $jets", jets * 220f, ""))
        val lights = eq.count { it.type == "projecteur" }
        if (lights > 0) out.add(Triple("Projecteurs LED × $lights", lights * if (s(z, "eclairage", "blanc") == "couleur") 320f else 220f, ""))
        val bulles = eq.count { it.type == "bulles" }
        if (bulles > 0) out.add(Triple("Bulles au sol × $bulles", bulles * 450f, ""))
        if (customEquipment(z)) {
            for (t in listOf("skimmer", "refoulement", "prise_balai", "bonde")) {
                val n = eq.count { it.type == t }
                if (n > 0) out.add(Triple("${equipType(t).label} × $n", n * equipType(t).price, ""))
            }
        }
        when (s(z, "couverture", "aucune")) {
            "bache" -> out.add(Triple("Bâche à barres", a * 25f, "")); "volet" -> out.add(Triple("Volet roulant", 6000f + a * 120f, ""))
            "abri_bas" -> out.add(Triple("Abri bas télescopique", 6000f + a * 180f, "")); "abri_haut" -> out.add(Triple("Abri haut", 15000f + a * 400f, ""))
            "rideau" -> out.add(Triple("Couverture à lames immergée", 9000f + a * 150f, ""))
        }
        if (s(z, "securite", "alarme") == "alarme") out.add(Triple("Alarme immergée", 350f, ""))
        if (s(z, "securite", "alarme") == "barriere") out.add(Triple("Barrière de sécurité (${f1(barrierLength(z))} m)", barrierLength(z) * 110f, ""))
        out.add(Triple("Filtration ${f1(filtration(z))} m³/h (pompe + filtre)", 900f + filtration(z) * 40f, ""))
        when (s(z, "chauffage", "aucun")) { "pac" -> out.add(Triple("Pompe à chaleur ≈ ${heatPump(z).toInt()} kW", 1200f + heatPump(z) * 180f, "")); "solaire" -> out.add(Triple("Chauffage solaire", 1500f, "")); "echangeur" -> out.add(Triple("Échangeur thermique", 900f, "")) }
        when (s(z, "traitement", "sel")) {
            "sel" -> out.add(Triple("Électrolyseur + ${salt(z).toInt()} kg de sel", 1100f + salt(z) * 0.5f, ""))
            "uv" -> out.add(Triple("Stérilisateur UV", 800f, "")); "brome" -> out.add(Triple("Brominateur", 300f, ""))
            "naturel" -> out.add(Triple("Zone de lagunage plantée", a * 0.5f * 120f, ""))
        }
        if (b(z, "douche")) out.add(Triple("Douche solaire", 300f, ""))
        if (b(z, "local")) out.add(Triple("Local technique", 1500f, ""))
        out.add(Triple("Eau de remplissage (${f1(volume(z))} m³)", volume(z) * 4.5f, "eau_m3"))
        return out
    }

    fun lightCount(z: Zone) = max(1, (z.perimeter / 10f + 0.5f).toInt())

    fun barrierLength(z: Zone) = Geo.perimeter(Geo.offsetPolygon(z.points, z.border + 0.6f))

    /** Rappels propres à la piscine (indicatifs). */
    fun reminders(z: Zone): List<String> {
        val out = ArrayList<String>()
        val cov = s(z, "couverture", "aucune")
        if (cov == "abri_haut") out.add("🏠 Abri haut (plus de 1,80 m) : permis de construire ou déclaration préalable selon la surface ; à vérifier en mairie.")
        if (implantation(z) == "enterree" || implantation(z) == "semi") out.add("🔒 Sécurité choisie : ${securites.firstOrNull { it.id == s(z, "securite", "alarme") }?.label?.lowercase()}. Le dispositif doit être conforme à sa norme (barrière NF P90-306, alarme NF P90-307, couverture NF P90-308, abri NF P90-309).")
        if (s(z, "toboggan", "aucun") != "aucun") out.add("⚠️ Toboggan : vérifie la profondeur d'eau minimale demandée par le fabricant à l'arrivée (ici ${f1(pmax(z))} m au plus profond).")
        if (b(z, "plongeoir")) out.add("⚠️ Plongeoir : vérifie la profondeur et la longueur de fosse demandées par le fabricant (ici ${f1(pmax(z))} m au plus profond).")
        out.addAll(equipmentAdvice(z))
        return out
    }

    private fun f1(v: Float) = String.format(Locale.FRANCE, "%.1f", v)

    // ------------------------------------------------------------------ équipements placés à la main

    /** Type d'équipement : profondeur conseillée (sous la margelle), sur la paroi ou au fond, prix indicatif. */
    class EquipType(
        val id: String, val label: String, val emoji: String, val depth: Float, val floor: Boolean, val price: Float,
        val minDepth: Float, val maxDepth: Float, val hint: String
    )

    val equipTypes = listOf(
        EquipType("jet", "Jet de massage", "💆", 0.72f, false, 220f, 0.35f, 1.3f, "à hauteur du dos ou des jambes"),
        EquipType("refoulement", "Buse de refoulement", "↩️", 0.45f, false, 60f, 0.25f, 0.9f, "renvoie l'eau filtrée, environ 30 cm sous la surface"),
        EquipType("projecteur", "Projecteur LED", "💡", 0.6f, false, 250f, 0.35f, 1.1f, "généralement vers 60 cm sous la surface"),
        EquipType("skimmer", "Skimmer", "🕳️", 0.12f, false, 180f, 0.12f, 0.12f, "à la ligne d'eau, aspire la surface"),
        EquipType("prise_balai", "Prise balai", "🧹", 0.35f, false, 50f, 0.2f, 0.7f, "pour brancher le balai aspirateur"),
        EquipType("bulles", "Bulles au sol", "🫧", 0f, true, 450f, 0f, 0f, "tapis de bulles sur le fond"),
        EquipType("bonde", "Bonde de fond", "⚫", 0f, true, 150f, 0f, 0f, "au point le plus bas")
    )

    fun equipType(id: String): EquipType = equipTypes.firstOrNull { it.id == id } ?: equipTypes[0]

    /** Équipement dans le repère local de la piscine ; depth = profondeur sous la margelle (paroi) ou au fond. */
    class Equip(var type: String, var x: Float, var y: Float, var depth: Float) {
        fun copy() = Equip(type, x, y, depth)
    }

    /** Les équipements ont-ils été placés à la main ? (sinon disposition automatique) */
    fun customEquipment(z: Zone): Boolean = z.props.containsKey("equip")

    private fun parseEquip(v: String): ArrayList<Equip> {
        val out = ArrayList<Equip>()
        for (item in v.split(';')) {
            val p = item.split(',')
            if (p.size < 4) continue
            val x = p[1].toFloatOrNull() ?: continue
            val y = p[2].toFloatOrNull() ?: continue
            val d = p[3].toFloatOrNull() ?: continue
            out.add(Equip(p[0], x, y, d))
        }
        return out
    }

    fun setEquipment(z: Zone, list: List<Equip>) {
        z.props["equip"] = list.joinToString(";") { String.format(Locale.ROOT, "%s,%.3f,%.3f,%.3f", it.type, it.x, it.y, it.depth) }
    }

    /** Retour à la disposition automatique. */
    fun resetEquipment(z: Zone) { z.props.remove("equip") }

    /** Équipements à dessiner et à compter : ceux placés à la main, sinon la disposition automatique. */
    fun equipment(z: Zone): ArrayList<Equip> = z.props["equip"]?.let { parseEquip(it) } ?: autoEquipment(z)

    /** Disposition automatique : skimmers d'un côté, buses de refoulement en face, jets, projecteurs, prise balai, bonde. */
    fun autoEquipment(z: Zone): ArrayList<Equip> {
        val out = ArrayList<Equip>()
        val local = localPoints(z)
        if (local.size < 3) return out
        val minX = local.minOf { it.x }; val maxX = local.maxOf { it.x }
        val minY = local.minOf { it.y }; val maxY = local.maxOf { it.y }
        val shallowLeft = s(z, "sens", "gauche") == "gauche"
        val deepX = if (shallowLeft) maxX else minX
        val shallowX = if (shallowLeft) minX else maxX
        val dirIn = if (shallowLeft) 1f else -1f
        val midY = (minY + maxY) / 2f
        val halfW = (maxY - minY) / 2f
        fun onWall(x: Float, y: Float, type: String, depth: Float) {
            val (q, _) = snapWall(local, x, y)
            out.add(Equip(type, q.x, q.y, depth))
        }
        if (bord(z) == "skimmer") {
            val n = max(1, kotlin.math.ceil(z.area / 25f).toInt()).coerceAtMost(4)
            for (k in 0 until n) onWall(deepX, minY + (maxY - minY) * (k + 1f) / (n + 1f), "skimmer", 0.12f)
            onWall(deepX - dirIn * min(1.0f, (maxX - minX) * 0.15f), minY, "prise_balai", 0.35f)
        }
        val nb = max(2, out.count { it.type == "skimmer" } + 1).coerceAtMost(5)
        for (k in 0 until nb) onWall(shallowX, midY + halfW * 0.8f * ((k + 1f) / (nb + 1f) * 2f - 1f), "refoulement", 0.45f)
        if (b(z, "jets")) for (k in 0 until 3) onWall((minX + maxX) / 2f + (k - 1) * 0.45f, maxY, "jet", 0.72f)
        if (s(z, "eclairage", "blanc") != "aucun") {
            val n = lightCount(z)
            for (k in 0 until n) onWall(minX + (maxX - minX) * (k + 0.5f) / n, minY, "projecteur", 0.45f)
        }
        if (profil(z) != "plat" || z.area > 30f) out.add(Equip("bonde", deepX - dirIn * min(0.8f, (maxX - minX) * 0.1f), midY, 0f))
        return out
    }

    /** Point de la paroi le plus proche de (x, y) (repère local) et normale vers l'intérieur. */
    fun snapWall(local: List<Vec2>, x: Float, y: Float): Pair<Vec2, Vec2> {
        val p = Vec2(x, y)
        var best = local.first()
        var bestD = Float.MAX_VALUE
        var bestI = 0
        for (i in local.indices) {
            val a = local[i]
            val b = local[(i + 1) % local.size]
            val q = Geo.closestOnSegment(p, a, b)
            val d = q.dist(p)
            if (d < bestD) { bestD = d; best = q; bestI = i }
        }
        val a = local[bestI]
        val b = local[(bestI + 1) % local.size]
        var n = (b - a).normalized().perp()
        if (!Geo.pointInPolygon(best + n * 0.05f, local)) n = n * -1f
        return best to n
    }

    /** Profondeur du fond (sous la margelle) au point local (x, y). */
    fun floorDepth(z: Zone, x: Float): Float {
        val local = localPoints(z)
        if (local.isEmpty()) return pmax(z)
        return depthAt(z, x, local.minOf { it.x }, local.maxOf { it.x })
    }

    /** Remet un équipement à une position valable (sur la paroi, à une profondeur permise ; au fond, dans le bassin). */
    fun clampEquip(z: Zone, e: Equip) {
        val local = localPoints(z)
        if (local.size < 3) return
        val t = equipType(e.type)
        if (t.floor) {
            val p = Vec2(e.x, e.y)
            if (!Geo.pointInPolygon(p, local)) {
                val (q, n) = snapWall(local, e.x, e.y)
                val toC = (Geo.centroid(local) - q).normalized()
                var r = q + n * 0.25f + toC * 0.25f
                if (!Geo.pointInPolygon(r, local)) r = Geo.centroid(local)
                e.x = r.x; e.y = r.y
            }
            e.depth = floorDepth(z, e.x)
        } else {
            val (q, _) = snapWall(local, e.x, e.y)
            e.x = q.x; e.y = q.y
            val maxD = min(t.maxDepth, floorDepth(z, e.x) - 0.12f).coerceAtLeast(t.minDepth)
            e.depth = e.depth.coerceIn(t.minDepth, maxD)
        }
    }

    /** Point touché dans le bassin : position locale, profondeur sous la margelle, au fond ou sur une paroi. */
    class PoolHit(val x: Float, val y: Float, val depth: Float, val floor: Boolean)

    /** Rayon (origine o, direction d, en coordonnées du monde) → point touché sur les parois ou le fond. */
    fun pick(z: Zone, o: FloatArray, d: FloatArray): PoolHit? {
        val local = localPoints(z)
        if (local.size < 3 || d[1] > -1e-4f) return null
        val top = topY(z)
        val t0 = (top - o[1]) / d[1]
        if (t0 < 0f) return null
        val p0 = toLocal(z, Vec2(o[0] + d[0] * t0, o[2] + d[2] * t0))
        if (!Geo.pointInPolygon(p0, local)) {
            // juste au bord : on accroche la paroi en haut
            val (q, _) = snapWall(local, p0.x, p0.y)
            return if (q.dist(p0) < 0.35f) PoolHit(q.x, q.y, 0.12f, false) else null
        }
        val minX = local.minOf { it.x }; val maxX = local.maxOf { it.x }
        val step = 0.02f
        var t = t0
        for (i in 0 until 4000) {
            t += step
            val wx = o[0] + d[0] * t; val wy = o[1] + d[1] * t; val wz = o[2] + d[2] * t
            val q = toLocal(z, Vec2(wx, wz))
            val dep = top - wy
            if (!Geo.pointInPolygon(q, local)) {
                val (s0, _) = snapWall(local, q.x, q.y)
                return PoolHit(s0.x, s0.y, dep.coerceAtLeast(0.05f), false)
            }
            val fd = depthAt(z, q.x, minX, maxX)
            if (dep >= fd) return PoolHit(q.x, q.y, fd, true)
        }
        return null
    }

    /** Position 3D (monde) d'un équipement et normale de la paroi (vers l'eau), pour le dessin et la sélection. */
    fun equipWorld(z: Zone, e: Equip): FloatArray {
        val q = localToPlan(z, Vec2(e.x, e.y))
        return floatArrayOf(q.x, topY(z) - e.depth, q.y)
    }

    /** Conseils sur la disposition des équipements. */
    fun equipmentAdvice(z: Zone): List<String> {
        val list = equipment(z)
        val out = ArrayList<String>()
        val sk = list.filter { it.type == "skimmer" }
        val ref = list.filter { it.type == "refoulement" }
        if (bord(z) == "skimmer") {
            val need = max(1, kotlin.math.ceil(z.area / 25f).toInt())
            if (sk.size < need) out.add("🕳️ ${sk.size} skimmer(s) pour ${f1(z.area)} m² : on en compte souvent un pour 25 m² environ.")
        }
        if (ref.isEmpty()) out.add("↩️ Aucune buse de refoulement : l'eau filtrée doit pouvoir revenir dans le bassin.")
        for (r in ref) for (k in sk) if (Vec2(r.x, r.y).dist(Vec2(k.x, k.y)) < 1.5f) {
            out.add("↩️ Une buse de refoulement est à moins de 1,5 m d'un skimmer : on les place plutôt face à face pour bien brasser l'eau.")
            break
        }
        for (j in list.filter { it.type == "jet" }) for (k in sk) if (Vec2(j.x, j.y).dist(Vec2(k.x, k.y)) < 1f) {
            out.add("💆 Un jet est tout près d'un skimmer : il risque de gêner l'aspiration de surface.")
            break
        }
        return out.distinct()
    }
}
