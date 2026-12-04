package com.ambroise.plan3d.scenarios.t18

import com.ambroise.plan3d.model.*

var fails = 0
fun check(name: String, ok: Boolean) { println((if (ok) "ok   " else "FAIL ") + name); if (!ok) fails++ }

/** Compréhension du texte du générateur : programme enrichi, générateur, IA, lecteur hors ligne. */
fun main() {
    programme()
    generateur()
    llm()
    corpus()
    revue()
    finitions()
}

fun programme() {
    val p = HouseProgram(); check("défaut : 0 bureau", p.offices == 0 && !p.office)
    p.office = true; check("office=true → 1 bureau", p.offices == 1)
    p.offices = 2; val c = p.copy(); c.wishes.add("x"); check("copie indépendante", c.offices == 2 && p.wishes.isEmpty())
    val q = HouseProgram(levels = 1, suiteLevel = 0, offices = 9, roof = "dome").normalize()
    check("normalise", q.suiteLevel == -1 && q.offices == 4 && q.roof == "")
    check("résumé bureaux", HouseProgram(offices = 2).summary().any { it.second.contains("2 bureaux") })
    val w = HouseProgram(roof = "monopente", slope = true, garageAttached = false, garage = true).normalize()
    check("souhaits : toit, pente, garage séparé (${w.wishes})", w.wishes.size == 3)
    w.normalize(); check("normalize idempotent", w.wishes.size == 3)
    check("résumé : pas encore possible", w.summary().any { it.first.contains("Pas encore possible") })
}

fun rooms(v: HouseVariant) = (0 until v.project.levels.size).flatMap { li -> v.project.roomNamesOf(li).values }

fun generateur() {
    val a = HouseGen.generate(HouseProgram(bedrooms = 3, offices = 2, pantry = true, entryHall = true))
    println("   pièces : " + (if (a.isNotEmpty()) rooms(a[0]) else emptyList()))
    check("2 bureaux", a.isNotEmpty() && a.all { v -> rooms(v).count { it.startsWith("Bureau") } == 2 })
    check("cellier", a.isNotEmpty() && a.all { v -> rooms(v).any { it == "Cellier" } })
    val a0 = HouseGen.generate(HouseProgram(bedrooms = 3, offices = 2, pantry = true))
    fun entry(v: HouseVariant) = v.rooms.first { it.kind == "entree" }
    check("vraie entrée : plus grande (${a.firstOrNull()?.let { entry(it).area }} contre ${a0.firstOrNull()?.let { entry(it).area }} m²) avec placard",
        a.isNotEmpty() && a0.isNotEmpty() && entry(a.first { it.id == a0[0].id }).area > entry(a0[0]).area + 1f &&
            a[0].project.furnitureOf(0).any { it.type == "armoire" && entry(a[0]).inside(it.center, 0.05f) })
    val b = HouseGen.generate(HouseProgram(levels = 2, bedrooms = 3, suite = true, suiteLevel = 0, kidsLevel = 1, kidsBathroom = true).normalize())
    check("suite au RDC en tête (${b.firstOrNull()?.id})", b.isNotEmpty() && b[0].project.roomNamesOf(0).values.any { it.startsWith("Suite") })
    check("salle d'eau à l'étage des enfants", b.isNotEmpty() && b[0].rooms.any { it.level == 1 && it.kind == "sdb" })
    val b2 = HouseGen.generate(HouseProgram(levels = 2, bedrooms = 3, suite = true, suiteLevel = 1).normalize())
    check("suite à l'étage en tête (${b2.firstOrNull()?.id})", b2.isNotEmpty() && b2[0].rooms.any { it.level == 1 && it.kind == "suite" })
    val c = HouseGen.generate(HouseProgram(bedrooms = 2, stove = true, sauna = true, budget = "econome", terraceMaterial = "pierre", facadeText = "bardage bois brûlé"))
    check("poêle dans le séjour", c.isNotEmpty() && c[0].project.furnitureOf(0).any { it.type == "poele" })
    check("sauna au jardin", c.isNotEmpty() && c[0].project.furnitureOf(0).any { it.type == "sauna" })
    check("économe : compacte en tête (${c.firstOrNull()?.title})", c.isNotEmpty() && c[0].title.startsWith("Compacte"))
    check("terrasse en pierre", c.isNotEmpty() && c[0].project.zones.any { it.type == "terrasse" && it.material != "bois" })
    check("façade bois brûlé", c.isNotEmpty() && c[0].project.facadeTexture == "b:bois" && c[0].project.facadeColor == 0xFF2B2622.toInt())
    val e = HouseGen.generate(HouseProgram(bedrooms = 2, pool = true, poolInfinity = true))
    check("piscine à débordement dans les notes", e.isNotEmpty() && e[0].notes.any { it.contains("débordement") })
    val d = HouseGen.generate(HouseProgram(area = 60f, bedrooms = 2, offices = 4).normalize())
    check("programme chargé : au moins une variante", d.isNotEmpty())
    val f = HouseGen.generate(HouseProgram(levels = 2, bedrooms = 4, offices = 2, pantry = true, entryHall = true, kidsBathroom = true, suiteLevel = 0, kidsLevel = 1).normalize())
    check("à étage chargé : 3 variantes", f.size == 3)
}

