package com.ambroise.plan3d.model

import java.util.Locale

/** Image d'inspiration donnée au générateur, avec ce qu'elle doit inspirer (extérieur, toute la maison, séjour…). */
class GenInspiration(val insp: Inspiration, var target: String)

/** Ce qu'on garde des inspirations « extérieur » : façade, menuiseries, terrasse, piscine, haie, mobilier de jardin. */
class ExteriorLook(
    val facadeColor: Int?,
    val facadeTexture: String?,
    val frameColor: Int?,
    val terrace: String?,
    val poolColor: Int?,
    val hedge: Boolean?,
    val items: List<String>,
    val trees: Boolean
) {
    fun describe(): String {
        val parts = ArrayList<String>()
        parts.add(when (facadeTexture) {
            "b:pierre" -> "façade en pierre"
            "b:brique" -> "façade en brique"
            "b:bois" -> "bardage bois"
            "b:beton" -> "façade béton"
            else -> "enduit " + (facadeColor?.let { HouseInspi.colorName(it) } ?: "clair")
        })
        frameColor?.let { parts.add("menuiseries " + HouseInspi.colorName(it)) }
        terrace?.let { parts.add("terrasse " + (HouseInspi.terraceLabels[it] ?: it)) }
        poolColor?.let { c -> parts.add("piscine " + (Pool.colors.firstOrNull { it.second == c }?.first?.lowercase(Locale.FRANCE) ?: "")) }
        when (hedge) { true -> parts.add("haie"); false -> parts.add("clôture"); null -> {} }
        if (items.isNotEmpty()) parts.add(items.joinToString(", ") { FurnitureCatalog.byId(it).label.lowercase(Locale.FRANCE) })
        return parts.joinToString(" · ")
    }
}

/**
 * Inspirations du générateur, hors ligne : à quoi sert chaque image (devinée par le modèle de style et les étiquettes),
 * ambiance de chaque pièce, meubles repérés à ajouter, et habillage de l'extérieur.
 */
object HouseInspi {

    val targets = listOf(
        "maison" to "🏠 Toute la maison", "sejour" to "🛋️ Séjour", "cuisine" to "🍳 Cuisine",
        "chambre" to "🛏️ Chambres", "sdb" to "🛁 Salles d'eau", "exterieur" to "🌳 Extérieur"
    )

    fun targetLabel(t: String): String = targets.firstOrNull { it.first == t }?.second?.substringAfter(' ') ?: t

    /** Mots des étiquettes (anglais ou français) qui trahissent une photo d'extérieur. */
    private val outdoorWords = listOf(
        "sky", "cloud", "building", "house", "roof", "facade", "façade", "villa", "swimming pool", "pool", "garden", "lawn", "grass",
        "yard", "backyard", "porch", "patio", "deck", "land lot", "driveway", "fence", "hedge", "outdoor", "residential area", "cottage", "mansion"
    )

    private fun words(i: Inspiration): List<String> = i.tags.map { it.lowercase(Locale.ROOT) } + i.items.map { it.label.lowercase(Locale.ROOT) }

    /** Indices d'extérieur dans une image (0 = aucun). */
    fun outdoorScore(i: Inspiration): Int {
        val w = words(i)
        var n = outdoorWords.count { k -> w.any { it == k || it.contains(k) } }
        n += i.items.count { FurnitureCatalog.isOutdoor(it.type) && it.confidence >= 0.4f }
        return n
    }

    /** Usage deviné : extérieur, ou la pièce reconnue par le modèle entraîné, sinon toute la maison. */
    fun guessTarget(i: Inspiration): String {
        val room = AiStyle.roomRanking(i.ai).firstOrNull()
        val out = outdoorScore(i)
        if (out >= 2 || (out >= 1 && (room == null || room.second < 0.5f))) return "exterieur"
        if (room != null && room.second >= 0.5f) return when (room.first) {
            "bathroom" -> "sdb"; "bedroom" -> "chambre"; "kitchen" -> "cuisine"; "living_room" -> "sejour"; else -> "maison"
        }
        return "maison"
    }

    /** Cible d'inspiration pour un type de pièce du générateur. */
    fun targetOf(kind: String): String = when (kind) {
        "sejour", "repas", "cinema" -> "sejour"
        "cuisine" -> "cuisine"
        "chambre", "suite", "jeux" -> "chambre"
        "sdb", "douche", "wc" -> "sdb"
        else -> "maison"
    }

