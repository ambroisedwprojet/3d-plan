package com.ambroise.plan3d.model

/** Objet reconnu dans une image d'inspiration (type du catalogue, mot reconnu, couleur, confiance). */
class DetectedItem(val type: String, val label: String, val color: Int, val confidence: Float)

/** Image d'inspiration (Pinterest, galerie, photo…) et ce que l'analyse hors ligne en a tiré. */
class Inspiration(
    val id: String,
    var file: String,
    var source: String?,
    var palette: IntArray = IntArray(0),
    var weights: FloatArray = FloatArray(0),
    var tags: List<String> = emptyList(),
    var items: List<DetectedItem> = emptyList(),
    var analyzed: Boolean = false,
    val added: Long = System.currentTimeMillis(),
    /** Probabilités du modèle entraîné : 5 styles puis 4 types de pièce (voir AiStyle), ou null. */
    var ai: FloatArray? = null
)

/**
 * Lecture du modèle de style entraîné sur 4 000 photos d'intérieur (Pinterest) :
 * styles bohème, industriel, minimaliste, contemporain, scandinave ; salle de bain, chambre, cuisine, salon.
 */
object AiStyle {
    val styles = listOf("boho", "industrial", "minimalist", "modern", "scandinavian")
    val rooms = listOf("bathroom", "bedroom", "kitchen", "living_room")
    private val styleLabels = mapOf("boho" to "Bohème", "industrial" to "Industriel", "minimalist" to "Minimaliste", "modern" to "Contemporain", "scandinavian" to "Scandinave")
    private val roomLabels = mapOf("bathroom" to "salle de bain", "bedroom" to "chambre", "kitchen" to "cuisine", "living_room" to "salon")
    /** Style tout prêt le plus proche (pour les couleurs et le sol). */
    val presetOf = mapOf("boho" to "boheme", "industrial" to "industriel", "minimalist" to "minimaliste", "scandinavian" to "scandinave", "modern" to "minimaliste")
    /** Type de pièce du planificateur. */
    val categoryOf = mapOf("bathroom" to "sdb", "bedroom" to "chambre", "kitchen" to "cuisine", "living_room" to "salon")

    fun styleLabel(id: String) = styleLabels[id] ?: id
    fun roomLabel(id: String) = roomLabels[id] ?: id

    /** Styles triés (identifiant, probabilité). */
    fun styleRanking(ai: FloatArray?): List<Pair<String, Float>> =
        if (ai == null || ai.size < 9) emptyList() else styles.indices.map { styles[it] to ai[it] }.sortedByDescending { it.second }

    fun roomRanking(ai: FloatArray?): List<Pair<String, Float>> =
        if (ai == null || ai.size < 9) emptyList() else rooms.indices.map { rooms[it] to ai[5 + it] }.sortedByDescending { it.second }

    /** Moyenne des probabilités de plusieurs inspirations (null s'il n'y en a aucune). */
    fun mean(list: List<Inspiration>): FloatArray? {
        val xs = list.mapNotNull { it.ai }.filter { it.size >= 9 }
        if (xs.isEmpty()) return null
        return FloatArray(9) { k -> xs.sumOf { it[k].toDouble() }.toFloat() / xs.size }
    }

    /** « Scandinave 58 % · Minimaliste 21 % ». */
    fun describe(ai: FloatArray?): String? {
        val r = styleRanking(ai)
        if (r.isEmpty()) return null
        val top = r.take(2).filter { it.second >= 0.12f }
        return top.joinToString(" · ") { "${styleLabel(it.first)} ${(it.second * 100).toInt()} %" }
    }
}

/** Style tout prêt : couleurs des murs, du sol, des meubles en bois et des textiles. */
class StylePreset(
    val id: String,
    val label: String,
    val description: String,
    val wall: Int,
    val floor: Int,
    val wood: Int,
    val textiles: IntArray,
    val metal: Int,
    val suggested: List<String>
)

object StylePresets {
    private fun c(v: Long): Int = v.toInt()

