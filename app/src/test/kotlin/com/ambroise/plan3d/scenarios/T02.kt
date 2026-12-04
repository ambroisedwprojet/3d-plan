package com.ambroise.plan3d.scenarios.t02

import com.ambroise.plan3d.editor.EditorState
import com.ambroise.plan3d.model.*
import kotlin.math.abs

fun ok(name: String, c: Boolean) { println((if (c) "OK   " else "FAIL ") + name); if (!c) fails++ }
var fails = 0
fun main() {
    val p = Project("t", "t"); val s = EditorState(p)
    s.addRect(Vec2(0f, 0f), Vec2(4f, 3f))
    val pr = s.addFixture("prise", Vec2(1f, 0.3f))
    ok("prise collée au mur du haut (y=${pr.y}, rot=${pr.rotation})", abs(pr.y - 0.06f) < 0.005f && abs(Geo.normDeg(pr.rotation)) < 0.5f)
    val front = pr.localToPlan(0f, 0.1f)
    ok("prise tournée vers la pièce (${front.y})", front.y > pr.y)
    val rad = s.addFixture("radiateur", Vec2(3.8f, 1.5f))
    val rf = rad.localToPlan(0f, 0.1f)
    ok("radiateur sur le mur de droite, tourné vers l'intérieur (x=${rad.x}, avant x=${rf.x})", abs(rad.x - 3.94f) < 0.005f && rf.x < rad.x)
    ok("rien n'est caché au départ", s.hiddenFixtures().isEmpty())
    val sofa = s.addFurniture("canape", Vec2(1f, 0.6f))
    ok("le canapé cache la prise (${s.hiddenFixtures().keys})", s.hiddenFixtures()[pr.id]?.id == sofa.id)
    sofa.x = 2.8f
    ok("canapé déplacé : prise libre", s.hiddenFixtures()[pr.id] == null)
    val pl = s.addFixture("plafonnier", Vec2(2f, 1.5f))
    ok("plafonnier au plafond (z=${pl.z})", abs(pl.z - (2.5f - 0.04f)) < 1e-3f && pl.mount == Mount.CEILING)
    ok("hit élément", s.hitFixture(Vec2(1f, 0.08f), 0.1f)?.id == pr.id)
    ok("gomme sur prise", s.eraseAt(Vec2(1f, 0.08f), 0.1f) && p.fixture(pr.id) == null)
    for (t in FixtureCatalog.types) {
        val f = Fixture(1, t.id, 0f, 0f, t.z, t.w, t.h, t.d, 0f, t.mount)
        ok("${t.label} : ${FixtureCatalog.parts(f).size} pièces", FixtureCatalog.parts(f).isNotEmpty())
    }
    println(if (fails == 0) "\nTOUS LES TESTS PASSENT" else "\n$fails ÉCHEC(S)")
}