    /** Inspirations qui s'appliquent à une pièce : celles de la pièce, sinon celles de toute la maison. */
    fun forKind(list: List<GenInspiration>, kind: String): List<Inspiration> {
        val t = targetOf(kind)
        val own = list.filter { it.target == t && t != "maison" }.map { it.insp }
        return own.ifEmpty { list.filter { it.target == "maison" }.map { it.insp } }
    }

    /** Ambiance d'une pièce d'après ses inspirations (null : rien de précis pour elle). */
    fun lookFor(list: List<GenInspiration>, kind: String): Look? {
        val src = forKind(list, kind).filter { it.analyzed }
        if (src.isEmpty()) return null
        return RoomLooks.fromInspirations(src, emptyList())
    }

    /** Seules les pièces d'eau gardent leur carrelage si aucune inspiration ne leur est destinée. */
    fun hasOwn(list: List<GenInspiration>, kind: String): Boolean = list.any { it.target == targetOf(kind) && it.target != "maison" }

    private val extraFor = mapOf(
        "sejour" to setOf("fauteuil", "pouf", "bibliotheque", "lampadaire", "plante", "suspension", "buffet", "cheminee", "poele", "miroir_mural", "banc", "console"),
        "chambre" to setOf("fauteuil", "commode", "coiffeuse", "plante", "lampadaire", "miroir_mural", "banc", "pouf", "bibliotheque"),
        "cuisine" to setOf("tabouret_bar", "plante", "suspension"),
        "sdb" to setOf("plante", "miroir_mural", "colonne_sdb")
    )

    /** Meubles repérés dans les inspirations de la pièce, à ajouter à ceux prévus (3 au plus). */
    fun extraItems(list: List<GenInspiration>, kind: String, already: Collection<String>): List<String> {
        val allowed = extraFor[targetOf(kind)] ?: return emptyList()
        return RoomLooks.items(forKind(list, kind)).filter { it.confidence >= 0.45f && it.type in allowed && it.type !in already }
            .map { it.type }.distinct().take(3)
    }

    /** Style tout prêt le plus proche des inspirations de la maison (pour les pièces sans inspiration à elles). */
    fun presetOf(list: List<GenInspiration>): String? {
        val src = list.filter { it.target != "exterieur" }.map { it.insp }
        val top = AiStyle.styleRanking(AiStyle.mean(src)).firstOrNull()?.takeIf { it.second >= 0.35f } ?: return null
        return AiStyle.presetOf[top.first]
    }

    val terraceLabels = mapOf("bois" to "en bois", "composite" to "en composite", "dalles" to "en dalles", "carrelage" to "carrelée", "beton" to "en béton")

    private fun isSky(c: Int): Boolean { val h = ColorTools.hsl(c); return h[0] in 185f..250f && h[1] > 0.12f && h[2] > 0.42f }
    private fun isGreen(c: Int): Boolean { val h = ColorTools.hsl(c); return h[0] in 60f..170f && h[1] > 0.15f }

