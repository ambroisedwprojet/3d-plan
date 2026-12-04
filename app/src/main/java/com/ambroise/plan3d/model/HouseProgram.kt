package com.ambroise.plan3d.model

import java.util.Locale
import kotlin.math.sqrt

/** Ce que doit contenir la maison générée, rangé par catégories : intérieur, home cinéma, extérieur, style. */
class HouseProgram(
    // ------------------------------------------------ intérieur
    /** Surface habitable visée (m²), 0 = selon les pièces. */
    var area: Float = 0f,
    /** 1 = plain-pied, 2 = avec étage. */
    var levels: Int = 1,
    /** Nombre total de chambres (suite comprise). */
    var bedrooms: Int = 3,
    var suite: Boolean = true,
    /** Salles de bain en plus de celle de la suite. */
    var bathrooms: Int = 1,
    var wc: Int = 1,
    var openKitchen: Boolean = true,
    var island: Boolean = false,
    var laundry: Boolean = true,
    var garage: Boolean = false,
    var doubleGarage: Boolean = false,
    var playroom: Boolean = false,
    // ------------------------------------------------ home cinéma
    var cinema: Boolean = false,
    /** Home cinéma dans le séjour plutôt que dans une pièce dédiée. */
    var cinemaInLiving: Boolean = false,
    var cinemaSeats: Int = 4,
    var cinemaLayout: String = "5.1.2",
    /** Diagonale d'écran (pouces), 0 = automatique. */
    var cinemaScreen: Int = 0,
    var cinemaBudget: String = "confort",
    // ------------------------------------------------ extérieur
    var plotW: Float = 0f,
    var plotD: Float = 0f,
    /** Orientation du jardin et du séjour : sud, sud-ouest, ouest, nord-ouest, nord, nord-est, est, sud-est. */
    var garden: String = "sud",
    var terrace: Boolean = true,
    var pool: Boolean = false,
    var poolW: Float = 8f,
    var poolD: Float = 4f,
    var lawn: Boolean = true,
    var driveway: Boolean = true,
    /** "", "haie" ou "cloture". */
    var fence: String = "haie",
    var shed: Boolean = false,
    var carport: Boolean = false,
    var vegetable: Boolean = false,
    var trees: Boolean = true,
    // ------------------------------------------------ style
    /** Style d'intérieur (identifiant de StylePresets), "" = couleurs par défaut. */
    var style: String = "",
    var furnish: Boolean = true,
    var name: String = "",
    // ------------------------------------------------ escalier (maison à étage)
    /** "droit", "suspendu", "quart" (quart tournant) ou "helico" (hélicoïdal). */
    var stairType: String = "droit",
    /** "entree", "sejour" ou "couloir". */
    var stairPlace: String = "entree",
    // ------------------------------------------------ inspirations (Pinterest, galerie…)
    val inspirations: MutableList<GenInspiration> = ArrayList(),
    // ------------------------------------------------ compréhension du texte (palier 1)
    /** Nombre de bureaux (0 à 4). */
    var offices: Int = 0,
    /** Niveau de la suite : -1 = au choix du générateur, 0 = rez-de-chaussée, 1 = étage. */
    var suiteLevel: Int = -1,
    /** Niveau des autres chambres : -1, 0 ou 1. */
    var kidsLevel: Int = -1,
    /** Salle d'eau réservée aux chambres d'enfants. */
    var kidsBathroom: Boolean = false,
    /** Cellier attenant à la cuisine (distinct de la buanderie). */
    var pantry: Boolean = false,
    /** Vraie entrée avec placards. */
    var entryHall: Boolean = false,
    /** Garage accolé à la maison (false = garage séparé, pas encore dessiné). */
    var garageAttached: Boolean = true,
    /** "", "bois", "pierre" ou "carrelage". */
    var terraceMaterial: String = "",
    var poolInfinity: Boolean = false,
    var sauna: Boolean = false,
    /** Poêle à bois dans le séjour. */
    var stove: Boolean = false,
    /** "", "deux_pans", "quatre_pans", "monopente" ou "plat" (pas encore dessiné en 3D). */
    var roof: String = "",
    /** Façade décrite en mots : « bardage bois brûlé », « enduit blanc »… */
    var facadeText: String = "",
    /** "", "econome", "confort" ou "luxe". */
    var budget: String = "",
    /** Terrain en pente (noté, pas encore modélisé). */
    var slope: Boolean = false,
    /** Envies comprises mais pas encore réalisables. */
    val wishes: MutableList<String> = ArrayList()
) {
    /** Au moins un bureau (ancien réglage oui / non). */
    var office: Boolean
        get() = offices > 0
        set(v) { offices = if (v) maxOf(1, offices) else 0 }

    /** Ramène les réglages à des combinaisons possibles et note les envies pas encore réalisables. */
    fun normalize(): HouseProgram {
        if (levels <= 1) { suiteLevel = -1; kidsLevel = -1 }
        suiteLevel = suiteLevel.coerceIn(-1, 1); kidsLevel = kidsLevel.coerceIn(-1, 1)
        offices = offices.coerceIn(0, 4)
        if (budget !in budgets) budget = ""
        if (roof !in roofs) roof = ""
        if (terraceMaterial !in listOf("", "bois", "pierre", "carrelage")) terraceMaterial = ""
        fun wish(w: String) { if (w !in wishes) wishes.add(w) }
        if (roof.isNotEmpty()) wish("Toit ${roofLabel(roof)} : pas encore dessiné en 3D")
        if (slope) wish("Terrain en pente : pas encore modélisé")
        if (garage && !garageAttached) wish("Garage séparé de la maison")
        return this
    }

    fun copy(): HouseProgram = HouseProgram(area, levels, bedrooms, suite, bathrooms, wc, openKitchen, island, laundry, garage, doubleGarage, playroom,
        cinema, cinemaInLiving, cinemaSeats, cinemaLayout, cinemaScreen, cinemaBudget, plotW, plotD, garden, terrace, pool, poolW, poolD, lawn, driveway,
        fence, shed, carport, vegetable, trees, style, furnish, name, stairType, stairPlace, inspirations.map { GenInspiration(it.insp, it.target) }.toMutableList(),
        offices, suiteLevel, kidsLevel, kidsBathroom, pantry, entryHall, garageAttached, terraceMaterial, poolInfinity, sauna, stove, roof, facadeText,
        budget, slope, ArrayList(wishes))

    companion object {
        val budgets = listOf("", "econome", "confort", "luxe")
        val roofs = listOf("", "deux_pans", "quatre_pans", "monopente", "plat")
        fun roofLabel(r: String) = when (r) { "deux_pans" -> "deux pans"; "quatre_pans" -> "quatre pans"; "monopente" -> "monopente"; "plat" -> "plat"; else -> "" }
    }

    /** Résumé lisible, par catégorie. */
    fun summary(): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val inside = ArrayList<String>()
        inside.add(if (levels >= 2) "avec étage" else "plain-pied")
        if (area > 0f) inside.add("${area.toInt()} m²")
        inside.add("$bedrooms chambre${if (bedrooms > 1) "s" else ""}" + if (suite && bedrooms > 0) " dont une suite" else "")
        val baths = bathrooms + if (suite && bedrooms > 0) 1 else 0
        inside.add("$baths salle${if (baths > 1) "s" else ""} d'eau")
        if (wc > 0) inside.add("$wc WC")
        inside.add(if (openKitchen) "cuisine ouverte" + (if (island) " avec îlot" else "") else "cuisine fermée")
        if (offices > 0) inside.add(if (offices > 1) "$offices bureaux" else "bureau")
        if (levels >= 2 && suiteLevel == 0 && suite) inside.add("suite au rez-de-chaussée")
        if (levels >= 2 && kidsLevel == 1) inside.add("chambres à l'étage")
        if (kidsBathroom) inside.add("salle d'eau des enfants")
        if (entryHall) inside.add("entrée avec rangements")
        if (pantry) inside.add("cellier")
        if (laundry) inside.add("buanderie")
        if (stove) inside.add("poêle à bois")
        if (playroom) inside.add("salle de jeux")
        if (garage) inside.add(if (doubleGarage) "garage double" else "garage")
        if (levels >= 2) inside.add(HousePrompt.stairLabel(stairType, stairPlace).lowercase(Locale.FRANCE))
        out.add("🏠 Intérieur" to inside.joinToString(" · "))
        if (cinema) out.add("🎬 Home cinéma" to (if (cinemaInLiving) "dans le séjour" else "pièce dédiée") + " · $cinemaSeats places · $cinemaLayout" +
            (if (cinemaScreen > 0) " · écran $cinemaScreen\"" else "") + " · budget ${HomeCinema.budgets.firstOrNull { it.first == cinemaBudget }?.second?.lowercase(Locale.FRANCE) ?: cinemaBudget}")
        val outside = ArrayList<String>()
        outside.add(if (plotW > 0f) String.format(Locale.FRANCE, "terrain %.0f × %.0f m", plotW, plotD) else "terrain à la taille de la maison")
        outside.add("jardin ${HousePrompt.toward(garden)}")
        if (terrace) outside.add("terrasse")
        if (terrace && terraceMaterial.isNotEmpty()) outside[outside.size - 1] = "terrasse $terraceMaterial"
        if (pool) outside.add(String.format(Locale.FRANCE, "piscine %.0f × %.0f m", poolW, poolD) + if (poolInfinity) " à débordement" else "")
        if (sauna) outside.add("sauna")
        if (lawn) outside.add("pelouse")
        if (vegetable) outside.add("potager")
        if (shed) outside.add("abri de jardin")
        if (carport) outside.add("carport")
        if (fence.isNotEmpty()) outside.add(if (fence == "haie") "haie autour" else "clôture")
        out.add("🌳 Extérieur" to outside.joinToString(" · "))
        out.add("🎨 Style" to (StylePresets.byId(style)?.label ?: "couleurs neutres") + (if (facadeText.isNotEmpty()) " · façade $facadeText" else "") +
            (when (budget) { "econome" -> " · budget maîtrisé"; "luxe" -> " · haut de gamme"; else -> "" }) + if (furnish) " · meublée" else " · vide")
        if (inspirations.isNotEmpty()) out.add("🖼️ Inspirations" to inspirations.groupBy { it.target }.entries.joinToString(" · ") { (t, l) ->
            "${l.size} ${HouseInspi.targetLabel(t).lowercase(Locale.FRANCE)}" })
        if (wishes.isNotEmpty()) out.add("⏳ Pas encore possible" to wishes.joinToString(" · "))
        return out
    }
}

