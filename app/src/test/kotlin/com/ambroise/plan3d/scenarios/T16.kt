package com.ambroise.plan3d.scenarios.t16

import com.ambroise.plan3d.model.*
import com.ambroise.plan3d.gl.*
import kotlin.math.*

var fails = 0
fun check(name: String, ok: Boolean) { println((if (ok) "ok   " else "FAIL ") + name); if (!ok) fails++ }

fun reachable(p: Project, li: Int, start: RoomDetector.Face): Set<String> {
    val rooms = p.roomsOf(li)
    val adj = HashMap<String, MutableSet<String>>()
    for (o in p.openingsOf(li)) {
        if (!(o.type == OpeningType.DOOR || (o.sill < 0.05f && o.width >= 0.8f))) continue
        val w = p.wallsOf(li).firstOrNull { it.id == o.wallId } ?: continue
        val c = w.a + (w.b - w.a) * o.t
        val n = w.dir.perp()
        val r1 = rooms.firstOrNull { Geo.pointInPolygon(c + n * (w.thickness / 2f + 0.3f), it.points) }
        val r2 = rooms.firstOrNull { Geo.pointInPolygon(c - n * (w.thickness / 2f + 0.3f), it.points) }
        if (r1 != null && r2 != null) { adj.getOrPut(r1.key) { HashSet() }.add(r2.key); adj.getOrPut(r2.key) { HashSet() }.add(r1.key) }
    }
    val seen = HashSet<String>(); val q = ArrayDeque<String>(); q.add(start.key); seen.add(start.key)
    while (q.isNotEmpty()) { val k = q.removeFirst(); for (nb in adj[k] ?: emptySet<String>()) if (seen.add(nb)) q.add(nb) }
    return seen
}

