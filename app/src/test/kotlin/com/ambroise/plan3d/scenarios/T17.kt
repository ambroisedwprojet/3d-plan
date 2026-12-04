package com.ambroise.plan3d.scenarios.t17

import com.ambroise.plan3d.model.*
import com.ambroise.plan3d.gl.*
import kotlin.math.*

var fails = 0
fun check(name: String, ok: Boolean) { println((if (ok) "ok   " else "FAIL ") + name); if (!ok) fails++ }

fun faceAt(p: Project, li: Int, q: Vec2) = p.roomsOf(li).firstOrNull { Geo.pointInPolygon(q, it.points) }
fun nameAt(p: Project, li: Int, q: Vec2) = faceAt(p, li, q)?.let { p.roomNamesOf(li)[it.key] } ?: "?"

fun reach(p: Project, li: Int, start: RoomDetector.Face): Int {
    val rooms = p.roomsOf(li)
    val adj = HashMap<String, MutableSet<String>>()
    for (o in p.openingsOf(li)) {
        if (!(o.type == OpeningType.DOOR || (o.sill < 0.05f && o.width >= 0.8f))) continue
        val w = p.wallsOf(li).firstOrNull { it.id == o.wallId } ?: continue
        val c = w.a + (w.b - w.a) * o.t; val n = w.dir.perp()
        val r1 = rooms.firstOrNull { Geo.pointInPolygon(c + n * (w.thickness / 2f + 0.3f), it.points) }
        val r2 = rooms.firstOrNull { Geo.pointInPolygon(c - n * (w.thickness / 2f + 0.3f), it.points) }
        if (r1 != null && r2 != null) { adj.getOrPut(r1.key) { HashSet() }.add(r2.key); adj.getOrPut(r2.key) { HashSet() }.add(r1.key) }
    }
    val seen = HashSet<String>(); val q = ArrayDeque<String>(); q.add(start.key); seen.add(start.key)
    while (q.isNotEmpty()) { val k = q.removeFirst(); for (nb in adj[k] ?: emptySet<String>()) if (seen.add(nb)) q.add(nb) }
    return seen.size
}

fun overlap(a: List<Vec2>, b: List<Vec2>, m: Float = 0.03f): Boolean {
    val ba = Bounds.of(a)!!; val bb = Bounds.of(b)!!
    return ba.minX < bb.maxX - m && ba.maxX > bb.minX + m && ba.minY < bb.maxY - m && ba.maxY > bb.minY + m
}