/** Lecture d'une description libre (« maison plain-pied 130 m², 3 chambres… ») en programme, hors ligne. */
object HousePrompt {

    private val numbers = mapOf("un" to 1, "une" to 1, "deux" to 2, "trois" to 3, "quatre" to 4, "cinq" to 5, "six" to 6, "sept" to 7,
        "huit" to 8, "neuf" to 9, "dix" to 10, "onze" to 11, "douze" to 12)
    private const val NUM = "(\\d+|un|une|deux|trois|quatre|cinq|six|sept|huit|neuf|dix|onze|douze)"
    private const val DEC = "(\\d+(?:[.,]\\d+)?)"

    private fun num(s: String): Int = s.toIntOrNull() ?: numbers[s] ?: 0
    private fun dec(s: String): Float = s.replace(',', '.').toFloatOrNull() ?: 0f

    val orientations = listOf("sud", "sud-ouest", "ouest", "nord-ouest", "nord", "nord-est", "est", "sud-est")

    val stairTypes = listOf("droit" to "Escalier droit", "suspendu" to "Escalier suspendu", "quart" to "Escalier quart tournant", "helico" to "Escalier hélicoïdal")
    val stairPlaces = listOf("entree" to "Dans l'entrée", "sejour" to "Dans le séjour", "couloir" to "Dans le couloir")

