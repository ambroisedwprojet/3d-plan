package com.ambroise.plan3d.scenarios.t10

import com.ambroise.plan3d.model.*
import com.ambroise.plan3d.editor.*
import com.ambroise.plan3d.gl.*
import kotlin.math.*

var fails = 0
fun check(name: String, ok: Boolean) { println((if (ok) "ok   " else "FAIL ") + name); if (!ok) fails++ }

fun corners(p: Placement): List<Vec2> {
    val f = Furniture(0, "x", p.x, p.y, p.rotation, p.w, p.d, 1f, 0, 0)
    return f.corners()
}

fun plan(p: Project, face: RoomDetector.Face, name: String, insp: List<String> = emptyList()): Pair<List<PieceSpec>, List<Placement>> {
    val existing = RoomPlanner.furnitureIn(face.points, p.furniture)
    val cat = RoomPlanner.category(name, face.area, existing.map { it.type })
    val sug = RoomPlanner.suggest(cat, face.area, insp, existing.map { it.type }.toSet())
    val specs = sug.map { (t, n) -> val s = RoomPlanner.sizeFor(t, face.points); PieceSpec(t, s[0], s[1], s[2], n) }
    val pl = RoomPlanner.layout(face.points, p.walls, p.openings, existing, specs)
    println("   $name ($cat, ${"%.1f".format(face.area)} m²) : " + specs.joinToString { "${it.type}×${it.count}" })
    return specs to pl
}

fun verify(name: String, p: Project, face: RoomDetector.Face, specs: List<PieceSpec>, pl: List<Placement>) {
    val inner = Geo.offsetPolygon(face.points, -0.06f)
    val outside = pl.filter { pp -> corners(pp).any { !Geo.pointInPolygon(it, Geo.offsetPolygon(face.points, 0.001f)) } }
    check("$name : tout est dans la pièce", outside.isEmpty())
    val blocking = pl.filter { specs[it.spec].type !in setOf("tapis", "tapis_rond", "suspension", "chaise", "chaise_bureau", "tabouret_bar") }
    var ov = 0
    for (i in blocking.indices) for (j in i + 1 until blocking.size) if (RoomPlanner.overlap(corners(blocking[i]), corners(blocking[j]))) {
        ov++; println("      chevauchement ${specs[blocking[i].spec].type} / ${specs[blocking[j].spec].type}")
    }
    check("$name : aucun chevauchement", ov == 0)
    // portes dégagées
    var blocked = 0
    for (o in p.openings.filter { it.type == OpeningType.DOOR }) {
        val w = p.wall(o.wallId)!!
        val c = w.a + (w.b - w.a) * o.t
        var n = w.dir.perp(); if (!Geo.pointInPolygon(c + n * 0.3f, face.points)) n = n * -1f
        val probe = c + n * 0.5f
        if (!Geo.pointInPolygon(probe, face.points)) continue
        for (pp in blocking) if (Furniture(0, "x", pp.x, pp.y, pp.rotation, pp.w, pp.d, 1f, 0, 0).contains(probe)) blocked++
    }
    check("$name : porte dégagée", blocked == 0)
    val placedTypes = pl.map { specs[it.spec].type }
    val missing = specs.filter { sp -> pl.count { specs[it.spec] === sp } < sp.count }.map { it.type }
    println("      placés : ${placedTypes.joinToString()}" + if (missing.isNotEmpty()) "  · non placés : $missing" else "")
}

