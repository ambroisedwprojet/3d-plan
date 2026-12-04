package com.ambroise.plan3d.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Une pièce 3D d'un meuble, dans le repère local du meuble :
 * x = largeur (-w/2..w/2), y = hauteur (0..h), z = profondeur (-d/2 = dos, +d/2 = face).
 * shape : BOX (pavé) ou CYL (cylindre vertical, sx et sz = diamètres). ry = rotation propre (degrés).
 */
data class Part(
    val cx: Float, val cy: Float, val cz: Float,
    val sx: Float, val sy: Float, val sz: Float,
    val color: Int, val alpha: Float = 1f,
    val shape: Int = BOX, val ry: Float = 0f,
    val tex: String? = null, val texScale: Float = 0.5f
) {
    companion object {
        const val BOX = 0
        const val CYL = 1
    }
}

data class FurnitureType(
    val id: String,
    val label: String,
    val emoji: String,
    val category: String,
    val w: Float,
    val d: Float,
    val h: Float,
    val color: Int,
    val color2: Int,
    val elevation: Float = 0f,
    val keywords: String = ""
)

object FurnitureCatalog {
    private fun c(v: Long): Int = v.toInt()

    val DARK = c(0xFF2E2B28)
    val METAL = c(0xFF9A9A9A)
    val CHROME = c(0xFFD0D4D8)
    val WHITE = c(0xFFF4F2EE)
    val WOOD = c(0xFFB98A5E)
    val WOOD_LIGHT = c(0xFFD7B48C)
    val WOOD_DARK = c(0xFF6E4B32)
    val GREEN = c(0xFF4E7A4A)
    val GREEN2 = c(0xFF638F55)
    val GLASS = c(0xFFBFDDEB)
    val WATER = c(0xFF4FA3C7)
    val CERAMIC = c(0xFFF7F7F5)
    val ANTHRACITE = c(0xFF3F4246)
    val TERRACOTTA = c(0xFFC0714A)

    private const val SALON = "Salon"
    private const val CHAMBRE = "Chambre"
    private const val CUISINE = "Cuisine"
    private const val REPAS = "Salle à manger"
    private const val SDB = "Salle de bain"
    private const val BUREAU = "Bureau"
    private const val ENTREE = "Entrée et rangement"
    private const val ENFANT = "Enfant"
    private const val ELECTRO = "Électroménager"
    private const val LUMIERE = "Éclairage"
    private const val DECO = "Déco et plantes"
    private const val EXT = "Extérieur"
    private const val EXT_MOB = "Mobilier de jardin"
    private const val EXT_PLA = "Plantes et arbres"
    private const val EXT_CON = "Constructions et loisirs"
    private const val EXT_LUM = "Éclairage et arrosage"
    private const val CINE = "Home cinéma"
    private const val ACOU = "Acoustique"