fun tourChecks(tag: String, v: HouseVariant, drone: Boolean, dur: Float) {
    val p = v.project
    val tour = AutoTour.plan(p, drone, dur)
    check("$tag : visite créée", tour != null)
    tour ?: return
    check("$tag : durée ${tour.plan.duration.toInt()} s ≈ $dur s", abs(tour.plan.duration - dur) < 0.5f)
    val kinds = tour.chapters.map { it.kind }
    println("   chapitres : " + tour.chapters.joinToString(" › ") { if (it.title.isEmpty()) it.kind else it.title })
    check("$tag : arrivée, pièces, jardin, fin", kinds.first() == "arrivee" && kinds.count { it == "piece" || it == "cinema" } >= 4 && "jardin" in kinds && kinds.last() == "fin")
    val secondary = listOf("douche", "bain", "dressing", "buanderie", "wc", "garage", "cellier", "placard", "rangement", "palier", "couloir", "dégagement", "entrée")
    val main = p.levels.indices.sumOf { li -> p.roomsOf(li).count { f -> val n = (p.roomNamesOf(li)[f.key] ?: "").lowercase(); f.area >= 3.2f && secondary.none { n.contains(it) } } }
    val visited = kinds.count { it == "piece" || it == "cinema" }
    val all = p.levels.indices.sumOf { li -> p.roomsOf(li).count { f -> val n = (p.roomNamesOf(li)[f.key] ?: "").lowercase(); f.area >= 3.2f && listOf("placard", "rangement", "palier", "couloir", "dégagement").none { n.contains(it) } } }
    if (dur >= 240f) check("$tag : toutes les pièces visitées ($visited / $all)", visited >= all - 1)
    else if (dur >= 120f) check("$tag : toutes les pièces principales visitées ($visited / $main)", visited >= main)
    else check("$tag : visite courte, pièces principales ($visited / $main)", visited >= min(main, 4))
    val badCh = tour.chapters.zipWithNext().filter { (a, b) -> !(a.t1 <= b.t0 + 1e-3f && a.t0 < a.t1) }
    check("$tag : chapitres dans l'ordre et sans trou" + badCh.joinToString { (a, b) -> " [${a.title}/${a.kind} ${a.t0}-${a.t1} → ${b.title} ${b.t0}]" }, badCh.isEmpty())
    check("$tag : chaque titre de pièce a une surface", tour.chapters.filter { it.kind == "piece" }.all { it.subtitle.contains("m²") && it.speech.contains("mètres carrés") })
    if (p.zones.any { it.type == "piscine" }) check("$tag : chapitre piscine", "piscine" in kinds)
    if (p.levels.indices.count { p.roomsOf(it).isNotEmpty() } > 1) check("$tag : passage à l'étage", "etage" in kinds)
    val hasCinema = p.levels.indices.any { li -> p.furnitureOf(li).any { it.type == "ecran_projection" } }
    if (hasCinema) check("$tag : séance dans le home cinéma", "cinema" in kinds)
    // échantillonnage
    var bad = 0; var jumps = 0; var outside = 0; var inRoomSamples = 0
    var prev: Shot? = null
    val dt = 1f / 30f
    var t = 0f
    while (t <= tour.plan.duration) {
        val s = tour.plan.at(t)
        if ((s.eye + s.target).any { it.isNaN() || it.isInfinite() } || s.fade !in -0.01f..1.01f || s.fov !in 30f..90f) bad++
        val pr = prev
        if (pr != null) {
            val d = sqrt((0..2).sumOf { ((s.eye[it] - pr.eye[it]) * (s.eye[it] - pr.eye[it])).toDouble() }).toFloat()
            if (d > 1.2f && s.fade < 0.9f && pr.fade < 0.9f) { jumps++; println("   saut à ${"%.2f".format(t)} s (${tour.chapterAt(t)?.title}/${tour.chapterAt(t)?.kind}) : ${"%.2f".format(d)} m, y ${"%.1f".format(s.eye[1])}") }
        }
        val ch = tour.chapterAt(t)
        if (ch != null && (ch.kind == "piece" || ch.kind == "cinema") && t > ch.t0 + 0.6f && s.fade < 0.5f) {
            inRoomSamples++
            val li = p.levels.indices.minByOrNull { abs(p.level(it).elevation + 1.2f - s.eye[1]) }!!
            val e = Vec2(s.eye[0], s.eye[2])
            if (p.roomsOf(li).none { Geo.pointInPolygon(e, it.points) }) outside++
            if (!drone && (s.eye[1] - p.level(li).elevation) !in 1.0f..1.8f) bad++
        }
        prev = s
        t += dt
    }
    check("$tag : caméra toujours valide", bad == 0)
    check("$tag : pas de saut d'image hors fondu ($jumps)", jumps == 0)
    check("$tag : dans les pièces, la caméra est à l'intérieur ($outside / $inRoomSamples)", inRoomSamples > 100 && outside <= inRoomSamples / 50)
}