fun res(n: String) = Thread.currentThread().contextClassLoader.getResource("prompts/$n")!!.readText()

fun llm() {
    val r1 = HouseLLM.parseResponse(res("llm_ok_1.json"), HouseProgram())
    check("IA texte 1 : 140 m², 2 bureaux, suite RDC, enfants étage, débordement, terrasse bois, sud",
        r1 != null && r1.program.area == 140f && r1.program.offices == 2 && r1.program.suiteLevel == 0 && r1.program.kidsLevel == 1 && r1.program.kidsBathroom &&
            r1.program.poolInfinity && r1.program.terraceMaterial == "bois" && r1.program.garden == "sud" && r1.program.levels == 2)
    check("IA texte 1 : déduction affichée (${r1?.understood})", r1 != null && r1.understood.any { it.contains("2 bureaux") && it.contains("télétravaillez") })
    check("IA texte 1 : pente en souhait", r1 != null && r1.wishes.any { it.contains("pente") } && r1.program.wishes.any { it.contains("pente") })
    val r2 = HouseLLM.parseResponse(res("llm_ok_2.json"), HouseProgram())
    check("IA texte 2 : îlot, cellier, hall, garage double, façade, forme en L en souhait",
        r2 != null && r2.program.island && r2.program.pantry && r2.program.entryHall && r2.program.doubleGarage && r2.program.facadeText.contains("bois") && r2.wishes.any { it.contains("L") })
    val r3 = HouseLLM.parseResponse(res("llm_ok_3.json"), HouseProgram())
    check("IA texte 3 : 2 chambres, poêle, sauna, économe, monopente en souhait",
        r3 != null && r3.program.bedrooms == 2 && r3.program.stove && r3.program.sauna && r3.program.budget == "econome" && r3.wishes.any { it.contains("monopente", true) })
    val rb = HouseLLM.parseResponse(res("llm_bad_bounds.json"), HouseProgram())
    check("IA : bornes", rb != null && rb.program.bedrooms == 8 && rb.program.area == 30f && rb.program.garden == "sud" && rb.program.stairType == "droit" &&
        rb.program.offices == 4 && rb.program.poolW == 25f)
    check("IA : bloc ```json``` accepté", HouseLLM.parseResponse(res("llm_fenced.json"), HouseProgram())?.program?.garage == true)
    check("IA : réponse illisible → null", HouseLLM.parseResponse(res("llm_garbage.txt"), HouseProgram()) == null)
    check("IA : réponse vide → null", HouseLLM.parseResponse("", HouseProgram()) == null)
    check("IA : type faux ignoré", HouseLLM.parseResponse("""{"bedrooms":"beaucoup","pool":true}""", HouseProgram())?.program?.let { it.bedrooms == 3 && it.pool } == true)
    val base = HouseProgram(levels = 2); val r4 = HouseLLM.parseResponse("""{"pool":true}""", base)
    check("IA : champs absents conservés", r4 != null && r4.program.levels == 2 && r4.program.pool && base.pool == false)
    val req = HouseLLM.buildRequest("maison 3 chambres", HouseProgram())
    check("IA : requête JSON contrainte", req.getJSONObject("generationConfig").getString("responseMimeType") == "application/json" &&
        req.getJSONObject("generationConfig").getJSONObject("responseSchema").getJSONObject("properties").has("offices"))
    check("IA : le texte est envoyé", req.toString().contains("maison 3 chambres"))
    check("IA : pas de clé dans la requête", !req.toString().contains("key="))
    check("IA : adresse sans clé", HouseLLM.endpoint().endsWith(":generateContent") && !HouseLLM.endpoint().contains("key"))
    val g = HouseGen.generate(r1!!.program)
    check("IA texte 1 → 3 plans", g.size == 3)
}