    val all: List<StylePreset> = listOf(
        StylePreset("scandinave", "Scandinave", "Blanc, bois clair, textiles doux et gris clair.",
            c(0xFFF6F4F0), c(0xFFD9BC94), c(0xFFD7B48C), intArrayOf(c(0xFFD6D6D2), c(0xFFB9C4C9), c(0xFFE8E2D6)), c(0xFF2E2B28),
            listOf("canape", "tapis", "plante", "lampadaire", "bibliotheque")),
        StylePreset("japandi", "Japandi", "Tons greige et lin, bois naturel, quelques touches de noir.",
            c(0xFFE7E0D4), c(0xFFB58F66), c(0xFFA87B51), intArrayOf(c(0xFFD8CBB5), c(0xFFBFB2A0), c(0xFF5E5A54)), c(0xFF2A2724),
            listOf("canape", "table_basse", "tapis", "plante")),
        StylePreset("industriel", "Industriel", "Gris anthracite, métal noir, cuir cognac et bois brut.",
            c(0xFFB9B6B1), c(0xFF6E5B4C), c(0xFF6E4B32), intArrayOf(c(0xFF8B5A3C), c(0xFF4A4A4A), c(0xFF7D7A73)), c(0xFF1E1E1E),
            listOf("canape", "bibliotheque", "lampadaire", "table")),
        StylePreset("boheme", "Bohème", "Terracotta, ocre, rotin, plantes et motifs.",
            c(0xFFF1E6D6), c(0xFFB5865A), c(0xFFC09060), intArrayOf(c(0xFFC0714A), c(0xFFD6A85C), c(0xFF6F7F4F)), c(0xFF8A6D50),
            listOf("tapis", "plante", "fauteuil", "canape")),
        StylePreset("minimaliste", "Minimaliste", "Blanc pur, gris perle, lignes simples et peu d'objets.",
            c(0xFFFAFAFA), c(0xFFE3E1DC), c(0xFFE0D6C6), intArrayOf(c(0xFFE6E6E4), c(0xFFCFCFCC), c(0xFF9A9A98)), c(0xFF3A3A3A),
            listOf("canape", "table_basse")),
        StylePreset("artdeco", "Art déco", "Bleu nuit, vert émeraude, velours et laiton.",
            c(0xFF2E3A4F), c(0xFF5A3E2B), c(0xFF4B3020), intArrayOf(c(0xFF1F5E55), c(0xFF6E2C3E), c(0xFFC9A54C)), c(0xFFC9A54C),
            listOf("canape", "fauteuil", "lampadaire", "tapis")),
        StylePreset("mediterraneen", "Méditerranéen", "Murs blancs, bleu, terracotta et bois blanchi.",
            c(0xFFFBF8F2), c(0xFFC07A55), c(0xFFE0D2BC), intArrayOf(c(0xFF3D6FA8), c(0xFFDCE7F0), c(0xFFC98B6B)), c(0xFF6B5A48),
            listOf("table", "chaise", "plante", "tapis")),
        StylePreset("haussmannien", "Haussmannien", "Murs blancs, parquet chêne, moulures, velours et doré.",
            c(0xFFF4F1EA), c(0xFFA87B51), c(0xFF8E6A47), intArrayOf(c(0xFF3E5B54), c(0xFFE5C7C0), c(0xFFC9A54C)), c(0xFFC9A54C),
            listOf("canape", "fauteuil", "bibliotheque", "lampadaire"))
    )

    fun byId(id: String): StylePreset? = all.firstOrNull { it.id == id }

    /** Meubles en bois / textiles / métal pour savoir quelle couleur leur donner. */
    val woodTypes = setOf(
        "table", "table_basse", "table_basse_ronde", "table_ronde", "chevet", "commode", "bibliotheque", "bureau", "bureau_angle",
        "meuble_tv", "chaise", "armoire", "console", "buffet", "vitrine", "banc", "banc_entree", "etagere", "coffre",
        "tete_lit", "coiffeuse", "dressing", "meuble_chaussures", "lavabo", "double_vasque", "colonne_sdb", "tabouret_bar"
    )
    val textileTypes = setOf("canape", "canape_angle", "fauteuil", "pouf", "lit", "lit_simple", "lit_superpose", "tapis", "tapis_rond", "salon_jardin")
    val metalTypes = setOf("lampadaire", "lampadaire_arc", "suspension", "tv", "chaise_bureau")
}
