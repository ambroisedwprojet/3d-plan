package com.ambroise.plan3d.ui

import android.content.Intent
import android.net.Uri
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import com.ambroise.plan3d.gl.SceneBuilder
import com.ambroise.plan3d.gl.SceneOptions
import com.ambroise.plan3d.model.AcResult
import com.ambroise.plan3d.model.AcRoom
import com.ambroise.plan3d.model.Acoustics
import com.ambroise.plan3d.model.CinemaPlan
import com.ambroise.plan3d.model.CinemaSetup
import com.ambroise.plan3d.model.Furniture
import com.ambroise.plan3d.model.HomeCinema
import com.ambroise.plan3d.model.ProjectJson
import com.ambroise.plan3d.model.RoomStyle
import java.util.Locale
import kotlin.math.abs

/**
 * Configurateur de home cinéma : écran ou télé à la bonne taille, vidéoprojecteurs conseillés,
 * enceintes aux angles recommandés, caissons simulés, fauteuils et estrades, traitement acoustique,
 * ambiance (ciel étoilé, murs sombres) et liste d'achats avec liens de recherche.
 */
class HomeCinemaActivity : RoomToolActivity() {

    override val titleText = "🎬  Home cinéma"
    override val applyText = "✔  Installer dans la pièce"

    private lateinit var room: AcRoom
    private lateinit var set: CinemaSetup
    private var plan: CinemaPlan? = null
    private var acoustic: AcResult? = null
    private var seance = false
    private var seatView = false
    private var showAllProjectors = false
    private lateinit var seanceBtn: Button
    private lateinit var seatBtn: Button
    private var computeId = 0

    override fun onReady() {
        val f = face()!!
        room = Acoustics.room(project, f, li)
        set = project.cinemaOf(f, li)?.copy() ?: CinemaSetup(f.key, li, f.centroid.x, f.centroid.y).apply {
            val types = Acoustics.furnitureIn(room, project.furnitureOf(li)).map { it.type }
            if ("canape" in types || "canape_angle" in types || roomName.lowercase(Locale.FRANCE).contains("salon")) { mode = "salon"; darkWalls = false; stars = false; angle = 30 }
        }
        seanceBtn = ctrlButton("🍿  Séance") { seance = !seance; refreshCtrl(); refreshPreview() }
        seatBtn = ctrlButton("💺  Vue du fauteuil") { seatView = !seatView; refreshCtrl(); if (seatView) seatCamera() else frame() }
        ctrlButton("⤢  Recentrer") { seatView = false; refreshCtrl(); frame() }
        recompute()
    }

    private fun refreshCtrl() {
        Ui.styleButton(seanceBtn, if (seance) Ui.Style.CHIP_ON else Ui.Style.CHIP)
        Ui.styleButton(seatBtn, if (seatView) Ui.Style.CHIP_ON else Ui.Style.CHIP)
    }

    private fun furnitureAfter(pl: CinemaPlan): List<Furniture> =
        project.furnitureOf(li).filter { it.id !in pl.remove } + pl.items

    private fun recompute() {
        val id = ++computeId
        setStatus("Calcul du home cinéma…")
        val s = set.copy()
        background({
            val pl = HomeCinema.plan(project, room, s, project.furnitureOf(li))
            val ac = pl?.let {
                val a = Acoustics.settingsFor(project, face()!!, li).apply { usage = "cinema" }
                Acoustics.analyze(project, room, a, furnitureAfter(it))
            }
            pl to ac
        }) { (pl, ac) ->
            if (id != computeId) return@background
            setStatus(null)
            plan = pl
            acoustic = ac
            buildPanel()
            refreshPreview()
            if (seatView) seatCamera()
        }
    }

    private fun change(block: () -> Unit) { block(); recompute() }

    // ================================================================== panneau

