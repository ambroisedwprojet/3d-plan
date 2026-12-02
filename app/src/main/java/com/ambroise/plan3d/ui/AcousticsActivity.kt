package com.ambroise.plan3d.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import com.ambroise.plan3d.audio.AudioDsp
import com.ambroise.plan3d.audio.RoomAudio
import com.ambroise.plan3d.audio.RoomSound
import com.ambroise.plan3d.gl.SceneBuilder
import com.ambroise.plan3d.model.AcPlan
import com.ambroise.plan3d.model.AcResult
import com.ambroise.plan3d.model.AcRoom
import com.ambroise.plan3d.model.AcousticAdvisor
import com.ambroise.plan3d.model.Acoustics
import com.ambroise.plan3d.model.Furniture
import com.ambroise.plan3d.model.ProjectJson
import com.ambroise.plan3d.model.RoomAcoustic
import java.util.Locale
import kotlin.math.abs

/**
 * Acoustique d'une pièce : réverbération par bande, clarté des voix, échos, basses, isolation ;
 * propositions d'aménagement (en gardant le confort), écoute au casque et mesure au micro.
 */
class AcousticsActivity : RoomToolActivity() {

    companion object {
        private const val REQ_MIC = 41
    }

    override val titleText = "🔊  Acoustique"
    override val applyText = "✔  Appliquer"

    private lateinit var room: AcRoom
    private lateinit var set: RoomAcoustic
    private var result: AcResult? = null
    private var plan: AcPlan? = null
    private var mode = "min"
    private var showAfter = false
    private var showBass = false
    private var bassGrid: Acoustics.BassGrid? = null
    private var bassKey = ""
    private var listenSource = "clap"
    private var listenVersion = "now"
    private var measureText: String? = null
    private var measured: FloatArray? = null
    private var busy = false
    private lateinit var audio: RoomAudio
    private lateinit var afterBtn: Button
    private lateinit var bassBtn: Button
    private var computeId = 0

    override fun onReady() {
        audio = RoomAudio(this)
        set = Acoustics.settingsFor(project, face()!!, li)
        room = Acoustics.room(project, face()!!, li)
        afterBtn = ctrlButton("👁  Avec propositions") { showAfter = !showAfter; refreshCtrl(); refreshPreview() }
        bassBtn = ctrlButton("🎵  Carte des basses") { showBass = !showBass; refreshCtrl(); refreshPreview() }
        ctrlButton("⤢  Recentrer") { frame() }
        recompute()
    }

    override fun onPause() { if (::audio.isInitialized) audio.stop(); super.onPause() }
    override fun onDestroy() { if (::audio.isInitialized) audio.release(); super.onDestroy() }

    private fun refreshCtrl() {
        Ui.styleButton(afterBtn, if (showAfter) Ui.Style.CHIP_ON else Ui.Style.CHIP)
        Ui.styleButton(bassBtn, if (showBass) Ui.Style.CHIP_ON else Ui.Style.CHIP)
        showBassLegend(showBass)
    }

    private fun baseFurniture(): List<Furniture> = project.furnitureOf(li)
    private fun afterFurniture(): List<Furniture> = plan?.let { AcousticAdvisor.furnitureAfter(baseFurniture(), it.actions) } ?: baseFurniture()

    /** Recalcule l'analyse et les propositions (en arrière-plan). */
    private fun recompute() {
        val id = ++computeId
        setStatus("Calcul de l'acoustique…")
        val s = set.copy()
        val m = mode
        background({
            val res = Acoustics.analyze(project, room, s, baseFurniture())
            val pl = AcousticAdvisor.plan(project, room, s, m)
            res to pl
        }) { (res, pl) ->
            if (id != computeId) return@background
            result = res
            plan = pl
            bassKey = ""
            setStatus(null)
            buildPanel()
            refreshPreview()
        }
    }