fun main() {
    // ------------------------------------------------------------------ lecture du texte
    val (a, heardA) = HousePrompt.parse("Maison plain-pied de 140 m² avec 4 chambres dont une suite parentale, 2 salles de bain, cuisine ouverte avec îlot, un bureau, garage double, home cinéma 7 places en 7.1.4 écran 120 pouces, terrain de 30 x 40, piscine 10 x 4, jardin orienté sud-ouest, style scandinave")
    println("   compris : " + heardA.joinToString(" | "))
    check("prompt : 140 m², plain-pied", a.area == 140f && a.levels == 1)
    check("prompt : 4 chambres, suite, 2 salles d'eau au total", a.bedrooms == 4 && a.suite && a.bathrooms + 1 == 2)
    check("prompt : cuisine ouverte + îlot, bureau", a.openKitchen && a.island && a.office)
    check("prompt : garage double", a.garage && a.doubleGarage)
    check("prompt : home cinéma 7 places, 7.1.4, 120\"", a.cinema && !a.cinemaInLiving && a.cinemaSeats == 7 && a.cinemaLayout == "7.1.4" && a.cinemaScreen == 120)
    check("prompt : terrain 30 × 40, piscine 10 × 4", a.plotW == 30f && a.plotD == 40f && a.pool && a.poolW == 10f && a.poolD == 4f)
    check("prompt : jardin sud-ouest, style", a.garden == "sud-ouest" && a.style.isNotEmpty())
    check("prompt : fiche en 4 catégories", a.summary().map { it.first }.distinct().size >= 4)

    val (b, _) = HousePrompt.parse("une maison à étage de 180m2, T5, deux salles de bains, cuisine fermée, buanderie, salle de jeux, cinéma dans le salon, jardin à l'est, pas de piscine")
    check("prompt 2 : étage, 180 m², T5 = 4 chambres", b.levels == 2 && b.area == 180f && b.bedrooms == 4)
    check("prompt 2 : cuisine fermée, buanderie, salle de jeux", !b.openKitchen && b.laundry && b.playroom)
    check("prompt 2 : cinéma dans le salon, jardin à l'est, sans piscine", b.cinema && b.cinemaInLiving && b.garden == "est" && !b.pool)

    check("prompt 2 : libellé « à l'est »", HousePrompt.parse("jardin à l'est").second.any { it.contains("à l'est") })
    val (n0, _) = HousePrompt.parse("plain-pied sans garage, pas de bureau, aucune terrasse, sans home cinéma")
    check("prompt : négations (garage, bureau, terrasse, cinéma)", !n0.garage && !n0.office && !n0.terrace && !n0.cinema)
    val (c0, _) = HousePrompt.parse("petite maison trois chambres")
    check("prompt 3 : nombre en lettres", c0.bedrooms == 3)

    // ------------------------------------------------------------------ génération
    for ((tag, prog) in listOf("plain-pied" to a, "étage" to b)) {
        val t0 = System.currentTimeMillis()
        val vs = HouseGen.generate(prog)
        println("   $tag : ${vs.size} variantes en ${System.currentTimeMillis() - t0} ms · " + vs.joinToString { HouseGen.describe(it) })
        check("$tag : 3 variantes notées", vs.size == 3 && vs.zipWithNext().all { (x, y) -> x.score >= y.score })
        for (v in vs) {
            val p = v.project
            val gen = v.rooms.groupBy { it.level }
            val levelsOk = p.levels.indices.all { li -> p.roomsOf(li).size >= (gen[li]?.size ?: 0) - 1 }
            check("$tag/${v.id} : pièces détectées (${p.levels.indices.joinToString { "${p.roomsOf(it).size}/${gen[it]?.size ?: 0}" }})", levelsOk)
            check("$tag/${v.id} : surface ${v.area.toInt()} m² proche de ${prog.area.toInt()}", v.area in prog.area * 0.85f..prog.area * 1.3f)
            // accès
            for (li in p.levels.indices) {
                val rooms = p.roomsOf(li)
                if (rooms.isEmpty()) continue
                val start = if (li == 0) {
                    val front = p.openingsOf(0).filter { it.type == OpeningType.DOOR }.mapNotNull { o ->
                        val w = p.wallsOf(0).first { it.id == o.wallId }; val cc = w.a + (w.b - w.a) * o.t
                        rooms.firstOrNull { f -> Geo.pointInPolygon(cc + w.dir.perp() * 0.5f, f.points) || Geo.pointInPolygon(cc - w.dir.perp() * 0.5f, f.points) }
                    }.firstOrNull() ?: rooms[0]
                    front
                } else rooms.maxByOrNull { it.area }!!
                val reach = reachable(p, li, start)
                check("$tag/${v.id} niveau $li : toutes les pièces accessibles (${reach.size}/${rooms.size})", reach.size == rooms.size)
            }
            val names = p.levels.indices.flatMap { li -> p.roomsOf(li).map { (p.roomNamesOf(li)[it.key] ?: "?") } }
            check("$tag/${v.id} : ${names.count { it.startsWith("Chambre") || it.startsWith("Suite") }} chambres", names.count { it.startsWith("Chambre") || it.startsWith("Suite") } == prog.bedrooms)
            val windows = p.levels.indices.sumOf { li -> p.openingsOf(li).count { it.type == OpeningType.WINDOW } }
            val furn = p.levels.indices.sumOf { li -> p.furnitureOf(li).size }
            check("$tag/${v.id} : fenêtres ($windows) et meubles ($furn)", windows >= 6 && furn >= 30)
            check("$tag/${v.id} : pas de pièce en double", names.filter { it.startsWith("Salle de jeux") || it.startsWith("Bureau") || it.startsWith("Séjour") }.let { it.size == it.distinct().size })
            check("$tag/${v.id} : écran de home cinéma", p.levels.indices.any { li -> p.furnitureOf(li).any { it.type == "ecran_projection" } })
            check("$tag/${v.id} : jardin, terrasse, pelouse", listOf("terrasse", "pelouse").all { t -> p.zones.any { it.type == t } } || p.zones.size >= 3)
            if (prog.pool) check("$tag/${v.id} : piscine 10 × 4", p.zones.any { it.type == "piscine" && abs(it.area - 40f) < 2f })
            if (prog.levels == 2) {
                check("$tag/${v.id} : escalier au rez-de-chaussée", p.furnitureOf(0).any { it.type.startsWith("escalier") })
                check("$tag/${v.id} : étage avec pièces", p.levels.size >= 2 && p.roomsOf(1).size >= 3)
            }
        }
        tourChecks("$tag · visite à hauteur d'homme", vs[0], false, 120f)
        tourChecks("$tag · visite en drone", vs[1], true, 60f)
        tourChecks("$tag · visite longue", vs[2], false, 240f)
    }

    // ------------------------------------------------------------------ remeubler
    val v = HouseGen.generate(HousePrompt.parse("maison plain-pied 110 m² 3 chambres").first)[0]
    val p = v.project
    val salon = p.rooms().filter { (p.roomNames[it.key] ?: "").let { n -> n.contains("Séjour") || n.contains("Salon") } }.maxByOrNull { it.area }
    check("remeubler : séjour trouvé", salon != null)
    if (salon != null) {
        val before = p.furniture.filter { Geo.pointInPolygon(it.center, salon.points) }.map { "${it.type}@${it.x.roundToInt()},${it.y.roundToInt()},${it.rotation.roundToInt()}" }.sorted()
        var changed = false
        for (seed in 1..4) {
            val n = HouseGen.refurnish(p, salon, 0, seed)
            val after = p.furniture.filter { Geo.pointInPolygon(it.center, salon.points) }.map { "${it.type}@${it.x.roundToInt()},${it.y.roundToInt()},${it.rotation.roundToInt()}" }.sorted()
            if (n > 0 && after != before) changed = true
        }
        check("remeubler : la disposition change", changed)
        val after = p.furniture.filter { Geo.pointInPolygon(it.center, salon.points) }
        check("remeubler : le séjour reste meublé (${after.size})", after.size >= 4)
    }

    // ------------------------------------------------------------------ catalogue
    val fams = FurnitureCatalog.families.flatMap { it.second }
    check("catalogue : chaque catégorie a une famille", FurnitureCatalog.categories.all { it in fams })
    check("catalogue : meubles d'extérieur", FurnitureCatalog.isOutdoor("transat") || FurnitureCatalog.types.count { FurnitureCatalog.isOutdoor(it.id) } > 20)
    check("catalogue : canapé = intérieur", !FurnitureCatalog.isOutdoor("canape"))

    // ------------------------------------------------------------------ visite d'un projet sans pièce
    val empty = Project("e", "Vide")
    check("visite : projet vide → rien", AutoTour.plan(empty, false, 60f) == null)

    println(if (fails == 0) "TOUT OK" else "$fails ÉCHEC(S)")
}
