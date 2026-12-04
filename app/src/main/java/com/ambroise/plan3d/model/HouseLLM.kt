package com.ambroise.plan3d.model

import org.json.JSONArray
import org.json.JSONObject

/** Ce que l'IA a compris : le programme, les lignes à afficher (avec la déduction) et les envies pas encore réalisables. */
class LlmResult(val program: HouseProgram, val understood: List<String>, val wishes: List<String>)

/**
 * Lecture d'une description libre par une IA (Gemini) : construction de la requête (réponse JSON imposée par un schéma)
 * et validation de la réponse. Kotlin pur : l'envoi HTTP est fait par `inspi/GeminiClient`.
 */
object HouseLLM {

    /** Seul endroit à changer pour suivre le modèle gratuit le plus récent. */
    const val MODEL = "gemini-2.5-flash"

    /** Adresse de l'API ; la clé part dans l'en-tête `x-goog-api-key`, jamais dans l'adresse. */
    fun endpoint(): String = "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent"

    // ------------------------------------------------------------------ champs du programme

    /** Un champ : nom JSON, type du schéma, description pour l'IA, lecture (valeur JSON → programme, false si refusée) et écriture. */
    private class Field(val name: String, val type: String, val doc: String, val enum: List<String>? = null,
                        val read: (HouseProgram) -> Any, val write: (HouseProgram, Any) -> Boolean)

    private fun int(name: String, doc: String, lo: Int, hi: Int, get: (HouseProgram) -> Int, set: (HouseProgram, Int) -> Unit) =
        Field(name, "integer", doc, null, get) { p, v -> (v as? Number)?.let { set(p, it.toInt().coerceIn(lo, hi)); true } ?: false }

    private fun num(name: String, doc: String, lo: Float, hi: Float, get: (HouseProgram) -> Float, set: (HouseProgram, Float) -> Unit) =
        Field(name, "number", doc, null, get) { p, v -> (v as? Number)?.let { set(p, it.toFloat().coerceIn(lo, hi)); true } ?: false }

    private fun bool(name: String, doc: String, get: (HouseProgram) -> Boolean, set: (HouseProgram, Boolean) -> Unit) =
        Field(name, "boolean", doc, null, get) { p, v -> (v as? Boolean)?.let { set(p, it); true } ?: false }

    private fun choice(name: String, doc: String, values: List<String>, get: (HouseProgram) -> String, set: (HouseProgram, String) -> Unit) =
        Field(name, "string", doc, values, get) { p, v -> (v as? String)?.takeIf { it in values }?.let { set(p, it); true } ?: false }

    private fun text(name: String, doc: String, get: (HouseProgram) -> String, set: (HouseProgram, String) -> Unit) =
        Field(name, "string", doc, null, get) { p, v -> (v as? String)?.let { set(p, it.trim().take(80)); true } ?: false }