    private fun buildPanel() {
        panel.removeAllViews()
        val pl = plan
        if (pl == null) {
            text("Cette pièce est trop petite pour un home cinéma (il faut au moins 2,4 m entre l'écran et le fond).", 14.5f, Palette.DANGER, true)
            return
        }
        val head = card()
        val nSeats = pl.seats.size
        head.addView(Ui.text(this, "${if (set.display == "tv") "Télé" else "Écran"} ${pl.diagIn}\" · ${set.layout} · $nSeats place${if (nSeats > 1) "s" else ""}", 22f, Palette.TEXT, true))
        head.addView(Ui.text(this, "À ${f1(pl.rowDist[(pl.rowDist.size - 1) / 2])} m de l'écran, image sur ${pl.viewAngle.toInt()}° de ton champ de vision", 13.5f))
        pl.chosen?.let { head.addView(Ui.text(this, "📽️ ${it.p.name} · ${it.mountText}", 13.5f, Palette.TEXT_SOFT)) }
        acoustic?.let { head.addView(Ui.text(this, "🔊 Acoustique une fois installé : ${it.score}/100 · ${f2(it.mid)} s (idéal 0,2–0,4 s)", 13.5f, Palette.TEXT_SOFT)) }
        head.addView(Ui.text(this, "💶 Budget indicatif : ${fmtEur(pl.priceLo)} à ${fmtEur(pl.priceHi)}", 14.5f, Palette.ACCENT, true))
        add(head, 6)

        section("Pièce")
        chips(listOf("dedie" to "🎬 Pièce dédiée", "salon" to "🛋️ Dans mon salon"), set.mode, 2) { v -> change { set.mode = v; if (v == "salon") { set.darkWalls = false; set.stars = false; if (set.angle > 30) set.angle = 30 } } }
        text(if (set.mode == "salon") "On garde tes meubles : le canapé devient la place principale, on ajoute écran, enceintes et traitement là où ça ne gêne pas."
        else "On vide la pièce (sauf les meubles verrouillés) et on l'aménage entièrement pour le cinéma.", 12.5f, Palette.TEXT_SOFT)

        section("Image")
        chips(listOf("projecteur" to "📽️ Vidéoprojecteur", "tv" to "📺 Télévision"), set.display, 2) { v -> change { set.display = v; set.diag = 0f } }
        val sizes = if (set.display == "tv") listOf(0, 65, 75, 85, 98) else listOf(0, 100, 110, 120, 135, 150)
        chips(sizes.map { (if (it == 0) "0" else it.toString()) to (if (it == 0) "Taille auto" else "$it\"") }, if (set.diag <= 0f) "0" else set.diag.toInt().toString()) { v -> change { set.diag = v.toFloat() } }
        if (set.display != "tv") chips(listOf("16:9" to "16:9 (télé, séries)", "2.35" to "2,35:1 (cinémascope)"), set.aspect, 2) { v -> change { set.aspect = v } }
        chips(listOf("30" to "30° confort", "36" to "36° immersion", "40" to "40° cinéma"), set.angle.toString()) { v -> change { set.angle = v.toInt() } }
        buttons(Ui.button(this, "↻  Mettre l'écran sur un autre mur") { change { nextWall() } })

        if (set.display != "tv") projectorSection(pl)

        section("Son")
        chips(HomeCinema.layouts.map { it to it }, set.layout, 4) { v -> change { set.layout = v } }
        text("${HomeCinema.channels(set.layout)} enceintes + caisson. Le dernier chiffre = enceintes au plafond (Dolby Atmos).", 12f, Palette.TEXT_SOFT)
        chips(listOf("colonnes" to "Colonnes", "pieds" to "Sur pieds", "encastrees" to "Encastrées"), set.speakers) { v -> change { set.speakers = v } }
        chips(listOf("1" to "1 caisson", "2" to "2 caissons"), set.subs.toString(), 2) { v -> change { set.subs = v.toInt() } }
        val c = card()
        for (s in pl.speakers) {
            val angle = if (s.type == "caisson_basses") "" else if (s.type == "enceinte_plafond") " · élévation ${s.el.toInt()}°" else " · ${abs(s.az).toInt()}°"
            c.addView(Ui.text(this, "${if (s.ok) "✓" else "⚠️"}  ${s.label}$angle · ${f1(s.dist)} m", 13f, if (s.ok) Palette.TEXT else Palette.DANGER))
        }
        c.addView(Ui.text(this, "Caisson ${pl.subText} : simulation des basses aux places assises (±${f1(pl.subStd)} dB).", 12f, Palette.TEXT_SOFT))
        c.addView(Ui.text(this, "L'ampli compensera les distances et le niveau de chaque enceinte (calibrage automatique au micro).", 12f, Palette.TEXT_SOFT))
        add(c)

        if (set.mode == "dedie") {
            section("Places")
            chips(listOf("1" to "1 rang", "2" to "2 rangs", "3" to "3 rangs"), set.rows.toString()) { v -> change { set.rows = v.toInt() } }
            chips(listOf("fauteuils" to "💺 Fauteuils inclinables", "canape" to "🛋️ Canapés"), set.seating, 2) { v -> change { set.seating = v } }
        }

        section("Acoustique et ambiance")
        toggle("Panneaux aux premières réflexions", set.panels) { set.panels = it }
        toggle("Pièges à basses dans les angles", set.traps) { set.traps = it }
        toggle("Diffuseur sur le mur du fond", set.diffuser) { set.diffuser = it }
        toggle(if (set.stars && set.mode == "dedie") "Nuage acoustique (le ciel étoilé en fait office)" else "Nuage acoustique au plafond", set.cloud) { set.cloud = it }
        toggle("Tapis épais", set.rug) { set.rug = it }
        toggle("Rideaux occultants", set.curtains) { set.curtains = it }
        if (set.mode == "dedie") {
            toggle("Murs sombres (meilleur contraste)", set.darkWalls) { set.darkWalls = it }
            toggle("Ciel étoilé au plafond", set.stars) { set.stars = it }
        }

        section("Budget")
        chips(HomeCinema.budgets, set.budget) { v -> change { set.budget = v; set.projector = "" } }

        section("Vérifications")
        for (i in pl.checks) {
            val cc = card()
            cc.addView(Ui.text(this, "${when (i.severity) { 2 -> "🔴"; 1 -> "🟠"; else -> "🟢" }}  ${i.title}", 14f, Palette.TEXT, true))
            cc.addView(Ui.text(this, i.text, 12.5f, Palette.TEXT_SOFT))
            add(cc)
        }
        acoustic?.let { ac -> ac.issues.filter { it.severity >= 1 }.take(3).forEach { i ->
            val cc = card()
            cc.addView(Ui.text(this, "🟠  ${i.title}", 14f, Palette.TEXT, true))
            cc.addView(Ui.text(this, i.text, 12.5f, Palette.TEXT_SOFT))
            add(cc)
        } }

        shoppingSection(pl)

        section("Après l'installation")
        text("Le bouton « ✔ Installer » pose tout dans la pièce (ta version « avant » est gardée). Ensuite, dans le mode 🎬 Cinéma, le bouton 🍿 Séance éteint les lumières et allume l'écran.", 12.5f, Palette.TEXT_SOFT)
        summary.text = "$roomName · ${pl.diagIn}\" · ${set.layout} · ${nSeats} places\n${fmtEur(pl.priceLo)} – ${fmtEur(pl.priceHi)}"
    }

