package com.ambroise.plan3d.scenarios.t04

import com.ambroise.plan3d.model.*
var fails = 0

fun main() {
    for (t in FurnitureCatalog.types) {
        val f = Furniture(1, t.id, 0f, 0f, 0f, t.w, t.d, t.h, t.color, t.color2)
        val ps = FurnitureCatalog.parts(f)
        val out = ps.count { p -> p.cy - p.sy / 2 < -0.01f || p.cy + p.sy / 2 > t.h + 1.6f || kotlin.math.abs(p.cx) > t.w * 0.75f + 0.3f || kotlin.math.abs(p.cz) > t.d * 0.75f + 0.3f }
        if (ps.isEmpty() || out > 0) { println("ANOMALIE ${t.id}: ${ps.size} pièces, $out hors volume"); fails++ }
    }
    println("${FurnitureCatalog.types.size} meubles, ${FurnitureCatalog.categories.size} catégories : ${FurnitureCatalog.categories}")
    println(if (fails == 0) "TOUS LES MEUBLES OK" else "$fails anomalies")
}