    private val fields: List<Field> = listOf(
        Field("area", "number", "Surface habitable visée en m² (0 = selon les pièces)", null, { it.area }) { p, v ->
            (v as? Number)?.toFloat()?.let { p.area = if (it <= 0f) 0f else it.coerceIn(30f, 600f); true } ?: false },
        int("levels", "1 = plain-pied, 2 = avec étage", 1, 2, { it.levels }) { p, v -> p.levels = v },
        int("bedrooms", "Nombre total de chambres, suite comprise", 0, 8, { it.bedrooms }) { p, v -> p.bedrooms = v },
        bool("suite", "Suite parentale (chambre + salle d'eau + dressing)", { it.suite }) { p, v -> p.suite = v },
        int("suiteLevel", "Niveau de la suite : -1 indifférent, 0 rez-de-chaussée, 1 étage", -1, 1, { it.suiteLevel }) { p, v -> p.suiteLevel = v },
        int("kidsLevel", "Niveau des autres chambres : -1 indifférent, 0 rez-de-chaussée, 1 étage", -1, 1, { it.kidsLevel }) { p, v -> p.kidsLevel = v },
        int("bathrooms", "Salles de bain en plus de celle de la suite", 0, 4, { it.bathrooms }) { p, v -> p.bathrooms = v },
        bool("kidsBathroom", "Salle d'eau réservée aux chambres d'enfants", { it.kidsBathroom }) { p, v -> p.kidsBathroom = v },
        int("wc", "Nombre de WC séparés", 0, 3, { it.wc }) { p, v -> p.wc = v },
        bool("openKitchen", "Cuisine ouverte sur le séjour", { it.openKitchen }) { p, v -> p.openKitchen = v },
        bool("island", "Îlot central", { it.island }) { p, v -> p.island = v },
        bool("pantry", "Cellier attenant à la cuisine", { it.pantry }) { p, v -> p.pantry = v },
        int("offices", "Nombre de bureaux (télétravail à deux = 2)", 0, 4, { it.offices }) { p, v -> p.offices = v },
        bool("laundry", "Buanderie", { it.laundry }) { p, v -> p.laundry = v },
        bool("entryHall", "Vraie entrée avec rangements", { it.entryHall }) { p, v -> p.entryHall = v },
        bool("garage", "Garage", { it.garage }) { p, v -> p.garage = v },
        bool("doubleGarage", "Garage double (2 voitures)", { it.doubleGarage }) { p, v -> p.doubleGarage = v },
        bool("garageAttached", "Garage accolé à la maison (false = séparé)", { it.garageAttached }) { p, v -> p.garageAttached = v },
        bool("playroom", "Salle de jeux ou de sport", { it.playroom }) { p, v -> p.playroom = v },
        bool("cinema", "Home cinéma", { it.cinema }) { p, v -> p.cinema = v },
        bool("cinemaInLiving", "Home cinéma dans le séjour plutôt que dans une pièce dédiée", { it.cinemaInLiving }) { p, v -> p.cinemaInLiving = v },
        int("cinemaSeats", "Places du home cinéma", 1, 14, { it.cinemaSeats }) { p, v -> p.cinemaSeats = v },
        int("cinemaScreen", "Diagonale d'écran en pouces (0 = automatique)", 0, 200, { it.cinemaScreen }) { p, v -> p.cinemaScreen = if (v in 1..54) 55 else v },
        bool("stove", "Poêle à bois dans le séjour", { it.stove }) { p, v -> p.stove = v },
        num("plotW", "Largeur du terrain en m (0 = inconnue)", 0f, 200f, { it.plotW }) { p, v -> p.plotW = v },
        num("plotD", "Profondeur du terrain en m (0 = inconnue)", 0f, 300f, { it.plotD }) { p, v -> p.plotD = v },
        bool("slope", "Terrain en pente", { it.slope }) { p, v -> p.slope = v },
        choice("garden", "Orientation du séjour et du jardin", HousePrompt.orientations, { it.garden }) { p, v -> p.garden = v },
        bool("terrace", "Terrasse", { it.terrace }) { p, v -> p.terrace = v },
        choice("terraceMaterial", "Matériau de la terrasse", listOf("", "bois", "pierre", "carrelage"), { it.terraceMaterial }) { p, v -> p.terraceMaterial = v },
        bool("pool", "Piscine", { it.pool }) { p, v -> p.pool = v },
        num("poolW", "Longueur de la piscine en m", 2f, 25f, { it.poolW }) { p, v -> p.poolW = v },
        num("poolD", "Largeur de la piscine en m", 2f, 12f, { it.poolD }) { p, v -> p.poolD = v },
        bool("poolInfinity", "Piscine à débordement", { it.poolInfinity }) { p, v -> p.poolInfinity = v },
        bool("sauna", "Sauna extérieur", { it.sauna }) { p, v -> p.sauna = v },
        bool("lawn", "Pelouse", { it.lawn }) { p, v -> p.lawn = v },
        bool("vegetable", "Potager", { it.vegetable }) { p, v -> p.vegetable = v },
        bool("shed", "Abri de jardin", { it.shed }) { p, v -> p.shed = v },
        bool("carport", "Carport", { it.carport }) { p, v -> p.carport = v },
        choice("fence", "Clôture du terrain", listOf("", "haie", "cloture"), { it.fence }) { p, v -> p.fence = v },
        choice("style", "Style d'intérieur le plus proche", listOf("") + StylePresets.all.map { it.id }, { it.style }) { p, v -> p.style = v },
        choice("roof", "Toit", HouseProgram.roofs, { it.roof }) { p, v -> p.roof = v },
        text("facadeText", "Façade décrite en quelques mots (ex. « bardage bois brûlé », « enduit blanc »)", { it.facadeText }) { p, v -> p.facadeText = v },
        choice("budget", "Budget : econome (« pas trop cher »), confort, luxe", HouseProgram.budgets, { it.budget }) { p, v -> p.budget = v },
        choice("stairType", "Type d'escalier", HousePrompt.stairTypes.map { it.first }, { it.stairType }) { p, v -> p.stairType = v },
        choice("stairPlace", "Emplacement de l'escalier", HousePrompt.stairPlaces.map { it.first }, { it.stairPlace }) { p, v -> p.stairPlace = v }
    )