fun stairChecks(tag: String, v: HouseVariant, type: String, place: String) {
    val p = v.project
    val st = p.furnitureOf(0).firstOrNull { it.type.startsWith("escalier") }
    val cat = mapOf("droit" to "escalier_droit", "suspendu" to "escalier_suspendu", "quart" to "escalier_quart", "helico" to "escalier_helico")[type]
    check("$tag : escalier ${st?.type}", st != null && st.type == cat)
    st ?: return
    val c = st.center
    val room0 = nameAt(p, 0, c)
    val want = mapOf("entree" to "Entrée", "sejour" to "Séjour", "couloir" to "Couloir")[place]!!
    check("$tag : escalier dans « $room0 »", room0.startsWith(want))
    val room1 = nameAt(p, 1, c)
    check("$tag : à l'étage, trémie dans le « $room1 »", room1 == "Palier")
    // le palier au-dessus couvre toute la trémie
    val pal = faceAt(p, 1, c)
    fun edgeDist(q: Vec2, pts: List<Vec2>) = pts.indices.minOf { Geo.distToSegment(q, pts[it], pts[(it + 1) % pts.size]) }
    check("$tag : trémie entièrement dans le palier", pal != null && st.corners().all { Geo.pointInPolygon(it, pal.points) || edgeDist(it, pal.points) < 0.15f })
    // pièces accessibles
    val rooms0 = p.roomsOf(0)
    val front = p.openingsOf(0).filter { it.type == OpeningType.DOOR }.mapNotNull { o ->
        val w = p.wallsOf(0).first { it.id == o.wallId }; val cc = w.a + (w.b - w.a) * o.t
        val a = rooms0.firstOrNull { Geo.pointInPolygon(cc + w.dir.perp() * 0.5f, it.points) }; val b = rooms0.firstOrNull { Geo.pointInPolygon(cc - w.dir.perp() * 0.5f, it.points) }
        if ((a == null) != (b == null)) a ?: b else null
    }.firstOrNull()
    check("$tag : porte d'entrée", front != null)
    if (front != null) check("$tag : rez-de-chaussée accessible (${reach(p, 0, front)}/${rooms0.size})", reach(p, 0, front) == rooms0.size)
    if (pal != null) check("$tag : étage accessible (${reach(p, 1, pal)}/${p.roomsOf(1).size})", reach(p, 1, pal) == p.roomsOf(1).size)
    // rien sur l'escalier, rien dans la trémie, pas de porte ni de fenêtre contre lui
    val clash0 = p.furnitureOf(0).filter { it !== st && !it.type.startsWith("tapis") && overlap(it.corners(), st.corners()) }
    check("$tag : aucun meuble sur l'escalier ${clash0.map { it.type }}", clash0.isEmpty())
    val clash1 = p.furnitureOf(1).filter { overlap(it.corners(), st.corners()) }
    check("$tag : aucun meuble dans la trémie ${clash1.map { it.type }}", clash1.isEmpty())
    val sb = Bounds.of(st.corners())!!
    for (li in 0..1) {
        val bad = p.openingsOf(li).filter { o ->
            val w = p.wallsOf(li).first { it.id == o.wallId }; val cc = w.a + (w.b - w.a) * o.t; val e = w.dir
            val a = cc - e * (o.width / 2f); val b = cc + e * (o.width / 2f)
            val mx = min(a.x, b.x); val Mx = max(a.x, b.x); val my = min(a.y, b.y); val My = max(a.y, b.y)
            Mx > sb.minX + 0.02f && mx < sb.maxX - 0.02f && My > sb.minY - 0.15f && my < sb.maxY + 0.15f && (o.type == OpeningType.DOOR || li == 0)
        }
        check("$tag : niveau $li, pas d'ouverture contre l'escalier (${bad.size})" + bad.joinToString { o -> val w = p.wallsOf(li).first { it.id == o.wallId }; val cc = w.a + (w.b - w.a) * o.t; " ${o.type} ${"%.2f".format(o.width)} à (${"%.2f".format(cc.x)}, ${"%.2f".format(cc.y)}) escalier [${"%.2f".format(sb.minX)}-${"%.2f".format(sb.maxX)}]×[${"%.2f".format(sb.minY)}-${"%.2f".format(sb.maxY)}]" }, bad.isEmpty())
    }
    // l'étage ne déborde pas du rez-de-chaussée
    val b0 = Bounds.of(p.wallsOf(0).filter { it.kind == "mur" }.flatMap { listOf(it.a, it.b) })!!
    val b1 = Bounds.of(p.wallsOf(1).filter { it.kind == "mur" }.flatMap { listOf(it.a, it.b) })!!
    check("$tag : étage posé sur le rez-de-chaussée", b1.minX >= b0.minX - 0.05f && b1.maxX <= b0.maxX + 0.05f)
    val tour = AutoTour.plan(p, false, 120f)
    check("$tag : visite auto", tour != null && tour.chapters.any { it.kind == "etage" })
}