    private fun toggle(label: String, value: Boolean, onSet: (Boolean) -> Unit) {
        val cb = CheckBox(this).apply {
            text = label
            textSize = 14f
            setTextColor(Palette.TEXT)
            isChecked = value
            setOnCheckedChangeListener { _, v -> onSet(v); recompute() }
        }
        add(cb, 2)
    }

    private fun nextWall() {
        val pl = plan ?: return
        val edges = room.edges.filter { it.len >= 1.8f }
        if (edges.isEmpty()) return
        val i = edges.indexOfFirst { it.index == pl.edge.index }
        set.wall = edges[(i + 1) % edges.size].index
    }

    private fun projectorSection(pl: CinemaPlan) {
        section("Vidéoprojecteurs conseillés")
        text("Classés pour ta pièce : recul, taille d'écran (${f2(pl.screenW)} m de large), lumière et budget. Prix relevés début décembre 2026, à vérifier.", 12f, Palette.TEXT_SOFT)
        val ok = pl.fits.filter { it.feasible }
        val list = if (showAllProjectors) pl.fits else ok.take(4)
        for (fit in list) {
            val c = card()
            val chosen = pl.chosen?.p?.id == fit.p.id
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(Ui.text(this, (if (chosen) "⭐ " else "") + fit.p.name, 15f, if (fit.feasible) Palette.TEXT else Palette.TEXT_SOFT, true), Ui.lp(0, -2, 1f))
            row.addView(Ui.text(this, fmtEur(fit.p.price), 14f, Palette.ACCENT, true))
            c.addView(row)
            c.addView(Ui.text(this, "${fit.p.tech} · ${fit.p.lumens} ${fit.p.lumenNote} · rapport de projection ${fit.p.throwText}", 12.5f, Palette.TEXT_SOFT))
            c.addView(Ui.text(this, "📍 ${fit.mountText}" + if (fit.feasible) String.format(Locale.FRANCE, " · luminosité ≈ %.0f fL", fit.fL) else "", 12.5f))
            for (r in fit.reasons.take(3)) c.addView(Ui.text(this, "✓ $r", 12.5f, 0xFF2E9E5B.toInt()))
            c.addView(Ui.text(this, "+ ${fit.p.pros}", 12f, Palette.TEXT_SOFT))
            c.addView(Ui.text(this, "− ${fit.p.cons}", 12f, Palette.TEXT_SOFT))
            for (w in fit.warnings.take(2)) c.addView(Ui.text(this, "⚠️ $w", 12.5f, Palette.DANGER))
            val bs = ArrayList<Button>()
            if (fit.feasible && !chosen) bs.add(Ui.button(this, "Choisir") { change { set.projector = fit.p.id } }.apply { textSize = 13f })
            bs.add(Ui.button(this, "🔎  Voir les prix") { open("https://www.google.com/search?tbm=shop&q=" + Uri.encode(fit.p.name + " vidéoprojecteur")) }.apply { textSize = 13f })
            c.addView(Ui.buttonRow(this, *bs.toTypedArray()), Ui.lp(-1, -2).apply { topMargin = dp(6) })
            add(c)
        }
        if (!showAllProjectors && pl.fits.size > list.size) buttons(Ui.button(this, "Voir les ${pl.fits.size} modèles du catalogue") { showAllProjectors = true; buildPanel() })
        if (ok.isEmpty()) text("Aucun modèle ne tient dans cette pièce avec cet écran : choisis un écran plus petit ou la télévision.", 13f, Palette.DANGER, true)
    }

