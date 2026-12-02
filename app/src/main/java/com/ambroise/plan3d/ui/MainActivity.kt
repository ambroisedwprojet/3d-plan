package com.ambroise.plan3d.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.Project
import com.ambroise.plan3d.model.ProjectJson
import com.ambroise.plan3d.model.ProjectStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Écran d'accueil : liste des projets. */
class MainActivity : Activity() {

    companion object {
        private const val REQ_IMPORT = 31
    }

    private lateinit var store: ProjectStore
    private lateinit var grid: LinearLayout

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ProjectStore(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BAR)
            setPadding(dp(36), dp(26), dp(36), dp(22))
        }
        header.addView(Ui.text(this, "Plan 3D", 30f, Color.WHITE, true))
        header.addView(Ui.text(this, "Scanne une pièce, dessine ton plan et réagence tes meubles en 3D.", 15f, Color.argb(200, 255, 255, 255)).apply {
            setPadding(0, dp(4), 0, dp(16))
        })
        val actions = Ui.row(this)
        actions.addView(Ui.button(this, "＋  Nouveau projet", Ui.Style.PRIMARY) { newProject(false) }, Ui.lp(-2, dp(48)))
        actions.addView(Ui.button(this, "✨  Générer une maison", Ui.Style.PRIMARY) { startActivity(Intent(this, GeneratorActivity::class.java)) }, Ui.lp(-2, dp(48)).apply { leftMargin = dp(10) })
        actions.addView(Ui.button(this, "📷  Scanner une pièce", Ui.Style.DARK) { newProject(true) }, Ui.lp(-2, dp(48)).apply { leftMargin = dp(10) })
        actions.addView(Ui.button(this, "⤒  Importer un projet", Ui.Style.DARK) { importProject() }, Ui.lp(-2, dp(48)).apply { leftMargin = dp(10) })
        actions.addView(android.view.View(this), Ui.lp(0, 1, 1f))
        actions.addView(Ui.button(this, if (Palette.dark) "☀️  Thème clair" else "🌙  Thème sombre", Ui.Style.DARK) {
            Palette.setDark(this, !Palette.dark)
            recreate()
        }, Ui.lp(-2, dp(48)).apply { leftMargin = dp(10) })
        header.addView(actions)
        root.addView(header, Ui.lp(-1, -2))

        val scroll = ScrollView(this)
        grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(20), dp(28), dp(28))
        }
        scroll.addView(grid, FrameLayout.LayoutParams(-1, -2))
        root.addView(scroll, Ui.lp(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private var filter = "tous"

    /** Catégorie d'un projet : maison complète, intérieur seul, extérieur seul, et home cinéma. */
    private fun categories(p: Project): Set<String> {
        val out = HashSet<String>()
        val rooms = p.levels.indices.sumOf { p.roomsOf(it).size }.coerceAtLeast(p.rooms().size)
        val outside = p.zones.isNotEmpty() || p.furniture.any { com.ambroise.plan3d.model.FurnitureCatalog.isOutdoor(it.type) }
        if (p.exterior || (rooms == 0 && outside)) out.add("exterieur")
        else if (rooms >= 3 && (outside || p.levels.size > 1)) out.add("maison")
        else out.add("interieur")
        if (p.cinemas.isNotEmpty() || p.furniture.any { it.type == "ecran_projection" || it.type == "fauteuil_cinema" }) out.add("cinema")
        return out
    }

    private fun refresh() {
        grid.removeAllViews()
        val all = store.list()
        val projects = if (filter == "tous") all else all.filter { filter in categories(it) }
        if (all.isNotEmpty()) {
            val chips = Ui.row(this)
            for ((id, label) in listOf("tous" to "Tous", "maison" to "🏡 Maisons", "interieur" to "🛋️ Intérieur", "exterieur" to "🌳 Extérieur", "cinema" to "🎬 Home cinéma")) {
                val n = if (id == "tous") all.size else all.count { id in categories(it) }
                chips.addView(Ui.button(this, "$label  $n", if (filter == id) Ui.Style.CHIP_ON else Ui.Style.CHIP) { filter = id; refresh() }.apply { textSize = 13.5f },
                    Ui.lp(-2, dp(42)).apply { rightMargin = dp(8) })
            }
            grid.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, Ui.lp(-1, -2).apply { bottomMargin = dp(12) })
        }
        if (projects.isEmpty() && all.isNotEmpty()) {
            grid.addView(Ui.tip(this, "Aucun projet dans cette catégorie."), Ui.lp(-1, -2))
            return
        }
        if (all.isEmpty()) {
            grid.addView(Ui.tip(this, "Aucun projet pour l'instant.\n\n• « Scanner une pièce » : vise les coins de ta pièce avec la caméra, les murs se créent tout seuls.\n• « Nouveau projet » : dessine ton plan au S Pen, il passe en 3D en temps réel.\n• « Générer une maison » : décris-la avec tes mots, l'appli dessine trois plans meublés.").apply {
                textSize = 16f
            }, Ui.lp(-1, -2))
            return
        }
        grid.addView(Ui.section(this, "Mes projets"))
        val perRow = 3
        var row: LinearLayout? = null
        projects.forEachIndexed { i, p ->
            if (i % perRow == 0) {
                val r = Ui.row(this).apply { gravity = Gravity.TOP }
                row = r
                grid.addView(r, Ui.lp(-1, -2).apply { bottomMargin = dp(16) })
            }
            row?.addView(card(p), Ui.lp(0, -2, 1f).apply { if (i % perRow != 0) leftMargin = dp(16) })
        }
        val rest = projects.size % perRow
        if (rest != 0) {
            for (k in rest until perRow) row?.addView(View(this), Ui.lp(0, 1, 1f).apply { leftMargin = dp(16) })
        }
    }

    private fun card(p: Project): View {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(Palette.PANEL, dp(16).toFloat(), Palette.LINE, dp(1))
            setPadding(dp(10), dp(10), dp(10), dp(14))
            isClickable = true
            setOnClickListener { open(p.id, false) }
            setOnLongClickListener { projectMenu(p); true }
        }
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = Ui.rounded(Palette.PLAN_BG, dp(10).toFloat())
            if (p.walls.isNotEmpty() || p.furniture.isNotEmpty()) {
                setImageBitmap(Exporter.planBitmap(p, dp(300), dp(180), resources.displayMetrics.density * 0.6f))
            }
        }
        c.addView(img, Ui.lp(-1, dp(180)))
        c.addView(Ui.text(this, p.name, 17f, Palette.TEXT, true).apply { setPadding(dp(4), dp(10), dp(4), 0) })
        val date = SimpleDateFormat("d MMM yyyy · HH:mm", Locale.FRANCE).format(Date(p.modified))
        val rooms = p.rooms()
        c.addView(Ui.text(this, "${rooms.size} pièce(s) · ${Geo.area(p.totalArea())} · ${p.furniture.size} meuble(s)\nModifié le $date", 13f, Palette.TEXT_SOFT).apply {
            setPadding(dp(4), dp(2), dp(4), 0)
        })
        return c
    }

    private fun open(id: String, autoScan: Boolean) {
        startActivity(
            Intent(this, EditorActivity::class.java)
                .putExtra(EditorActivity.EXTRA_ID, id)
                .putExtra(EditorActivity.EXTRA_AUTO_SCAN, autoScan)
        )
    }

    private fun newProject(scan: Boolean) {
        val n = store.list().size + 1
        if (scan) {
            open(store.create("Pièce scannée $n").id, true)
            return
        }
        Ui.dialog(this).setTitle("Nouveau projet")
            .setItems(arrayOf("🏠  Intérieur — pièces, meubles, déco", "🌳  Extérieur — terrain, terrasse, piscine, jardin")) { _, which ->
                val p = store.create(if (which == 1) "Jardin $n" else "Projet $n")
                if (which == 1) {
                    p.kind = "exterieur"
                    store.save(p)
                }
                open(p.id, false)
            }.show()
    }

    private fun projectMenu(p: Project) {
        Ui.dialog(this)
            .setTitle(p.name)
            .setItems(arrayOf("Renommer", "Dupliquer", "Supprimer")) { _, which ->
                when (which) {
                    0 -> rename(p)
                    1 -> {
                        val copy = ProjectJson.fromJson(ProjectJson.toJson(p))
                        copy.id = UUID.randomUUID().toString()
                        copy.name = p.name + " (copie)"
                        store.save(copy)
                        refresh()
                    }
                    2 -> Ui.dialog(this)
                        .setTitle("Supprimer « ${p.name} » ?")
                        .setMessage("Cette action est définitive.")
                        .setPositiveButton("Supprimer") { _, _ -> store.delete(p.id); refresh() }
                        .setNegativeButton("Annuler", null)
                        .show()
                    else -> {}
                }
            }
            .show()
    }

    private fun rename(p: Project) {
        val input = Ui.edit(this).apply {
            setText(p.name)
            setSingleLine(true)
            setSelectAllOnFocus(true)
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(22), dp(8), dp(22), 0)
            addView(input)
        }
        Ui.dialog(this)
            .setTitle("Renommer")
            .setView(box)
            .setPositiveButton("OK") { _, _ ->
                val n = input.text.toString().trim()
                if (n.isNotEmpty()) {
                    p.name = n
                    store.save(p)
                    refresh()
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun importProject() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(i, REQ_IMPORT)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_IMPORT || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val text = contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return
            val p = store.importJson(text)
            Ui.toast(this, "Projet importé : ${p.name}")
            open(p.id, false)
        } catch (e: Exception) {
            Ui.toast(this, "Ce fichier n'est pas un projet Plan 3D")
        }
    }
}
