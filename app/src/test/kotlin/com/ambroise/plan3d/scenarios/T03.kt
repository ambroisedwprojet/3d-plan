package com.ambroise.plan3d.scenarios.t03

import com.ambroise.plan3d.model.*
import kotlin.math.abs
fun ok(n: String, c: Boolean) { println((if (c) "OK   " else "FAIL ") + n); if (!c) fails++ }
var fails = 0
fun main() {
    val C = ColorTools
    val px = IntArray(1000) { i -> when { i < 600 -> C.rgb(245, 243, 238); i < 850 -> C.rgb(201, 162, 126); else -> C.rgb(60, 60, 62) } }
    val (cols, ws) = C.palette(px, 6)
    ok("palette : 3 couleurs (${cols.map { C.hex(it) }} ${ws.toList()})", cols.size == 3 && abs(ws[0] - 0.6f) < 0.02f)
    ok("noms : ${cols.map { C.name(it) }}", C.name(cols[0]) == "blanc cassé" || C.name(cols[0]) == "blanc")
    for ((c, exp) in listOf(C.rgb(192, 113, 74) to "terracotta", C.rgb(183, 196, 176) to "vert sauge", C.rgb(46, 58, 79) to "ardoise", C.rgb(30, 40, 90) to "bleu nuit", C.rgb(216, 203, 181) to "beige", C.rgb(229, 199, 192) to "rose poudré")) {
        println("     ${C.hex(c)} → ${C.name(c)} (attendu ~ $exp)")
    }
    val scandi = C.styles(cols, ws, listOf("Wood"))
    println("     styles palette claire+bois : " + scandi.take(3).joinToString { "${it.label} ${(it.score * 100).toInt()}%" })
    ok("style scandinave ou minimaliste en tête", scandi[0].id in setOf("scandinave", "minimaliste", "japandi"))
    val boho = C.styles(intArrayOf(C.rgb(192, 113, 74), C.rgb(214, 168, 92), C.rgb(111, 127, 79), C.rgb(241, 230, 214)), floatArrayOf(0.3f, 0.2f, 0.2f, 0.3f), listOf("Plant"))
    println("     styles terracotta+ocre+vert : " + boho.take(3).joinToString { "${it.label} ${(it.score * 100).toInt()}%" })
    ok("style bohème en tête", boho[0].id == "boheme")
    val deco = C.styles(intArrayOf(C.rgb(46, 58, 79), C.rgb(31, 94, 85), C.rgb(201, 165, 76), C.rgb(20, 20, 24)), floatArrayOf(0.35f, 0.25f, 0.15f, 0.25f), emptyList())
    println("     styles bleu nuit+émeraude+doré : " + deco.take(3).joinToString { "${it.label} ${(it.score * 100).toInt()}%" })
    ok("style art déco en tête", deco[0].id == "artdeco")
    ok("peinture : 40 m² → 8 L (${C.paintLiters(40f)})", C.paintLiters(40f) == 8f)
    ok("peinture : 33 m² → 7 L (${C.paintLiters(33f)})", C.paintLiters(33f) == 7f)
    val p = Project("x", "x"); val s = com.ambroise.plan3d.editor.EditorState(p); s.addRect(Vec2(0f,0f), Vec2(4f,3f)); p.revision++
    ok("surface des murs 4×3×2,5 = 35 m² (${C.wallArea(p)})", abs(C.wallArea(p) - 35f) < 0.01f)
    val off = Geo.offsetPolygon(listOf(Vec2(0f,0f), Vec2(4f,0f), Vec2(4f,3f), Vec2(0f,3f)), 0.06f)
    ok("décalage vers l'extérieur : ${off}", abs(off[0].x + 0.06f) < 1e-4f && abs(off[0].y + 0.06f) < 1e-4f && abs(off[2].x - 4.06f) < 1e-4f)
    println(if (fails == 0) "\nTOUS LES TESTS PASSENT" else "\n$fails ÉCHEC(S)")
}