/** Valeur d'un champ du programme, par son nom JSON. */
fun field(p: HouseProgram, k: String): Any? = when (k) {
    "area" -> p.area.toDouble(); "levels" -> p.levels; "bedrooms" -> p.bedrooms; "suite" -> p.suite; "suiteLevel" -> p.suiteLevel; "kidsLevel" -> p.kidsLevel
    "kidsBathroom" -> p.kidsBathroom; "wc" -> p.wc; "openKitchen" -> p.openKitchen; "island" -> p.island; "pantry" -> p.pantry; "offices" -> p.offices
    "laundry" -> p.laundry; "entryHall" -> p.entryHall; "garage" -> p.garage; "doubleGarage" -> p.doubleGarage; "cinema" -> p.cinema; "cinemaSeats" -> p.cinemaSeats
    "stove" -> p.stove; "slope" -> p.slope; "garden" -> p.garden; "terrace" -> p.terrace; "terraceMaterial" -> p.terraceMaterial; "pool" -> p.pool
    "poolW" -> p.poolW.toDouble(); "poolD" -> p.poolD.toDouble(); "poolInfinity" -> p.poolInfinity; "sauna" -> p.sauna; "vegetable" -> p.vegetable; "shed" -> p.shed
    "roof" -> p.roof; "budget" -> p.budget; "facadeText" -> p.facadeText; "playroom" -> p.playroom
    else -> "?champ $k"
}

fun same(k: String, got: Any?, want: Any?): Boolean = when {
    k == "facadeText" -> got is String && want is String && got.isNotEmpty() && HouseGen.facadeOf(got) == HouseGen.facadeOf(want)
    want is Number && got is Number -> Math.abs(want.toDouble() - got.toDouble()) < 0.01
    else -> got == want
}

fun corpus() {
    val lines = res("corpus.jsonl").lines().filter { it.isNotBlank() }
    var ok = 0; var total = 0; var refFails = 0; var libreOk = 0; var libreTotal = 0
    val missed = HashMap<String, Int>()
    for (l in lines) {
        val o = org.json.JSONObject(l)
        val text = o.getString("text"); val exp = o.getJSONObject("expect"); val ref = o.optBoolean("ref")
        val p = HousePrompt.parse(text).first
        val bad = ArrayList<String>()
        for (k in exp.keys()) {
            total++
            val want = exp.get(k)
            if (same(k, field(p, k), want)) ok++ else { missed[k] = (missed[k] ?: 0) + 1; bad.add("$k=${field(p, k)} (attendu $want)") }
        }
        if (ref && bad.isNotEmpty()) refFails++
        if (o.optBoolean("libre")) { libreTotal += exp.length(); libreOk += exp.length() - bad.size }
        if (bad.isNotEmpty() && (ref || bad.size >= 2 || o.optBoolean("libre"))) println("   ✗ « ${text.take(90)} » : ${bad.joinToString()}")
    }
    println("   corpus : $ok / $total champs (${ok * 100 / maxOf(1, total)} %) sur ${lines.size} textes ; les plus ratés : " +
        missed.entries.sortedByDescending { it.value }.take(10).joinToString { "${it.key} ${it.value}" })
    check("corpus : ≥ 95 % des champs attendus", ok * 100 >= total * 95)
    check("3 textes de référence : 100 % des champs couverts par les règles", refFails == 0)
    println("   phrases libres écrites à la main : $libreOk / $libreTotal champs")
    check("phrases libres : ≥ 90 % des champs", libreOk * 100 >= libreTotal * 90)
}