    val types: List<FurnitureType> = listOf(
        // Salon
        FurnitureType("canape", "Canapé", "🛋️", SALON, 2.1f, 0.92f, 0.85f, c(0xFF8C9AA3), c(0xFFA9B5BC), keywords = "sofa"),
        FurnitureType("canape_angle", "Canapé d'angle", "🛋️", SALON, 2.7f, 1.7f, 0.85f, c(0xFF9AA0A3), c(0xFFB7BCBF), keywords = "sofa angle méridienne"),
        FurnitureType("fauteuil", "Fauteuil", "💺", SALON, 0.85f, 0.85f, 0.85f, c(0xFFC2A27C), c(0xFFD9C2A3)),
        FurnitureType("pouf", "Pouf", "🟤", SALON, 0.5f, 0.5f, 0.42f, c(0xFFB9876A), c(0xFFD4B49A)),
        FurnitureType("table_basse", "Table basse", "☕", SALON, 1.1f, 0.6f, 0.42f, WOOD, DARK),
        FurnitureType("table_basse_ronde", "Table basse ronde", "☕", SALON, 0.8f, 0.8f, 0.4f, WOOD_LIGHT, DARK),
        FurnitureType("meuble_tv", "Meuble TV", "🗄️", SALON, 1.6f, 0.42f, 0.5f, WOOD_LIGHT, WHITE),
        FurnitureType("tv", "Télévision", "📺", SALON, 1.23f, 0.25f, 0.78f, c(0xFF151515), DARK, 0.5f),
        FurnitureType("tapis", "Tapis", "🟫", SALON, 2.0f, 1.4f, 0.012f, c(0xFFD8CBB5), c(0xFFA88F6E)),
        FurnitureType("tapis_rond", "Tapis rond", "🟤", SALON, 1.6f, 1.6f, 0.012f, c(0xFFD9C8A8), c(0xFFB59A72)),
        FurnitureType("console", "Console", "🪵", SALON, 1.2f, 0.35f, 0.8f, WOOD, DARK),
        FurnitureType("cheminee", "Cheminée", "🔥", SALON, 1.3f, 0.6f, 1.1f, c(0xFFEDE8E0), c(0xFF2A2522)),
        FurnitureType("poele", "Poêle à bois", "🔥", SALON, 0.55f, 0.5f, 1.05f, ANTHRACITE, c(0xFF1E1E1E)),
        // Chambre
        FurnitureType("lit", "Lit double", "🛏️", CHAMBRE, 1.6f, 2.05f, 1.0f, WOOD_LIGHT, c(0xFFB9C7CF)),
        FurnitureType("lit_simple", "Lit simple", "🛏️", CHAMBRE, 0.9f, 2.0f, 0.9f, WOOD_LIGHT, c(0xFFCFD8C4)),
        FurnitureType("lit_superpose", "Lit superposé", "🛏️", CHAMBRE, 0.98f, 2.05f, 1.65f, WOOD_LIGHT, c(0xFFB9C7CF)),
        FurnitureType("tete_lit", "Tête de lit", "🛏️", CHAMBRE, 1.7f, 0.08f, 1.15f, c(0xFFC9B79C), WOOD),
        FurnitureType("chevet", "Table de chevet", "🕯️", CHAMBRE, 0.45f, 0.4f, 0.5f, WOOD_LIGHT, WHITE),
        FurnitureType("commode", "Commode", "🧺", CHAMBRE, 1.0f, 0.5f, 0.85f, WOOD, WOOD_LIGHT),
        FurnitureType("armoire", "Armoire", "🚪", CHAMBRE, 1.2f, 0.6f, 2.1f, WHITE, c(0xFFE9E5DE)),
        FurnitureType("dressing", "Dressing ouvert", "👕", CHAMBRE, 2.0f, 0.55f, 2.2f, WHITE, WOOD_LIGHT),
        FurnitureType("miroir_pied", "Miroir sur pied", "🪞", CHAMBRE, 0.55f, 0.35f, 1.7f, WOOD_LIGHT, GLASS),
        FurnitureType("coiffeuse", "Coiffeuse", "💄", CHAMBRE, 1.0f, 0.45f, 1.4f, WHITE, GLASS),
        // Cuisine
        FurnitureType("cuisine", "Meubles bas de cuisine", "🍳", CUISINE, 2.4f, 0.62f, 0.92f, c(0xFF5D5A55), WHITE, keywords = "plan de travail évier"),
        FurnitureType("meubles_hauts", "Meubles hauts", "🗃️", CUISINE, 2.4f, 0.35f, 0.7f, WHITE, c(0xFFE9E5DE), 1.45f),
        FurnitureType("ilot", "Îlot de cuisine", "🏝️", CUISINE, 1.8f, 0.9f, 0.92f, c(0xFF5D5A55), c(0xFF3B5B54)),
        FurnitureType("hotte", "Hotte", "💨", CUISINE, 0.9f, 0.5f, 0.75f, CHROME, ANTHRACITE, 1.55f),
        FurnitureType("tabouret_bar", "Tabouret de bar", "🪑", CUISINE, 0.4f, 0.4f, 0.78f, DARK, WOOD),
        // Salle à manger
        FurnitureType("table", "Table à manger", "🍽️", REPAS, 1.6f, 0.9f, 0.75f, WOOD, DARK),
        FurnitureType("table_ronde", "Table ronde", "🍽️", REPAS, 1.1f, 1.1f, 0.75f, WOOD_LIGHT, DARK),
        FurnitureType("chaise", "Chaise", "🪑", REPAS, 0.45f, 0.52f, 0.9f, WOOD_LIGHT, DARK),
        FurnitureType("banc", "Banc", "🪵", REPAS, 1.4f, 0.36f, 0.46f, WOOD, DARK),
        FurnitureType("buffet", "Buffet", "🗄️", REPAS, 1.6f, 0.45f, 0.85f, WOOD_DARK, WOOD),
        FurnitureType("vitrine", "Vitrine", "🏺", REPAS, 1.0f, 0.42f, 1.9f, WOOD_DARK, GLASS),
        // Salle de bain
        FurnitureType("baignoire", "Baignoire", "🛁", SDB, 1.7f, 0.75f, 0.58f, CERAMIC, WATER),
        FurnitureType("douche_italienne", "Douche à l'italienne", "🚿", SDB, 1.4f, 0.9f, 2.0f, c(0xFFD9D4CC), GLASS),
        FurnitureType("douche", "Cabine de douche", "🚿", SDB, 0.9f, 0.9f, 2.0f, CERAMIC, GLASS),
        FurnitureType("lavabo", "Meuble vasque", "🚰", SDB, 0.7f, 0.46f, 0.85f, WOOD_LIGHT, CERAMIC),
        FurnitureType("double_vasque", "Double vasque", "🚰", SDB, 1.4f, 0.5f, 0.85f, WOOD_LIGHT, CERAMIC),
        FurnitureType("wc", "WC", "🚽", SDB, 0.38f, 0.68f, 0.8f, CERAMIC, CHROME, keywords = "toilettes"),
        FurnitureType("seche_serviettes", "Sèche-serviettes", "♨️", SDB, 0.5f, 0.1f, 1.2f, WHITE, CHROME, 0.3f),
        FurnitureType("colonne_sdb", "Colonne de salle de bain", "🗄️", SDB, 0.35f, 0.32f, 1.7f, WOOD_LIGHT, WHITE),
        // Bureau
        FurnitureType("bureau", "Bureau", "💻", BUREAU, 1.4f, 0.7f, 0.75f, WHITE, WOOD_LIGHT),
        FurnitureType("bureau_angle", "Bureau d'angle", "💻", BUREAU, 1.6f, 1.4f, 0.75f, WHITE, WOOD_LIGHT),
        FurnitureType("chaise_bureau", "Chaise de bureau", "🪑", BUREAU, 0.62f, 0.62f, 1.1f, c(0xFF2B2B2B), METAL),
        FurnitureType("etagere", "Étagère", "🗂️", BUREAU, 0.8f, 0.32f, 1.8f, WOOD_LIGHT, WOOD),
        FurnitureType("caisson", "Caisson", "🗃️", BUREAU, 0.42f, 0.5f, 0.6f, WHITE, METAL),
        // Entrée et rangement
        FurnitureType("bibliotheque", "Bibliothèque", "📚", ENTREE, 0.9f, 0.35f, 1.9f, WOOD_LIGHT, WOOD),
        FurnitureType("porte_manteau", "Porte-manteau", "🧥", ENTREE, 0.45f, 0.45f, 1.8f, WOOD, DARK),
        FurnitureType("meuble_chaussures", "Meuble à chaussures", "👟", ENTREE, 0.8f, 0.3f, 1.0f, WHITE, WOOD_LIGHT),
        FurnitureType("banc_entree", "Banc d'entrée", "🪵", ENTREE, 1.0f, 0.36f, 0.48f, WOOD_LIGHT, c(0xFFD8CBB5)),
        FurnitureType("coffre", "Coffre", "🧰", ENTREE, 0.9f, 0.45f, 0.45f, WOOD, METAL),
        FurnitureType("escalier_droit", "Escalier droit", "🪜", ENTREE, 0.9f, 3.2f, 2.7f, WOOD, WHITE, keywords = "marches étage"),
        FurnitureType("escalier_quart", "Escalier quart tournant", "🪜", ENTREE, 1.9f, 2.6f, 2.7f, WOOD, WHITE, keywords = "marches étage"),
        FurnitureType("escalier_helico", "Escalier hélicoïdal", "🌀", ENTREE, 1.6f, 1.6f, 2.7f, WOOD, METAL, keywords = "colimaçon marches étage"),
        FurnitureType("escalier_suspendu", "Escalier suspendu", "🪜", ENTREE, 0.9f, 3.2f, 2.7f, WOOD, METAL, keywords = "marches flottantes porte-à-faux étage"),
        // Enfant
        FurnitureType("lit_bebe", "Lit bébé", "👶", ENFANT, 0.66f, 1.26f, 0.95f, WHITE, c(0xFFE9E1D3)),
        FurnitureType("lit_enfant", "Lit enfant", "🧸", ENFANT, 0.97f, 1.97f, 0.75f, WHITE, c(0xFFB8D0C8)),
        FurnitureType("commode_langer", "Commode à langer", "🧷", ENFANT, 0.9f, 0.55f, 0.95f, WHITE, c(0xFFE5C7C0)),
        FurnitureType("coffre_jouets", "Coffre à jouets", "🧸", ENFANT, 0.7f, 0.4f, 0.45f, c(0xFFBFD3E0), WHITE),
        FurnitureType("bureau_enfant", "Bureau enfant", "✏️", ENFANT, 0.9f, 0.5f, 0.6f, WHITE, c(0xFFD6A85C)),
        // Électroménager
        FurnitureType("frigo", "Réfrigérateur", "🧊", ELECTRO, 0.6f, 0.66f, 1.85f, c(0xFFE4E6E8), METAL),
        FurnitureType("frigo_americain", "Frigo américain", "🧊", ELECTRO, 0.91f, 0.73f, 1.79f, CHROME, METAL),
        FurnitureType("lave_linge", "Lave-linge", "🫧", ELECTRO, 0.6f, 0.6f, 0.85f, WHITE, ANTHRACITE),
        FurnitureType("seche_linge", "Sèche-linge", "🌬️", ELECTRO, 0.6f, 0.6f, 0.85f, WHITE, ANTHRACITE),
        FurnitureType("lave_vaisselle", "Lave-vaisselle", "🍽️", ELECTRO, 0.6f, 0.6f, 0.85f, CHROME, ANTHRACITE),
        FurnitureType("four_colonne", "Colonne four", "♨️", ELECTRO, 0.6f, 0.6f, 2.1f, c(0xFF5D5A55), c(0xFF1E1E1E)),
        FurnitureType("micro_ondes", "Micro-ondes", "📟", ELECTRO, 0.5f, 0.38f, 0.3f, ANTHRACITE, c(0xFF1E1E1E), 0.92f),
        // Éclairage
        FurnitureType("lampadaire", "Lampadaire", "💡", LUMIERE, 0.38f, 0.38f, 1.65f, DARK, c(0xFFF3E6C8)),
        FurnitureType("lampadaire_arc", "Lampadaire arc", "💡", LUMIERE, 1.4f, 0.4f, 2.0f, CHROME, c(0xFFF7F2E8)),
        FurnitureType("lampe_table", "Lampe à poser", "🪔", LUMIERE, 0.3f, 0.3f, 0.5f, c(0xFFD9C8A8), c(0xFFF7EFDD), 0.75f),
        FurnitureType("suspension", "Suspension", "💡", LUMIERE, 0.45f, 0.45f, 0.9f, DARK, c(0xFFF3E6C8), 1.6f),
        // Déco et plantes
        FurnitureType("plante", "Plante", "🪴", DECO, 0.5f, 0.5f, 1.2f, TERRACOTTA, GREEN),
        FurnitureType("grande_plante", "Grande plante", "🌿", DECO, 0.8f, 0.8f, 1.9f, c(0xFFE8E2D6), GREEN),
        FurnitureType("cactus", "Cactus", "🌵", DECO, 0.3f, 0.3f, 0.9f, TERRACOTTA, c(0xFF5E8C5A)),
        FurnitureType("miroir_mural", "Grand miroir", "🪞", DECO, 0.8f, 0.04f, 1.6f, c(0xFFC9A54C), GLASS, 0.3f),
        // Home cinéma
        FurnitureType("ecran_projection", "Écran de projection", "🎞️", CINE, 2.82f, 0.06f, 1.62f, c(0xFF141414), c(0xFFF2F2F0), 0.6f, keywords = "toile projecteur cinéma"),
        FurnitureType("videoprojecteur", "Vidéoprojecteur", "📽️", CINE, 0.45f, 0.42f, 0.4f, c(0xFF2A2C30), c(0xFF0E1420), 2.05f, keywords = "projecteur cinéma"),
        FurnitureType("enceinte_colonne", "Enceinte colonne", "🔊", CINE, 0.22f, 0.3f, 1.05f, c(0xFF2B2522), c(0xFF1A1A1A), keywords = "haut-parleur hifi son"),
        FurnitureType("enceinte_biblio", "Enceinte sur pied", "🔈", CINE, 0.22f, 0.28f, 1.0f, c(0xFF2B2522), c(0xFF1A1A1A), keywords = "haut-parleur hifi son bibliothèque"),
        FurnitureType("enceinte_centrale", "Enceinte centrale", "🔊", CINE, 0.55f, 0.25f, 0.2f, c(0xFF2B2522), c(0xFF1A1A1A), 0.45f, keywords = "haut-parleur dialogues"),
        FurnitureType("enceinte_murale", "Enceinte murale", "🔉", CINE, 0.2f, 0.14f, 0.3f, c(0xFF2B2522), c(0xFF1A1A1A), 1.45f, keywords = "surround haut-parleur"),
        FurnitureType("enceinte_plafond", "Enceinte de plafond", "⭕", CINE, 0.24f, 0.24f, 0.04f, c(0xFFE8E8E6), c(0xFFF5F5F3), 2.46f, keywords = "atmos haut-parleur encastré"),
        FurnitureType("caisson_basses", "Caisson de basses", "🔉", CINE, 0.4f, 0.45f, 0.45f, c(0xFF1E1E1E), c(0xFF0E0E0E), keywords = "subwoofer basses"),
        FurnitureType("fauteuil_cinema", "Fauteuil de cinéma", "💺", CINE, 0.85f, 1.0f, 1.05f, c(0xFF3A1F24), c(0xFF22191B), keywords = "relax inclinable"),
        FurnitureType("estrade", "Estrade", "🟫", CINE, 3.0f, 1.7f, 0.3f, c(0xFF2E2A2E), c(0xFF6E6A70), keywords = "gradin praticable"),
        FurnitureType("ciel_etoile", "Ciel étoilé", "✨", CINE, 3.0f, 3.0f, 0.025f, c(0xFF0D1220), c(0xFFFFFFFF), 2.47f, keywords = "fibre optique plafond étoiles"),
        // Acoustique
        FurnitureType("panneau_acoustique", "Panneau acoustique", "🔲", ACOU, 0.6f, 0.05f, 1.2f, c(0xFF4F5D63), c(0xFF3A464B), 0.6f, keywords = "absorbant mousse laine"),
        FurnitureType("tableau_acoustique", "Tableau acoustique", "🖼️", ACOU, 1.0f, 0.04f, 0.7f, c(0xFF8FA39B), c(0xFFB9925F), 0.95f, keywords = "panneau décoratif absorbant"),
        FurnitureType("panneau_tasseaux", "Panneau de tasseaux", "🪵", ACOU, 1.2f, 0.03f, 2.4f, c(0xFFB0835A), c(0xFF1F1F1F), keywords = "lames bois acoustique"),
        FurnitureType("piege_basses", "Piège à basses", "📐", ACOU, 0.4f, 0.4f, 2.0f, c(0xFF3D4449), c(0xFF2A2F33), keywords = "bass trap angle"),
        FurnitureType("diffuseur", "Diffuseur", "🧩", ACOU, 0.6f, 0.15f, 0.6f, c(0xFFC49A6C), c(0xFF8A6440), 1.0f, keywords = "skyline bois"),
        FurnitureType("nuage_acoustique", "Nuage acoustique", "☁️", ACOU, 1.2f, 1.2f, 0.2f, c(0xFFEDEBE6), c(0xFF9A9A9A), 2.3f, keywords = "plafond suspendu absorbant"),
        FurnitureType("rideau", "Rideau épais", "🪟", ACOU, 1.6f, 0.12f, 2.4f, c(0xFF5B6770), c(0xFF7A858D), keywords = "voilage velours occultant"),
        // Extérieur
        FurnitureType("table_jardin", "Table de jardin", "⛱️", EXT_MOB, 1.6f, 0.9f, 0.74f, c(0xFF9A7B5C), ANTHRACITE),
        FurnitureType("chaise_jardin", "Chaise de jardin", "🪑", EXT_MOB, 0.55f, 0.6f, 0.85f, ANTHRACITE, c(0xFF9A7B5C)),
        FurnitureType("salon_jardin", "Canapé de jardin", "🛋️", EXT_MOB, 1.8f, 0.8f, 0.75f, c(0xFF5E5A55), c(0xFFDCD3C3)),
        FurnitureType("bain_soleil", "Bain de soleil", "🌞", EXT_MOB, 0.7f, 1.95f, 0.75f, c(0xFF9A7B5C), c(0xFFF0EBE1)),
        FurnitureType("parasol", "Parasol", "⛱️", EXT_MOB, 2.7f, 2.7f, 2.5f, c(0xFFE9E1D3), WOOD),
        FurnitureType("jardiniere", "Jardinière", "🌱", EXT_PLA, 1.0f, 0.4f, 0.7f, ANTHRACITE, GREEN2),
        FurnitureType("arbre", "Arbre (taille adulte)", "🌳", EXT_PLA, 4.5f, 4.5f, 6.0f, c(0xFF6B4E35), c(0xFF4E7A3E)),
        FurnitureType("arbre_fruitier", "Arbre fruitier", "🍎", EXT_PLA, 3.5f, 3.5f, 4.0f, c(0xFF6B4E35), c(0xFF5E8F45)),
        FurnitureType("arbuste", "Arbuste", "🌿", EXT_PLA, 1.0f, 1.0f, 1.2f, c(0xFF6B4E35), c(0xFF5E8C4A)),
        FurnitureType("haie_bloc", "Haie (1 m)", "🌲", EXT_PLA, 1.0f, 0.6f, 1.8f, c(0xFF6B4E35), c(0xFF3F6B3A)),
        FurnitureType("spa", "Spa / jacuzzi", "♨️", EXT_CON, 2.1f, 2.1f, 0.9f, c(0xFF6E5B4C), WATER),
        FurnitureType("abri_jardin", "Abri de jardin", "🛖", EXT_CON, 2.5f, 2.0f, 2.2f, c(0xFF9A7B5C), ANTHRACITE),
        FurnitureType("sauna", "Sauna extérieur", "🧖", EXT_CON, 2.2f, 2.0f, 2.3f, c(0xFF7A5A3E), ANTHRACITE),
        FurnitureType("barbecue", "Barbecue", "🍖", EXT_CON, 1.2f, 0.55f, 1.05f, ANTHRACITE, CHROME),
        FurnitureType("cuisine_ete", "Cuisine d'été", "🍳", EXT_CON, 2.2f, 0.7f, 0.92f, c(0xFF5E5A55), c(0xFFDCD3C3)),
        FurnitureType("carport", "Carport", "🚗", EXT_CON, 3.2f, 5.2f, 2.4f, c(0xFF9A7B5C), ANTHRACITE),
        FurnitureType("pergola", "Pergola", "🏛️", EXT_CON, 4.0f, 3.0f, 2.5f, c(0xFF9A7B5C), c(0xFFB0956F)),
        FurnitureType("portail", "Portail", "🚧", EXT_CON, 3.5f, 0.12f, 1.5f, ANTHRACITE, c(0xFF2E2E2E)),
        FurnitureType("borne_lumineuse", "Borne lumineuse", "🏮", EXT_LUM, 0.15f, 0.15f, 0.65f, ANTHRACITE, c(0xFFFFF1C9)),
        FurnitureType("arroseur", "Arroseur", "💧", EXT_LUM, 0.2f, 0.2f, 0.15f, c(0xFF2F7D4F), WATER),
        FurnitureType("goutte_a_goutte", "Goutte-à-goutte (2 m)", "💧", EXT_LUM, 2.0f, 0.05f, 0.02f, c(0xFF3A2E26), WATER, keywords = "arrosage tuyau"),
        FurnitureType("spot_jardin", "Spot de jardin", "🔦", EXT_LUM, 0.12f, 0.12f, 0.18f, ANTHRACITE, c(0xFFFFF1C9), keywords = "éclairage lumière"),
        FurnitureType("applique_ext", "Applique extérieure", "💡", EXT_LUM, 0.16f, 0.14f, 0.26f, ANTHRACITE, c(0xFFFFF1C9), 1.9f, keywords = "éclairage lumière mur"),
        FurnitureType("robinet_ext", "Robinet extérieur", "🚰", EXT_LUM, 0.1f, 0.12f, 0.15f, CHROME, c(0xFF3A5E7A), 0.6f, keywords = "eau arrosage"),
        FurnitureType("trampoline", "Trampoline", "🤸", EXT_CON, 3.0f, 3.0f, 2.5f, c(0xFF1E1E1E), c(0xFF2F6FB0))
    )