    fun stairLabel(type: String, place: String): String =
        (stairTypes.firstOrNull { it.first == type }?.second ?: "Escalier") + " " + (stairPlaces.firstOrNull { it.first == place }?.second?.lowercase(Locale.FRANCE) ?: "")

    /** Cap (degrés, 0 = nord, sens horaire) d'une orientation. */
    fun bearing(o: String): Float = when (o) {
        "nord" -> 0f; "nord-est" -> 45f; "est" -> 90f; "sud-est" -> 135f; "sud" -> 180f; "sud-ouest" -> 225f; "ouest" -> 270f; "nord-ouest" -> 315f
        else -> 180f
    }

    /** Analyse le texte ; renvoie le programme et la liste de ce qui a été compris. */
    /** « au sud », « à l'est »… */
    fun toward(o: String): String = if (o.startsWith("est") || o.startsWith("ouest")) "à l'$o" else "au $o"

    fun parse(text: String, base: HouseProgram = HouseProgram()): Pair<HouseProgram, List<String>> {
        val p = base.copy()
        // les envies « pas encore possibles » viennent du texte seul : on repart de zéro à chaque lecture
        p.wishes.clear()
        val got = ArrayList<String>()
        var t = FurnitureCatalog.norm(text).replace('×', 'x').replace("’", "'").replace("m2", "m²")
        t = " " + t.replace(Regex("\\s+"), " ") + " "
        fun has(vararg k: String) = k.any { t.contains(it) }
        /** « sans piscine », « pas de garage », « aucun bureau »… */
        fun no(vararg k: String) = k.any { w -> Regex("\\b(?:sans|pas d[e']|aucune?|ni|non)\\s*(?:de |d'|la |le |les |l'|une |un |)\\s*" + Regex.escape(w.trim())).containsMatchIn(t) }
        fun yes(vararg k: String) = has(*k) && !no(*k)
        val used = ArrayList<IntRange>()

        // terrain
        Regex("terrain[^0-9]{0,14}$DEC\\s*m?\\s*(?:x|par|sur)\\s*$DEC").find(t)?.let { m ->
            p.plotW = dec(m.groupValues[1]); p.plotD = dec(m.groupValues[2]); used.add(m.range)
            got.add(String.format(Locale.FRANCE, "🌳 Terrain de %.0f × %.0f m", p.plotW, p.plotD))
        } ?: Regex("terrain[^0-9]{0,14}(\\d{3,5})\\s*m").find(t)?.let { m ->
            val a = dec(m.groupValues[1]); used.add(m.range)
            p.plotW = sqrt(a / 1.5f); p.plotD = a / p.plotW
            got.add("🌳 Terrain de ${a.toInt()} m²")
        }
        // piscine
        if (no("piscine")) { p.pool = false; got.add("🚫 Pas de piscine") }
        else if (has("piscine", "bassin de nage")) {
            p.pool = true
            Regex("piscine[^0-9]{0,14}$DEC\\s*m?\\s*(?:x|par|sur)\\s*$DEC").find(t)?.let { m ->
                p.poolW = dec(m.groupValues[1]).coerceIn(2f, 25f); p.poolD = dec(m.groupValues[2]).coerceIn(2f, 12f); used.add(m.range)
            }
            got.add(String.format(Locale.FRANCE, "🏊 Piscine %.0f × %.0f m", p.poolW, p.poolD))
        }
        // surface habitable
        Regex("$DEC\\s*(?:m²|metres? carres?)").findAll(t).firstOrNull { m ->
            used.none { it.first <= m.range.first && m.range.last <= it.last } && !t.substring(maxOf(0, m.range.first - 16), m.range.first).contains("terrain")
        }?.let { m -> p.area = dec(m.groupValues[1]).coerceIn(30f, 600f); got.add("📐 ${p.area.toInt()} m² habitables") }
        // niveaux
        if (has("plain-pied", "plain pied", "plainpied") || no("etage")) { p.levels = 1; got.add("🏠 Plain-pied") }
        else if (has("etage", " r+1", "deux niveaux", "2 niveaux", "duplex")) { p.levels = 2; got.add("🏠 Avec étage") }
        // type T4 / F5
        Regex("\\b[tf]([2-8])\\b").find(t)?.let { m -> p.bedrooms = (m.groupValues[1].toInt() - 1).coerceAtLeast(1) }
        val explicitBeds = Regex("$NUM\\s*(?:vraies? |grandes? |petites? )?chambres?").find(t)
        explicitBeds?.let { m -> p.bedrooms = num(m.groupValues[1]).coerceIn(0, 8) }
        if (no("suite")) p.suite = false
        else if (has("suite")) p.suite = true
        // « N chambres d'enfants » en plus de la suite
        if (p.suite && explicitBeds != null && Regex("$NUM\\s*(?:vraies? |grandes? |petites? )?chambres? (?:d'|des |pour les )?(?:enfants?|ados)").containsMatchIn(t) &&
            !Regex("chambres? dont").containsMatchIn(t)) p.bedrooms = (p.bedrooms + 1).coerceAtMost(8)
        // « pour 4 personnes », « on est 5 », « famille de 6 » : un couple partage une chambre
        if (explicitBeds == null && !Regex("\\b[tf][2-8]\\b").containsMatchIn(t))
            Regex("pour\\s*$NUM\\s*(?:personnes|pers\\b)|(?:on est|nous sommes|famille de)\\s*$NUM").find(t)?.let { m ->
                val n = num(m.groupValues[1].ifEmpty { m.groupValues[2] }); if (n >= 2) { p.bedrooms = ((n - 1) / 2 + 1).coerceIn(1, 6); got.add("🛏️ ${p.bedrooms} chambre${if (p.bedrooms > 1) "s" else ""} pour $n personnes") }
            }
        if (p.bedrooms > 0) got.add("🛏️ ${p.bedrooms} chambre${if (p.bedrooms > 1) "s" else ""}" + if (p.suite) " dont une suite parentale" else "")
        Regex("$NUM\\s*(?:salles? de bains?|sdb|salles? d'?eau|salles? de douche)").find(t)?.let { m ->
            val n = num(m.groupValues[1]).coerceIn(0, 5)
            p.bathrooms = (n - if (p.suite && p.bedrooms > 0) 1 else 0).coerceAtLeast(if (n > 0) 1 else 0)
            got.add("🛁 $n salle${if (n > 1) "s" else ""} d'eau")
        }
        Regex("$NUM\\s*(?:wc|toilettes)").find(t)?.let { m -> p.wc = num(m.groupValues[1]).coerceIn(0, 3); got.add("🚽 ${p.wc} WC") }
        // cuisine
        if (has("cuisine fermee", "cuisine separee", "cuisine independante")) { p.openKitchen = false; got.add("🍳 Cuisine fermée") }
        else if (has("cuisine ouverte", "cuisine americaine", "piece de vie")) { p.openKitchen = true; got.add("🍳 Cuisine ouverte") }
        if (no("ilot")) p.island = false else if (has("ilot")) { p.island = true; p.openKitchen = true; got.add("🍳 Îlot central") }
        // autres pièces
        if (no("bureau")) p.offices = 0
        else {
            // le plus grand nombre cité (« un bureau… donc deux bureaux » → 2)
            val n = Regex("$NUM\\s*(?:vrais? |grands? |petits? )?bureaux?").findAll(t).maxOfOrNull { num(it.groupValues[1]) }
            when {
                n != null && n > 0 -> p.offices = n.coerceIn(1, 4)
                Regex("teletravail\\w*[^.;]{0,25}(?:tous les deux|tous deux|a deux|les deux)|(?:tous les deux|a deux)[^.;]{0,15}teletravail").containsMatchIn(t) -> p.offices = 2
                has("bureau", "teletravail") -> p.offices = maxOf(1, p.offices)
            }
            if (p.offices > 0) got.add("💻 " + if (p.offices > 1) "${p.offices} bureaux" else "Bureau")
        }
        if (no("buanderie")) p.laundry = false else if (has("buanderie", "lingerie")) { p.laundry = true; got.add("🧺 Buanderie") }
        if (no("cellier")) p.pantry = false else if (has("cellier", "arriere-cuisine", "arriere cuisine", "garde-manger")) { p.pantry = true; got.add("🥫 Cellier") }
        if (has("vraie entree", "hall d'entree", "grand hall", "un hall", "vrai hall", "vestiaire", "entree avec rangement", "entree avec placard", "rangements a l'entree", "placard d'entree")) {
            p.entryHall = true; got.add("🚪 Entrée avec rangements")
        }
        if (no("garage")) { p.garage = false; p.doubleGarage = false }
        else if (has("garage double", "double garage", "2 voitures", "deux voitures")) { p.garage = true; p.doubleGarage = true; got.add("🚗 Garage double") }
        else if (has("garage")) { p.garage = true; got.add("🚗 Garage") }
        if (p.garage && has("garage separe", "garage independant", "garage a part", "garage non attenant")) p.garageAttached = false
        if (no("salle de jeux", "salle de jeu")) p.playroom = false else if (has("salle de jeux", "salle de jeu", "salle de sport")) { p.playroom = true; got.add("🧸 Salle de jeux") }
        // home cinéma
        if (no("home cinema", "home-cinema", "cinema")) p.cinema = false
        else if (has("home cinema", "home-cinema", "homecinema", "salle de cinema", "salle de projection", " cinema ")) {
            p.cinema = true
            p.cinemaInLiving = Regex("cinema[^.,;]{0,25}(dans|au) (le )?(salon|sejour)").containsMatchIn(t)
            Regex("$NUM\\s*(?:places|personnes|fauteuils|sieges|spectateurs)").find(t)?.let { m -> p.cinemaSeats = num(m.groupValues[1]).coerceIn(1, 14) }
            Regex("\\b([2357])\\.1(\\.[24])?\\b").find(t)?.let { m -> p.cinemaLayout = m.value.let { if (it in HomeCinema.layouts) it else "5.1.2" } }
            Regex("(\\d{2,3})\\s*(?:pouces|\")").find(t)?.let { m -> p.cinemaScreen = m.groupValues[1].toInt().coerceIn(55, 200) }
            if (has("haut de gamme", "premium", "luxe")) p.cinemaBudget = "premium" else if (has("petit budget", "pas cher", "economique", "essentiel")) p.cinemaBudget = "essentiel"
            got.add("🎬 Home cinéma " + (if (p.cinemaInLiving) "dans le séjour" else "dans une pièce dédiée") + " · ${p.cinemaSeats} places · ${p.cinemaLayout}" +
                if (p.cinemaScreen > 0) " · écran ${p.cinemaScreen}\"" else "")
        }
        // extérieur
        Regex("(?:(?:sejour|salon|jardin|terrasse|baies?|oriente[e]?|exposition|expose[e]?|plein|face)\\s*(?:au |a l'|vers le |vers l'|plein |)|ouverte?s? (?:au |a l'|vers le |vers l'|plein |sur le ))\\s*(sud-ouest|sud ouest|sud-est|sud est|nord-ouest|nord ouest|nord-est|nord est|sud|nord|est|ouest)\\b").find(t)?.let { m ->
            p.garden = m.groupValues[1].replace(' ', '-'); got.add("🧭 Séjour et jardin ${toward(p.garden)}")
        }
        if (no("terrasse")) p.terrace = false else if (has("terrasse")) {
            p.terrace = true
            Regex("terrasses?\\s*(?:en |de |tout en )?(bois|pierre|carrel\\w*|dalles)").find(t)?.let { m ->
                p.terraceMaterial = when { m.groupValues[1] == "bois" -> "bois"; m.groupValues[1].startsWith("carrel") -> "carrelage"; else -> "pierre" }
            }
            got.add("🪵 Terrasse" + if (p.terraceMaterial.isNotEmpty()) " ${p.terraceMaterial}" else "")
        }
        if (no("jardin", "pelouse")) p.lawn = false
        if (no("potager")) p.vegetable = false else if (has("potager")) { p.vegetable = true; got.add("🥕 Potager") }
        if (no("abri")) p.shed = false else if (has("abri")) { p.shed = true; got.add("🛖 Abri de jardin") }
        if (no("carport")) p.carport = false else if (has("carport")) { p.carport = true; got.add("🚗 Carport") }
        if (no("cloture", "haie")) p.fence = ""
        else if (has("cloture", "grillage")) { p.fence = "cloture"; got.add("🚧 Clôture") } else if (has("haie")) { p.fence = "haie"; got.add("🌲 Haie") }
        if (has("verger", "arbres fruitiers")) { p.trees = true; got.add("🍎 Arbres fruitiers") }
        // style
        val styles = listOf("scandinave" to "scandinave", "japandi" to "japandi", "industriel" to "industriel", "boheme" to "boheme", "minimaliste" to "minimaliste",
            "contemporain" to "minimaliste", "moderne" to "minimaliste", "art deco" to "artdeco", "artdeco" to "artdeco", "mediterraneen" to "mediterraneen",
            "haussmannien" to "haussmannien", "classique" to "haussmannien")
        styles.firstOrNull { has(it.first) }?.let { (_, id) -> p.style = id; got.add("🎨 Style ${StylePresets.byId(id)?.label}") }
        if (has("vide", "sans meubles", "non meublee")) p.furnish = false
        // escalier : type et emplacement (« escalier hélicoïdal dans le séjour », « quart tournant dans l'entrée »…)
        if (has("escalier")) {
            if (!has("plain-pied", "plain pied", "plainpied")) p.levels = 2
            val near = Regex("escaliers?([^.;]{0,70})").findAll(t).joinToString(" ") { it.value }
            fun nearHas(vararg k: String) = k.any { near.contains(it) }
            when {
                nearHas("colimacon", "helicoidal", "helicoide", "en spirale", "spirale") -> p.stairType = "helico"
                nearHas("quart tournant", "quart-tournant", "tournant", "en l ", "en l,", "deux quarts") -> p.stairType = "quart"
                nearHas("suspendu", "flottant", "porte-a-faux", "porte a faux", "marches suspendues", "limon central") -> p.stairType = "suspendu"
                nearHas("droit") -> p.stairType = "droit"
            }
            when {
                nearHas("sejour", "salon", "piece de vie", "piece a vivre", "living") -> p.stairPlace = "sejour"
                nearHas("couloir", "degagement", "fond du") -> p.stairPlace = "couloir"
                nearHas("entree", "hall") -> p.stairPlace = "entree"
            }
            got.add("🪜 " + stairLabel(p.stairType, p.stairPlace))
        }
        // niveaux des chambres : « suite au rez-de-chaussée », « chambres des enfants à l'étage »
        val flat = has("plain-pied", "plain pied", "plainpied")
        if (p.suite && Regex("suite[^.;,]{0,25}(?:rez-de-chaussee|rez de chaussee|\\brdc\\b|en bas)|(?:en bas|rez-de-chaussee|\\brdc\\b)[^.;,]{0,25}suite").containsMatchIn(t)) {
            if (!flat) { p.suiteLevel = 0; p.levels = 2; got.add("🛏️ Suite au rez-de-chaussée") }
        } else if (p.suite && Regex("suite[^.;,]{0,25}(?:a l'etage|en haut)").containsMatchIn(t) && !flat) { p.suiteLevel = 1; p.levels = 2; got.add("🛏️ Suite à l'étage") }
        if (Regex("(?:chambres?|enfants?|ados)[^.;,]{0,30}(?:a l'etage|en haut|au premier)").containsMatchIn(t) && !has("plain-pied", "plain pied")) {
            p.kidsLevel = 1; p.levels = 2; got.add("🛏️ Chambres à l'étage")
        }
        if (Regex("(?:leurs? )(?:propres? )?(?:salles? d'eau|salles? de bains?|sdb)|salles? (?:d'eau|de bains?) (?:pour|des) (?:les )?enfants").containsMatchIn(t)) { p.kidsBathroom = true; got.add("🛁 Salle d'eau des enfants") }
        // équipements et maison
        if (has("debordement")) { p.pool = true; p.poolInfinity = true; got.add("🏊 Piscine à débordement") }
        if (no("sauna")) p.sauna = false else if (has("sauna")) { p.sauna = true; got.add("🧖 Sauna") }
        if (no("poele")) p.stove = false else if (has("poele")) { p.stove = true; got.add("🔥 Poêle à bois") }
        when {
            has("monopente", "mono-pente", "mono pente", "une pente de toit") -> p.roof = "monopente"
            has("toit plat", "toit-terrasse", "toit terrasse", "toiture plate", "toiture terrasse") -> p.roof = "plat"
            has("quatre pans", "4 pans") -> p.roof = "quatre_pans"
            has("deux pans", "2 pans", "double pente") -> p.roof = "deux_pans"
        }
        if (p.roof.isNotEmpty()) got.add("🏠 Toit ${HouseProgram.roofLabel(p.roof)}")
        // budget de la maison (pas celui du home cinéma ou du chauffage cité juste avant)
        fun houseWide(r: Regex) = r.findAll(t).any { m -> val before = t.substring(maxOf(0, m.range.first - 30), m.range.first); !before.contains("cinema") && !before.contains("chauffage") && !before.contains("ecran") }
        if (houseWide(Regex("pas (?:trop |tres )?cher|petit budget|budget (?:serre|limite|maitrise|reduit)|economique|abordable|bon marche|pas ruineu"))) { p.budget = "econome"; got.add("💶 Budget maîtrisé : maison compacte") }
        else if (houseWide(Regex("haut de gamme|prestige|luxueu|de luxe"))) { p.budget = "luxe"; got.add("💎 Haut de gamme") }
        // terrain en pente (pas un « toit en pente »)
        if (Regex("\\bpentu|\\ben pente|\\bpente (?:douce|forte|legere)|\\bdeclivite").findAll(t).any { m -> !t.substring(maxOf(0, m.range.first - 12), m.range.first).contains("toit") }) { p.slope = true; got.add("⛰️ Terrain en pente") }
        Regex("\\b(bardage|facade|enduit)\\b(?:\\s+(?:en|de|d'un|d'une))?((?:\\s+[a-z'\\-]+){1,3})").find(t)?.let { m ->
            val stop = setOf("et", "avec", "pour", "sur", "grandes", "grande", "toit", "qui", "mais", "plus")
            val words = m.groupValues[2].trim().split(' ').takeWhile { it !in stop }
            val txt = (if (m.groupValues[1] == "facade") words else listOf(m.groupValues[1]) + words).joinToString(" ").trim()
            if (txt.isNotEmpty() && HouseGen.facadeOf(txt) != null) { p.facadeText = txt; got.add("🧱 Façade : $txt") }
        }
        if (has("chalet")) { if (p.terraceMaterial.isEmpty() && p.terrace) p.terraceMaterial = "bois"; if (p.facadeText.isEmpty()) p.facadeText = "bardage bois" }
        // envies comprises mais pas encore réalisables
        fun wish(cond: Boolean, w: String) { if (cond && w !in p.wishes) p.wishes.add(w) }
        wish(Regex("\\ben l(?![a-z'])|en forme de l(?![a-z'])").containsMatchIn(t), "Maison en L")
        wish(has("patio"), "Patio")
        wish(Regex("loin d[ue]s? (?:salon|sejour|piece de vie)|(?:bureaux?|chambres?|pieces?)[^.;,]{0,20}(?:au )?calme").containsMatchIn(t), "Pièces au calme, loin du salon")
        wish(Regex("(?:ne (?:doit |faut )?pas|sans) voir[^.;]{0,20}(?:salon|sejour)").containsMatchIn(t), "Salon invisible depuis l'entrée")
        wish(has("baies vitrees", "grandes baies", "baie vitree"), "Grandes baies vitrées")
        if (p.suite && p.bedrooms == 0) p.suite = false
        p.normalize()
        return p to got
    }
}