    // ------------------------------------------------------------------ requête

    private val instructions: String get() = """
        Tu es architecte. On te donne la description libre d'une maison, en français, et la fiche actuelle.
        Remplis la fiche en JSON selon le schéma. Règles :
        - Ne renvoie que les champs que le texte détermine ou permet de déduire raisonnablement ; n'invente rien.
        - Déduis ce qui n'est pas dit : « pour N personnes » → chambres (un couple partage une chambre : 4 personnes → 2 chambres,
          5 → 3) ; « on télétravaille tous les deux » → 2 bureaux ; « chambres à l'étage » → avec étage ; « chalet » → bois ;
          « pas trop cher » → budget econome ; « famille » sans précision → 3 chambres.
        - Pour chaque élément compris, ajoute dans "understood" un libellé court commençant par un emoji (ex. « 💻 2 bureaux »)
          et, si c'est une déduction, la raison en quelques mots (ex. « vous télétravaillez tous les deux »).
        - Toute envie qui ne rentre dans aucun champ (forme en L, patio, baies vitrées, pièces loin du salon, vue depuis l'entrée,
          ambiance…) va dans "wishes", formulée en français en une phrase courte. Ne la perds jamais.
        - Ne recopie pas la fiche actuelle : renvoie seulement ce que le texte dit ou permet de déduire.

        Exemples corrigés (description → réponse attendue) :
    """.trimIndent() + "\n" + examples.joinToString("\n") { (d, r) -> "« $d »\n→ $r" }

    /** Exemples corrigés donnés à l'IA : les textes de référence d'Ambroise et la réponse attendue. */
    private val examples = listOf(
        "Une maison familiale lumineuse de 140m² sur un terrain en pente douce orienté sud. On télétravaille tous les deux donc il faut deux vrais bureaux au calme, " +
            "loin du salon. Une grande pièce de vie ouverte qui donne sur une terrasse bois avec piscine à débordement. Suite parentale au rez-de-chaussée et deux " +
            "chambres d'enfants à l'étage avec leur propre salle d'eau." to
            """{"area":140,"slope":true,"garden":"sud","offices":2,"openKitchen":true,"terrace":true,"terraceMaterial":"bois","pool":true,"poolInfinity":true,""" +
            """"levels":2,"bedrooms":3,"suite":true,"suiteLevel":0,"kidsLevel":1,"kidsBathroom":true,"understood":[{"label":"💻 2 bureaux","reason":"vous télétravaillez tous les deux"},""" +
            """{"label":"🛏️ 3 chambres dont une suite au rez-de-chaussée","reason":"suite + deux chambres d'enfants"}],"wishes":["Bureaux au calme, loin du salon","Maison lumineuse"]}""",
        "Je veux une villa moderne style californien en L pour protéger le patio du vent. Bardage bois brûlé et grandes baies vitrées. Quand on entre, on ne doit pas " +
            "voir directement le salon, il faut un vrai hall avec rangements. Cuisine avec îlot central et cellier caché derrière. Garage double intégré." to
            """{"style":"minimaliste","facadeText":"bardage bois brûlé","entryHall":true,"openKitchen":true,"island":true,"pantry":true,"garage":true,"doubleGarage":true,""" +
            """"garageAttached":true,"understood":[{"label":"🚪 Entrée avec rangements","reason":"le salon ne doit pas se voir en entrant"}],""" +
            """"wishes":["Maison en L autour d'un patio abrité du vent","Grandes baies vitrées","Salon invisible depuis l'entrée"]}""",
        "Un petit chalet cosy en bois pour 4 personnes, style montagne moderne, toit monopente, poêle à bois au centre, pas trop cher à construire, avec un sauna extérieur." to
            """{"bedrooms":2,"suite":false,"facadeText":"bardage bois","terraceMaterial":"bois","roof":"monopente","stove":true,"budget":"econome","sauna":true,""" +
            """"understood":[{"label":"🛏️ 2 chambres","reason":"pour 4 personnes"},{"label":"💶 Budget maîtrisé","reason":"« pas trop cher » : maison compacte"}],"wishes":["Ambiance montagne moderne"]}"""
    )

