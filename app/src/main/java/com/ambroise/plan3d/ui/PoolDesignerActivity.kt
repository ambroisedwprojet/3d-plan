package com.ambroise.plan3d.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.ambroise.plan3d.gl.SceneBuilder
import com.ambroise.plan3d.gl.ScenePreviewView
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.Outdoor
import com.ambroise.plan3d.model.Pool
import com.ambroise.plan3d.model.Project
import com.ambroise.plan3d.model.ProjectStore
import com.ambroise.plan3d.model.Zone
import java.util.Locale
import kotlin.math.max

/**
 * Studio piscine : on conçoit la piscine de A à Z avec un aperçu 3D en direct
 * (dans son jardin, avec la maison), puis on revient au plan.
 */
class PoolDesignerActivity : Activity() {

    companion object {
        const val EXTRA_PROJECT = "project"
        const val EXTRA_ZONE = "zone"
    }

    private lateinit var store: ProjectStore
    private lateinit var project: Project
    private lateinit var zone: Zone
    private lateinit var preview: ScenePreviewView
    private lateinit var equip: com.ambroise.plan3d.gl.PoolEquipTouch
    private lateinit var panel: LinearLayout
    private lateinit var summary: android.widget.TextView
    private lateinit var nightBtn: Button
    private lateinit var coverBtn: Button
    private val main = Handler(Looper.getMainLooper())
    private var dirty = false
    private val rebuildTask = Runnable { rebuildScene() }

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ProjectStore(this)
        val p = store.load(intent.getStringExtra(EXTRA_PROJECT) ?: "")
        val z = p?.zone(intent.getLongExtra(EXTRA_ZONE, -1L))
        if (p == null || z == null) { finish(); return }
        project = p
        zone = z
        Pool.init(zone)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Palette.BG) }
        val bar = Ui.row(this).apply { setBackgroundColor(Palette.BAR); setPadding(dp(8), 0, dp(10), 0) }
        bar.addView(Ui.button(this, "‹  Retour au plan", Ui.Style.DARK) { close() }, Ui.lp(-2, dp(44)).apply { leftMargin = dp(6) })
        bar.addView(Ui.text(this, "🏊  Studio piscine", 18f, Color.WHITE, true).apply { setPadding(dp(14), 0, dp(8), 0) }, Ui.lp(0, -2, 1f))
        bar.addView(Ui.button(this, "✔  Enregistrer", Ui.Style.PRIMARY) { save(true) }, Ui.lp(-2, dp(44)))
        root.addView(bar, Ui.lp(-1, dp(60)))

        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val left = FrameLayout(this)
        preview = ScenePreviewView(this)
        left.addView(preview, FrameLayout.LayoutParams(-1, -1))
        equip = com.ambroise.plan3d.gl.PoolEquipTouch({ zone }, { x, y -> preview.ray(x, y) }, { final ->
            dirty = true
            rebuildScene()
            if (final) buildPanel()
        })
        preview.equipTouch = equip
        val ctrl = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = Ui.rounded(Palette.withAlpha(Palette.PANEL, 225), dp(14).toFloat())
        }
        nightBtn = Ui.button(this, "🌙  Nuit", Ui.Style.CHIP) { preview.night = !preview.night; refreshCtrl() }
        coverBtn = Ui.button(this, "Couverture fermée", Ui.Style.CHIP) {
            Pool.set(zone, "couverture_fermee", !Pool.b(zone, "couverture_fermee")); changed(false)
        }
        val fit = Ui.button(this, "⤢  Recentrer", Ui.Style.CHIP) { frame() }
        for (b in listOf(nightBtn, coverBtn, fit)) { b.textSize = 13.5f; ctrl.addView(b, Ui.lp(-1, dp(40)).apply { bottomMargin = dp(6) }) }
        left.addView(ctrl, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(dp(12), dp(12), dp(12), dp(12)) })
        summary = Ui.text(this, "", 13.5f, Color.WHITE).apply {
            background = Ui.rounded(Color.argb(175, 20, 28, 30), dp(12).toFloat())
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        left.addView(summary, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(12), dp(12), dp(12), dp(12)) })
        body.addView(left, Ui.lp(0, -1, 1f))

        val scroll = ScrollView(this).apply { setBackgroundColor(Palette.PANEL) }
        panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(10), dp(18), dp(30)) }
        scroll.addView(panel)
        body.addView(scroll, Ui.lp(dp(420), -1))
        root.addView(body, Ui.lp(-1, 0, 1f))
        setContentView(root)

        buildPanel()
        frame()
        rebuildScene()
    }

    override fun onResume() { super.onResume(); if (::preview.isInitialized) preview.onResume() }
    override fun onPause() { if (::preview.isInitialized) preview.onPause(); super.onPause() }

    private fun frame() {
        val c = Geo.centroid(zone.points)
        val b = com.ambroise.plan3d.model.Bounds.of(Geo.offsetPolygon(zone.points, zone.border + 2f))
        preview.cam.tx = c.x
        preview.cam.tz = c.y
        preview.cam.ty = 0f
        preview.cam.dist = ((b?.let { max(it.width, it.height) } ?: 10f) * 1.15f).coerceIn(6f, 60f)
        preview.requestRender()
    }

    private fun refreshCtrl() {
        Ui.styleButton(nightBtn, if (preview.night) Ui.Style.CHIP_ON else Ui.Style.CHIP)
        nightBtn.text = if (preview.night) "☀️  Jour" else "🌙  Nuit"
        val hasCover = Pool.s(zone, "couverture", "aucune") != "aucune"
        coverBtn.visibility = if (hasCover) View.VISIBLE else View.GONE
        Ui.styleButton(coverBtn, if (Pool.b(zone, "couverture_fermee")) Ui.Style.CHIP_ON else Ui.Style.CHIP)
        coverBtn.text = if (Pool.b(zone, "couverture_fermee")) "Couverture fermée" else "Couverture ouverte"
    }

    private fun rebuildScene() {
        val s = Outdoor.sun(project.latitude, project.longitude, project.sunMonth, 21, project.sunHour)
        val opts = com.ambroise.plan3d.gl.SceneOptions(poolZone = zone.id, poolEquip = if (::equip.isInitialized && equip.tool != null) equip.selected else -1)
        preview.show(SceneBuilder.build(project, false, false, -1L, true, -1L, false, opts), Outdoor.sunDirection(project.north, s[0], max(15f, s[1])))
        val v = Pool.volume(zone)
        val total = Pool.budget(zone).sumOf { it.second.toDouble() }.toFloat()
        summary.text = "${Geo.area(zone.area)} · ${f1(v)} m³ (${String.format(Locale.FRANCE, "%,d", (v * 1000).toInt())} L)\n" +
            "Filtration ${f1(Pool.filtration(zone))} m³/h · budget ≈ ${String.format(Locale.FRANCE, "%,d €", total.toInt())}"
        refreshCtrl()
    }

    /** Après un réglage : forme régénérée si besoin, aperçu et panneau mis à jour. */
    private fun changed(regen: Boolean, rebuildUi: Boolean = true) {
        dirty = true
        if (regen) Pool.regenerate(zone) else Pool.updateDepth(zone)
        main.removeCallbacks(rebuildTask)
        main.postDelayed(rebuildTask, 60)
        if (rebuildUi) panel.post { buildPanel() }
    }

    private fun f1(v: Float) = String.format(Locale.FRANCE, "%.1f", v)

    // ------------------------------------------------------------------ panneau

    private fun add(v: View, top: Int = 8) = panel.addView(v, Ui.lp(-1, -2).apply { topMargin = dp(top) })

    private fun choices(list: List<Pool.Choice>, current: String, perRow: Int = 3, onPick: (String) -> Unit) {
        list.chunked(perRow).forEach { row ->
            val bs = row.map { ch ->
                Ui.button(this, (if (ch.emoji.isNotEmpty()) ch.emoji + "  " else "") + ch.label, if (ch.id == current) Ui.Style.CHIP_ON else Ui.Style.CHIP) { onPick(ch.id) }
                    .apply { textSize = 12.5f }
            }.toMutableList()
            while (bs.size < perRow) bs.add(Ui.button(this, "", Ui.Style.CHIP) {}.apply { visibility = View.INVISIBLE })
            panel.addView(Ui.buttonRow(this, *bs.toTypedArray()), Ui.lp(-1, -2).apply { topMargin = dp(6) })
        }
    }

    /** Équipements placés à la main : les réglages « jets » et « éclairage » ajoutent ou retirent les leurs. */
    private fun syncEquip(type: String, wanted: Boolean) {
        if (!Pool.customEquipment(zone)) return
        val list = Pool.equipment(zone)
        val has = list.any { it.type == type }
        if (wanted && !has) list.addAll(Pool.autoEquipment(zone).filter { it.type == type })
        else if (!wanted) list.removeAll { it.type == type }
        Pool.setEquipment(zone, list)
    }

    private fun toggle(label: String, key: String) {
        val on = Pool.b(zone, key)
        add(Ui.button(this, (if (on) "✓  " else "＋  ") + label, if (on) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
            Pool.set(zone, key, !on)
            if (key == "jets") syncEquip("jet", !on)
            changed(false)
        }.apply { textSize = 13f; gravity = Gravity.START or Gravity.CENTER_VERTICAL }, 6)
    }

    private fun colorRow(colors: List<Pair<String, Int>>, current: Int, onPick: (Int) -> Unit) {
        add(Ui.swatches(this, colors.map { it.second }.toIntArray(), current) { onPick(it) }, 4)
        add(Ui.text(this, colors.firstOrNull { it.second == current }?.first ?: "", 12.5f, Palette.TEXT_SOFT), 2)
    }

    private fun buildPanel() {
        panel.removeAllViews()
        val z = zone
        val sh = Pool.shape(z)

        add(Ui.section(this, "1 · Forme"), 0)
        choices(Pool.shapes, sh) { id ->
            Pool.set(z, "forme", id)
            if (id == "couloir") { Pool.set(z, "L", max(Pool.length(z), 10f)); Pool.set(z, "W", 2.5f) }
            if (id == "ronde") Pool.set(z, "W", Pool.length(z))
            if (id != "libre") {
                val c = Geo.centroid(z.points)
                Pool.set(z, "cx", c.x); Pool.set(z, "cy", c.y)
            }
            changed(true)
        }
        if (sh == "libre") {
            add(Ui.tip(this, "Forme libre : déplace les sommets de la piscine sur le plan (et tire les petites pastilles pour en ajouter)."))
        } else {
            add(Ui.numberField(this, if (sh == "ronde") "Diamètre" else "Longueur", Pool.length(z) * 100f, "cm") { v ->
                Pool.set(z, "L", (v / 100f).coerceIn(1.5f, 50f)); if (sh == "ronde") Pool.set(z, "W", (v / 100f).coerceIn(1.5f, 50f)); changed(true)
            })
            if (sh != "ronde") add(Ui.numberField(this, "Largeur", Pool.width(z) * 100f, "cm") { v -> Pool.set(z, "W", (v / 100f).coerceIn(1.2f, 25f)); changed(true) }, 0)
            val rot = listOf(-15f to "↺ 15°", 15f to "↻ 15°", 90f to "↻ 90°").map { (d, l) ->
                Ui.button(this, l, Ui.Style.CHIP) { Pool.set(z, "angle", (Pool.angle(z) + d + 360f) % 360f); changed(true) }.apply { textSize = 13f }
            }
            add(Ui.text(this, "Orientation : ${Pool.angle(z).toInt()}°", 12.5f, Palette.TEXT_SOFT), 6)
            panel.addView(Ui.buttonRow(this, *rot.toTypedArray()), Ui.lp(-1, -2).apply { topMargin = dp(4) })
        }

        add(Ui.section(this, "2 · Implantation"))
        choices(Pool.implantations, Pool.implantation(z)) { Pool.set(z, "implantation", it); changed(false) }

        add(Ui.section(this, "3 · Profondeur"))
        if (Pool.implantation(z) == "horssol") {
            add(Ui.text(this, "Hors-sol : profondeur fixée par la hauteur des parois (environ 1,10 m).", 13f, Palette.TEXT_SOFT), 0)
        } else {
            choices(Pool.profils, Pool.profil(z)) { Pool.set(z, "profil", it); changed(false) }
            if (Pool.profil(z) != "plat") add(Ui.numberField(this, "Petit bain", Pool.pmin(z) * 100f, "cm") { v -> Pool.set(z, "pmin", (v / 100f).coerceIn(0.4f, 3f)); changed(false) })
            add(Ui.numberField(this, if (Pool.profil(z) == "plat") "Profondeur" else "Grand bain", Pool.pmax(z) * 100f, "cm") { v -> Pool.set(z, "pmax", (v / 100f).coerceIn(0.6f, 5f)); changed(false) }, 0)
            add(Ui.button(this, "↔  Petit bain " + if (Pool.s(z, "sens", "gauche") == "gauche") "à gauche" else "à droite", Ui.Style.CHIP) {
                Pool.set(z, "sens", if (Pool.s(z, "sens", "gauche") == "gauche") "droite" else "gauche"); changed(false)
            }.apply { textSize = 13f }, 6)
        }

        add(Ui.section(this, "4 · Structure"))
        choices(Pool.structures, Pool.s(z, "structure", "liner")) { id ->
            Pool.set(z, "structure", id)
            if (id == "coque") Pool.set(z, "revetement", "gelcoat")
            if (id == "naturelle") { Pool.set(z, "traitement", "naturel"); Pool.set(z, "couleur", Pool.colors[7].second.toLong() and 0xFFFFFFFFL) }
            changed(false)
        }

        add(Ui.section(this, "5 · Revêtement et couleur"))
        choices(Pool.revetements, Pool.s(z, "revetement", "liner")) { Pool.set(z, "revetement", it); changed(false) }
        colorRow(Pool.colors, Pool.linerColor(z)) { Pool.set(z, "couleur", it.toLong() and 0xFFFFFFFFL); changed(false) }
        add(Ui.text(this, "La couleur du revêtement donne la teinte de l'eau : blanc → turquoise, gris → bleu lagon, noir → effet miroir.", 12.5f, Palette.TEXT_SOFT), 2)

        add(Ui.section(this, "6 · Bord de l'eau"))
        choices(Pool.bords, Pool.bord(z)) { Pool.set(z, "bord", it); changed(false) }

        add(Ui.section(this, "7 · Margelles et plage"))
        choices(Pool.margelles, Pool.s(z, "margelle", "pierre")) { Pool.set(z, "margelle", it); changed(false) }
        add(Ui.text(this, "Plage", 12.5f, Palette.TEXT_SOFT), 8)
        choices(Pool.plages, Pool.plage(z)) { id ->
            if (id == "aucune") z.border = 0.3f else { z.material = id; if (z.border < 0.5f) z.border = 1.2f }
            changed(false)
        }
        if (Pool.plage(z) != "aucune") add(Ui.numberField(this, "Largeur de la plage", z.border * 100f, "cm") { v -> z.border = (v / 100f).coerceIn(0.4f, 8f); changed(false) })

        add(Ui.section(this, "8 · Accès"))
        choices(Pool.escaliers, Pool.s(z, "escalier", "roman")) { Pool.set(z, "escalier", it); changed(false) }
        toggle("Banquette immergée", "banquette")
        toggle("Plage immergée (pour bronzer les pieds dans l'eau)", "plage_immergee")

        add(Ui.section(this, "9 · Toboggan"))
        choices(Pool.toboggans, Pool.s(z, "toboggan", "aucun"), 4) { Pool.set(z, "toboggan", it); changed(false) }
        if (Pool.s(z, "toboggan", "aucun") != "aucun") {
            val side = Pool.s(z, "toboggan_cote", "droite")
            choices(listOf(Pool.Choice("gauche", "Côté gauche"), Pool.Choice("droite", "Côté droit")), side, 2) { Pool.set(z, "toboggan_cote", it); changed(false) }
            colorRow(Pool.tobogganColors, Pool.s(z, "toboggan_couleur", "").toLongOrNull()?.toInt() ?: Pool.tobogganColors[0].second) {
                Pool.set(z, "toboggan_couleur", it.toLong() and 0xFFFFFFFFL); changed(false)
            }
        }

        add(Ui.section(this, "10 · Jeux et détente"))
        toggle("Plongeoir", "plongeoir")
        toggle("Nage à contre-courant", "nage_cc")
        toggle("Jets de massage", "jets")
        toggle("Spa débordant", "spa")
        add(Ui.text(this, "Cascade", 12.5f, Palette.TEXT_SOFT), 8)
        choices(Pool.cascades, Pool.s(z, "cascade", "aucune")) { Pool.set(z, "cascade", it); changed(false) }

        add(Ui.section(this, "11 · Éclairage"))
        choices(Pool.eclairages, Pool.s(z, "eclairage", "blanc"), 2) { Pool.set(z, "eclairage", it); syncEquip("projecteur", it != "aucun"); changed(false) }
        if (Pool.s(z, "eclairage", "blanc") != "aucun") add(Ui.text(this, "${Pool.equipment(z).count { it.type == "projecteur" }} projecteur(s). Passe en vue 🌙 Nuit pour voir l'effet.", 12.5f, Palette.TEXT_SOFT), 4)

        add(Ui.section(this, "💦 Équipements à placer dans l'aperçu 3D"))
        val tool = equip.tool
        add(Ui.text(this, if (tool == null) "Choisis un équipement, puis touche une paroi ou le fond du bassin dans l'aperçu. Glisse un équipement pour le déplacer (à la bonne profondeur)."
            else when (tool) {
                com.ambroise.plan3d.gl.PoolEquipTouch.MOVE -> "Glisse un équipement dans l'aperçu pour le déplacer."
                com.ambroise.plan3d.gl.PoolEquipTouch.DELETE -> "Touche un équipement dans l'aperçu pour le retirer."
                else -> "${Pool.equipType(tool).label} : touche la paroi ou le fond — ${Pool.equipType(tool).hint}."
            }, 12.5f, Palette.TEXT_SOFT), 0)
        fun pick(t: String) {
            equip.tool = if (equip.tool == t) null else t
            equip.clearSelection()
            rebuildScene()
            buildPanel()
        }
        val chips = Pool.equipTypes.map { t ->
            Ui.button(this, "${t.emoji} ${t.label}", if (tool == t.id) Ui.Style.CHIP_ON else Ui.Style.CHIP) { pick(t.id) }.apply { textSize = 12.5f }
        } + listOf(
            Ui.button(this, "✋ Déplacer", if (tool == com.ambroise.plan3d.gl.PoolEquipTouch.MOVE) Ui.Style.CHIP_ON else Ui.Style.CHIP) { pick(com.ambroise.plan3d.gl.PoolEquipTouch.MOVE) }.apply { textSize = 12.5f },
            Ui.button(this, "🗑 Retirer", if (tool == com.ambroise.plan3d.gl.PoolEquipTouch.DELETE) Ui.Style.CHIP_ON else Ui.Style.CHIP) { pick(com.ambroise.plan3d.gl.PoolEquipTouch.DELETE) }.apply { textSize = 12.5f }
        )
        for (row in chips.chunked(3)) {
            val bs = row.toMutableList()
            while (bs.size < 3) bs.add(Ui.button(this, "", Ui.Style.CHIP) {}.apply { visibility = View.INVISIBLE })
            panel.addView(Ui.buttonRow(this, *bs.toTypedArray()), Ui.lp(-1, -2).apply { topMargin = dp(6) })
        }
        val eq = Pool.equipment(z)
        val counts = Pool.equipTypes.mapNotNull { t -> eq.count { it.type == t.id }.takeIf { it > 0 }?.let { "${t.emoji} ${t.label.lowercase()} × $it" } }
        add(Ui.text(this, (if (Pool.customEquipment(z)) "Placés à la main : " else "Disposition automatique : ") + counts.joinToString(" · ").ifEmpty { "aucun" }, 13f, Palette.TEXT), 6)
        for (a in Pool.equipmentAdvice(z)) add(Ui.text(this, a, 12.5f, Palette.TEXT_SOFT), 2)
        if (Pool.customEquipment(z)) add(Ui.button(this, "↺  Revenir à la disposition automatique", Ui.Style.CHIP) {
            Pool.resetEquipment(z); equip.clearSelection(); changed(false)
        }.apply { textSize = 13f }, 6)

        add(Ui.section(this, "12 · Couverture et sécurité"))
        choices(Pool.couvertures, Pool.s(z, "couverture", "aucune")) { Pool.set(z, "couverture", it); if (it == "aucune") Pool.set(z, "couverture_fermee", false); changed(false) }
        add(Ui.text(this, "Sécurité obligatoire (piscine enterrée ou semi-enterrée)", 12.5f, Palette.TEXT_SOFT), 8)
        choices(Pool.securites, Pool.s(z, "securite", "alarme"), 2) { Pool.set(z, "securite", it); changed(false) }

        add(Ui.section(this, "13 · Chauffage et traitement de l'eau"))
        choices(Pool.chauffages, Pool.s(z, "chauffage", "aucun"), 2) { Pool.set(z, "chauffage", it); changed(false) }
        add(Ui.text(this, "Traitement", 12.5f, Palette.TEXT_SOFT), 8)
        choices(Pool.traitements, Pool.s(z, "traitement", "sel"), 2) { Pool.set(z, "traitement", it); changed(false) }

        add(Ui.section(this, "14 · Autour"))
        toggle("Douche solaire", "douche")
        toggle("Local technique", "local")

        // résumé
        add(Ui.section(this, "Fiche technique"))
        val v = Pool.volume(z)
        val sb = StringBuilder()
        sb.append("Surface d'eau : ${Geo.area(z.area)} · périmètre ${f1(z.perimeter)} m\n")
        sb.append("Volume : ${f1(v)} m³, soit ${String.format(Locale.FRANCE, "%,d", (v * 1000).toInt())} litres\n")
        sb.append("Filtration conseillée : ${f1(Pool.filtration(z))} m³/h (tout le volume en 4 h 30)\n")
        if (Pool.s(z, "chauffage", "aucun") == "pac") sb.append("Pompe à chaleur : environ ${Pool.heatPump(z).toInt()} kW (estimation)\n")
        if (Pool.s(z, "traitement", "sel") == "sel") sb.append("Sel au remplissage : environ ${Pool.salt(z).toInt()} kg (4 g/L)\n")
        add(Ui.text(this, sb.toString().trim(), 13.5f, Palette.TEXT), 0)

        add(Ui.section(this, "Budget indicatif"))
        val lines = Pool.budget(z)
        add(Ui.text(this, lines.joinToString("\n") { "• ${it.first} : ${String.format(Locale.FRANCE, "%,d €", it.second.toInt())}" }, 13f, Palette.TEXT), 0)
        add(Ui.tip(this, "💶 Total ≈ ${String.format(Locale.FRANCE, "%,d €", lines.sumOf { it.second.toDouble() }.toInt())}\nOrdres de grandeur (fournitures et équipements), hors terrassement et pose ; à comparer avec de vrais devis."), 8)

        val rem = Pool.reminders(z) + listOf(
            "🏊 " + when {
                z.area <= 10f -> "Moins de 10 m² : pas de démarche (sauf secteur protégé)."
                z.area <= 100f -> "De 10 à 100 m² : déclaration préalable en mairie."
                else -> "Plus de 100 m² : permis de construire."
            }
        )
        add(Ui.section(this, "Démarches (indicatif)"))
        add(Ui.text(this, rem.joinToString("\n\n") + "\n\nÀ vérifier auprès de ta mairie (PLU, secteur protégé, taxe d'aménagement).", 13f, Palette.TEXT), 0)
    }

    // ------------------------------------------------------------------ enregistrement

    private fun save(close: Boolean) {
        currentFocus?.clearFocus()
        Pool.updateDepth(zone)
        store.save(project)
        dirty = false
        if (close) {
            setResult(RESULT_OK, Intent())
            finish()
        }
    }

    private fun close() {
        currentFocus?.clearFocus()
        if (!dirty) { finish(); return }
        Ui.dialog(this).setTitle("Enregistrer la piscine ?")
            .setPositiveButton("Enregistrer") { _, _ -> save(true) }
            .setNegativeButton("Ne pas enregistrer") { _, _ -> finish() }
            .setNeutralButton("Annuler", null).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { close() }
}
