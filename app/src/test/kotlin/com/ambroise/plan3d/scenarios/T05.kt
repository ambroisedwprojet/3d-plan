package com.ambroise.plan3d.scenarios.t05

import com.ambroise.plan3d.model.*
import com.ambroise.plan3d.editor.*
import kotlin.math.abs
var fails = 0
fun check(n: String, ok: Boolean) { println((if (ok) "OK   " else "FAIL ") + n); if (!ok) fails++ }
fun main() {
    val p = Project("t", "Jardin"); p.kind = "exterieur"; p.latitude = 48.85f; p.longitude = 2.35f
    val s = EditorState(p)
    s.pendingZone = "terrain"; val terrain = s.addZone(Vec2(0f, 0f), Vec2(20f, 15f))
    s.pendingZone = "terrasse"; val ter = s.addZone(Vec2(2f, 2f), Vec2(6f, 6f))
    s.pendingZone = "piscine"; val pool = s.addZone(Vec2(8f, 3f), Vec2(16f, 7f))
    s.setZoneShape(pool, "haricot")
    s.pendingZone = "pelouse"; s.addZone(Vec2(2f, 9f), Vec2(18f, 14f))
    s.pendingZone = "allee"; s.addZone(Vec2(0f, 7f), Vec2(8f, 8f))
    s.wallKind = "cloture"; s.addWall(Vec2(0f, 15f), Vec2(20f, 15f))
    s.wallKind = "haie"; s.addWall(Vec2(20f, 0f), Vec2(20f, 15f))
    val tree = s.addFurniture("arbre", Vec2(19.2f, 1f))
    s.addFurniture("abri_jardin", Vec2(18f, 12f))
    check("terrain 300 m² (${terrain.area})", abs(terrain.area - 300f) < 0.1f)
    check("terrasse 16 m², défauts bois + 10 cm", abs(ter.area - 16f) < 0.01f && ter.material == "bois" && ter.height == 0.1f)
    check("piscine haricot plus petite que le rectangle (${pool.area})", pool.area in 18f..31f && pool.points.size == 40)
    check("clôtures hors détection des pièces", p.rooms().isEmpty())
    check("zone sous un point = la plus petite", s.hitZone(Vec2(3f, 3f))?.id == ter.id)
    // JSON aller-retour
    val back = ProjectJson.fromJson(org.json.JSONObject(ProjectJson.toJson(p).toString()))
    check("aller-retour JSON : zones, types de murs, extérieur", back.zones.size == 5 && back.walls.count { it.kind == "cloture" } == 1 && back.kind == "exterieur" && back.zones[2].points.size == 40)
    // quantités
    val q = Outdoor.quantities(p)
    for (l in q) println("   ${l.group} · ${l.label} : ${String.format("%.1f", l.qty)} ${l.unit}" + (if (l.unitPrice > 0) "  × ${l.unitPrice} € = ${String.format("%.0f", l.total)} €" else ""))
    val lames = q.first { it.label.startsWith("Lames") }.qty
    check("lames de terrasse : 16 m² / (0,145 × 2,4) × 1,1 = 51 ($lames)", lames == 51f)
    val water = q.first { it.label == "Volume d'eau" && it.group == "Piscine" }.qty
    check("volume d'eau = volume du studio piscine (${water} L)", abs(water - Pool.volume(pool) * 1000f) < 1f)
    val gravel = q.first { it.label.startsWith("Gravier") }.qty
    check("gravier 8 m² × 5 cm × 1,6 = 0,64 t ($gravel)", abs(gravel - 0.64f) < 0.01f)
    check("budget total > 0 (${q.sumOf { it.total.toDouble() }.toInt()} €)", q.sumOf { it.total.toDouble() } > 1000)
    // urbanisme
    val r = Outdoor.reminders(p)
    r.forEach { println("   $it") }
    check("rappel piscine en déclaration préalable", r.any { it.contains("Piscine") && it.contains("déclaration préalable") })
    check("rappel arbre trop près de la limite", r.any { it.contains("limite") })
    check("rappel abri 5 m² : pas de démarche", r.any { it.contains("Abri") && it.contains("pas de démarche") })
    // soleil (Paris)
    val juin = Outdoor.sun(48.85f, 2.35f, 6, 21, 13.9f)
    val dec = Outdoor.sun(48.85f, 2.35f, 12, 21, 12.9f)
    println("   21 juin 13 h 54 : azimut ${juin[0]}, hauteur ${juin[1]} ; 21 déc 12 h 54 : azimut ${dec[0]}, hauteur ${dec[1]}")
    check("hauteur du soleil à midi solaire : ~64,7° en juin, ~17,7° en décembre", abs(juin[1] - 64.7f) < 1.5f && abs(dec[1] - 17.7f) < 1.5f && abs(juin[0] - 180f) < 8f)
    val (rise, set) = Outdoor.sunriseSunset(48.85f, 2.35f, 6, 21)!!
    println("   lever ${Outdoor.hhmm(rise)}, coucher ${Outdoor.hhmm(set)}")
    check("lever ~5 h 47, coucher ~21 h 58 à Paris le 21 juin", abs(rise - 5.78f) < 0.3f && abs(set - 21.97f) < 0.3f)
    val h1 = Outdoor.sunHours(p, Vec2(10f, 5f), 6)
    s.wallKind = "mur"
    // un grand mur au sud du point (nord = haut de l'écran → sud = bas, y plus grand)
    p.walls.add(Wall(p.newId(), Vec2(5f, 6f), Vec2(15f, 6f), 0.2f, "mur", 6f))
    val h2 = Outdoor.sunHours(p, Vec2(10f, 5f), 6)
    println("   heures de soleil le 21 juin : sans mur $h1 h, avec un mur de 6 m au sud $h2 h")
    check("un mur au sud réduit l'ensoleillement", h1 >= 13f && h2 < h1 - 3f)
    // terrain en pente
    terrain.alts.clear(); terrain.alts.addAll(listOf(0f, 0f, 1f, 1f))
    val (cut, fill) = Outdoor.earthworks(terrain)
    check("déblai d'un terrain en pente 0 → 1 m sur 300 m² : 150 m³ ($cut, $fill)", abs(cut - 150f) < 1f && fill == 0f)
    println(if (fails == 0) "TOUS LES TESTS EXTÉRIEUR PASSENT" else "$fails ÉCHEC(S)")
}