    /** Ne recalcule que l'analyse après avoir coché ou décoché une proposition. */
    private fun recomputeAfter() {
        val pl = plan ?: return
        val s = set.copy()
        background({ Acoustics.analyze(project, room, s, AcousticAdvisor.furnitureAfter(baseFurniture(), pl.actions)) }) { res ->
            plan = AcPlan(pl.actions, pl.before, res)
            buildPanel()
            refreshPreview()
        }
    }

    // ================================================================== panneau

    private fun buildPanel() {
        panel.removeAllViews()
        val res = result ?: return
        val pl = plan
        // bilan
        val head = card()
        head.addView(Ui.text(this, "${res.score}/100 · ${res.verdict}", 26f, scoreColor(res.score), true))
        head.addView(Ui.text(this, "Réverbération ${f2(res.mid)} s · idéal pour ${res.usage.label.lowercase(Locale.FRANCE)} : ${f1(res.usage.lo)} à ${f1(res.usage.hi)} s", 13.5f))
        head.addView(Ui.text(this, "Clarté des voix : ${Acoustics.clarityText(res.c50)} (C50 ${if (res.c50 >= 0) "+" else ""}${f1(res.c50)} dB)", 13.5f, Palette.TEXT_SOFT))
        if (set.calib != 1f) head.addView(Ui.text(this, "Corrigé d'après ta mesure au micro (×${f2(set.calib)})", 12.5f, Palette.ACCENT))
        val chart = RtChartView(this)
        chart.set(res.rt, if (showAfter && pl != null && pl.actions.any { it.include }) pl.after.rt else null, res.usage.lo, res.usage.hi)
        head.addView(chart, Ui.lp(-1, dp(150)).apply { topMargin = dp(8) })
        head.addView(Ui.text(this, "Temps (s) que met le son à s'éteindre, des graves (125 Hz) aux aigus (4 kHz)." +
            if (showAfter && pl != null) " En vert : avec les propositions." else "", 11.5f, Palette.TEXT_SOFT))
        add(head, 6)

        // constats
        section("Ce qu'on entend")
        for (i in res.issues) {
            val c = card()
            val icon = when (i.severity) { 2 -> "🔴"; 1 -> "🟠"; else -> "🟢" }
            c.addView(Ui.text(this, "$icon  ${i.title}", 14.5f, Palette.TEXT, true))
            c.addView(Ui.text(this, i.text, 13f, Palette.TEXT_SOFT))
            add(c)
        }

        // propositions
        section("Propositions")
        chips(listOf("min" to "Le minimum de changements", "best" to "Le meilleur résultat"), mode, 2) { if (it != mode) { mode = it; recompute() } }
        if (pl == null || pl.actions.isEmpty()) {
            text(if (res.mid < res.usage.lo * 0.9f) "La pièce est déjà très amortie : rien à ajouter. Si elle te paraît trop sourde, retire un tapis ou des tissus."
            else if (res.score >= 82) "Rien d'indispensable : la pièce sonne déjà bien." else "Pas de proposition possible sans gêner les passages ou les fenêtres.", 13.5f, Palette.TEXT_SOFT)
        } else {
            text("${AcousticAdvisor.summary(pl)} · ${pl.priceLo}–${pl.priceHi} €", 14.5f, Palette.ACCENT, true)
            text("Règles gardées : 90 cm de passage, portes et fenêtres dégagées, rien entre le canapé et la télé.", 12f, Palette.TEXT_SOFT)
            for (a in pl.actions) {
                val c = card()
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val cb = CheckBox(this).apply {
                    isChecked = a.include
                    setOnCheckedChangeListener { _, v -> a.include = v; recomputeAfter() }
                }
                row.addView(cb)
                row.addView(Ui.text(this, a.title, 14.5f, Palette.TEXT, true), Ui.lp(0, -2, 1f))
                row.addView(Ui.text(this, "+${a.gain} pts", 13f, 0xFF3FAE6A.toInt(), true))
                c.addView(row)
                c.addView(Ui.text(this, a.detail, 13f, Palette.TEXT_SOFT))
                c.addView(Ui.text(this, "😌 ${a.comfort} · 💶 ${a.price}", 12.5f, Palette.TEXT))
                add(c)
            }
            buttons(Ui.button(this, if (showAfter) "👁  Voir la pièce actuelle" else "👁  Voir avec les propositions") { showAfter = !showAfter; refreshCtrl(); refreshPreview(); buildPanel() })
        }

        // écoute
        section("🎧  Écouter la pièce")
        text("Au casque, c'est bien plus parlant : on entend comment le son traîne.", 12.5f, Palette.TEXT_SOFT)
        chips(listOf("clap" to "👏 Claquement", "voice" to "🗣️ Voix", "music" to "🎵 Musique"), listenSource) { listenSource = it; buildPanel() }
        chips(listOf("now" to "Actuelle", "after" to "Avec propositions", "empty" to "Pièce vide"), listenVersion) { listenVersion = it; buildPanel() }
        buttons(Ui.button(this, "▶  Écouter", Ui.Style.PRIMARY) { listen() }, Ui.button(this, "■  Stop") { audio.stop() })

        // mesure
        section("🎤  Mesurer la vraie pièce")
        text("Fais le silence, pose la tablette au milieu de la pièce, appuie, puis claque une fois des mains, fort. La tablette écoute le son s'éteindre.", 12.5f, Palette.TEXT_SOFT)
        buttons(Ui.button(this, "🎤  Mesurer (claquement de mains)") { askMic() })
        measureText?.let { text(it, 13.5f, Palette.TEXT, true) }
        if (measured != null) buttons(Ui.button(this, "Corriger les calculs avec cette mesure", Ui.Style.PRIMARY) { useMeasure() })

        // basses
        section("Basses et résonances")
        val axial = res.modes.filter { it.axial && it.f < 120f }.take(6)
        text("Résonances de la pièce : " + axial.joinToString(", ") { "${it.f.toInt()} Hz" } +
            (if (res.boomy.isNotEmpty()) "\nRenforcées : " + res.boomy.take(3).joinToString(", ") { "${it.toInt()} Hz" } else "") +
            "\nAu-dessus de ${res.schroeder.toInt()} Hz, le son se répartit uniformément.", 13f)
        if (res.seat != null && res.seatBass > 0f) text("À ta place : basses ±${f1(res.seatBass)} dB (${if (res.seatBass < 5f) "régulières" else if (res.seatBass < 7f) "un peu inégales" else "très inégales"}).", 13f, Palette.TEXT_SOFT)
        buttons(Ui.button(this, if (showBass) "Masquer la carte des basses" else "🎵  Voir la carte des basses") { showBass = !showBass; refreshCtrl(); refreshPreview(); buildPanel() })

        // isolation
        if (res.neighbors.isNotEmpty()) {
            section("Bruit vers les pièces voisines")
            for (n in res.neighbors.take(5)) text("• ${n.name} : isolement ≈ ${n.rw.toInt()} dB → ${n.verdict}" + if (n.withDoor) " (porte)" else "", 13f)
            text("Pour un niveau d'écoute de ${res.usage.level.toInt()} dB. Une porte classique isole peu : c'est souvent le point faible.", 12f, Palette.TEXT_SOFT)
        }

        // réglages
        section("Usage de la pièce")
        chips(listOf("auto" to "Automatique") + Acoustics.usages.map { it.id to "${it.emoji} ${it.label}" }, set.usage) { set.usage = it; recompute() }
        section("Matériaux")
        text("Sol", 13f, Palette.TEXT_SOFT, true)
        chips(listOf("auto" to "D'après le plan") + Acoustics.floors.map { it.id to it.label }, set.floor, 2) { set.floor = it; recompute() }
        text("Murs", 13f, Palette.TEXT_SOFT, true)
        chips(listOf("auto" to "D'après le plan") + Acoustics.wallMaterials.map { it.id to it.label }, set.walls, 2) { set.walls = it; recompute() }
        text("Plafond", 13f, Palette.TEXT_SOFT, true)
        chips(listOf("auto" to "Plâtre") + Acoustics.ceilings.filter { it.id != "placo" }.map { it.id to it.label }, set.ceiling, 2) { set.ceiling = it; recompute() }
        text("Objets et déco non dessinés (coussins, livres, vêtements…)", 13f, Palette.TEXT_SOFT, true)
        chips(listOf("0" to "Peu", "1" to "Normal", "2" to "Beaucoup"), set.clutter.toString()) { set.clutter = it.toInt(); recompute() }
        text("Cloisons", 13f, Palette.TEXT_SOFT, true)
        chips(listOf("auto" to "D'après l'épaisseur", "legere" to "Légères (placo)", "isolee" to "Placo isolé", "brique" to "Brique", "beton" to "Béton"), set.partitions) { set.partitions = it; recompute() }
        text("Estimation par le calcul (formule d'Eyring, modes d'une pièce rectangulaire équivalente) : de l'ordre de grandeur d'un premier diagnostic, pas d'une étude certifiée.", 11.5f, Palette.TEXT_SOFT, top = 16)

        summary.text = "$roomName · ${res.score}/100 · ${f2(res.mid)} s" + (pl?.takeIf { it.actions.any { a -> a.include } }?.let { "\nAvec les propositions : ${it.after.score}/100 · ${f2(it.after.mid)} s" } ?: "")
    }

