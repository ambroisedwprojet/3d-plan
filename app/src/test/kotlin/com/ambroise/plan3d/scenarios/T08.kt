package com.ambroise.plan3d.scenarios.t08

import com.ambroise.plan3d.model.*
import com.ambroise.plan3d.editor.*
import com.ambroise.plan3d.gl.*

var fails = 0
fun main() {
    for (sh in listOf("rect", "ovale", "haricot", "L", "romaine")) {
        val p = Project("t", "t")
        val s = EditorState(p)
        s.addRect(Vec2(0f, 0f), Vec2(10f, 8f))
        s.pendingZone = "terrain"; s.addZone(Vec2(-6f, -6f), Vec2(16f, 24f))
        s.pendingZone = "pelouse"; s.addZone(Vec2(-5f, 10f), Vec2(15f, 22f))
        s.pendingZone = "piscine"; val z = s.addZone(Vec2(1f, 12f), Vec2(9f, 16f))
        Pool.set(z, "forme", sh); Pool.set(z, "angle", 20f); Pool.regenerate(z)
        val scene = SceneBuilder.build(p, false, false, -1L, true, -1L, false)
        // surfaces horizontales au niveau du sol (sol, terrain, pelouse) : aucun triangle dans la piscine
        var inside = 0
        for (m in scene.meshes) {
            var i = 0
            while (i + 2 < m.vertexCount) {
                val ys = listOf(m.data[i * 6 + 1], m.data[(i + 1) * 6 + 1], m.data[(i + 2) * 6 + 1])
                val flatGround = ys.all { it > -0.02f && it < 0.02f } && m.data[i * 6 + 4] > 0.9f
                if (flatGround) {
                    val cx = (m.data[i * 6] + m.data[(i + 1) * 6] + m.data[(i + 2) * 6]) / 3f
                    val cz = (m.data[i * 6 + 2] + m.data[(i + 1) * 6 + 2] + m.data[(i + 2) * 6 + 2]) / 3f
                    if (Geo.pointInPolygon(Vec2(cx, cz), Geo.offsetPolygon(z.points, -0.05f))) inside++
                }
                i += 3
            }
        }
        println("$sh : triangles de sol au-dessus de l'eau = $inside")
        if (inside > 0) fails++
    }
    println(if (fails == 0) "SOL PERCÉ CORRECTEMENT" else "$fails forme(s) avec du sol sur l'eau")
}