    /** Habillage de l'extérieur d'après les inspirations « extérieur » (null s'il n'y en a pas). */
    fun exterior(list: List<GenInspiration>): ExteriorLook? {
        val src = list.filter { it.target == "exterieur" && it.insp.analyzed }.map { it.insp }
        if (src.isEmpty()) return null
        val w = src.flatMap { words(it) }
        fun has(vararg k: String) = k.any { key -> w.any { it.contains(key) } }
        val (cols, _) = RoomLooks.palette(src, emptyList())
        val built = cols.filter { !isSky(it) && !isGreen(it) }.toIntArray()
        val texture = when {
            has("brique", "brick") -> "b:brique"
            has("pierre", "stone", "rock") -> "b:pierre"
            has("béton", "beton", "concrete") -> "b:beton"
            has("bois", "wood", "lumber", "siding") && !has("deck", "terrasse") -> "b:bois"
            else -> null
        }
        val facade = if (texture == null) ColorTools.wallCandidate(built) ?: built.filter { ColorTools.hsl(it)[2] > 0.55f }.maxByOrNull { ColorTools.hsl(it)[2] }
            else 0xFFFFFFFF.toInt()
        // menuiseries : un gris très foncé dans l'image → anthracite ou noir
        val dark = built.filter { val h = ColorTools.hsl(it); h[2] < 0.3f && h[1] < 0.3f }.minByOrNull { ColorTools.hsl(it)[2] }
        val frame = when {
            dark != null -> if (ColorTools.hsl(dark)[2] < 0.14f) 0xFF1F2124.toInt() else 0xFF3B3F44.toInt()
            has("black", "noir") -> 0xFF1F2124.toInt()
            else -> null
        }
        val terrace = when {
            has("deck", "bois", "wood") -> "bois"
            has("composite") -> "composite"
            has("carrelage", "tile") -> "carrelage"
            has("pierre", "stone", "paving", "dalle") -> "dalles"
            has("béton", "beton", "concrete") -> "beton"
            else -> null
        }
        val pool = if (has("pool", "piscine", "swimming", "water")) {
            val water = cols.filter { val h = ColorTools.hsl(it); h[0] in 150f..235f && h[1] > 0.18f }
            val ref = water.firstOrNull()
            if (ref == null) null else Pool.colors.minByOrNull { ColorTools.dist(it.second, ref) }?.second
        } else null
        val hedge = when {
            has("hedge", "haie", "shrub") || src.any { s -> s.items.any { it.type == "haie_bloc" || it.type == "arbuste" } } -> true
            has("fence", "clôture", "cloture") -> false
            else -> null
        }
        val skip = setOf("arbre", "arbuste", "haie_bloc", "cactus", "plante")
        val items = RoomLooks.items(src).filter { FurnitureCatalog.isOutdoor(it.type) && it.type !in skip && it.confidence >= 0.4f }.map { it.type }.distinct().take(4)
        val trees = has("tree", "arbre") || src.any { s -> s.items.any { it.type == "arbre" } }
        return ExteriorLook(facade, texture, frame, terrace, pool, hedge, items, trees)
    }

    /** Lignes « J'ai compris » pour les inspirations. */
    fun describe(list: List<GenInspiration>): List<String> {
        val out = ArrayList<String>()
        exterior(list)?.let { out.add("🌳 Extérieur : " + it.describe()) }
        for ((t, label) in targets) {
            if (t == "exterieur") continue
            val src = list.filter { it.target == t && it.insp.analyzed }.map { it.insp }
            if (src.isEmpty()) continue
            val lk = RoomLooks.fromInspirations(src, emptyList()) ?: continue
            val extra = RoomLooks.items(src).filter { it.confidence >= 0.45f && it.type in (extraFor[t] ?: extraFor["sejour"]!!) }.take(3)
            out.add("$label : ${lk.label}" + (lk.floorTexture?.let { " · sol " + floorName(it) } ?: "") +
                (if (extra.isNotEmpty()) " · " + extra.joinToString(", ") { it.label.lowercase(Locale.FRANCE) } else ""))
        }
        val waiting = list.count { !it.insp.analyzed }
        if (waiting > 0) out.add("⏳ $waiting image${if (waiting > 1) "s" else ""} en cours d'analyse")
        return out
    }

    private fun floorName(tex: String) = when (tex) {
        "b:parquet" -> "parquet clair"; "b:parquet_fonce" -> "parquet foncé"; "b:beton" -> "béton ciré"; "b:marbre" -> "marbre"
        "b:terrazzo" -> "terrazzo"; "b:carrelage" -> "carrelage"; "b:carreaux_ciment" -> "carreaux de ciment"; "b:chevron" -> "point de Hongrie"
        else -> tex.removePrefix("b:")
    }

    /** Nom simple d'une couleur (« blanc cassé », « anthracite », « beige »…). */
    fun colorName(c: Int): String {
        val (h, s, l) = ColorTools.hsl(c).let { Triple(it[0], it[1], it[2]) }
        return when {
            l > 0.9f -> "blanc"
            l > 0.8f && s < 0.25f -> if (h in 20f..60f) "blanc cassé" else "blanc"
            l < 0.15f -> "noir"
            s < 0.12f || (l < 0.32f && s < 0.25f) -> if (l < 0.35f) "anthracite" else "gris"
            h < 20f || h >= 340f -> if (l < 0.45f) "rouge brique" else "rose"
            h < 45f -> if (l > 0.65f) "beige" else if (l > 0.4f) "ocre" else "brun"
            h < 70f -> if (l > 0.6f) "sable" else "jaune"
            h < 170f -> "vert"
            h < 250f -> "bleu"
            else -> "violet"
        }
    }
}