    private fun scoreColor(s: Int) = when {
        s >= 85 -> 0xFF2E9E5B.toInt()
        s >= 70 -> 0xFF5BA84A.toInt()
        s >= 55 -> 0xFFC9962C.toInt()
        else -> Palette.DANGER
    }

    // ================================================================== aperçu

    private fun refreshPreview() {
        val res = result ?: return
        val furn = if (showAfter) afterFurniture() else baseFurniture()
        val copy = try { ProjectJson.fromJson(ProjectJson.toJson(project)) } catch (e: Exception) { return }
        if (li == copy.activeLevel) { copy.furniture.clear(); copy.furniture.addAll(furn) }
        val scene = SceneBuilder.build(copy, true, false, -1L, true, -1L, false)
        if (!showBass) { preview.show(scene); return }
        val key = "${showAfter}|${plan?.actions?.count { it.include }}|${set.floor}|${set.clutter}"
        val g = bassGrid
        if (g != null && key == bassKey) { preview.show(SceneBuilder.withMeshes(scene, gridMeshes(g, project.level(li).elevation + 0.03f))); return }
        preview.show(scene)
        setStatus("Carte des basses…")
        val s = set.copy()
        background({
            val inRoom = Acoustics.furnitureIn(room, furn)
            var (src, sz) = Acoustics.mainSources(room, inRoom)
            if (src.isEmpty()) { src = listOf(room.world(0.3f, 0.3f)); sz = listOf(0.3f) }
            val rt = Acoustics.reverb(project, room, s, inRoom)
            Acoustics.bassMap(room, src, sz, rt[0])
        }) { grid ->
            setStatus(null)
            bassGrid = grid
            bassKey = key
            if (showBass) preview.show(SceneBuilder.withMeshes(scene, gridMeshes(grid, project.level(li).elevation + 0.03f)))
            if (Acoustics.mainSources(room, Acoustics.furnitureIn(room, furn)).first.isEmpty())
                Ui.toast(this, "Sans télé ni enceinte dans la pièce, la carte suppose une source dans un angle.")
            res.hashCode()
        }
    }