    private fun shoppingSection(pl: CinemaPlan) {
        section("Liste d'achats · ${fmtEur(pl.priceLo)} à ${fmtEur(pl.priceHi)}")
        text("Fourchettes indicatives selon le budget « ${HomeCinema.budgets.first { it.first == set.budget }.second} ». Chaque bouton lance la recherche sur le site.", 12f, Palette.TEXT_SOFT)
        for ((g, items) in pl.shopping.groupBy { it.group }) {
            text(g, 14f, Palette.ACCENT, true, 12)
            for (it in items) {
                val c = card()
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                row.addView(Ui.text(this, (if (it.qty > 1) "${it.qty} × " else "") + it.name, 14f, Palette.TEXT, true), Ui.lp(0, -2, 1f))
                row.addView(Ui.text(this, if (it.lo == it.hi) fmtEur(it.lo) else "${it.lo}–${it.hi} €", 13f, Palette.TEXT_SOFT, true))
                c.addView(row)
                c.addView(Ui.text(this, it.spec, 12.5f, Palette.TEXT_SOFT))
                val links = HomeCinema.shopLinks(it).map { (label, url) -> Ui.button(this, label, Ui.Style.CHIP) { open(url) }.apply { textSize = 11.5f } }
                c.addView(Ui.buttonRow(this, *links.toTypedArray()), Ui.lp(-1, -2).apply { topMargin = dp(6) })
                add(c)
            }
        }
        buttons(Ui.button(this, "📤  Partager la liste", Ui.Style.PRIMARY) {
            val txt = HomeCinema.shoppingText(roomName, pl)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, txt), "Partager la liste"))
        })
    }

    private fun open(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) { Ui.toast(this, "Aucun navigateur pour ouvrir le lien.") }
    }

    private fun fmtEur(v: Int): String = String.format(Locale.FRANCE, "%,d €", v).replace(',', ' ').replace(' ', ' ')

    // ================================================================== aperçu

    private fun refreshPreview() {
        val pl = plan ?: return
        val copy = try { ProjectJson.fromJson(ProjectJson.toJson(project)) } catch (e: Exception) { return }
        val f = face() ?: return
        if (li == copy.activeLevel) { copy.furniture.clear(); copy.furniture.addAll(furnitureAfter(pl)) }
        pl.wallColor?.let { wc -> darkStyle(copy, f, wc) }
        preview.night = seance
        preview.show(SceneBuilder.build(copy, true, false, -1L, true, -1L, false, SceneOptions(screenOn = seance)))
    }

    private fun darkStyle(p: com.ambroise.plan3d.model.Project, f: com.ambroise.plan3d.model.RoomDetector.Face, wc: Int) {
        val st = p.styleOf(f, li)
        val ns = st?.copy()?.apply { wallColor = wc; wallTexture = null } ?: RoomStyle("", li, 0f, 0f, "Home cinéma", null, wc)
        p.setStyle(f, li, ns)
    }

    private fun seatCamera() {
        val pl = plan ?: return
        val eyeY = project.level(li).elevation + pl.earHeight + 0.05f
        val target = pl.screenCenter
        val ty = project.level(li).elevation + pl.screenBottom + pl.screenH / 2f
        preview.cam.lookAt(floatArrayOf(pl.mlp.x, eyeY, pl.mlp.y), floatArrayOf(target.x, ty, target.y))
        preview.cam.fovOverride = 62f
        preview.requestRender()
    }

    // ================================================================== installation

    override fun apply() {
        val pl = plan ?: return
        val f = face() ?: return
        store.saveSnapshot(project)
        project.furniture.removeAll { it.id in pl.remove }
        for (it in pl.items) project.furniture.add(it.copy(project.newId()))
        pl.wallColor?.let { darkStyle(project, f, it) }
        if (roomName == "Pièce") project.roomNames[f.key] = "Home cinéma"
        project.setCinema(f, li, set)
        project.revision++
        store.save(project)
        Ui.dialog(this).setTitle("Home cinéma installé 🎬")
            .setMessage("${pl.items.size} éléments posés dans la pièce. Ta version « avant » est gardée : tu peux comparer dans le mode cinéma.\n\nLancer la séance maintenant ?")
            .setPositiveButton("🍿  Séance") { _, _ ->
                startActivity(Intent(this, CinemaActivity::class.java).putExtra(CinemaActivity.EXTRA_PROJECT, project.id).putExtra(CinemaActivity.EXTRA_SEANCE, true))
                setResult(RESULT_OK); finish()
            }
            .setNegativeButton("Revenir au plan") { _, _ -> setResult(RESULT_OK); finish() }
            .setCancelable(false)
            .show()
    }
}
