package com.ambroise.plan3d.scenarios.t01

import com.ambroise.plan3d.editor.EditorState
import com.ambroise.plan3d.model.*
import kotlin.math.abs

fun check(name: String, ok: Boolean) { println((if (ok) "OK   " else "FAIL ") + name); if (!ok) fails++ }
var fails = 0

fun main() {
    // Rectangle → 1 pièce de 12 m²
    val p = Project("t", "test")
    val s = EditorState(p)
    s.addRect(Vec2(0f, 0f), Vec2(4f, 3f))
    p.revision++
    var rooms = p.rooms()
    check("rectangle = 1 pièce", rooms.size == 1)
    check("aire 12 m² (${rooms.firstOrNull()?.area})", abs((rooms.firstOrNull()?.area ?: 0f) - 12f) < 0.01f)
    check("4 murs", p.walls.size == 4)

    // Cloison en T : coupe la pièce en deux
    s.addWall(Vec2(2f, 0f), Vec2(2f, 3f))
    p.revision++
    rooms = p.rooms()
    check("cloison → 2 pièces (${rooms.size})", rooms.size == 2)
    check("aires 6+6 (${rooms.map { it.area }})", rooms.all { abs(it.area - 6f) < 0.01f })
    check("murs scindés (7 murs = ${p.walls.size})", p.walls.size == 7)

    // Ouverture sur un mur puis scission
    val p2 = Project("t2", "t2"); val s2 = EditorState(p2)
    s2.addWall(Vec2(0f, 0f), Vec2(6f, 0f))
    val o = s2.addOpening(OpeningType.WINDOW, Vec2(4.5f, 0f), 0.2f)
    check("fenêtre posée", o != null)
    s2.addWall(Vec2(3f, 0f), Vec2(3f, 3f))
    val ow = p2.wall(o!!.wallId)!!
    val span = s2.openingSpan(o)!!
    check("fenêtre réattribuée au bon morceau, centre ≈ 4.5 (${(span.first.x + span.second.x) / 2})", abs((span.first.x + span.second.x) / 2 - 4.5f) < 0.01f && ow.a.x >= 2.99f)

    // Polygone en L
    val p3 = Project("t3", "t3"); val s3 = EditorState(p3)
    s3.addPolygon(listOf(Vec2(0f,0f), Vec2(4f,0f), Vec2(4f,2f), Vec2(2f,2f), Vec2(2f,4f), Vec2(0f,4f)))
    p3.revision++
    val r3 = p3.rooms()
    check("pièce en L détectée, aire 12 (${r3.map{it.area}})", r3.size == 1 && abs(r3[0].area - 12f) < 0.01f)
    val tri = Geo.triangulate(r3[0].points)
    var triArea = 0f
    for (i in tri.indices step 3) triArea += abs(Geo.polygonArea(listOf(r3[0].points[tri[i]], r3[0].points[tri[i+1]], r3[0].points[tri[i+2]])))
    check("triangulation en L couvre 12 m² (${tri.size/3} triangles, $triArea)", abs(triArea - 12f) < 0.01f)

    // Aimantation
    val sn = s.snapPoint(Vec2(4.05f, 3.04f), 0.15f)
    check("aimantation au coin", sn.kind == 1 && sn.p.dist(Vec2(4f, 3f)) < 1e-4f)
    val se = s.snapEnd(Vec2(10f, 10f), Vec2(13f, 10.2f), 0.1f)
    check("aimantation d'angle horizontal (${se.p})", abs(se.p.y - 10f) < 1e-4f)

    // Meuble collé au mur : dos contre le mur du haut (y=0), face vers +y
    val f = s.addFurniture("canape", Vec2(1f, 0.6f))
    check("canapé collé au mur du haut (y=${f.y}, rot=${f.rotation})", abs(f.y - (0.06f + f.d / 2f + 0.005f)) < 0.01f && abs(Geo.normDeg(f.rotation)) < 0.5f)
    val back = f.localToPlan(0f, -f.d / 2f)
    check("dos du canapé contre le mur (${back.y})", abs(back.y - 0.065f) < 0.01f)
    // Meuble près du mur de gauche (x=0)
    val f2 = s.addFurniture("armoire", Vec2(0.5f, 1.5f))
    val back2 = f2.localToPlan(0f, -f2.d / 2f)
    check("armoire dos au mur gauche (dos x=${back2.x}, rot=${f2.rotation})", abs(back2.x - 0.065f) < 0.01f)
    check("hit meuble", s.hitFurniture(f2.center)?.id == f2.id)

    // Pièces des meubles
    for (t in FurnitureCatalog.types) {
        val ff = Furniture(1, t.id, 0f, 0f, 0f, t.w, t.d, t.h, t.color, t.color2)
        val parts = FurnitureCatalog.parts(ff)
        val inside = parts.all { pt ->
            val ol = FurnitureCatalog.outline(pt)
            var ok = pt.cy - pt.sy/2 >= -0.001f && pt.cy + pt.sy/2 <= t.h + 0.031f
            var i = 0
            while (i < ol.size) { if (abs(ol[i]) > t.w/2 + 0.021f || abs(ol[i+1]) > t.d/2 + 0.021f) ok = false; i += 2 }
            if (!ok) println("   hors volume ${t.id}: c=(${pt.cx},${pt.cy},${pt.cz}) s=(${pt.sx},${pt.sy},${pt.sz}) ry=${pt.ry}")
            ok
        }
        check("${t.label} : ${parts.size} pièces dans son volume", parts.isNotEmpty() && inside)
    }

    // Déplacement d'un nœud
    s.moveNode(Vec2(4f, 3f), Vec2(5f, 3f))
    p.revision++
    check("déplacement d'angle : surface 13.5 (${p.rooms().sumOf{it.area.toDouble()}})", abs(p.rooms().sumOf { it.area.toDouble() } - 13.5) < 0.02)

    // Gomme
    val before = p.walls.size
    s.eraseAt(Vec2(2f, 1.5f), 0.1f)
    check("gomme sur cloison", p.walls.size == before - 1)

    println(if (fails == 0) "\nTOUS LES TESTS PASSENT" else "\n$fails ÉCHEC(S)")
}