    // ================================================================== écoute

    private fun listen() {
        if (busy) return
        val res = result ?: return
        busy = true
        setStatus("Préparation du son…")
        val version = listenVersion
        val s = set.copy()
        val furn = when (version) { "after" -> afterFurniture(); "empty" -> emptyList(); else -> baseFurniture() }
        if (version == "empty") s.clutter = 0
        fun renderAndPlay(dry: FloatArray, sr: Int) {
            background({
                val r2 = if (version == "now") res else Acoustics.analyze(project, room, s, furn, withNeighbors = false)
                RoomSound.render(dry, sr, room, r2, furn)
            }) { (l, r) ->
                busy = false
                setStatus(null)
                audio.play(l, r, sr)
            }
        }
        when (listenSource) {
            "voice" -> audio.voice("Bonjour ! Voici comment sonne ta pièce. Écoute bien la fin de chaque phrase.") { x, sr ->
                if (x == null || x.isEmpty()) { busy = false; setStatus(null); Ui.toast(this, "Synthèse vocale indisponible : essaie le claquement ou la musique.") }
                else renderAndPlay(AudioDsp.normalize(x, 0.8f), sr)
            }
            "music" -> renderAndPlay(AudioDsp.music(44100), 44100)
            else -> renderAndPlay(AudioDsp.clap(44100), 44100)
        }
    }