/** Faux positifs et cas relevés à la relecture. */
fun revue() {
    check("« garage pour deux voitures » ne change pas les chambres", HousePrompt.parse("Villa plain-pied, garage pour deux voitures, piscine").first.bedrooms == 3)
    check("« pour 4 personnes » → 2 chambres", HousePrompt.parse("chalet pour 4 personnes").first.bedrooms == 2)
    check("« sa salle d'eau » de la suite n'est pas celle des enfants", !HousePrompt.parse("suite parentale avec sa salle d'eau et son dressing").first.kidsBathroom)
    val first = HousePrompt.parse("maison avec patio, toit plat").first
    check("envies notées", first.wishes.size == 2)
    val again = HousePrompt.parse("maison 3 chambres", first).first
    check("relecture : « Patio » effacé du texte disparaît, le toit plat (resté dans la fiche) reste (${again.wishes})",
        again.wishes.none { it.contains("Patio") } && again.wishes.size == 1 && again.roof == "plat")
    val mono = HousePrompt.parse("toit monopente", first).first
    check("changer de toit : une seule envie de toit (${mono.wishes})", mono.wishes.count { it.startsWith("Toit") } == 1)
    check("IA : les envies viennent de la réponse seule", HouseLLM.parseResponse("""{"bedrooms":3,"wishes":[]}""", first)?.wishes?.none { it.contains("Patio") } == true)
    check("HTTP 400 clé invalide → clé refusée", HouseLLM.failure(400, """{"error":{"status":"INVALID_ARGUMENT","details":[{"reason":"API_KEY_INVALID"}]}}""") == "clé refusée")
    check("HTTP 400 autre → requête refusée", HouseLLM.failure(400, """{"error":{"status":"INVALID_ARGUMENT","message":"schema"}}""").startsWith("requête refusée"))
    check("HTTP 403 → clé refusée", HouseLLM.failure(403, "") == "clé refusée")
    check("HTTP 429 → quota", HouseLLM.failure(429, "").startsWith("quota"))
    val gc = HouseLLM.buildRequest("x", HouseProgram()).getJSONObject("generationConfig")
    check("IA : réflexion coupée pour répondre vite", gc.optJSONObject("thinkingConfig")?.optInt("thinkingBudget", -1) == 0)
}

/** Défauts mineurs relevés à la relecture, corrigés avant la livraison. */
fun finitions() {
    fun r(t: String) = HousePrompt.parse(t).first
    check("« home cinéma pas cher » ne touche pas au budget maison", r("maison 3 chambres avec un home cinéma pas cher").budget == "")
    check("« toit en pente » n'est pas un terrain en pente", !r("maison avec un toit en pente et double pente").slope)
    check("« terrain en pente » reste compris", r("maison sur un terrain en pente").slope)
    check("« la cuisine ouverte est » n'est pas une orientation", r("la cuisine ouverte est indispensable, séjour plein sud").garden == "sud")
    check("« quartier au calme » n'ajoute pas d'envie", r("maison dans un quartier au calme").wishes.isEmpty())
    check("« bureau au calme » reste une envie", r("un bureau au calme loin du salon").wishes.isNotEmpty())
    check("« en l'état » n'est pas une maison en L", r("maison à rénover en l'état").wishes.none { it.contains("en L") })
    check("« en L » compris", r("maison en L autour d'un patio").wishes.any { it.contains("en L") })
    val pp = r("maison de plain-pied, suite parentale au rez-de-chaussée")
    check("plain-pied + suite au RDC : reste de plain-pied", pp.levels == 1)
    check("« façade sud vitrée » n'est pas un matériau", r("façade sud vitrée, 3 chambres").facadeText == "")
    check("« façade en pierre » compris", HouseGen.facadeOf(r("façade en pierre").facadeText) != null)
    val many = HouseLLM.parseResponse("{\"wishes\":[" + (1..30).joinToString(",") { "\"envie $it\"" } + "]}", HouseProgram())
    check("IA : envies plafonnées à 12", many != null && many.wishes.size <= 12)
    val req = HouseLLM.buildRequest("x", HouseProgram()).getJSONObject("systemInstruction").toString()
    check("IA : exemples corrigés dans la consigne", req.contains("télétravaille") && req.contains("chalet") && req.contains("\\\"offices\\\":2") )
}