    fun buildRequest(text: String, base: HouseProgram): JSONObject {
        val props = JSONObject()
        for (f in fields) props.put(f.name, JSONObject().put("type", f.type).put("description", f.doc).apply { f.enum?.let { put("enum", JSONArray(it)) } })
        props.put("understood", JSONObject().put("type", "array").put("items", JSONObject().put("type", "object")
            .put("properties", JSONObject().put("label", JSONObject().put("type", "string")).put("reason", JSONObject().put("type", "string")))
            .put("required", JSONArray(listOf("label")))))
        props.put("wishes", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")))
        val schema = JSONObject().put("type", "object").put("properties", props).put("required", JSONArray(listOf("understood", "wishes")))
        val current = JSONObject()
        for (f in fields) current.put(f.name, f.read(base))
        val user = "Fiche actuelle : $current\n\nDescription :\n$text"
        return JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", instructions))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", user)))))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("responseSchema", schema).put("temperature", 0.2)
                // pas de « réflexion » : réponse en quelques secondes au lieu de plusieurs dizaines
                .put("thinkingConfig", JSONObject().put("thinkingBudget", 0)))
    }

    // ------------------------------------------------------------------ réponse

    /** Raison lisible d'un échec HTTP de Gemini ([body] = corps de l'erreur, peut être vide). */
    fun failure(code: Int, body: String): String = when {
        code == 429 -> "quota atteint, réessaie plus tard"
        code == 401 || code == 403 -> "clé refusée"
        code == 400 && (body.contains("API_KEY_INVALID") || body.contains("API key not valid")) -> "clé refusée"
        code == 400 -> "requête refusée par le service"
        code >= 500 -> "service indisponible ($code)"
        else -> "erreur du service ($code)"
    }

    /** Le JSON du programme, qu'on reçoive la réponse HTTP complète de Gemini ou le JSON seul (éventuellement entre ```json```). */
    private fun payload(raw: String): JSONObject? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        val obj = try { JSONObject(t) } catch (e: Exception) { null }
        val inner = obj?.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)?.optString("text")
        if (inner != null) return payload(inner)
        if (obj != null) return obj
        val s = t.indexOf('{'); val e = t.lastIndexOf('}')
        if (s < 0 || e <= s) return null
        return try { JSONObject(t.substring(s, e + 1)) } catch (ex: Exception) { null }
    }

    /** Applique la réponse au programme de départ (copié) ; null si rien d'exploitable. */
    fun parseResponse(raw: String, base: HouseProgram): LlmResult? {
        val o = payload(raw) ?: return null
        val p = base.copy()
        var applied = 0
        for (f in fields) if (o.has(f.name) && !o.isNull(f.name)) { if (f.write(p, o.get(f.name))) applied++ }
        val understood = ArrayList<String>()
        o.optJSONArray("understood")?.let { a ->
            for (i in 0 until a.length()) {
                val it = a.optJSONObject(i) ?: continue
                val label = it.optString("label").trim().take(80)
                if (label.isEmpty()) continue
                val reason = it.optString("reason").trim().take(80)
                understood.add(if (reason.isEmpty()) label else "$label — $reason")
            }
        }
        val wishes = ArrayList<String>()
        o.optJSONArray("wishes")?.let { a -> for (i in 0 until minOf(a.length(), 12)) a.optString(i).trim().take(120).takeIf { it.isNotEmpty() }?.let { wishes.add(it) } }
        if (applied == 0 && understood.isEmpty() && wishes.isEmpty()) return null
        p.wishes.clear()
        if (p.doubleGarage) p.garage = true
        if (p.suite && p.bedrooms == 0) p.suite = false
        for (w in wishes) if (w !in p.wishes) p.wishes.add(w)
        p.normalize()
        return LlmResult(p, understood, p.wishes.toList())
    }
}
