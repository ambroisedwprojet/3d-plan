package com.ambroise.plan3d.scenarios.t14

import com.ambroise.plan3d.model.*
import com.ambroise.plan3d.editor.*
import com.ambroise.plan3d.gl.*
import kotlin.math.*

var fails = 0
fun check(name: String, ok: Boolean) { println((if (ok) "ok   " else "FAIL ") + name); if (!ok) fails++ }

fun main() {
    // maison : deux pièces, fenêtres sud et nord, porte entre les deux, piscine au sud
    val p = Project("t", "Maison"); val s = EditorState(p)
    p.latitude = 48.85f; p.longitude = 2.35f; p.north = 0f
    s.addRect(Vec2(0f, 0f), Vec2(5f, 4f)); s.addRect(Vec2(5f, 0f), Vec2(9f, 4f))
    val rooms = p.rooms()
    val west = rooms.minByOrNull { it.centroid.x }!!; val east = rooms.maxByOrNull { it.centroid.x }!!
    p.roomNames[west.key] = "Salon"; p.roomNames[east.key] = "Chambre"
    val south = s.addOpening(OpeningType.WINDOW, Vec2(2.5f, 4f), 0.3f)!!   // y grand = sud (nord en haut du plan)
    val north = s.addOpening(OpeningType.WINDOW, Vec2(7f, 0f), 0.3f)!!
    val door = s.addOpening(OpeningType.DOOR, Vec2(5f, 2f), 0.3f)!!
    s.pendingZone = "piscine"; val pool = s.addZone(Vec2(1f, 9f), Vec2(9f, 13f))
    // --- étude d'ensoleillement
    val r = SunStudy.rooms(p, 6)
    val salon = r.first { it.name == "Salon" }; val chambre = r.first { it.name == "Chambre" }
    println("   " + salon.text()); println("   " + chambre.text())
    check("fenêtre au sud : du soleil en juin", salon.hours > 4f)
    check("fenêtre au nord : peu de soleil (${chambre.hours} h)", chambre.hours < salon.hours)
    // tourner le nord de 180° inverse
    p.north = 180f
    val r2 = SunStudy.rooms(p, 6)
    check("nord retourné : la chambre devient la plus ensoleillée", r2.first { it.name == "Chambre" }.hours > r2.first { it.name == "Salon" }.hours)
    p.north = 0f
    val winterN = SunStudy.rooms(p, 12).first { it.name == "Chambre" }
    println("   hiver : " + winterN.text())
    check("hiver : fenêtre au nord sans soleil direct", winterN.hours == 0f)
    val pools = SunStudy.pools(p, 6)
    println("   " + pools.first().text())
    check("piscine dégagée au sud : soleil presque toute la journée", pools.first().hours > 10f)
    val g = SunStudy.grid(p, 6)!!
    val inside = g.skip.count { it }; val lit = g.hours.withIndex().filter { !g.skip[it.index] }
    check("carte : cases des pièces et de la piscine écartées ($inside)", inside > 20)
    // ombre de la maison au nord (y < 0) plus faible qu'au sud
    fun hoursAt(x: Float, y: Float): Float { val i = ((x - g.x0) / g.step).toInt(); val j = ((y - g.y0) / g.step).toInt(); return g.hours[j * g.nx + i] }
    println("   au nord de la maison ${hoursAt(4.5f, -0.8f)} h · au sud ${hoursAt(4.5f, 5f)} h")
    check("carte : moins de soleil juste au nord de la maison", hoursAt(4.5f, -0.8f) < hoursAt(4.5f, 5f))
    check("couleurs de la légende", SunStudy.color(0f) != SunStudy.color(11f))
    // --- trajets
    for (id in listOf("tour", "survol", "visite", "piscine")) {
        val pl = CinemaPath.plan(id, p)
        check("trajet $id (${pl?.duration?.toInt()} s)", pl != null && pl.duration > 5f)
        if (pl != null) {
            var bad = 0
            var t = 0f
            while (t <= pl.duration) { val sh = pl.at(t); if (sh.eye.any { it.isNaN() } || sh.target.any { it.isNaN() } || sh.eye[1] < 0.3f) bad++; t += 0.5f }
            check("trajet $id : positions valables", bad == 0)
        }
    }
    val visite = CinemaPath.plan("visite", p)!!
    check("visite : passe par la porte (pas de fondu)", (0..((visite.duration) * 4).toInt()).map { visite.at(it / 4f).fade }.max() < 0.01f)
    val d = CinemaPath.door(p, west, east)
    check("porte entre salon et chambre trouvée", d != null && abs(d.x - 5f) < 0.1f)
    // eye inside rooms during visit spin
    val e0 = visite.at(1f).eye
    check("visite : à hauteur d'yeux dans une pièce", abs(e0[1] - 1.55f) < 0.01f && p.rooms().any { Geo.pointInPolygon(Vec2(e0[0], e0[2]), it.points) })
    // caméra : lookAt cohérent avec le rayon central
    val cam = Camera3D()
    cam.lookAt(floatArrayOf(0f, 1.6f, 5f), floatArrayOf(3f, 1f, 0f))
    val (o, dir) = cam.ray(400f, 300f, 800, 600)
    val want = floatArrayOf(3f, -0.6f, -5f).let { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); floatArrayOf(v[0] / l, v[1] / l, v[2] / l) }
    check("caméra : regarde bien la cible", abs(dir[0] - want[0]) < 0.02f && abs(dir[1] - want[1]) < 0.02f && abs(dir[2] - want[2]) < 0.02f)
    // --- volets
    south.shutter = "roulant"; north.shutter = "battants"
    p.shutterClose = 1f
    val sc = SceneBuilder.build(p, false, true, -1L, false, -1L, true, SceneOptions(wallShadows = true))
    val gray = sc.boxes.count { it.color == 0xFF8E949A.toInt() }; val leaves = sc.boxes.count { it.color == 0xFFE8E2D6.toInt() }
    check("volet roulant fermé dessiné ($gray)", gray == 1)
    check("volets battants : deux vantaux ($leaves)", leaves == 2)
    check("murs qui portent ombre en mode cinéma", sc.boxes.count { it.shadow } > 8)
    p.shutterClose = 0f
    val sc0 = SceneBuilder.build(p, false, true, -1L, false, -1L, true, SceneOptions(wallShadows = true))
    check("volet roulant ouvert : seulement le coffre", sc0.boxes.none { it.color == 0xFF8E949A.toInt() })
    p.shutterClose = 0.4f
    val back = ProjectJson.fromJson(ProjectJson.toJson(p))
    check("volets enregistrés", back.openings.first { it.id == south.id }.shutter == "roulant" && abs(back.shutterClose - 0.4f) < 1e-4f)
    // --- eau animée marquée
    check("eau et bassin marqués pour l'animation", sc.meshes.any { it.fx == 1 } && sc.meshes.any { it.fx == 2 })
    // --- IA de style
    val insp = Inspiration("i", "f", null, analyzed = true, ai = floatArrayOf(0.05f, 0.1f, 0.2f, 0.05f, 0.6f, 0.1f, 0.7f, 0.1f, 0.1f))
    check("IA : style le plus probable", AiStyle.styleRanking(insp.ai).first().first == "scandinavian" && AiStyle.describe(insp.ai)!!.startsWith("Scandinave 60"))
    check("IA : pièce la plus probable", AiStyle.roomRanking(insp.ai).first().first == "bedroom")
    val pi = Project("x", "x"); pi.inspirations.add(insp)
    check("IA : enregistrée avec l'inspiration", ProjectJson.fromJson(ProjectJson.toJson(pi)).inspirations.first().ai?.get(4) == 0.6f)
    val look = RoomLooks.fromInspirations(listOf(Inspiration("j", "f", null, intArrayOf(0xFFF2EEE8.toInt(), 0xFF9A9A98.toInt()), floatArrayOf(0.6f, 0.4f), emptyList(), emptyList(), true, 0L,
        floatArrayOf(0.05f, 0.7f, 0.1f, 0.1f, 0.05f, 0.25f, 0.25f, 0.25f, 0.25f))), emptyList())
    check("IA : l'ambiance prend le style reconnu (${look?.label}, sol ${look?.floorTexture})", look?.label == "Industriel" && look.floorTexture == "b:beton")
    println(if (fails == 0) "TOUS LES TESTS CINÉMA PASSENT" else "$fails ÉCHEC(S)")
}