fun main() {
    // ------------------------------------------------------------------ texte
    val (a, got) = HousePrompt.parse("maison 160 m² 4 chambres avec un escalier hélicoïdal dans le séjour")
    println("   " + got.joinToString(" | "))
    check("texte : escalier → maison à étage", a.levels == 2)
    check("texte : hélicoïdal dans le séjour", a.stairType == "helico" && a.stairPlace == "sejour")
    val (b, _) = HousePrompt.parse("à étage, escalier quart tournant dans l'entrée")
    check("texte : quart tournant dans l'entrée", b.stairType == "quart" && b.stairPlace == "entree")
    val (c, _) = HousePrompt.parse("maison r+1 avec escalier suspendu au fond du couloir")
    check("texte : suspendu dans le couloir", c.stairType == "suspendu" && c.stairPlace == "couloir")
    val (d, _) = HousePrompt.parse("escalier en colimaçon dans le salon")
    check("texte : colimaçon dans le salon", d.stairType == "helico" && d.stairPlace == "sejour")
    check("fiche : escalier dans le résumé", a.summary().first().second.contains("hélicoïdal"))

    // ------------------------------------------------------------------ escaliers : tous les types, tous les emplacements
    for (open in listOf(true, false)) for (type in listOf("droit", "suspendu", "quart", "helico")) for (place in listOf("entree", "sejour", "couloir")) {
        val prog = HousePrompt.parse("maison à étage 170 m², 4 chambres, " + (if (open) "cuisine ouverte" else "cuisine fermée") + ", bureau").first
        prog.stairType = type; prog.stairPlace = place
        val vs = HouseGen.generate(prog)
        check("${if (open) "ouverte" else "fermée"}/$type/$place : 3 variantes (${vs.joinToString { "${it.id} ${it.area.toInt()} m²" }})", vs.size == 3)
        for (v in vs) stairChecks("${if (open) "ouverte" else "fermée"}/$type/$place/${v.id}", v, type, place)
    }

    // ------------------------------------------------------------------ inspirations
    fun insp(id: String, pal: List<Long>, w: List<Float>, tags: List<String>, items: List<Pair<String, Float>>, ai: FloatArray?) =
        Inspiration(id, "$id.jpg", "https://pin.it/$id", pal.map { it.toInt() }.toIntArray(), w.toFloatArray(), tags,
            items.map { DetectedItem(it.first, FurnitureCatalog.byId(it.first).label, 0xFF888888.toInt(), it.second) }, true, 0L, ai)
    val ext = insp("ext", listOf(0xFF8EC5E8, 0xFFD9C7A8, 0xFF5E8C3A, 0xFF2E3135, 0xFF4FB3D9), listOf(0.3f, 0.25f, 0.2f, 0.1f, 0.15f),
        listOf("Sky", "Building", "Swimming pool", "Rock", "bois"), listOf("parasol" to 0.6f, "arbuste" to 0.5f), null)
    val liv = insp("liv", listOf(0xFFF4F1EA, 0xFFC49A6C, 0xFF9AA58A, 0xFF222222), listOf(0.4f, 0.3f, 0.2f, 0.1f), listOf("bois", "lin"),
        listOf("fauteuil" to 0.7f, "lampadaire" to 0.6f, "plante" to 0.8f, "cheminee" to 0.55f), floatArrayOf(0.05f, 0.05f, 0.1f, 0.1f, 0.7f, 0.05f, 0.05f, 0.1f, 0.8f))
    val bath = insp("bath", listOf(0xFFEDEAE4, 0xFF5F8F7A, 0xFFB08A60), listOf(0.5f, 0.3f, 0.2f), listOf("carrelage"), listOf("plante" to 0.6f),
        floatArrayOf(0.1f, 0.1f, 0.5f, 0.2f, 0.1f, 0.85f, 0.05f, 0.05f, 0.05f))
    check("inspi : extérieur deviné", HouseInspi.guessTarget(ext) == "exterieur")
    check("inspi : séjour deviné", HouseInspi.guessTarget(liv) == "sejour")
    check("inspi : salle de bain devinée", HouseInspi.guessTarget(bath) == "sdb")
    val gis = listOf(ext, liv, bath).map { GenInspiration(it, HouseInspi.guessTarget(it)) }
    val el = HouseInspi.exterior(gis)
    println("   extérieur : " + el?.describe())
    check("inspi : façade en pierre", el?.facadeTexture == "b:pierre")
    check("inspi : menuiseries foncées", el?.frameColor != null && ColorTools.hsl(el.frameColor!!)[2] < 0.3f)
    check("inspi : terrasse bois, piscine bleue, haie, parasol", el?.terrace == "bois" && el.poolColor != null && ColorTools.hsl(el.poolColor!!)[0] in 180f..230f && el.hedge == true && "parasol" in el.items)
    println("   " + HouseInspi.describe(gis).joinToString("\n   "))
    check("inspi : résumé lisible", HouseInspi.describe(gis).size >= 3)

    val prog = HousePrompt.parse("maison plain-pied 130 m², 3 chambres, cuisine ouverte, piscine 8 x 4, terrasse").first
    prog.inspirations.addAll(gis)
    check("fiche : inspirations dans le résumé", prog.summary().any { it.first.contains("Inspirations") })
    check("copie de la fiche garde les inspirations", prog.copy().inspirations.size == 3)
    val v = HouseGen.generate(prog)[0]
    val p = v.project
    check("maison : façade et menuiseries", p.facadeTexture == "b:pierre" && p.frameColor != null)
    check("maison : terrasse en bois", p.zones.any { it.type == "terrasse" && it.material == "bois" })
    check("maison : couleur de la piscine", p.zones.any { it.type == "piscine" && it.props["couleur"]?.toLongOrNull()?.toInt() == el!!.poolColor })
    check("maison : haie autour", p.walls.any { it.kind == "haie" })
    check("maison : parasol posé au jardin", p.furniture.any { it.type == "parasol" })
    val salon = p.rooms().filter { (p.roomNames[it.key] ?: "").startsWith("Séjour") }.maxByOrNull { it.area }!!
    val sst = p.styleOf(salon, 0)
    check("maison : séjour aux couleurs de son inspi (${sst?.label}, ${sst?.source})", sst?.source?.startsWith("insp:liv") == true)
    val inSalon = p.furniture.filter { Geo.pointInPolygon(it.center, salon.points) }.map { it.type }
    check("maison : meubles repérés ajoutés au séjour (${inSalon.filter { it in setOf("fauteuil", "lampadaire", "cheminee") }})", "cheminee" in inSalon || inSalon.count { it == "fauteuil" } >= 1)
    val bathFace = p.rooms().firstOrNull { (p.roomNames[it.key] ?: "").startsWith("Salle de bain") }
    check("maison : salle de bain d'après son inspi", bathFace != null && p.styleOf(bathFace, 0)?.source?.startsWith("insp:bath") == true)
    val chambre = p.rooms().firstOrNull { (p.roomNames[it.key] ?: "").startsWith("Chambre") }
    check("maison : chambres au style le plus proche (${chambre?.let { p.styleOf(it, 0)?.label }})", chambre != null && p.styleOf(chambre, 0)?.label == "Scandinave")
    check("maison : inspis rangées dans le projet", p.inspirations.size == 3)
    val back = ProjectJson.fromJson(ProjectJson.toJson(p))
    check("enregistrement : façade, matière, menuiseries", back.facadeColor == p.facadeColor && back.facadeTexture == "b:pierre" && back.frameColor == p.frameColor)
    check("notes : d'après tes inspis", v.notes.any { it.startsWith("D'après tes inspis") })

    // sans inspiration : rien ne change
    val plain = HouseGen.generate(HousePrompt.parse("maison plain-pied 100 m² 2 chambres").first)[0].project
    check("sans inspiration : pas de façade imposée", plain.facadeColor == null && plain.facadeTexture == null && plain.frameColor == null)

    println(if (fails == 0) "TOUS LES TESTS ESCALIERS ET INSPIRATIONS PASSENT" else "$fails ÉCHEC(S)")
}