    // ================================================================== mesure

    private fun askMic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) measure()
        else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) measure()
            else Ui.toast(this, "Sans le micro, la mesure n'est pas possible.")
        }
    }

    private fun measure() {
        if (busy) return
        busy = true
        audio.stop()
        setStatus("🎤  Silence… puis claque des mains UNE fois, fort !")
        audio.record(3.5f) { x, sr ->
            if (x == null) { busy = false; setStatus(null); Ui.toast(this, "Micro indisponible."); return@record }
            setStatus("Analyse de la mesure…")
            background({ AudioDsp.measure(x, sr) }) { m ->
                busy = false
                setStatus(null)
                val res = result
                if (!m.ok || res == null) {
                    measured = null
                    measureText = "⚠️ ${m.message}"
                } else {
                    measured = m.rt
                    val mid = listOf(m.rt[0], m.rt[1]).filter { it > 0f }.average().toFloat()
                    val pred = res.mid / set.calib
                    measureText = "Mesuré : ${f2(mid)} s (500 Hz : ${f2(m.rt[0])} · 1 kHz : ${f2(m.rt[1])} · 2 kHz : ${f2(m.rt[2])})\n" +
                        "Calcul : ${f2(pred)} s · écart ${((mid / pred - 1f) * 100).toInt().let { if (it >= 0) "+$it" else "$it" }} %\n${m.message}"
                }
                buildPanel()
            }
        }
    }

    private fun useMeasure() {
        val m = measured ?: return
        val res = result ?: return
        val mid = listOf(m[0], m[1]).filter { it > 0f }.average().toFloat()
        val pred = res.mid / set.calib
        if (pred <= 0f || mid <= 0f) return
        set.calib = (mid / pred).coerceIn(0.5f, 2f)
        set.measured = m.copyOf()
        if (abs(set.calib - 1f) < 0.03f) set.calib = 1f
        measured = null
        Ui.toast(this, "Calculs corrigés d'après ta mesure.")
        recompute()
    }

    // ================================================================== application

    override fun apply() {
        val f = face() ?: return
        val pl = plan
        val actions = pl?.actions?.filter { it.include } ?: emptyList()
        if (actions.isNotEmpty()) store.saveSnapshot(project)
        project.setAcoustic(f, li, set)
        val n = AcousticAdvisor.apply(project, actions)
        store.save(project)
        if (n > 0) Ui.toast(this, "$n élément(s) ajouté(s) ou déplacé(s). La version « avant » est gardée pour le mode cinéma.")
        setResult(RESULT_OK)
        finish()
    }

    @Suppress("unused")
    private fun hide(v: View) { v.visibility = View.GONE; v.setBackgroundColor(Color.TRANSPARENT) }
}
