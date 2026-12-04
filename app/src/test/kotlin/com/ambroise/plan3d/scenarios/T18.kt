package com.ambroise.plan3d.scenarios.t18

import com.ambroise.plan3d.model.*

var fails = 0
fun check(name: String, ok: Boolean) { println((if (ok) "ok   " else "FAIL ") + name); if (!ok) fails++ }

/** Compréhension du texte du générateur : programme enrichi, générateur, IA, lecteur hors ligne. */
fun main() {
    programme()
    generateur()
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
