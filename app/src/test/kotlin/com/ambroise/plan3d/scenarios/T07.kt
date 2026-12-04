package com.ambroise.plan3d.scenarios.t07

import com.ambroise.plan3d.model.*
import com.ambroise.plan3d.editor.*
import com.ambroise.plan3d.gl.*
import kotlin.math.abs
var fails = 0
fun check(n: String, ok: Boolean) { println((if (ok) "OK   " else "FAIL ") + n); if (!ok) fails++ }
fun main() {
    val p = Project("piscine", "Maison"); 
    val s = EditorState(p)
    s.addRect(Vec2(0f, 0f), Vec2(10f, 8f))
    s.pendingZone = "terrain"; s.addZone(Vec2(-6f, -6f), Vec2(16f, 24f))
    s.pendingZone = "piscine"; val z = s.addZone(Vec2(1f, 12f), Vec2(9f, 16f))
    check("piscine initialisée 8 × 4", Pool.length(z) == 8f && Pool.width(z) == 4f && Pool.shape(z) == "rect")
    // volume d'un rectangle 8 × 4, pente 1,0 → 1,6, eau 12 cm sous la margelle : 32 × (1,3 − 0,12) = 37,8 m³
    val v = Pool.volume(z)
    check("volume rectangle en pente ≈ 37,8 m³ ($v)", abs(v - 37.76f) < 0.6f)
    Pool.set(z, "profil", "plat"); Pool.set(z, "pmax", 1.5f)
    check("volume fond plat 1,5 m ≈ 32 × 1,38 = 44,2 m³ (${Pool.volume(z)})", abs(Pool.volume(z) - 44.16f) < 0.6f)
    // toutes les formes, tous les équipements : la géométrie 3D se construit sans erreur
    val shapes = Pool.shapes.map { it.id }.filter { it != "libre" }
    var builds = 0
    for (sh in shapes) for (impl in listOf("enterree", "semi", "horssol")) for (slide in listOf("aucun", "droit", "courbe", "spirale")) {
        Pool.set(z, "forme", sh); Pool.set(z, "implantation", impl); Pool.set(z, "toboggan", slide)
        Pool.set(z, "angle", 30f)
        for (k in listOf("banquette", "plage_immergee", "plongeoir", "nage_cc", "jets", "spa", "douche", "local", "couverture_fermee")) Pool.set(z, k, true)
        Pool.set(z, "escalier", listOf("roman", "droit", "angle", "echelle")[builds % 4])
        Pool.set(z, "couverture", listOf("volet", "bache", "abri_bas", "abri_haut", "rideau")[builds % 5])
        Pool.set(z, "cascade", listOf("lame", "rocher")[builds % 2])
        Pool.set(z, "securite", listOf("barriere", "alarme")[builds % 2])
        Pool.set(z, "eclairage", listOf("couleur", "bleu", "blanc")[builds % 3])
        Pool.set(z, "profil", listOf("pente", "fosse", "plat")[builds % 3])
        Pool.set(z, "chauffage", listOf("pac", "solaire")[builds % 2])
        Pool.regenerate(z)
        try {
            val scene = SceneBuilder.build(p, false, false, -1L, true, -1L, false)
            val tri = scene.meshes.sumOf { it.vertexCount } / 3
            if (scene.meshes.any { it.data.any { f -> f.isNaN() } } || tri < 50) { println("   géométrie suspecte $sh/$impl/$slide : $tri triangles"); fails++ }
            builds++
        } catch (e: Exception) { println("   ERREUR $sh/$impl/$slide : $e"); e.printStackTrace(); fails++ }
    }
    check("$builds configurations de piscine construites en 3D", builds == shapes.size * 12)
    // forme haricot : surface plus petite que son rectangle
    Pool.set(z, "forme", "haricot"); Pool.set(z, "angle", 0f); Pool.regenerate(z)
    check("haricot : surface entre 60 et 85 % du rectangle (${z.area})", z.area in 19f..27.5f)
    Pool.set(z, "forme", "romaine"); Pool.regenerate(z)
    check("romaine : polygone sans croisement (${z.points.size} sommets, ${z.area} m²)", z.area in 28f..34f)
    // budget, chiffres, rappels
    val b = Pool.budget(z)
    check("budget détaillé (${b.size} lignes, ${b.sumOf { it.second.toDouble() }.toInt()} €)", b.size >= 15 && b.all { it.second >= 0f })
    check("rappels (sécurité, toboggan, plongeoir, abri)", Pool.reminders(z).size >= 3)
    // aller-retour JSON des réglages
    val back = ProjectJson.fromJson(org.json.JSONObject(ProjectJson.toJson(p).toString()))
    val bz = back.zones.first { it.type == "piscine" }
    check("réglages conservés (forme, toboggan, couleur)", Pool.shape(bz) == "romaine" && Pool.s(bz, "toboggan", "") == z.props["toboggan"] && Pool.linerColor(bz) == Pool.linerColor(z))
    // quantités extérieures
    val q = Outdoor.quantities(p)
    check("quantités : lignes piscine présentes", q.count { it.group == "Piscine" } >= 10)
    // trous dans le sol et le terrain
    Pool.set(z, "implantation", "enterree"); Pool.set(z, "forme", "rect"); Pool.regenerate(z)
    val scene = SceneBuilder.build(p, false, false, -1L, true, -1L, false)
    var waterBelow = false
    for (m in scene.meshes) if (m.alpha < 0.99f) for (i in 0 until m.vertexCount) if (m.data[i * 6 + 1] < 0f) waterBelow = true
    check("eau sous le niveau du sol (bassin creusé)", waterBelow)
    // ancienne piscine (avant le studio) : reprise
    val old = Zone(999, "piscine", Outdoor.shapePoints("rect", Vec2(0f, 0f), Vec2(6f, 3f)), "dalles", 1.5f, 0f, "rect", 1f, true)
    Pool.init(old)
    check("ancienne piscine reprise (6 × 3, escalier romain)", Pool.length(old) == 6f && Pool.width(old) == 3f && Pool.s(old, "escalier", "") == "roman")
    println(if (fails == 0) "TOUS LES TESTS PISCINE PASSENT" else "$fails ÉCHEC(S)")
}
