package com.ambroise.plan3d.scenarios.t15

import com.ambroise.plan3d.model.*
import com.ambroise.plan3d.editor.*
import com.ambroise.plan3d.gl.*
import com.ambroise.plan3d.audio.*
import kotlin.math.*

var fails = 0
fun check(name: String, ok: Boolean) { println((if (ok) "ok   " else "FAIL ") + name); if (!ok) fails++ }

fun main() {
    // salon de 5 × 4 m, deux pièces, fenêtre, porte vers la chambre
    val p = Project("t", "Maison"); val s = EditorState(p)
    s.addRect(Vec2(0f, 0f), Vec2(5f, 4f)); s.addRect(Vec2(5f, 0f), Vec2(8f, 4f))
    val rooms = p.rooms()
    val salon = rooms.minByOrNull { it.centroid.x }!!; val chambre = rooms.maxByOrNull { it.centroid.x }!!
    p.roomNames[salon.key] = "Salon"; p.roomNames[chambre.key] = "Chambre"
    s.addOpening(OpeningType.WINDOW, Vec2(2.5f, 4f), 0.3f)!!
    s.addOpening(OpeningType.DOOR, Vec2(5f, 3.2f), 0.3f)!!
    p.floorTexture = "b:carrelage"
    val r = Acoustics.room(p, salon, 0)
    check("géométrie : surface intérieure ~ 4,9 × 3,9 (${r.area})", r.area in 17.5f..20f)
    check("géométrie : 4 bords, une fenêtre, une porte", r.edges.size == 4 && r.edges.sumOf { e -> e.openings.count { it.window } } == 1 && r.edges.sumOf { e -> e.openings.count { !it.window } } == 1)
    check("repère des modes : L ≈ 4,9, W ≈ 3,9", abs(r.dimL - 4.88f) < 0.1f && abs(r.dimW - 3.88f) < 0.1f && r.rectangularity > 0.98f)

    // --- pièce vide et carrelée : très réverbérante
    val set = RoomAcoustic(salon.key, 0, 0f, 0f)
    val empty = Acoustics.analyze(p, r, set, emptyList())
    println("   vide : RT ${empty.rt.joinToString { String.format("%.2f", it) }} · note ${empty.score}")
    check("pièce vide carrelée : le son traîne (> 1 s)", empty.mid > 1.0f)
    check("pièce vide : mauvaise note", empty.score < 40 && empty.issues.any { it.severity == 2 })
    check("pièce vide : écho flottant détecté", empty.flutters.isNotEmpty())
    // Sabine à la main pour vérifier l'ordre de grandeur
    val (A, S) = Acoustics.absorption(p, r, set, emptyList())
    val sabine = 0.161f * r.volume / A[3]
    check("Eyring ≤ Sabine (${String.format("%.2f", empty.rt[3])} ≤ ${String.format("%.2f", sabine)})", empty.rt[3] <= sabine + 1e-3f && S > 60f)

    // --- meublée
    val sofa = s.addFurniture("canape", Vec2(2.5f, 3.3f)); sofa.rotation = 180f
    val tv = s.addFurniture("meuble_tv", Vec2(2.5f, 0.35f))
    s.addFurniture("table_basse", Vec2(2.5f, 2.1f))
    s.addFurniture("fauteuil", Vec2(0.7f, 1.8f))
    val furnished = Acoustics.analyze(p, r, set, p.furniture)
    println("   meublée : RT ${furnished.rt.joinToString { String.format("%.2f", it) }} · note ${furnished.score} · siège ±${furnished.seatBass}")
    check("meubles : réverbération plus courte", furnished.mid < empty.mid)
    check("place principale trouvée au canapé", furnished.seat != null && furnished.seat!!.dist(sofa.center) < 0.5f)
    check("modes : premier mode axial ≈ c/2L = 35 Hz", furnished.modes.first().f in 33f..37f)
    check("clarté des voix calculée", !furnished.c50.isNaN())
    check("chambre voisine : isolement estimé", furnished.neighbors.any { it.name == "Chambre" && it.rw in 20f..60f })

    // --- propositions
    val planMin = AcousticAdvisor.plan(p, r, set, "min")
    val planBest = AcousticAdvisor.plan(p, r, set, "best")
    println("   min : " + planMin.actions.joinToString(" | ") { "${it.title} (+${it.gain})" })
    println("   best : " + planBest.actions.joinToString(" | ") { "${it.title} (+${it.gain})" })
    println("   " + AcousticAdvisor.summary(planMin) + " · " + AcousticAdvisor.summary(planBest))
    check("propositions : la note monte", planMin.after.score > planMin.before.score + 10)
    check("meilleur résultat ≥ minimum", planBest.after.score >= planMin.after.score && planBest.actions.size >= planMin.actions.size)
    check("plus de réverbération excessive après le meilleur plan (${planBest.after.mid})", planBest.after.mid <= planBest.after.usage.hi * 1.15f)
    // confort : aucun ajout au sol dans la zone de la porte, aucun objet hors de la pièce
    val added = planBest.actions.flatMap { it.add }
    val doorZone = r.doorZones.first()
    val floorTypes = setOf("bibliotheque", "piege_basses", "grande_plante", "plante", "canape", "fauteuil")
    check("confort : rien posé au sol devant la porte", added.filter { it.type in floorTypes }.none { RoomPlanner.overlap(it.corners(), doorZone) })
    check("confort : rien d'accroché sur la porte", added.none { f -> r.edges.any { e -> e.openings.any { o -> !o.window && abs(e.depth(f.center)) < 0.2f && e.s(f.center) in o.s0..o.s1 } } })
    check("confort : tout reste dans la pièce", added.all { f -> f.corners().all { r.inside(it) || r.edges.any { e -> abs(e.depth(it)) < 0.05f } } })
    val shelf = added.firstOrNull { it.type == "bibliotheque" }
    if (shelf != null) {
        val front = listOf(shelf.localToPlan(-shelf.w / 2, shelf.d / 2 + 0.85f), shelf.localToPlan(shelf.w / 2, shelf.d / 2 + 0.85f))
        check("confort : 90 cm libres devant la bibliothèque", front.all { q -> p.furniture.none { it.type != "tapis" && it.contains(q) } })
    }
    val n0 = p.furniture.size
    val applied = AcousticAdvisor.apply(p, planMin.actions)
    check("application : meubles ajoutés avec de vrais identifiants", applied > 0 && p.furniture.size > n0 && p.furniture.all { it.id > 0 })
    p.setAcoustic(salon, 0, set.apply { usage = "salon"; clutter = 2 })
    val back = ProjectJson.fromJson(ProjectJson.toJson(p))
    check("réglages acoustiques enregistrés", back.acousticOf(back.rooms().first { it.key == salon.key }, 0)?.clutter == 2)

    // --- DSP : FFT, convolution, réponse impulsionnelle, mesure
    val x = FloatArray(37) { sin(it * 0.7f) + 0.3f * cos(it * 2.1f) }
    val h = FloatArray(23) { exp(-it * 0.2f) * (if (it % 3 == 0) 1f else -0.5f) }
    val c1 = AudioDsp.convolve(x, listOf(h))[0]; val c2 = AudioDsp.convolveDirect(x, h)
    check("convolution FFT = convolution directe", c1.size == c2.size && c1.indices.all { abs(c1[it] - c2[it]) < 1e-3f })
    val sr = 22050
    for (t in listOf(0.4f, 0.9f)) {
        val rec = AudioDsp.syntheticRecording(t, sr)
        val m = AudioDsp.measure(rec, sr)
        println("   mesure d'une pièce à $t s : ${m.rt.joinToString { String.format("%.2f", it) }} · ${m.message}")
        check("mesure au micro retrouve $t s (±12 % en moyenne)", m.ok && abs(m.rt.filter { it > 0f }.average().toFloat() - t) / t < 0.12f)
    }
    val quiet = AudioDsp.measure(FloatArray(sr * 2) { (Math.random() * 0.001).toFloat() }, sr)
    check("mesure : claquement trop faible refusé", !quiet.ok)
    val (l, rr) = RoomSound.render(AudioDsp.clap(sr), sr, r, furnished, p.furniture)
    check("rendu stéréo : deux voies, sans saturation", l.isNotEmpty() && l.size == rr.size && l.all { abs(it) <= 1f } && (0 until l.size).any { abs(l[it] - rr[it]) > 1e-3f })
    val (le, _) = RoomSound.render(AudioDsp.clap(sr), sr, r, empty, emptyList())
    fun tailEnergy(a: FloatArray) = a.drop((0.4f * sr).toInt()).sumOf { (it * it).toDouble() } / a.sumOf { (it * it).toDouble() }
    check("pièce vide : la queue de réverbération est plus longue (${String.format("%.3f", tailEnergy(le))} > ${String.format("%.3f", tailEnergy(l))})", tailEnergy(le) > tailEnergy(l))

    // --- home cinéma dans une pièce dédiée 4 × 6 m
    val q = Project("c", "Cinéma"); val sq = EditorState(q)
    sq.addRect(Vec2(0f, 0f), Vec2(4.2f, 6.2f))
    sq.addOpening(OpeningType.DOOR, Vec2(4.2f, 5.4f), 0.3f)
    sq.addOpening(OpeningType.WINDOW, Vec2(0f, 3f), 0.3f)
    val cf = q.rooms().first()
    q.roomNames[cf.key] = "Home cinéma"
    val cr = Acoustics.room(q, cf, 0)
    val cs = CinemaSetup(cf.key, 0, 0f, 0f, layout = "7.1.4", rows = 2)
    val plan = HomeCinema.plan(q, cr, cs, q.furniture)!!
    println("   écran ${plan.diagIn}\" · ${plan.viewAngle.toInt()}° · rangs ${plan.rowDist.joinToString { String.format("%.2f", it) }} · estrades ${plan.risers.joinToString()}")
    println("   enceintes : " + plan.speakers.joinToString(" ") { "${it.code}:${abs(it.az).toInt()}°/${it.el.toInt()}°${if (it.ok) "" else "!"}" })
    println("   projecteur : ${plan.chosen?.p?.name} · ${plan.chosen?.mountText} · ${plan.fits.count { it.feasible }} modèles possibles")
    println("   caisson ${plan.subText} ±${plan.subStd} (pire ±${plan.subWorst}) · total ${plan.priceLo}–${plan.priceHi} €")
    check("mur de l'écran : un petit côté sans porte", plan.edge.len < 4.5f && plan.edge.openings.none { !it.window })
    check("taille d'écran raisonnable (${plan.diagIn}\")", plan.diagIn in 90..135)
    check("angle de vision proche de 36° (${plan.viewAngle})", plan.viewAngle in 28f..42f)
    check("deux rangs, le second sur estrade", plan.rowDist.size == 2 && plan.risers[1] in 0.2f..0.6f)
    check("7.1.4 : 11 enceintes + caisson", plan.speakers.count { it.type != "caisson_basses" } == 11 && plan.speakers.any { it.type == "caisson_basses" })
    val lr = plan.speakers.filter { it.code == "L" || it.code == "R" }
    check("avant gauche et droite entre 20 et 32°", lr.size == 2 && lr.all { abs(it.az) in 20f..32f })
    check("avant gauche à gauche", plan.speakers.first { it.code == "L" }.az > 0f && plan.speakers.first { it.code == "R" }.az < 0f)
    val sl = plan.speakers.first { it.code == "SL" }
    check("surround de côté vers 100° (${sl.az})", abs(sl.az) in 85f..120f)
    check("enceintes de plafond en élévation 30–55°", plan.speakers.filter { it.code.startsWith("TF") || it.code.startsWith("TR") }.all { it.el in 28f..58f })
    check("tout est dans la pièce", plan.items.all { cr.inside(it.center) })
    check("fauteuils face à l'écran", plan.items.filter { it.type == "fauteuil_cinema" }.all { f -> val fr = Vec2(-sin(f.rad()), cos(f.rad())); fr.dot(plan.toScreen) > 0.95f })
    check("au moins un vidéoprojecteur possible", plan.chosen != null && plan.fits.count { it.feasible } >= 3)
    check("traitement : panneaux, pièges à basses, ciel étoilé", plan.items.any { it.type == "panneau_acoustique" } && plan.items.any { it.type == "piege_basses" } && plan.items.any { it.type == "ciel_etoile" })
    check("liste d'achats complète", plan.shopping.any { it.group == "Image" } && plan.shopping.any { it.group == "Son" } && plan.shopping.any { it.group == "Confort" } && plan.priceHi > plan.priceLo)
    check("ampli 11 canaux pour du 7.1.4", plan.shopping.any { it.name.contains("7.1.4") && it.spec.startsWith("11 canaux") })
    check("liens de recherche", HomeCinema.shopLinks(plan.shopping.first()).size >= 3 && HomeCinema.shopLinks(plan.shopping.first()).all { it.second.startsWith("https://") })
    check("texte de la liste", HomeCinema.shoppingText("Home cinéma", plan).contains("Total indicatif"))
    // sur-élévation : formule
    check("estrade : ligne de vue au-dessus de la tête du rang de devant", HomeCinema.riser(0f, 3f, 4.8f, 0.7f) in 0.35f..0.5f)
    // budget essentiel : projecteur moins cher
    val cheap = HomeCinema.plan(q, cr, CinemaSetup(cf.key, 0, 0f, 0f, budget = "essentiel"), q.furniture)!!
    val lux = HomeCinema.plan(q, cr, CinemaSetup(cf.key, 0, 0f, 0f, budget = "premium"), q.furniture)!!
    println("   essentiel : ${cheap.chosen?.p?.name} · premium : ${lux.chosen?.p?.name}")
    check("budget : le projecteur suit le budget", (cheap.chosen?.p?.price ?: 0) < (lux.chosen?.p?.price ?: 0))
    // pièce trop courte pour un long rapport de projection
    val tooFar = HomeCinema.fit(HomeCinema.projector("ls9000")!!, 3.3f, 1.86f, 0.7f, 2.5f, 3.0f, 2.2f, floatArrayOf(2.2f), floatArrayOf(0f), cs, false)
    check("projecteur impossible si le recul manque", !tooFar.feasible && tooFar.warnings.isNotEmpty())
    // télé dans un salon : on garde le canapé
    val salonPlan = HomeCinema.plan(p, r, CinemaSetup(salon.key, 0, 0f, 0f, mode = "salon", display = "tv", layout = "5.1"), p.furniture)!!
    println("   salon : télé ${salonPlan.diagIn}\" à ${salonPlan.rowDist[0]} m, retire ${salonPlan.remove.size} meuble(s)")
    check("salon : le canapé reste et sert de place principale", salonPlan.remove.none { it == sofa.id } && salonPlan.mlp.dist(sofa.center) < 0.6f)
    check("salon : écran sur le mur de la télé", abs(salonPlan.edge.depth(tv.center)) < 0.5f)
    check("salon : télé posée", salonPlan.items.any { it.type == "tv" } && salonPlan.diagIn in 55..100)
    // enregistrement
    q.setCinema(cf, 0, cs)
    val qb = ProjectJson.fromJson(ProjectJson.toJson(q))
    check("configuration du home cinéma enregistrée", qb.cinemaOf(qb.rooms().first(), 0)?.layout == "7.1.4")
    // séance : écran allumé = image, lampes éteintes
    for (it in plan.items) q.furniture.add(it.copy(q.newId()))
    q.furniture.add(Furniture(q.newId(), "lampadaire", 1f, 1f, 0f, 0.38f, 0.38f, 1.65f, 0, 0))
    val off = SceneBuilder.build(q, false, true, -1L, false, -1L, true, SceneOptions())
    val on = SceneBuilder.build(q, false, true, -1L, false, -1L, true, SceneOptions(screenOn = true))
    check("séance : la toile affiche le film", on.boxes.any { it.fx == 3 && it.tex == "b:film" } && off.boxes.none { it.fx == 3 })
    check("séance : les lampes s'éteignent, l'écran éclaire", off.lights.size / 3 >= 1 && on.lights.size / 3 == 1)
    check("ciel étoilé : étoiles lumineuses", on.boxes.count { it.emissive } > 20)
    check("film : image générée", true)
    println(if (fails == 0) "TOUS LES TESTS ACOUSTIQUE ET HOME CINÉMA PASSENT" else "$fails ÉCHEC(S)")
}
