package com.ambroise.plan3d.scenarios.t12

import com.ambroise.plan3d.model.*
import com.ambroise.plan3d.editor.*
import com.ambroise.plan3d.gl.*
import kotlin.math.*

var fails = 0
fun check(name: String, ok: Boolean) { println((if (ok) "ok   " else "FAIL ") + name); if (!ok) fails++ }

fun main() {
    val p = Project("t", "t"); val s = EditorState(p)
    s.pendingZone = "piscine"; val z = s.addZone(Vec2(0f, 0f), Vec2(8f, 4f))
    Pool.init(z); Pool.set(z, "jets", true); Pool.regenerate(z)
    val auto = Pool.autoEquipment(z)
    println("   auto : " + auto.groupBy { it.type }.map { "${it.key}×${it.value.size}" })
    check("auto : skimmers, buses, jets, projecteurs, prise balai", listOf("skimmer", "refoulement", "jet", "projecteur", "prise_balai").all { t -> auto.any { it.type == t } })
    check("auto : 3 jets", auto.count { it.type == "jet" } == 3)
    val local = Pool.localPoints(z)
    val onWall = auto.filter { !Pool.equipType(it.type).floor }.all { e -> local.indices.any { i -> Geo.distToSegment(Vec2(e.x, e.y), local[i], local[(i + 1) % local.size]) < 0.01f } }
    check("auto : équipements de paroi sur la paroi", onWall)
    check("pas de conseil d'alerte en disposition auto (${Pool.equipmentAdvice(z)})", Pool.equipmentAdvice(z).none { it.contains("moins de 1,5 m") || it.contains("tout près") })

    // rayon vertical au-dessus d'un point du fond
    val c = Pool.localToPlan(z, Vec2(0f, 0f))
    val hit = Pool.pick(z, floatArrayOf(c.x, 5f, c.y), floatArrayOf(0f, -1f, 0f))
    check("rayon vertical → fond (${hit?.floor}, ${hit?.depth})", hit != null && hit.floor && abs(hit.depth - Pool.floorDepth(z, hit.x)) < 0.03f)
    // rayon oblique vers une paroi longue (y = +2 local)
    val wallPt = Pool.localToPlan(z, Vec2(-2.5f, 2f))
    val eye = floatArrayOf(Pool.localToPlan(z, Vec2(-2.5f, -1.5f)).x, 2.0f, Pool.localToPlan(z, Vec2(-2.5f, -1.5f)).y)
    val target = floatArrayOf(wallPt.x, -0.6f, wallPt.y)
    val d = floatArrayOf(target[0] - eye[0], target[1] - eye[1], target[2] - eye[2]).let { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); floatArrayOf(v[0] / l, v[1] / l, v[2] / l) }
    val h2 = Pool.pick(z, eye, d)
    check("rayon oblique → paroi à ~0,6 m (${h2?.floor}, ${h2?.depth}, y=${h2?.y})", h2 != null && !h2.floor && abs(h2.depth - 0.6f) < 0.08f && abs(h2.y - 2f) < 0.05f)
    // rayon hors piscine
    check("rayon loin de la piscine → rien", Pool.pick(z, floatArrayOf(50f, 5f, 50f), floatArrayOf(0f, -1f, 0f)) == null)

    // gestes : poser un jet sur la paroi par un rayon
    var changes = 0; var finals = 0; var before = 0
    var rayFn: (Float, Float) -> Pair<FloatArray, FloatArray> = { _, _ -> eye to d }
    val touch = PoolEquipTouch({ z }, { x, y -> rayFn(x, y) }, { fin -> changes++; if (fin) finals++ }, { before++ })
    touch.tool = "jet"
    check("pose : geste pris par la piscine", touch.down(0f, 0f))
    touch.up()
    val eq = Pool.equipment(z)
    check("pose : liste personnalisée avec 4 jets", Pool.customEquipment(z) && eq.count { it.type == "jet" } == 4)
    check("pose : point d'annulation créé une fois ($before)", before == 1)
    val placed = eq.last()
    check("pose : profondeur du toucher (${placed.depth})", abs(placed.depth - 0.6f) < 0.1f)
    // déplacer : on reprend le jet et on le glisse vers une autre profondeur
    val w = Pool.equipWorld(z, placed)
    val eye2 = floatArrayOf(eye[0], eye[1], eye[2])
    fun dirTo(t: FloatArray) = floatArrayOf(t[0] - eye2[0], t[1] - eye2[1], t[2] - eye2[2]).let { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); floatArrayOf(v[0] / l, v[1] / l, v[2] / l) }
    rayFn = { _, _ -> eye2 to dirTo(w) }
    touch.tool = PoolEquipTouch.MOVE
    check("déplacer : on attrape le jet", touch.down(0f, 0f))
    val w2 = Pool.localToPlan(z, Vec2(1.5f, 2f))
    rayFn = { _, _ -> eye2 to dirTo(floatArrayOf(w2.x, -0.9f, w2.y)) }
    touch.move(0f, 0f); touch.up()
    val moved = Pool.equipment(z)[Pool.equipment(z).size - 1]
    check("déplacer : nouvelle position (${"%.2f".format(moved.x)}, ${"%.2f".format(moved.depth)})", abs(moved.x - 1.5f) < 0.15f && abs(moved.depth - 0.9f) < 0.12f)
    // retirer
    rayFn = { _, _ -> eye2 to dirTo(Pool.equipWorld(z, moved)) }
    touch.tool = PoolEquipTouch.DELETE
    touch.down(0f, 0f)
    check("retirer : un jet de moins", Pool.equipment(z).count { it.type == "jet" } == 3)
    // profondeur bornée
    val e = Pool.Equip("projecteur", 0f, 2f, 5f); Pool.clampEquip(z, e)
    check("profondeur bornée au fond (${e.depth})", e.depth <= Pool.floorDepth(z, 0f) - 0.12f + 1e-3f && e.depth <= 1.1f)
    val f = Pool.Equip("bulles", 30f, 30f, 0f); Pool.clampEquip(z, f)
    check("bulles ramenées dans le bassin", Geo.pointInPolygon(Vec2(f.x, f.y), local))
    // budget, conseils, JSON, 3D
    val lst = Pool.equipment(z); lst.add(Pool.Equip("bulles", 0f, 0f, 0f)); lst.add(Pool.Equip("refoulement", 3.5f, -1.6f, 0.45f)); Pool.setEquipment(z, lst)
    val budget = Pool.budget(z)
    check("budget : jets × 3, bulles, skimmers comptés", budget.any { it.first.startsWith("Jets de massage × 3") } && budget.any { it.first.startsWith("Bulles au sol") } && budget.any { it.first.startsWith("Skimmer") })
    val far = Pool.equipment(z).filter { it.type == "skimmer" }
    println("   conseils : ${Pool.equipmentAdvice(z)}")
    val back = ProjectJson.fromJson(ProjectJson.toJson(p))
    val zb = back.zones.first { it.type == "piscine" }
    check("équipements enregistrés", Pool.equipment(zb).size == Pool.equipment(z).size)
    val sc = SceneBuilder.build(p, false, false, -1L, true, -1L, false, SceneOptions(poolZone = z.id, poolEquip = 0))
    val lights = sc.lights.size / 3
    check("3D : projecteurs éclairent ($lights lampes)", lights == Pool.equipment(z).count { it.type == "projecteur" })
    check("3D : équipement surligné", sc.boxes.any { it.color == 0xFFFF8A3D.toInt() })
    Pool.resetEquipment(z)
    check("retour à l'automatique", !Pool.customEquipment(z))
    println(if (fails == 0) "TOUS LES TESTS ÉQUIPEMENTS PASSENT" else "$fails ÉCHEC(S)")
}