fun main() {
    // ---------------- salon 5 × 4 avec porte et fenêtre
    run {
        val p = Project("t", "t"); val s = EditorState(p)
        s.addRect(Vec2(0f, 0f), Vec2(5f, 4f))
        s.addOpening(OpeningType.DOOR, Vec2(0.9f, 0f), 0.3f)
        s.addOpening(OpeningType.WINDOW, Vec2(5f, 2f), 0.3f)
        val face = p.rooms().first()
        val (specs, pl) = plan(p, face, "Salon", listOf("fauteuil", "plante", "lit"))
        verify("salon", p, face, specs, pl)
        fun get(t: String) = pl.firstOrNull { specs[it.spec].type == t }
        val sofa = get("canape"); val tb = get("table_basse"); val tv = get("meuble_tv"); val rug = get("tapis")
        check("salon : canapé, table basse, meuble TV, tapis placés", sofa != null && tb != null && tv != null && rug != null)
        if (sofa != null && tb != null) {
            val f = Furniture(0, "c", sofa.x, sofa.y, sofa.rotation, sofa.w, sofa.d, 1f, 0, 0)
            val l = f.planToLocal(Vec2(tb.x, tb.y))
            check("salon : table basse devant le canapé (${"%.2f".format(l.y)} m)", l.y > sofa.d / 2 && l.y < sofa.d / 2 + 1.2f && abs(l.x) < 0.3f)
        }
        if (sofa != null && tv != null) {
            val d = abs(Geo.normDeg(sofa.rotation - tv.rotation))
            check("salon : meuble TV face au canapé (${d.toInt()}°)", abs(d - 180f) < 5f)
        }
        check("salon : pas de lit proposé dans un salon", pl.none { specs[it.spec].type == "lit" })
    }
    // ---------------- chambre 3,6 × 3,2
    run {
        val p = Project("t", "t"); val s = EditorState(p)
        s.addRect(Vec2(0f, 0f), Vec2(3.6f, 3.2f))
        s.addOpening(OpeningType.DOOR, Vec2(3.0f, 3.2f), 0.3f)
        s.addOpening(OpeningType.WINDOW, Vec2(1.8f, 0f), 0.3f)
        val face = p.rooms().first()
        val (specs, pl) = plan(p, face, "Chambre parentale")
        verify("chambre", p, face, specs, pl)
        val bed = pl.firstOrNull { specs[it.spec].type == "lit" }
        val nights = pl.filter { specs[it.spec].type == "chevet" }
        check("chambre : lit placé", bed != null)
        check("chambre : deux chevets", nights.size == 2)
        if (bed != null && nights.size == 2) {
            val f = Furniture(0, "c", bed.x, bed.y, bed.rotation, bed.w, bed.d, 1f, 0, 0)
            val xs = nights.map { f.planToLocal(Vec2(it.x, it.y)).x }
            check("chambre : un chevet de chaque côté du lit", xs.any { it < -bed.w / 2 } && xs.any { it > bed.w / 2 })
        }
    }
    // ---------------- salle à manger : chaises autour de la table
    run {
        val p = Project("t", "t"); val s = EditorState(p)
        s.addRect(Vec2(0f, 0f), Vec2(4.2f, 3.8f))
        s.addOpening(OpeningType.DOOR, Vec2(0f, 1.0f), 0.3f)
        val face = p.rooms().first()
        val (specs, pl) = plan(p, face, "Salle à manger")
        verify("salle à manger", p, face, specs, pl)
        val table = pl.firstOrNull { specs[it.spec].type == "table" }
        val chairs = pl.filter { specs[it.spec].type == "chaise" }
        check("salle à manger : table et ${chairs.size} chaises", table != null && chairs.size >= 4)
        if (table != null) {
            val near = chairs.all { hypot(it.x - table.x, it.y - table.y) < 1.4f }
            check("salle à manger : chaises autour de la table", near)
            // chaque chaise regarde la table
            val facing = chairs.all { c ->
                val f = Furniture(0, "c", c.x, c.y, c.rotation, c.w, c.d, 1f, 0, 0)
                f.planToLocal(Vec2(table.x, table.y)).y > 0f
            }
            check("salle à manger : chaises tournées vers la table", facing)
        }
    }
    // ---------------- pièce en L
    run {
        val p = Project("t", "t"); val s = EditorState(p)
        s.addPolygon(listOf(Vec2(0f, 0f), Vec2(6f, 0f), Vec2(6f, 3f), Vec2(3f, 3f), Vec2(3f, 6f), Vec2(0f, 6f)))
        val face = p.rooms().first()
        val (specs, pl) = plan(p, face, "Séjour")
        verify("pièce en L", p, face, specs, pl)
        check("pièce en L : plusieurs meubles placés", pl.size >= 4)
    }
    // ---------------- meubles existants gardés
    run {
        val p = Project("t", "t"); val s = EditorState(p)
        s.addRect(Vec2(0f, 0f), Vec2(5f, 4f))
        s.snapping = true
        val sofa = s.addFurniture("canape", Vec2(2.5f, 0.6f))
        val face = p.rooms().first()
        val (specs, pl) = plan(p, face, "Salon")
        check("canapé existant : pas de deuxième canapé", specs.none { it.type == "canape" })
        val tb = pl.firstOrNull { specs[it.spec].type == "table_basse" }
        check("table basse placée devant le canapé existant", tb != null && sofa.planToLocal(Vec2(tb.x, tb.y)).let { it.y > 0f && abs(it.x) < 0.3f })
        val overl = pl.filter { specs[it.spec].type !in setOf("tapis") }.any { RoomPlanner.overlap(corners(it), sofa.corners()) }
        check("rien sur le canapé existant", !overl)
    }
    // ---------------- toute petite pièce
    run {
        val p = Project("t", "t"); val s = EditorState(p)
        s.addRect(Vec2(0f, 0f), Vec2(1.2f, 1.0f))
        val face = p.rooms().first()
        val (specs, pl) = plan(p, face, "WC")
        check("petite pièce : pas de plantage (${pl.size} placé)", true)
    }
    // ---------------- styles de pièce : JSON, sols et murs en 3D
    run {
        val p = Project("t", "t"); val s = EditorState(p)
        s.addRect(Vec2(0f, 0f), Vec2(4f, 4f))
        s.addRect(Vec2(4f, 0f), Vec2(8f, 4f))
        val rooms = p.rooms()
        check("deux pièces", rooms.size == 2)
        val a = rooms.minByOrNull { it.centroid.x }!!
        val look = RoomLooks.fromPreset(StylePresets.byId("japandi")!!)
        p.setStyle(a, 0, RoomStyle("", 0, 0f, 0f, look.label, "preset:japandi", look.wall, null, 0.5f, look.floor, look.floorTexture, 1.6f))
        val back = ProjectJson.fromJson(ProjectJson.toJson(p))
        val st = back.styleOf(back.rooms().minByOrNull { it.centroid.x }!!)
        check("style de pièce enregistré", st != null && st.label == "Japandi" && st.floorTexture == "b:parquet" && st.wallColor == look.wall)
        check("l'autre pièce n'a pas de style", back.styleOf(back.rooms().maxByOrNull { it.centroid.x }!!) == null)
        val scene = SceneBuilder.build(p, false, false, -1L, true, -1L, false)
        val floorBatches = scene.meshes.filter { m -> m.data.size >= 6 && m.data[1] in 0.001f..0.003f && m.data[4] > 0.9f }
        check("deux sols différents (${floorBatches.size})", floorBatches.size == 2 && floorBatches.any { it.tex == "b:parquet" })
        val wallBoxes = scene.boxes.filter { it.color == look.wall }
        check("murs de la pièce peints côté pièce (${wallBoxes.size} pans)", wallBoxes.size >= 4)
        // mur mitoyen : deux moitiés de couleurs différentes
        val shared = p.walls.first { w -> abs(w.a.x - 4f) < 0.01f && abs(w.b.x - 4f) < 0.01f }
        val onShared = scene.boxes.filter { b -> abs(b.model[12] - 4f) < 0.1f && b.model[13] > 0.3f }
        check("mur mitoyen en deux moitiés (${onShared.map { Integer.toHexString(it.color) }.toSet()})", onShared.map { it.color }.toSet().size == 2)
        // déplacement d'un mur : la pièce garde son style (point d'ancrage)
        s.moveNode(Vec2(0f, 0f), Vec2(-0.3f, 0f))
        p.revision++
        val a2 = p.rooms().minByOrNull { it.centroid.x }!!
        check("style retrouvé après modification des murs", p.styleOf(a2) != null)
        // ambiance d'inspirations
        val insp = Inspiration("i", "f", null, intArrayOf(0xFFF2EEE8.toInt(), 0xFFB58F66.toInt(), 0xFF5E5A54.toInt(), 0xFFD8CBB5.toInt()), floatArrayOf(0.4f, 0.3f, 0.1f, 0.2f), listOf("bois", "lin"), listOf(DetectedItem("canape", "Canapé", 0xFFD8CBB5.toInt(), 0.9f)), true)
        val lk = RoomLooks.fromInspirations(listOf(insp), emptyList())
        check("ambiance tirée de l'inspiration", lk != null && lk.items.isNotEmpty() && lk.floorTexture != null)
    }
    dbgChambre()
    println(if (fails == 0) "TOUS LES TESTS PIÈCES PASSENT" else "$fails ÉCHEC(S)")
}

fun dbgChambre() {
    val p = Project("t", "t"); val s = EditorState(p)
    s.addRect(Vec2(0f, 0f), Vec2(3.6f, 3.2f))
    s.addOpening(OpeningType.DOOR, Vec2(3.0f, 3.2f), 0.3f)
    s.addOpening(OpeningType.WINDOW, Vec2(1.8f, 0f), 0.3f)
    val face = p.rooms().first()
    val (specs, pl) = plan(p, face, "Chambre parentale")
    for (q in pl) println("      ${specs[q.spec].type} (${"%.2f".format(q.x)}, ${"%.2f".format(q.y)}) rot ${q.rotation} ${q.w}×${q.d}")
}
