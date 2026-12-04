package com.ambroise.plan3d.scenarios.t18

import com.ambroise.plan3d.model.*

var fails = 0
fun check(name: String, ok: Boolean) { println((if (ok) "ok   " else "FAIL ") + name); if (!ok) fails++ }

/** Compréhension du texte du générateur : programme enrichi, générateur, IA, lecteur hors ligne. */
fun main() {
    programme()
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
