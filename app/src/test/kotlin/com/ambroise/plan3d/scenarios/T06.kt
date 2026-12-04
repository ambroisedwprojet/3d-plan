package com.ambroise.plan3d.scenarios.t06

import com.ambroise.plan3d.model.*
import com.ambroise.plan3d.editor.*
import kotlin.math.abs
var fails = 0
fun check(n: String, ok: Boolean) { println((if (ok) "OK   " else "FAIL ") + n); if (!ok) fails++ }
fun main() {
    // trou dans un polygone
    val outer = listOf(Vec2(0f, 0f), Vec2(6f, 0f), Vec2(6f, 4f), Vec2(0f, 4f))
    val hole = listOf(Vec2(1f, 1f), Vec2(1.9f, 1f), Vec2(1.9f, 3.6f), Vec2(1f, 3.6f))
    val (pts, idx) = Geo.withHole(outer, hole)
    var area = 0f
    var i = 0
    while (i + 2 < idx.size) { area += abs((pts[idx[i + 1]] - pts[idx[i]]).cross(pts[idx[i + 2]] - pts[idx[i]])) / 2f; i += 3 }
    check("surface triangulée avec trémie = 24 − 2,34 = 21,66 ($area)", abs(area - 21.66f) < 0.05f)
    var inHole = false
    i = 0
    while (i + 2 < idx.size) { val c = (pts[idx[i]] + pts[idx[i + 1]] + pts[idx[i + 2]]) * (1f / 3f); if (Geo.pointInPolygon(c, hole)) inHole = true; i += 3 }
    check("aucun triangle dans la trémie", !inHole)

    // niveaux
    val p = Project("n", "Maison")
    val s = EditorState(p)
    s.addRect(Vec2(0f, 0f), Vec2(6f, 4f))
    s.addFurniture("escalier_droit", Vec2(1.5f, 2.3f))
    p.ensureLevels()
    p.levels.add(LevelData("Étage 1", 0f, 2.4f))
    p.restack()
    check("étage empilé à 2,5 + 0,2 = 2,7 m (${p.levels[1].elevation})", abs(p.levels[1].elevation - 2.7f) < 0.001f)
    p.switchLevel(1)
    check("étage vide après changement de niveau", p.walls.isEmpty() && p.furniture.isEmpty() && p.wallHeight == 2.4f)
    s.addRect(Vec2(0f, 0f), Vec2(6f, 4f))
    s.addFurniture("lit", Vec2(4f, 2f))
    check("rez-de-chaussée rangé (4 murs, 1 meuble)", p.wallsOf(0).size == 4 && p.furnitureOf(0).size == 1)
    val json = ProjectJson.toJson(p).toString()
    val back = ProjectJson.fromJson(org.json.JSONObject(json))
    check("aller-retour JSON : 2 niveaux, niveau actif 1", back.levels.size == 2 && back.activeLevel == 1 && back.walls.size == 4 && back.furniture.size == 1 && back.furniture[0].type == "lit")
    check("aller-retour JSON : rez-de-chaussée conservé", back.wallsOf(0).size == 4 && back.furnitureOf(0)[0].type == "escalier_droit" && back.levelHeight(0) == 2.5f)
    back.switchLevel(0)
    check("retour au rez-de-chaussée", back.walls.size == 4 && back.furniture[0].type.startsWith("escalier") && back.wallsOf(1).size == 4)
    val ids = (back.walls + back.wallsOf(1)).map { it.id }
    check("identifiants uniques entre niveaux", ids.toSet().size == ids.size)
    // undo à travers le JSON
    val s2 = EditorState(back)
    s2.checkpoint()
    back.switchLevel(1)
    s2.addFurniture("chevet", Vec2(5f, 1f))
    check("undo restaure le bon niveau", s2.undo() && back.activeLevel == 0 && back.furnitureOf(1).size == 1)
    // pièce de l'étage détectée
    check("pièces par niveau", back.roomsOf(0).size == 1 && back.roomsOf(1).size == 1)
    println(if (fails == 0) "TOUS LES TESTS NIVEAUX PASSENT" else "$fails ÉCHEC(S)")
}