    val categories: List<String> = types.map { it.category }.distinct()

    /** Grandes familles du catalogue et leurs catégories. */
    val families: List<Pair<String, List<String>>> = listOf(
        "🏠 Intérieur" to listOf(SALON, CHAMBRE, CUISINE, REPAS, SDB, BUREAU, ENTREE, ENFANT, ELECTRO, LUMIERE, DECO),
        "🎬 Cinéma et son" to listOf(CINE, ACOU),
        "🌳 Extérieur" to listOf(EXT_MOB, EXT_PLA, EXT_CON, EXT_LUM)
    )

    fun familyOf(category: String): String = families.firstOrNull { category in it.second }?.first ?: families[0].first

    /** Le meuble est-il fait pour l'extérieur ? */
    fun isOutdoor(type: String): Boolean = byId(type).category in families[2].second

    fun byId(id: String): FurnitureType = types.firstOrNull { it.id == id } ?: types[0]

    /** Nom affiché d'un meuble (nom personnalisé ou nom du catalogue). */
    fun labelOf(f: Furniture): String = f.name?.takeIf { it.isNotBlank() } ?: byId(f.type).label

    /** Recherche sans accents ni majuscules. */
    fun norm(s: String): String = java.text.Normalizer.normalize(s.lowercase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")

    fun search(q: String): List<FurnitureType> {
        val n = norm(q.trim())
        if (n.isEmpty()) return types
        val words = n.split(' ').filter { it.isNotBlank() }
        return types.filter { t ->
            val hay = norm(t.label + " " + t.category + " " + t.keywords + " " + t.id.replace('_', ' '))
            words.all { hay.contains(it) }
        }
    }

    /** Position (repère local, hauteur depuis le bas du meuble) de l'ampoule d'un luminaire, sinon null. */
    fun lightOf(f: Furniture): FloatArray? = when (f.type) {
        "lampadaire" -> floatArrayOf(0f, f.h - 0.18f, 0f)
        "lampadaire_arc" -> floatArrayOf(f.w / 2f - 0.2f, f.h - 0.3f, 0f)
        "lampe_table" -> floatArrayOf(0f, f.h * 0.72f, 0f)
        "suspension" -> floatArrayOf(0f, f.h * 0.15f, 0f)
        "borne_lumineuse" -> floatArrayOf(0f, f.h - 0.07f, 0f)
        "spot_jardin" -> floatArrayOf(0f, f.h + 0.3f, 0f)
        "applique_ext" -> floatArrayOf(0f, f.h * 0.5f, f.d / 2f + 0.15f)
        else -> null
    }

    /** Pièce qui brille d'elle-même (étoiles du ciel étoilé). */
    fun glows(f: Furniture, part: Part): Boolean = f.type == "ciel_etoile" && part.color == f.color2

    /** Surface d'image : toile de l'écran ou dalle de la télévision. */
    fun isScreen(f: Furniture, part: Part): Boolean =
        (f.type == "ecran_projection" && part.color == f.color2 && part.sy > 0.1f) || (f.type == "tv" && part.color == f.color && part.sy > 0.1f)

    /** Contour au sol d'une pièce (repère local x, z), pour le plan 2D. */
    fun outline(part: Part): FloatArray {
        if (part.shape == Part.CYL) {
            val n = 20
            val out = FloatArray(n * 2)
            for (i in 0 until n) {
                val a = 2.0 * PI * i / n
                out[i * 2] = part.cx + (cos(a) * part.sx / 2.0).toFloat()
                out[i * 2 + 1] = part.cz + (sin(a) * part.sz / 2.0).toFloat()
            }
            return out
        }
        val r = Math.toRadians(part.ry.toDouble())
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        val hx = part.sx / 2f
        val hz = part.sz / 2f
        val pts = floatArrayOf(-hx, -hz, hx, -hz, hx, hz, -hx, hz)
        val out = FloatArray(8)
        for (i in 0 until 4) {
            val x = pts[i * 2]
            val z = pts[i * 2 + 1]
            out[i * 2] = part.cx + x * c - z * s
            out[i * 2 + 1] = part.cz + x * s + z * c
        }
        return out
    }

    private class PB(val w: Float, val d: Float, val h: Float) {
        val list = ArrayList<Part>()
        val left get() = -w / 2f
        val right get() = w / 2f
        val back get() = -d / 2f
        val front get() = d / 2f

        fun box(x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float, color: Int, alpha: Float = 1f, ry: Float = 0f) {
            val sx = abs(x1 - x0)
            val sy = abs(y1 - y0)
            val sz = abs(z1 - z0)
            if (sx < 1e-4f || sy < 1e-4f || sz < 1e-4f) return
            list.add(Part((x0 + x1) / 2f, (y0 + y1) / 2f, (z0 + z1) / 2f, sx, sy, sz, color, alpha, Part.BOX, ry))
        }

        /** Cylindre vertical (dx, dz = diamètres). */
        fun cyl(cx: Float, cz: Float, dx: Float, dz: Float, y0: Float, y1: Float, color: Int, alpha: Float = 1f) {
            if (dx < 1e-4f || dz < 1e-4f || abs(y1 - y0) < 1e-4f) return
            list.add(Part(cx, (y0 + y1) / 2f, cz, dx, abs(y1 - y0), dz, color, alpha, Part.CYL))
        }

        /** Pavé centré en (cx, cz), tourné de ry degrés. */
        fun rbox(cx: Float, cz: Float, sx: Float, sz: Float, y0: Float, y1: Float, color: Int, ry: Float) {
            list.add(Part(cx, (y0 + y1) / 2f, cz, sx, abs(y1 - y0), sz, color, 1f, Part.BOX, ry))
        }

        fun legs(inset: Float, size: Float, y0: Float, y1: Float, color: Int, round: Boolean = false) {
            val xs = floatArrayOf(left + inset, right - inset)
            val zs = floatArrayOf(back + inset, front - inset)
            for (x in xs) for (z in zs) {
                if (round) cyl(x, z, size, size, y0, y1, color)
                else box(x - size / 2f, x + size / 2f, y0, y1, z - size / 2f, z + size / 2f, color)
            }
        }

        /** Caisson avec façades : n portes côte à côte, ou n tiroirs empilés. */
        fun cabinet(x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float, body: Int, fronts: Int, doors: Int, drawers: Int, handle: Int) {
            box(x0, x1, y0, y1, z0, z1 - 0.018f, body)
            val wdt = x1 - x0
            val hgt = y1 - y0
            if (drawers > 0) {
                val dh = hgt / drawers
                for (i in 0 until drawers) {
                    val yy = y0 + i * dh
                    box(x0 + 0.006f, x1 - 0.006f, yy + 0.005f, yy + dh - 0.005f, z1 - 0.018f, z1, fronts)
                    box(-0.05f + (x0 + x1) / 2f, 0.05f + (x0 + x1) / 2f, yy + dh * 0.62f, yy + dh * 0.62f + 0.015f, z1, z1 + 0.018f, handle)
                }
            } else if (doors > 0) {
                val dw = wdt / doors
                for (i in 0 until doors) {
                    val xx = x0 + i * dw
                    box(xx + 0.004f, xx + dw - 0.004f, y0 + 0.005f, y1 - 0.005f, z1 - 0.018f, z1, fronts)
                    val hx = if (i % 2 == 0) xx + dw - 0.05f else xx + 0.05f
                    val hy = min(y1 - 0.1f, y0 + hgt * 0.55f)
                    box(hx - 0.008f, hx + 0.008f, hy - min(0.08f, hgt * 0.15f), hy + min(0.08f, hgt * 0.15f), z1, z1 + 0.02f, handle)
                }
            }
        }

        fun shelves(x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float, n: Int, color: Int, t: Float = 0.02f) {
            box(x0, x0 + t, y0, y1, z0, z1, color)
            box(x1 - t, x1, y0, y1, z0, z1, color)
            box(x0 + t, x1 - t, y1 - t, y1, z0, z1, color)
            for (i in 0 until n) {
                val yy = y0 + (y1 - y0 - t) * i / n
                box(x0 + t, x1 - t, yy, yy + t, z0, z1, color)
            }
        }

        /** Assise rembourrée (canapé, fauteuil, salon de jardin). */
        fun sofa(x0: Float, x1: Float, z0: Float, z1: Float, c1: Int, c2: Int, armL: Boolean, armR: Boolean, backDepth: Float) {
            val leg = 0.06f
            val seatTop = min(0.44f, h * 0.55f)
            val armW = min(0.2f, (x1 - x0) * 0.15f)
            val armH = min(h, 0.66f)
            box(x0, x1, leg, seatTop - 0.1f, z0, z1, c1)
            box(x0, x1, leg, h, z0, z0 + backDepth, c1)
            if (armL) box(x0, x0 + armW, leg, armH, z0, z1, c1)
            if (armR) box(x1 - armW, x1, leg, armH, z0, z1, c1)
            val ix0 = x0 + if (armL) armW else 0f
            val ix1 = x1 - if (armR) armW else 0f
            val inner = ix1 - ix0
            val n = max(1, (inner / 0.7f).toInt())
            val cw = inner / n
            for (i in 0 until n) {
                val a = ix0 + i * cw
                box(a + 0.01f, a + cw - 0.01f, seatTop - 0.1f, seatTop, z0 + backDepth, z1 - 0.02f, c2)
                box(a + 0.02f, a + cw - 0.02f, seatTop, min(h - 0.04f, seatTop + 0.36f), z0 + backDepth, z0 + backDepth + 0.14f, c2)
            }
            for (x in floatArrayOf(x0 + 0.06f, x1 - 0.06f)) for (z in floatArrayOf(z0 + 0.06f, z1 - 0.06f)) box(x - 0.025f, x + 0.025f, 0f, leg, z - 0.025f, z + 0.025f, DARK)
        }

        fun mattressBed(c1: Int, c2: Int, y: Float, x0: Float, x1: Float, z0: Float, z1: Float, pillows: Int) {
            box(x0, x1, y, y + 0.2f, z0, z1, c1)
            box(x0 + 0.02f, x1 - 0.02f, y + 0.2f, y + 0.4f, z0 + 0.02f, z1 - 0.02f, WHITE)
            val pw = (x1 - x0 - 0.2f) / pillows
            for (i in 0 until pillows) {
                val a = x0 + 0.1f + i * pw
                box(a + 0.03f, a + pw - 0.03f, y + 0.4f, y + 0.52f, z0 + 0.06f, z0 + 0.44f, WHITE)
            }
            box(x0 + 0.01f, x1 - 0.01f, y + 0.36f, y + 0.46f, z0 + 0.55f, z1 + 0.01f, c2)
        }

        fun stairsStraight(x0: Float, x1: Float, z0: Float, z1: Float, y0: Float, y1: Float, c1: Int, c2: Int, up: Int) {
            // up = -1 : monte vers l'arrière (z décroissant) ; +1 : vers l'avant
            val n = max(2, ceil((y1 - y0) / 0.18f).toInt())
            val rise = (y1 - y0) / n
            val run = (z1 - z0) / n
            for (i in 0 until n) {
                val top = y0 + rise * (i + 1)
                val za = if (up < 0) z1 - run * (i + 1) else z0 + run * i
                val zb = za + run
                box(x0, x1, top - 0.04f, top, za, zb, c1)
                box(x0 + 0.01f, x1 - 0.01f, top - rise, top - 0.04f, if (up < 0) zb - 0.02f else za, if (up < 0) zb else za + 0.02f, c2)
            }
        }
    }

    /** Découpe un meuble en pièces 3D (toutes recalculées à partir de ses dimensions). */
    fun parts(f: Furniture): List<Part> {
        val b = PB(f.w, f.d, f.h)
        val w = f.w
        val d = f.d
        val h = f.h
        val c1 = f.color
        val c2 = f.color2
        with(b) {
            when (f.type) {
                // ------------------------------------------------ salon
                "canape", "fauteuil" -> sofa(left, right, back, front, c1, c2, true, true, min(0.22f, d * 0.25f))
                "salon_jardin" -> sofa(left, right, back, front, c1, c2, true, true, min(0.2f, d * 0.25f))
                "canape_angle" -> {
                    val sd = min(0.95f, d * 0.55f)
                    val chaiseW = min(0.95f, w * 0.38f)
                    sofa(left, right, back, back + sd, c1, c2, false, true, 0.22f)
                    box(left, left + chaiseW, 0.06f, 0.34f, back + sd, front, c1)
                    box(left + 0.01f, left + chaiseW - 0.01f, 0.34f, 0.44f, back + sd, front - 0.02f, c2)
                    box(left, left + 0.2f, 0.06f, 0.66f, back + sd, front, c1)
                }
                "pouf" -> cyl(0f, 0f, w, d, 0f, h, c1)
                "table_basse" -> {
                    box(left, right, h - 0.04f, h, back, front, c1)
                    box(left + 0.05f, right - 0.05f, 0.1f, 0.13f, back + 0.05f, front - 0.05f, c1)
                    legs(0.04f, 0.04f, 0f, h - 0.04f, c2)
                }
                "table_basse_ronde" -> {
                    cyl(0f, 0f, w, d, h - 0.04f, h, c1)
                    cyl(0f, 0f, w * 0.5f, d * 0.5f, 0f, 0.02f, c2)
                    cyl(0f, 0f, 0.08f, 0.08f, 0.02f, h - 0.04f, c2)
                }
                "meuble_tv" -> {
                    legs(0.05f, 0.04f, 0f, 0.1f, DARK)
                    cabinet(left, right, 0.1f, h, back, front, c1, c2, if (w > 1.2f) 3 else 2, 0, METAL)
                }
                "tv" -> {
                    val fw = min(0.4f, w * 0.35f)
                    box(-fw / 2f, fw / 2f, 0f, 0.02f, back + 0.02f, front - 0.02f, c2)
                    box(-0.03f, 0.03f, 0.02f, 0.1f, -0.02f, 0.02f, c2)
                    box(left, right, 0.1f, h, -0.03f, 0.03f, c1)
                }
                "tapis" -> {
                    box(left, right, 0f, h, back, front, c2)
                    val m = min(0.08f, min(w, d) * 0.08f)
                    box(left + m, right - m, 0f, h + 0.002f, back + m, front - m, c1)
                }
                "tapis_rond" -> {
                    cyl(0f, 0f, w, d, 0f, h, c2)
                    cyl(0f, 0f, w * 0.9f, d * 0.9f, 0f, h + 0.002f, c1)
                }
                "console" -> {
                    box(left, right, h - 0.03f, h, back, front, c1)
                    box(left + 0.03f, right - 0.03f, 0.12f, 0.14f, back + 0.03f, front - 0.03f, c1)
                    legs(0.02f, 0.03f, 0f, h - 0.03f, c2)
                }
                "cheminee" -> {
                    val hearth = min(0.25f, d * 0.4f)
                    val bodyF = front - hearth
                    box(left + 0.05f, right - 0.05f, 0f, h - 0.06f, back, bodyF, c1)
                    box(left, right, h - 0.06f, h, back, bodyF + 0.05f, c1)
                    box(-w * 0.3f, w * 0.3f, 0.12f, h * 0.65f, bodyF, bodyF + 0.02f, c2)
                    box(-w * 0.35f, w * 0.35f, 0f, 0.06f, bodyF, front, c1)
                }
                "poele" -> {
                    cyl(0f, 0f, w, d, 0.12f, h * 0.85f, c1)
                    cyl(0f, 0f, w * 0.7f, d * 0.7f, 0f, 0.12f, c2)
                    box(-w * 0.25f, w * 0.25f, h * 0.3f, h * 0.65f, front - 0.02f, front, c(0xFF8A3B1E))
                    cyl(0f, -d * 0.15f, 0.15f, 0.15f, h * 0.85f, h, c2)
                }
                // ------------------------------------------------ chambre
                "lit", "lit_simple" -> {
                    legs(0.08f, 0.06f, 0f, 0.1f, DARK)
                    box(left, right, 0f, h, back, back + 0.06f, c1)
                    mattressBed(c1, c2, 0.12f, left, right, back + 0.06f, front, if (w > 1.2f) 2 else 1)
                }
                "lit_superpose" -> {
                    for (x in floatArrayOf(left, right - 0.05f)) for (z in floatArrayOf(back, front - 0.05f)) box(x, x + 0.05f, 0f, h, z, z + 0.05f, c1)
                    mattressBed(c1, c2, 0.15f, left + 0.05f, right - 0.05f, back + 0.05f, front - 0.05f, 1)
                    mattressBed(c1, c2, h - 0.65f, left + 0.05f, right - 0.05f, back + 0.05f, front - 0.05f, 1)
                    box(left + 0.05f, right - 0.05f, h - 0.1f, h - 0.05f, front - 0.05f, front, c1)
                    for (i in 1..4) box(right - 0.35f, right - 0.05f, h * i / 5f, h * i / 5f + 0.03f, front - 0.03f, front, c1)
                }
                "tete_lit" -> {
                    val pad = min(0.03f, d * 0.4f)
                    box(left, right, 0.1f, h, back, front - pad, c1)
                    val n = max(2, (w / 0.4f).toInt())
                    for (i in 0 until n) {
                        val a = left + i * w / n
                        box(a + 0.01f, a + w / n - 0.01f, 0.45f, h - 0.05f, front - pad, front, c1)
                    }
                    box(left, right, 0f, 0.1f, back, front - pad, c2)
                }
                "commode", "chevet", "caisson" -> {
                    val legH = if (f.type == "caisson") 0.02f else 0.08f
                    legs(0.04f, 0.035f, 0f, legH, DARK)
                    cabinet(left, right, legH, h, back, front, c1, c2, 0, if (f.type == "commode") 3 else 2, METAL)
                }
                "armoire" -> {
                    box(left + 0.02f, right - 0.02f, 0f, 0.06f, back + 0.02f, front - 0.04f, DARK)
                    cabinet(left, right, 0.06f, h, back, front, c1, c2, if (w > 1.5f) 3 else if (w > 0.7f) 2 else 1, 0, METAL)
                }
                "dressing" -> {
                    val n = max(2, (w / 0.8f).toInt())
                    for (i in 0..n) box(left + i * (w - 0.02f) / n, left + i * (w - 0.02f) / n + 0.02f, 0f, h, back, front, c1)
                    box(left, right, h - 0.02f, h, back, front, c1)
                    for (i in 0 until n) {
                        val a = left + i * (w - 0.02f) / n + 0.02f
                        val bw = (w - 0.02f) / n - 0.02f
                        if (i % 2 == 0) {
                            cyl(a + bw / 2f, 0f, bw, 0.025f, h - 0.32f, h - 0.3f, METAL)
                            box(a, a + bw, 0.3f, 0.32f, back, front, c2)
                        } else for (k in 0..4) box(a, a + bw, 0.1f + k * (h - 0.2f) / 5f, 0.12f + k * (h - 0.2f) / 5f, back, front, c2)
                    }
                }
                "miroir_pied" -> {
                    box(left, right, 0.05f, h, -0.02f, 0.02f, c1)
                    box(left + 0.04f, right - 0.04f, 0.09f, h - 0.04f, 0.02f, 0.025f, c2)
                    box(left + 0.05f, left + 0.08f, 0f, h * 0.6f, -0.02f, back, c1)
                    box(right - 0.08f, right - 0.05f, 0f, h * 0.6f, -0.02f, back, c1)
                }
                "coiffeuse" -> {
                    val top = min(0.76f, h * 0.6f)
                    box(left, right, top - 0.03f, top, back, front, c1)
                    legs(0.04f, 0.04f, 0f, top - 0.03f, c1)
                    box(left + w * 0.6f, right - 0.04f, top - 0.18f, top - 0.03f, back + 0.04f, front - 0.02f, c1)
                    box(-w * 0.25f, w * 0.25f, top, h, back, back + 0.02f, c2)
                }
                // ------------------------------------------------ cuisine
                "cuisine", "cuisine_ete" -> {
                    box(left + 0.02f, right - 0.02f, 0f, 0.1f, back, front - 0.06f, DARK)
                    cabinet(left, right, 0.1f, h - 0.04f, back, front - 0.02f, c2, c2, max(1, (w / 0.6f).toInt()), 0, METAL)
                    box(left, right, h - 0.04f, h, back, front + 0.01f, c1)
                    if (w > 1.0f) {
                        box(-0.3f, 0.3f, h - 0.004f, h + 0.002f, back + 0.12f, front - 0.1f, METAL)
                        cyl(0f, back + 0.06f, 0.03f, 0.03f, h, h + 0.03f, CHROME)
                    }
                    if (w > 1.8f) box(right - 0.7f, right - 0.1f, h, h + 0.006f, back + 0.08f, front - 0.06f, c(0xFF1A1A1A))
                }
                "meubles_hauts" -> cabinet(left, right, 0f, h, back, front, c1, c2, max(1, (w / 0.6f).toInt()), 0, METAL)
                "ilot" -> {
                    val over = min(0.25f, d * 0.3f)
                    box(left + 0.06f, right - 0.06f, 0f, 0.1f, back + over + 0.04f, front - 0.06f, DARK)
                    cabinet(left + 0.02f, right - 0.02f, 0.1f, h - 0.04f, back + over, front - 0.02f, c2, c2, max(1, (w / 0.6f).toInt()), 0, METAL)
                    box(left, right, h - 0.04f, h, back, front, c1)
                }
                "hotte" -> {
                    box(left, right, 0f, 0.08f, back, front, c1)
                    box(-0.15f, 0.15f, 0.08f, h, back, back + 0.25f, c1)
                }
                "tabouret_bar" -> {
                    cyl(0f, 0f, w, d, h - 0.06f, h, c2)
                    cyl(0f, 0f, 0.05f, 0.05f, 0.03f, h - 0.06f, c1)
                    cyl(0f, 0f, w * 0.9f, d * 0.9f, 0f, 0.03f, c1)
                    cyl(0f, 0f, w * 0.8f, d * 0.8f, 0.28f, 0.3f, c1)
                }
                // ------------------------------------------------ repas
                "table", "table_jardin" -> {
                    box(left, right, h - 0.04f, h, back, front, c1)
                    legs(0.07f, 0.06f, 0f, h - 0.04f, c2)
                }
                "table_ronde" -> {
                    cyl(0f, 0f, w, d, h - 0.04f, h, c1)
                    cyl(0f, 0f, 0.1f, 0.1f, 0.03f, h - 0.04f, c2)
                    cyl(0f, 0f, w * 0.5f, d * 0.5f, 0f, 0.03f, c2)
                }
                "chaise", "chaise_jardin" -> {
                    val seat = min(0.45f, h * 0.5f)
                    legs(0.03f, 0.035f, 0f, seat - 0.03f, c2)
                    box(left, right, seat - 0.03f, seat + 0.02f, back, front, c1)
                    box(left + 0.01f, right - 0.01f, seat + 0.02f, h, back, back + 0.035f, c1)
                }
                "banc", "banc_entree" -> {
                    val seat = if (f.type == "banc_entree") h - 0.05f else h
                    box(left, right, seat - 0.05f, seat, back, front, c1)
                    if (f.type == "banc_entree") box(left + 0.02f, right - 0.02f, seat, h, back + 0.01f, front - 0.01f, c2)
                    box(left + 0.05f, left + 0.09f, 0f, seat - 0.05f, back + 0.03f, front - 0.03f, c2)
                    box(right - 0.09f, right - 0.05f, 0f, seat - 0.05f, back + 0.03f, front - 0.03f, c2)
                    if (f.type == "banc_entree") box(left + 0.09f, right - 0.09f, 0.12f, 0.14f, back + 0.03f, front - 0.03f, c1)
                }
                "buffet" -> {
                    legs(0.05f, 0.04f, 0f, 0.12f, DARK)
                    cabinet(left, right, 0.12f, h, back, front, c1, c2, max(2, (w / 0.45f).toInt()), 0, METAL)
                }
                "vitrine" -> {
                    legs(0.04f, 0.04f, 0f, 0.1f, DARK)
                    box(left, right, 0.1f, h, back, front - 0.02f, c1)
                    box(left + 0.03f, right - 0.03f, 0.13f, h - 0.03f, front - 0.02f, front, c2, 0.45f)
                    for (k in 1..3) box(left + 0.03f, right - 0.03f, 0.1f + k * (h - 0.1f) / 4f, 0.115f + k * (h - 0.1f) / 4f, back + 0.02f, front - 0.03f, c2, 0.6f)
                }
                // ------------------------------------------------ salle de bain
                "baignoire" -> {
                    box(left, right, 0f, h, back, front, c1)
                    box(left + 0.07f, right - 0.07f, h - 0.12f, h + 0.002f, back + 0.07f, front - 0.07f, c2, 0.85f)
                    cyl(right - 0.15f, back + 0.04f, 0.04f, 0.04f, h - 0.02f, h + 0.02f, CHROME)
                }
                "douche_italienne" -> {
                    box(left, right, 0f, 0.02f, back, front, c1)
                    box(left, left + 0.01f, 0.02f, h, back, back + d * 0.75f, c2, 0.35f)
                    cyl(0f, back + 0.16f, 0.25f, 0.25f, h - 0.03f, h, CHROME)
                    cyl(0f, back + 0.02f, 0.025f, 0.025f, 0.9f, h, CHROME)
                    box(-0.02f, 0.02f, h - 0.04f, h - 0.02f, back + 0.02f, back + 0.16f, CHROME)
                }
                "douche" -> {
                    box(left, right, 0f, 0.06f, back, front, c1)
                    box(left, left + 0.01f, 0.06f, h, back, front, c2, 0.35f)
                    box(right - 0.01f, right, 0.06f, h, back, front, c2, 0.35f)
                    box(left, right, 0.06f, h, front - 0.01f, front, c2, 0.3f)
                    cyl(0f, back + 0.13f, 0.2f, 0.2f, h - 0.03f, h, CHROME)
                }
                "lavabo", "double_vasque" -> {
                    cabinet(left, right, 0.15f, h - 0.04f, back, front, c1, c1, if (f.type == "lavabo") 1 else 2, 0, METAL)
                    box(left, right, h - 0.04f, h, back, front, c2)
                    val n = if (f.type == "lavabo") 1 else 2
                    for (i in 0 until n) {
                        val cx = left + w * (i + 0.5f) / n
                        cyl(cx, 0.03f, min(0.4f, w / n - 0.06f), min(0.32f, d - 0.1f), h - 0.12f, h + 0.01f, c2)
                        cyl(cx, back + 0.06f, 0.03f, 0.03f, h, h + 0.025f, CHROME)
                    }
                }
                "wc" -> {
                    box(left, right, 0.38f, h, back, back + 0.18f, c1)
                    cyl(0f, 0.08f, w, d * 0.7f, 0f, 0.4f, c1)
                    cyl(0f, 0.08f, w * 1.02f, d * 0.72f, 0.4f, 0.43f, c1)
                    box(-0.03f, 0.03f, h - 0.01f, h + 0.01f, back + 0.06f, back + 0.12f, c2)
                }
                "seche_serviettes" -> {
                    box(left, left + 0.03f, 0f, h, -0.015f, 0.015f, c1)
                    box(right - 0.03f, right, 0f, h, -0.015f, 0.015f, c1)
                    val n = max(4, (h / 0.07f).toInt())
                    for (i in 0 until n) box(left + 0.03f, right - 0.03f, h * i / n, h * i / n + 0.02f, -0.012f, 0.012f, c1)
                }
                "colonne_sdb" -> cabinet(left, right, 0.05f, h, back, front, c1, c2, 1, 0, METAL)
                // ------------------------------------------------ bureau
                "bureau", "bureau_enfant" -> {
                    box(left, right, h - 0.035f, h, back, front, c1)
                    val bw = min(0.42f, w * 0.35f)
                    cabinet(left, left + bw, 0f, h - 0.035f, back, front - 0.01f, c2, c1, 0, 3, METAL)
                    box(right - 0.03f, right, 0f, h - 0.035f, back, front, c2)
                    box(left + bw, right - 0.03f, h - 0.25f, h - 0.035f, back, back + 0.02f, c2)
                }
                "bureau_angle" -> {
                    val dd = min(0.7f, d * 0.5f)
                    box(left, right, h - 0.035f, h, back, back + dd, c1)
                    box(left, left + min(0.7f, w * 0.45f), h - 0.035f, h, back + dd, front, c1)
                    box(right - 0.03f, right, 0f, h - 0.035f, back, back + dd, c2)
                    box(left, left + 0.6f, 0f, h - 0.035f, front - 0.03f, front, c2)
                    box(left, left + 0.03f, 0f, h - 0.035f, back, front, c2)
                }
                "chaise_bureau" -> {
                    for (i in 0 until 5) {
                        val a = i * 72f
                        val r = w * 0.25f
                        rbox(cos(a * PI.toFloat() / 180f) * r, sin(a * PI.toFloat() / 180f) * r, w * 0.5f, 0.05f, 0.04f, 0.07f, c2, a)
                    }
                    cyl(0f, 0f, 0.06f, 0.06f, 0.07f, 0.42f, c2)
                    box(-w * 0.38f, w * 0.38f, 0.42f, 0.5f, -d * 0.35f, d * 0.4f, c1)
                    box(-w * 0.35f, w * 0.35f, 0.52f, h, -d * 0.4f, -d * 0.33f, c1)
                }
                "etagere" -> shelves(left, right, 0f, h, back, front, 5, c1)
                // ------------------------------------------------ entrée
                "bibliotheque" -> {
                    val t = 0.022f
                    shelves(left, right, 0f, h, back, front, max(2, ((h - 0.08f) / 0.36f).toInt()), c1, t)
                    box(left + t, right - t, 0.06f, h - t, back, back + 0.01f, c2)
                    val shelvesN = max(2, ((h - 0.08f) / 0.36f).toInt())
                    val sh = (h - t) / shelvesN
                    val bookColors = intArrayOf(c(0xFF7A3E3E), c(0xFF35506B), c(0xFFC9A66B), c(0xFF4F6B4A), c(0xFFE0D6C6), c(0xFF8A6A8F))
                    for (i in 0 until shelvesN) {
                        val y0 = i * sh + t
                        var x = left + t + 0.02f + (i % 3) * 0.04f
                        var k = i * 2
                        val end = right - t - 0.12f
                        while (x < end) {
                            val bw = 0.025f + (k % 4) * 0.008f
                            val bh = sh * (0.62f + (k % 3) * 0.1f)
                            box(x, x + bw, y0, y0 + bh, back + 0.04f, front - 0.03f, bookColors[k % bookColors.size])
                            x += bw + 0.003f
                            k++
                            if (k % 9 == 0) x += 0.08f
                        }
                    }
                }
                "porte_manteau" -> {
                    cyl(0f, 0f, w * 0.8f, d * 0.8f, 0f, 0.03f, c2)
                    cyl(0f, 0f, 0.04f, 0.04f, 0.03f, h, c1)
                    for (i in 0 until 4) rbox(0f, 0f, w * 0.7f, 0.025f, h - 0.15f - i * 0.02f, h - 0.13f - i * 0.02f, c1, i * 45f)
                }
                "meuble_chaussures" -> cabinet(left, right, 0.03f, h, back, front, c1, c2, 0, 3, METAL)
                "coffre", "coffre_jouets" -> {
                    box(left, right, 0f, h - 0.04f, back, front, c1)
                    box(left - 0.01f, right + 0.01f, h - 0.04f, h, back - 0.01f, front + 0.01f, c1)
                    box(-0.08f, 0.08f, h - 0.12f, h - 0.08f, front, front + 0.02f, c2)
                }
                "escalier_droit" -> {
                    stairsStraight(left + 0.04f, right, back, front, 0f, h, c1, c2, -1)
                    box(left, left + 0.04f, 0f, h, back, front, c2)
                }
                "escalier_quart" -> {
                    val sw = min(0.95f, w * 0.5f)
                    val land = sw
                    val h1 = h * 0.45f
                    stairsStraight(right - sw, right, back + land, front, 0f, h1, c1, c2, -1)
                    box(right - sw, right, h1 - 0.04f, h1, back, back + land, c1)
                    box(right - sw, right, 0f, h1 - 0.04f, back, back + land, c2)
                    val n = max(2, ceil((h - h1) / 0.18f).toInt())
                    val rise = (h - h1) / n
                    val run = (w - sw) / n
                    for (i in 0 until n) {
                        val top = h1 + rise * (i + 1)
                        val xb = right - sw - run * i
                        box(xb - run, xb, top - 0.04f, top, back, back + land, c1)
                        box(xb - run, xb, 0f, top - 0.04f, back, back + 0.02f, c2)
                    }
                }
                "escalier_suspendu" -> {
                    // marches épaisses en porte-à-faux depuis le mur, sans contremarches, main courante fine côté vide
                    val n = max(2, ceil(h / 0.18f).toInt())
                    val rise = h / n
                    val run = (front - back) / n
                    for (i in 0 until n) {
                        val top = rise * (i + 1)
                        val za = front - run * (i + 1)
                        box(left, right - 0.03f, top - 0.07f, top, za + 0.005f, za + run - 0.005f, c1)
                    }
                    box(left, left + 0.012f, 0f, h, back, front, c2)
                    // main courante : de 0,9 m au départ jusqu'en haut de l'escalier (reste dans son volume)
                    fun rail(u: Float) = 0.9f + (h - 0.92f) * u
                    for (i in 0 until n step 3) {
                        val u = (i + 0.5f) / n
                        val za = front - run * (i + 0.5f)
                        val y0 = rise * (i + 1)
                        if (rail(u) > y0 + 0.1f) box(right - 0.025f, right - 0.01f, y0, rail(u), za - 0.008f, za + 0.008f, c2)
                    }
                    val steps = 24
                    for (k in 0 until steps) {
                        val z0 = front - (front - back) * k / steps; val z1 = front - (front - back) * (k + 1) / steps
                        val y = min(h - 0.02f, rail((k + 0.5f) / steps))
                        box(right - 0.03f, right - 0.005f, y - 0.02f, y + 0.02f, min(z0, z1), max(z0, z1), c2)
                    }
                }
                "escalier_helico" -> {
                    val r = min(w, d) / 2f
                    cyl(0f, 0f, 0.1f, 0.1f, 0f, h, c2)
                    val n = max(10, ceil(h / 0.19f).toInt())
                    for (i in 0 until n) {
                        val a = i * 360f / 14f
                        val rad = a * PI.toFloat() / 180f
                        val top = h * (i + 1) / n
                        rbox(cos(rad) * r * 0.46f, sin(rad) * r * 0.46f, r * 0.88f, 2f * PI.toFloat() * r / 14f * 0.95f, top - 0.04f, top, c1, a)
                    }
                }
                // ------------------------------------------------ enfant
                "lit_bebe" -> {
                    box(left, right, 0.25f, 0.37f, back, front, WHITE)
                    box(left + 0.02f, right - 0.02f, 0.37f, 0.47f, back + 0.02f, front - 0.02f, c2)
                    for (x in floatArrayOf(left, right - 0.04f)) for (z in floatArrayOf(back, front - 0.04f)) box(x, x + 0.04f, 0f, h, z, z + 0.04f, c1)
                    for (z in floatArrayOf(back, front - 0.02f)) {
                        box(left, right, h - 0.04f, h, z, z + 0.02f, c1)
                        val n = (w / 0.08f).toInt()
                        for (i in 1 until n) box(left + i * w / n - 0.01f, left + i * w / n + 0.01f, 0.37f, h - 0.04f, z, z + 0.02f, c1)
                    }
                    for (x in floatArrayOf(left, right - 0.02f)) {
                        val n = (d / 0.08f).toInt()
                        box(x, x + 0.02f, h - 0.04f, h, back, front, c1)
                        for (i in 1 until n) box(x, x + 0.02f, 0.37f, h - 0.04f, back + i * d / n - 0.01f, back + i * d / n + 0.01f, c1)
                    }
                }
                "lit_enfant" -> {
                    legs(0.05f, 0.05f, 0f, 0.12f, c1)
                    box(left, right, 0f, h, back, back + 0.05f, c1)
                    mattressBed(c1, c2, 0.12f, left, right, back + 0.05f, front - 0.05f, 1)
                    box(left, right, 0f, h * 0.75f, front - 0.05f, front, c1)
                    box(left, left + 0.03f, 0.5f, 0.75f, back + 0.3f, front - 0.6f, c1)
                }
                "commode_langer" -> {
                    val top = h - 0.12f
                    cabinet(left, right, 0.05f, top, back, front, c1, c2, 0, 3, METAL)
                    box(left, right, top, h, back, back + 0.02f, c1)
                    box(left, left + 0.02f, top, h, back, front, c1)
                    box(right - 0.02f, right, top, h, back, front, c1)
                    box(left + 0.03f, right - 0.03f, top, top + 0.08f, back + 0.03f, front - 0.03f, c2)
                }
                // ------------------------------------------------ électroménager
                "frigo" -> {
                    val df = front - 0.03f
                    box(left, right, 0f, h, back, df - 0.03f, c1)
                    box(left + 0.005f, right - 0.005f, h * 0.62f + 0.005f, h - 0.005f, df - 0.03f, df, c1)
                    box(left + 0.005f, right - 0.005f, 0.005f, h * 0.62f - 0.005f, df - 0.03f, df, c1)
                    box(right - 0.07f, right - 0.05f, h * 0.66f, h * 0.86f, df, front, c2)
                    box(right - 0.07f, right - 0.05f, h * 0.38f, h * 0.58f, df, front, c2)
                }
                "frigo_americain" -> {
                    val df = front - 0.03f
                    box(left, right, 0f, h, back, df - 0.04f, c1)
                    box(left + 0.005f, -0.004f, 0.02f, h - 0.005f, df - 0.04f, df, c1)
                    box(0.004f, right - 0.005f, 0.02f, h - 0.005f, df - 0.04f, df, c1)
                    box(-0.05f, -0.03f, h * 0.35f, h * 0.8f, df, front, c2)
                    box(0.03f, 0.05f, h * 0.35f, h * 0.8f, df, front, c2)
                    box(left + 0.08f, left + 0.3f, h * 0.55f, h * 0.75f, df, df + 0.005f, c(0xFF2A2A2A))
                }
                "lave_linge", "seche_linge" -> {
                    val front = this.front - 0.025f
                    box(left, right, 0f, h, back, front, c1)
                    box(left + 0.02f, right - 0.02f, h - 0.12f, h - 0.02f, front, front + 0.005f, c(0xFFE2E2E0))
                    val dw = w * 0.62f
                    box(-dw / 2f, dw / 2f, h * 0.15f, h * 0.15f + dw, front, front + 0.02f, c2)
                    box(-dw * 0.36f, dw * 0.36f, h * 0.15f + dw * 0.14f, h * 0.15f + dw * 0.86f, front + 0.02f, front + 0.025f, if (f.type == "lave_linge") GLASS else c(0xFF555555))
                }
                "lave_vaisselle" -> {
                    box(left, right, 0f, h, back, front, c1)
                    box(left + 0.02f, right - 0.02f, h - 0.1f, h - 0.02f, front, front + 0.006f, c2)
                    box(-0.2f, 0.2f, h - 0.16f, h - 0.13f, front, front + 0.02f, c2)
                }
                "four_colonne" -> {
                    cabinet(left, right, 0.1f, h, back, front, c1, c1, 0, 0, METAL)
                    box(left + 0.02f, right - 0.02f, 0.85f, 1.45f, front, front + 0.01f, c2)
                    box(left + 0.02f, right - 0.02f, 1.5f, 1.9f, front, front + 0.01f, c2)
                    box(left + 0.02f, right - 0.02f, 0.12f, 0.8f, front, front + 0.01f, c1)
                }
                "micro_ondes" -> {
                    box(left, right, 0f, h, back, front, c1)
                    box(left + 0.03f, right - 0.14f, 0.04f, h - 0.04f, front, front + 0.005f, c2)
                }
                // ------------------------------------------------ éclairage
                "lampadaire" -> {
                    cyl(0f, 0f, 0.3f, 0.3f, 0f, 0.03f, c1)
                    cyl(0f, 0f, 0.03f, 0.03f, 0.03f, h - 0.3f, c1)
                    cyl(0f, 0f, w * 0.95f, d * 0.95f, h - 0.32f, h, c2)
                }
                "lampadaire_arc" -> {
                    box(left, left + 0.35f, 0f, 0.05f, -0.17f, 0.17f, c(0xFFEDEDED))
                    cyl(left + 0.17f, 0f, 0.04f, 0.04f, 0.05f, h, c1)
                    box(left + 0.17f, right - 0.2f, h - 0.03f, h, -0.02f, 0.02f, c1)
                    cyl(right - 0.2f, 0f, 0.4f, 0.4f, h - 0.35f, h - 0.15f, c2)
                }
                "lampe_table" -> {
                    cyl(0f, 0f, w * 0.6f, d * 0.6f, 0f, h * 0.45f, c1)
                    cyl(0f, 0f, w, d, h * 0.45f, h, c2)
                }
                "suspension" -> {
                    val shadeH = min(0.35f, h * 0.6f)
                    cyl(0f, 0f, 0.012f, 0.012f, shadeH, h, DARK)
                    cyl(0f, 0f, w, d, 0f, shadeH, c2)
                    cyl(0f, 0f, 0.1f, 0.1f, h - 0.02f, h, c1)
                }
                // ------------------------------------------------ déco
                "plante", "grande_plante" -> {
                    val pr = min(0.2f, w * 0.36f)
                    cyl(0f, 0f, pr * 2f, pr * 2f, 0f, min(0.4f, h * 0.25f), c1)
                    val y0 = min(0.4f, h * 0.25f)
                    cyl(0f, 0f, w, d, y0, h * 0.62f, c2)
                    cyl(-w * 0.08f, d * 0.05f, w * 0.75f, d * 0.75f, h * 0.58f, h * 0.84f, GREEN2)
                    cyl(w * 0.05f, -d * 0.05f, w * 0.45f, d * 0.45f, h * 0.8f, h, c2)
                }
                "cactus" -> {
                    cyl(0f, 0f, w, d, 0f, 0.22f, c1)
                    cyl(0f, 0f, w * 0.45f, d * 0.45f, 0.22f, h, c2)
                    cyl(w * 0.22f, 0f, w * 0.22f, d * 0.22f, h * 0.45f, h * 0.75f, c2)
                    cyl(-w * 0.2f, 0f, w * 0.2f, d * 0.2f, h * 0.55f, h * 0.8f, c2)
                }
                "miroir_mural" -> {
                    box(left, right, 0f, h, back, front, c1)
                    box(left + 0.04f, right - 0.04f, 0.04f, h - 0.04f, front, front + 0.003f, c2)
                }
                // ------------------------------------------------ extérieur
                "bain_soleil" -> {
                    val seat = min(0.3f, h * 0.45f)
                    box(left, right, seat - 0.05f, seat, back + d * 0.3f, front, c1)
                    box(left + 0.03f, right - 0.03f, seat, seat + 0.06f, back + d * 0.3f, front - 0.03f, c2)
                    box(left, right, seat, h, back, back + 0.06f, c1)
                    box(left + 0.03f, right - 0.03f, seat + 0.06f, h - 0.03f, back + 0.06f, back + 0.12f, c2)
                    legs(0.05f, 0.05f, 0f, seat - 0.05f, c1)
                }
                "parasol" -> {
                    box(-0.25f, 0.25f, 0f, 0.08f, -0.25f, 0.25f, ANTHRACITE)
                    cyl(0f, 0f, 0.045f, 0.045f, 0.08f, h, c2)
                    cyl(0f, 0f, w, d, h - 0.35f, h - 0.25f, c1)
                    cyl(0f, 0f, w * 0.6f, d * 0.6f, h - 0.25f, h - 0.12f, c1)
                    cyl(0f, 0f, w * 0.25f, d * 0.25f, h - 0.12f, h, c1)
                }
                "jardiniere" -> {
                    val bh = h * 0.65f
                    box(left, right, 0f, bh, back, front, c1)
                    box(left + 0.04f, right - 0.04f, bh, h, back + 0.04f, front - 0.04f, c2)
                }
                "arbre", "arbre_fruitier", "arbuste" -> {
                    val trunkH = if (f.type == "arbuste") h * 0.15f else h * 0.38f
                    cyl(0f, 0f, min(w * 0.3f, max(0.08f, w * 0.06f)), min(d * 0.3f, max(0.08f, d * 0.06f)), 0f, min(h, trunkH + 0.2f), c1)
                    cyl(0f, 0f, w * 0.85f, d * 0.85f, trunkH, trunkH + (h - trunkH) * 0.45f, c2)
                    cyl(-w * 0.04f, d * 0.03f, w * 0.92f, d * 0.92f, trunkH + (h - trunkH) * 0.25f, trunkH + (h - trunkH) * 0.72f, GREEN2)
                    cyl(w * 0.03f, -d * 0.03f, w * 0.6f, d * 0.6f, trunkH + (h - trunkH) * 0.65f, h, c2)
                    if (f.type == "arbre_fruitier") for (i in 0 until 6) {
                        val a = i * 60f * PI.toFloat() / 180f
                        cyl(cos(a) * w * 0.42f, sin(a) * d * 0.42f, 0.09f, 0.09f, trunkH + (h - trunkH) * 0.4f, trunkH + (h - trunkH) * 0.4f + 0.09f, c(0xFFC0392B))
                    }
                }
                "haie_bloc" -> {
                    box(left, right, 0f, h, back, front, c2)
                    box(left + 0.03f, right - 0.03f, h * 0.3f, h + 0.03f, back + 0.04f, front - 0.04f, GREEN2)
                }
                "spa" -> {
                    box(left, right, 0f, h, back, front, c1)
                    box(left + 0.1f, right - 0.1f, h - 0.1f, h + 0.002f, back + 0.1f, front - 0.1f, c2, 0.85f)
                }
                "abri_jardin", "sauna" -> {
                    val o = min(0.15f, w * 0.06f)
                    box(left + o, right - o, 0f, h - 0.15f, back + o, front - o - 0.05f, c1)
                    box(left, right, h - 0.15f, h, back, front, c2)
                    box(-min(0.45f, w * 0.2f), min(0.45f, w * 0.2f), 0f, min(1.9f, h - 0.2f), front - o - 0.05f, front - o - 0.03f, c(0xFF7A5E45))
                    if (w > 1.6f) box(left + o + 0.15f, left + o + 0.6f, (h - 0.15f) * 0.5f, (h - 0.15f) * 0.75f, front - o - 0.05f, front - o - 0.03f, GLASS, 0.7f)
                }
                "barbecue" -> {
                    val side = min(0.3f, w * 0.25f)
                    val bx1 = right - side
                    val top = min(0.75f, h * 0.7f)
                    box(left, bx1, top, h - 0.1f, back, front, c1)
                    box(left + 0.03f, bx1 - 0.03f, h - 0.1f, h, back + 0.03f, front - 0.03f, c1)
                    for (x in floatArrayOf(left + 0.02f, bx1 - 0.06f)) for (z in floatArrayOf(back + 0.02f, front - 0.06f)) box(x, x + 0.04f, 0f, top, z, z + 0.04f, c1)
                    box(bx1, right, top, top + 0.03f, back + 0.05f, front - 0.05f, c2)
                }
                "carport", "pergola" -> {
                    val o = 0.15f
                    val top = h - 0.12f
                    for (x in floatArrayOf(left + o, right - o - 0.12f)) for (z in floatArrayOf(back + o, front - o - 0.12f)) box(x, x + 0.12f, 0f, top, z, z + 0.12f, c1)
                    box(left + o, right - o, top - 0.18f, top, back + o, back + o + 0.08f, c1)
                    box(left + o, right - o, top - 0.18f, top, front - o - 0.08f, front - o, c1)
                    if (f.type == "carport") box(left, right, top, h, back, front, c2)
                    else {
                        val n = max(4, (w / 0.3f).toInt())
                        for (i in 0..n) {
                            val x = left + i * (w - 0.05f) / n
                            box(x, x + 0.05f, top, h, back, front, c2)
                        }
                    }
                }
                "portail" -> {
                    val pw = min(0.15f, w * 0.08f)
                    val pz = min(0.06f, d / 2f)
                    box(left + pw, -0.01f, 0.05f, h * 0.92f, -0.03f, 0.03f, c1)
                    box(0.01f, right - pw, 0.05f, h * 0.92f, -0.03f, 0.03f, c1)
                    box(left, left + pw, 0f, h, -pz, pz, c2)
                    box(right - pw, right, 0f, h, -pz, pz, c2)
                }
                "borne_lumineuse" -> {
                    cyl(0f, 0f, w, d, 0f, h - 0.12f, c1)
                    cyl(0f, 0f, w * 0.9f, d * 0.9f, h - 0.12f, h - 0.03f, c2, 0.9f)
                    cyl(0f, 0f, w, d, h - 0.03f, h, c1)
                }
                "goutte_a_goutte" -> {
                    box(left, right, 0f, h, -d / 4f, d / 4f, c1)
                    val n = max(2, (w / 0.3f).toInt())
                    for (i in 0..n) cyl(left + i * w / n, 0f, 0.02f, 0.02f, 0f, h * 1.4f, c2)
                }
                "spot_jardin" -> {
                    cyl(0f, 0f, 0.03f, 0.03f, 0f, h * 0.5f, c1)
                    cyl(0f, 0f, w, d, h * 0.5f, h - 0.02f, c1)
                    cyl(0f, 0f, w * 0.8f, d * 0.8f, h - 0.02f, h, c2)
                }
                "applique_ext" -> {
                    box(left, right, 0f, h, back, back + 0.03f, c1)
                    box(left + 0.02f, right - 0.02f, 0.04f, h - 0.04f, back + 0.03f, front, c2, 0.9f)
                    box(left, right, h - 0.03f, h, back, front, c1)
                }
                "robinet_ext" -> {
                    box(left + 0.02f, right - 0.02f, 0f, h * 0.5f, back, back + 0.02f, c2)
                    cyl(0f, back + 0.06f, 0.04f, 0.04f, h * 0.3f, h * 0.5f, c1)
                    box(-0.015f, 0.015f, h * 0.5f, h, back + 0.04f, back + 0.08f, c1)
                    box(-0.04f, 0.04f, h - 0.02f, h, back + 0.03f, back + 0.09f, c(0xFFC0392B))
                }
                "arroseur" -> {
                    cyl(0f, 0f, w, d, 0f, h * 0.6f, c1)
                    box(-w * 0.6f, w * 0.6f, h * 0.6f, h, -0.01f, 0.01f, c1)
                }
                "trampoline" -> {
                    val mat = min(0.9f, h * 0.4f)
                    cyl(0f, 0f, w, d, mat - 0.08f, mat, c1)
                    cyl(0f, 0f, w * 0.88f, d * 0.88f, mat, mat + 0.005f, c2)
                    for (i in 0 until 6) {
                        val a = i * 60f * PI.toFloat() / 180f
                        cyl(cos(a) * w * 0.46f, sin(a) * d * 0.46f, 0.04f, 0.04f, 0f, h, c1)
                    }
                }
                // ------------------------------------------------ home cinéma
                "ecran_projection" -> {
                    val fr = min(0.08f, min(w, h) * 0.06f)
                    box(left, right, 0f, h, back, front - 0.004f, c1)
                    box(left + fr, right - fr, fr, h - fr, front - 0.006f, front, c2)
                }
                "videoprojecteur" -> {
                    val body = min(0.15f, h)
                    box(left, right, 0f, body, back, front - 0.02f, c1)
                    box(left + w * 0.15f, left + w * 0.45f, body * 0.2f, body * 0.8f, front - 0.02f, front, c2)
                    box(left + 0.02f, right - 0.02f, body * 0.35f, body * 0.45f, back - 0.002f, back, DARK)
                    if (h > body + 0.01f) {
                        box(-0.08f, 0.08f, body, body + 0.01f, -0.08f, 0.08f, METAL)
                        cyl(0f, 0f, 0.035f, 0.035f, body, h - 0.01f, METAL)
                        cyl(0f, 0f, 0.12f, 0.12f, h - 0.01f, h, METAL)
                    }
                }
                "enceinte_colonne" -> {
                    box(left - 0.02f, right + 0.02f, 0f, 0.025f, back - 0.02f, front + 0.02f, DARK)
                    box(left, right, 0.03f, h, back, front - 0.012f, c1)
                    box(left + 0.01f, right - 0.01f, 0.05f, h - 0.02f, front - 0.012f, front, c2)
                    val dr = min(w * 0.65f, 0.15f)
                    for (yy in floatArrayOf(h * 0.42f, h * 0.62f)) box(-dr / 2f, dr / 2f, yy - dr / 2f, yy + dr / 2f, front, front + 0.006f, c(0xFF333333))
                    box(-0.025f, 0.025f, h * 0.8f - 0.025f, h * 0.8f + 0.025f, front, front + 0.006f, c(0xFF555555))
                }
                "enceinte_biblio" -> {
                    val spk = min(0.34f, h * 0.36f)
                    val top = h - spk
                    box(left, right, 0f, 0.02f, back, front, DARK)
                    box(-0.03f, 0.03f, 0.02f, top - 0.012f, -0.03f, 0.03f, DARK)
                    box(left + 0.02f, right - 0.02f, top - 0.012f, top, back + 0.02f, front - 0.02f, DARK)
                    box(left + 0.01f, right - 0.01f, top, h, back + 0.01f, front - 0.022f, c1)
                    box(left + 0.02f, right - 0.02f, top + 0.01f, h - 0.01f, front - 0.022f, front - 0.012f, c2)
                    box(-0.055f, 0.055f, top + spk * 0.2f, top + spk * 0.2f + 0.11f, front - 0.012f, front - 0.006f, c(0xFF333333))
                }
                "enceinte_centrale" -> {
                    box(left, right, 0f, h, back, front - 0.012f, c1)
                    box(left + 0.01f, right - 0.01f, 0.01f, h - 0.01f, front - 0.012f, front, c2)
                    val dr = min(h * 0.6f, 0.12f)
                    for (xx in floatArrayOf(-w * 0.3f, w * 0.3f)) box(xx - dr / 2f, xx + dr / 2f, h / 2f - dr / 2f, h / 2f + dr / 2f, front, front + 0.005f, c(0xFF333333))
                    box(-0.025f, 0.025f, h / 2f - 0.025f, h / 2f + 0.025f, front, front + 0.005f, c(0xFF555555))
                }
                "enceinte_murale" -> {
                    box(left, right, 0f, h, back, front - 0.01f, c1)
                    box(left + 0.008f, right - 0.008f, 0.008f, h - 0.008f, front - 0.01f, front, c2)
                    box(-0.012f, 0.012f, h * 0.3f, h * 0.7f, back - 0.02f, back, DARK)
                }
                "enceinte_plafond" -> {
                    cyl(0f, 0f, w, d, h * 0.8f, h, c1)
                    cyl(0f, 0f, w * 0.88f, d * 0.88f, 0f, h * 0.8f, c2)
                }
                "caisson_basses" -> {
                    box(left, right, 0.03f, h, back, front - 0.01f, c1)
                    val dr = min(w, h) * 0.72f
                    box(-dr / 2f, dr / 2f, 0.03f + (h - 0.03f) / 2f - dr / 2f, 0.03f + (h - 0.03f) / 2f + dr / 2f, front - 0.01f, front, c2)
                    for (x in floatArrayOf(left + 0.05f, right - 0.05f)) for (z in floatArrayOf(back + 0.05f, front - 0.05f)) cyl(x, z, 0.04f, 0.04f, 0f, 0.03f, METAL)
                }
                "fauteuil_cinema" -> {
                    val armW = min(0.13f, w * 0.16f)
                    val seat = 0.48f
                    box(left + armW, right - armW, 0.08f, seat - 0.12f, back + 0.1f, front - 0.04f, c1)
                    box(left + armW + 0.01f, right - armW - 0.01f, seat - 0.12f, seat, back + 0.2f, front - 0.04f, c1)
                    box(left + armW, right - armW, 0.08f, h, back, back + 0.2f, c1)
                    box(left + armW + 0.03f, right - armW - 0.03f, h - 0.3f, h - 0.04f, back + 0.2f, back + 0.3f, c1)
                    box(left + armW + 0.02f, right - armW - 0.02f, 0.1f, seat - 0.15f, front - 0.04f, front, c2)
                    for (x0 in floatArrayOf(left, right - armW)) {
                        box(x0, x0 + armW, 0.04f, 0.66f, back, front - 0.08f, c2)
                        cyl(x0 + armW / 2f, front - 0.2f, armW * 0.6f, armW * 0.6f, 0.62f, 0.665f, c(0xFF111111))
                    }
                    box(left, right, 0f, 0.04f, back + 0.04f, front - 0.1f, DARK)
                }
                "estrade" -> {
                    box(left, right, 0f, h - 0.01f, back, front, c1)
                    box(left, right, h - 0.01f, h, back, front, c1)
                    box(left, right, h - 0.025f, h - 0.012f, front - 0.004f, front + 0.002f, c(0xFFFFE3A0))
                }
                "ciel_etoile" -> {
                    box(left, right, 0.004f, h, back, front, c1)
                    val rnd = java.util.Random((w * 1000).toLong() * 31 + (d * 1000).toLong())
                    val n = (w * d * 14f).toInt().coerceIn(20, 240)
                    for (i in 0 until n) {
                        val x = left + 0.03f + rnd.nextFloat() * (w - 0.06f)
                        val z = back + 0.03f + rnd.nextFloat() * (d - 0.06f)
                        val sz = 0.006f + rnd.nextFloat() * rnd.nextFloat() * 0.014f
                        box(x - sz / 2f, x + sz / 2f, 0f, 0.004f, z - sz / 2f, z + sz / 2f, c2)
                    }
                }
                // ------------------------------------------------ acoustique
                "panneau_acoustique" -> {
                    box(left, right, 0f, h, back, front - 0.006f, c2)
                    box(left + 0.008f, right - 0.008f, 0.008f, h - 0.008f, front - 0.006f, front, c1)
                }
                "tableau_acoustique" -> {
                    box(left, right, 0f, h, back, front - 0.004f, c2)
                    val m = 0.015f
                    box(left + m, right - m, h * 0.42f, h - m, front - 0.004f, front, c1)
                    box(left + m, right - m, m, h * 0.42f, front - 0.004f, front, mixColor(c1, c(0xFF2E3A3A), 0.35f))
                    box(left + w * 0.6f, left + w * 0.75f, h * 0.55f, h * 0.55f + w * 0.15f, front, front + 0.002f, mixColor(c2, c(0xFFFFFFFF), 0.4f))
                }
                "panneau_tasseaux" -> {
                    box(left, right, 0f, h, back, back + 0.012f, c2)
                    val pitch = 0.055f
                    var x = left + 0.014f
                    while (x + 0.027f <= right + 1e-4f) {
                        box(x, x + 0.027f, 0f, h, back + 0.012f, front, c1)
                        x += pitch
                    }
                }
                "piege_basses" -> {
                    box(left, right, 0f, h - 0.02f, back, front, c1)
                    box(left, right, h - 0.02f, h, back, front, c2)
                    box(left, right, 0f, 0.03f, back, front, c2)
                }
                "diffuseur" -> {
                    box(left, right, 0f, h, back, back + 0.02f, c2)
                    val n = 7
                    val cw = w / n
                    val ch = h / n
                    val rnd = java.util.Random(11)
                    for (i in 0 until n) for (j in 0 until n) {
                        val depth = 0.02f + (rnd.nextInt(6)) * (d - 0.04f) / 5f
                        box(left + i * cw + 0.002f, left + (i + 1) * cw - 0.002f, j * ch + 0.002f, (j + 1) * ch - 0.002f, back + 0.02f, back + 0.02f + depth, if ((i + j) % 2 == 0) c1 else mixColor(c1, c2, 0.3f))
                    }
                }
                "nuage_acoustique" -> {
                    val t = min(0.05f, h)
                    box(left, right, 0f, t, back, front, c1)
                    if (h > t + 0.01f) for (x in floatArrayOf(left + 0.1f, right - 0.1f)) for (z in floatArrayOf(back + 0.1f, front - 0.1f)) cyl(x, z, 0.006f, 0.006f, t, h, c2)
                }
                "rideau" -> {
                    val n = max(4, (w / 0.11f).toInt())
                    val fw = w / n
                    for (i in 0 until n) {
                        val x0 = left + i * fw
                        if (i % 2 == 0) box(x0, x0 + fw * 1.05f, 0.01f, h - 0.04f, back + 0.02f, front, c1)
                        else box(x0, x0 + fw * 1.05f, 0.01f, h - 0.04f, back + 0.04f, front - d * 0.45f, c2)
                    }
                    box(left - 0.02f, right + 0.02f, h - 0.03f, h, back, back + 0.025f, METAL)
                }
                else -> box(left, right, 0f, h, back, front, c1)
            }
        }
        val tex = f.texture
        return if (tex == null) b.list else b.list.map { if (it.color == f.color) it.copy(tex = tex, texScale = f.texScale) else it }
    }

    private fun mixColor(a: Int, b: Int, t: Float): Int {
        fun ch(v: Int, s: Int) = (v shr s) and 0xFF
        fun m(s: Int) = (ch(a, s) + (ch(b, s) - ch(a, s)) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (m(16) shl 16) or (m(8) shl 8) or m(0)
    }

    // Palettes proposées
    val wallColors = intArrayOf(
        c(0xFFF2EEE8), c(0xFFFAFAFA), c(0xFFD8CFC4), c(0xFFB7C4B0), c(0xFFC98B6B), c(0xFF2E3A4F),
        c(0xFF3F5A4A), c(0xFFD6A85C), c(0xFFE5C7C0), c(0xFF4A4A4A), c(0xFFBFD3E0), c(0xFFE3D5BF)
    )
    val floorColors = intArrayOf(
        c(0xFFC9A27E), c(0xFFA87B51), c(0xFF6E4B32), c(0xFFA3A19E), c(0xFFE8E6E1), c(0xFFD9D4CC),
        c(0xFF8E8173), c(0xFFB5654A)
    )
    val furnitureColors = intArrayOf(
        c(0xFFF4F2EE), c(0xFFD7B48C), c(0xFFB98A5E), c(0xFF6E4B32), c(0xFF2E2B28), c(0xFF8C9AA3),
        c(0xFFA9B5BC), c(0xFF35506B), c(0xFF4F6B4A), c(0xFF9CAF88), c(0xFFC98B6B), c(0xFF7A3E3E),
        c(0xFFE0C9A6), c(0xFFD8CBB5), c(0xFF9A9A9A), c(0xFFE5C7C0)
    )
}
