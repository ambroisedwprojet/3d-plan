package com.ambroise.plan3d.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.ambroise.plan3d.gl.ModelPreviewView
import com.ambroise.plan3d.inspi.InspirationAnalyzer
import com.ambroise.plan3d.inspi.InspirationImporter
import com.ambroise.plan3d.model.ColorTools
import com.ambroise.plan3d.model.FurnitureCatalog
import com.ambroise.plan3d.model.LibItem
import com.ambroise.plan3d.model.UserLibrary
import com.ambroise.plan3d.model3d.Mask
import com.ambroise.plan3d.model3d.MeshData
import com.ambroise.plan3d.model3d.ModelStore
import com.ambroise.plan3d.model3d.VoxelGrid
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Meuble depuis un plan coté : on encadre la vue de face, de côté et de dessus d'une fiche produit
 * (ou de photos sur fond clair), l'appli détecte les silhouettes, on saisit les cotes,
 * et le meuble est reconstruit en 3D par intersection des silhouettes, découpé en pavés.
 */
class PlanFurnitureActivity : Activity() {

    companion object {
        const val RES_LIB_ID = "libId"
        private const val REQ_PICK = 1
    }

    private class View3(val title: String, val hint: String, val mirrorable: Boolean)

    private val views = listOf(
        View3("Vue de face", "largeur × hauteur", false),
        View3("Vue de côté", "profondeur × hauteur (l'avant à gauche)", true),
        View3("Vue de dessus", "largeur × profondeur (l'avant en bas)", true)
    )

    private val main = Handler(Looper.getMainLooper())
    private lateinit var stage: FrameLayout
    private lateinit var actions: LinearLayout
    private lateinit var title: android.widget.TextView
    private var bitmap: Bitmap? = null
    private var crop: CropView? = null
    private val masks = arrayOfNulls<Mask>(3)
    private val rects = arrayOfNulls<Rect>(3)
    private var step = 0
    private var type = "commode"
    private var name = ""
    private var wCm = 0f
    private var dCm = 0f
    private var hCm = 0f
    private var color = FurnitureCatalog.WOOD
    private var palette = IntArray(0)
    private var mesh: MeshData? = null
    private var preview: ModelPreviewView? = null

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Palette.BG) }
        val bar = Ui.row(this).apply { setBackgroundColor(Palette.BAR); setPadding(dp(8), 0, dp(10), 0) }
        bar.addView(Ui.button(this, "‹  Annuler", Ui.Style.DARK) { finish() }, Ui.lp(-2, dp(44)).apply { leftMargin = dp(6) })
        title = Ui.text(this, "Meuble depuis un plan coté", 18f, Color.WHITE, true).apply { setPadding(dp(14), 0, dp(8), 0) }
        bar.addView(title, Ui.lp(0, -2, 1f))
        root.addView(bar, Ui.lp(-1, dp(60)))
        stage = FrameLayout(this)
        root.addView(stage, Ui.lp(-1, 0, 1f))
        actions = Ui.row(this).apply { setPadding(dp(14), dp(10), dp(14), dp(14)); setBackgroundColor(Palette.PANEL) }
        root.addView(actions, Ui.lp(-1, -2))
        setContentView(root)
        val t = FurnitureCatalog.byId(type)
        wCm = t.w * 100f; dCm = t.d * 100f; hCm = t.h * 100f
        val pick = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        try {
            startActivityForResult(Intent.createChooser(pick, "Image du plan coté ou photo sur fond clair"), REQ_PICK)
        } catch (e: Exception) {
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK) return
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) { finish(); return }
        busy("Ouverture…")
        Thread {
            val bmp = try { contentResolver.openInputStream(uri)?.use { InspirationImporter.decode(it.readBytes(), 2400) } } catch (e: Exception) { null }
            main.post {
                if (bmp == null) { Ui.toast(this, "Image illisible"); finish() } else { bitmap = bmp; frameStep(0) }
            }
        }.start()
    }

    private fun busy(s: String) {
        stage.removeAllViews()
        actions.removeAllViews()
        stage.addView(Ui.text(this, s, 16f, Palette.TEXT_SOFT).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1))
    }

    private fun setActions(vararg b: Button) {
        actions.removeAllViews()
        actions.addView(Ui.buttonRow(this, *b), Ui.lp(-1, -2))
    }

    private fun hint(s: String) {
        stage.addView(Ui.text(this, s, 14f, Color.WHITE).apply {
            background = Ui.rounded(Color.argb(170, 20, 28, 30), dp(10).toFloat())
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(12) })
    }

    /** Étape « cadre » d'une vue. */
    private fun frameStep(i: Int) {
        step = i
        val v = views[i]
        title.text = "${i + 1}/4 · ${v.title}"
        stage.removeAllViews()
        val cv = crop ?: CropView(this, bitmap!!, false).also { crop = it }
        (cv.parent as? FrameLayout)?.removeView(cv)
        rects[i]?.let { cv.sel.set(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()); cv.invalidate() }
        stage.addView(cv, FrameLayout.LayoutParams(-1, -1))
        hint("Encadre la ${v.title.lowercase()} du meuble (${v.hint}). Les cotes et textes autour sont ignorés.")
        setActions(
            Ui.button(this, if (i == 0) "Pas de vue de face" else "Passer cette vue") { masks[i] = null; next(i) },
            Ui.button(this, "✔  Détecter la silhouette", Ui.Style.PRIMARY) {
                val r = cv.selectionRect()
                rects[i] = r
                detect(i, r)
            }
        )
    }

    private fun next(i: Int) {
        if (i < 2) frameStep(i + 1) else formStep()
    }

    private fun detect(i: Int, r: Rect) {
        busy("Détection de la silhouette…")
        val bmp = bitmap!!
        Thread {
            var m: Mask? = null
            try {
                val x0 = r.left.coerceIn(0, bmp.width - 1)
                val y0 = r.top.coerceIn(0, bmp.height - 1)
                val sub = Bitmap.createBitmap(bmp, x0, y0, r.width().coerceIn(1, bmp.width - x0), r.height().coerceIn(1, bmp.height - y0))
                val k = 260f / max(sub.width, sub.height)
                val sw = (sub.width * k).roundToInt().coerceAtLeast(8)
                val sh = (sub.height * k).roundToInt().coerceAtLeast(8)
                val sc = Bitmap.createScaledBitmap(sub, sw, sh, true)
                val px = IntArray(sw * sh)
                sc.getPixels(px, 0, sw, 0, 0, sw, sh)
                val gray = IntArray(px.size) { val c = px[it]; (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000 }
                m = Mask.silhouette(gray, sw, sh)
                if (i == 0) {
                    val (pal, wts) = InspirationAnalyzer.paletteOf(bmp, r, 5)
                    palette = pal.indices.sortedByDescending { wts[it] }.map { pal[it] }
                        .filter { ColorTools.hsl(it)[2] < 0.9f }.toIntArray()
                    palette.firstOrNull()?.let { color = it }
                }
            } catch (_: Exception) {
            }
            main.post {
                if (m == null) {
                    Ui.toast(this, "Aucune forme trouvée : recadre plus près du meuble")
                    frameStep(i)
                } else {
                    masks[i] = m
                    maskStep(i)
                }
            }
        }.start()
    }

    private fun maskBitmap(m: Mask): Bitmap {
        val px = IntArray(m.w * m.h) { if (m.data[it]) Palette.ACCENT else Color.rgb(245, 243, 238) }
        return Bitmap.createBitmap(px, m.w, m.h, Bitmap.Config.ARGB_8888)
    }

    private fun maskStep(i: Int) {
        val m = masks[i] ?: return
        stage.removeAllViews()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(30), dp(20), dp(30), dp(20)) }
        col.addView(Ui.text(this, "Silhouette détectée · ${views[i].title}", 16f, Palette.TEXT, true).apply { gravity = Gravity.CENTER })
        col.addView(Ui.text(this, "En couleur : la partie pleine du meuble. Si c'est l'inverse, touche « Inverser ».", 13.5f, Palette.TEXT_SOFT).apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, dp(12)) })
        val iv = ImageView(this).apply {
            setImageBitmap(maskBitmap(m))
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = Ui.rounded(Palette.PANEL, dp(12).toFloat(), Palette.LINE, dp(1))
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        col.addView(iv, Ui.lp(-1, 0, 1f))
        stage.addView(col, FrameLayout.LayoutParams(-1, -1))
        val bs = ArrayList<Button>()
        bs.add(Ui.button(this, "‹  Recadrer") { frameStep(i) })
        bs.add(Ui.button(this, "◐  Inverser") { masks[i] = m.inverted(); maskStep(i) })
        if (views[i].mirrorable) bs.add(Ui.button(this, "↔  Miroir") { masks[i] = m.mirrored(); maskStep(i) })
        bs.add(Ui.button(this, "OK  ›", Ui.Style.PRIMARY) { next(i) })
        setActions(*bs.toTypedArray())
    }

    private fun formStep() {
        if (masks.all { it == null }) {
            Ui.toast(this, "Il faut au moins une vue")
            frameStep(0)
            return
        }
        title.text = "4/4 · Cotes et finition"
        stage.removeAllViews()
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val pv = ModelPreviewView(this)
        preview = pv
        row.addView(pv, Ui.lp(0, -1, 1f))
        val scroll = ScrollView(this).apply { setBackgroundColor(Palette.PANEL) }
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(6), dp(18), dp(24)) }
        scroll.addView(form)
        row.addView(scroll, Ui.lp(dp(360), -1))
        stage.addView(row, FrameLayout.LayoutParams(-1, -1))
        fun add(v: View, top: Int = 8) = form.addView(v, Ui.lp(-1, -2).apply { topMargin = dp(top) })

        val t = FurnitureCatalog.byId(type)
        if (name.isBlank()) name = t.label
        add(Ui.section(this, "Nom"), 0)
        add(Ui.edit(this).apply {
            setText(name)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) { name = e?.toString() ?: "" }
            })
        }, 0)
        add(Ui.section(this, "Type"))
        add(Ui.button(this, "${t.emoji}  ${t.label}  ▾") {
            val list = FurnitureCatalog.types
            Ui.dialog(this).setTitle("Type de meuble").setItems(list.map { "${it.emoji}  ${it.label}  ·  ${it.category}" }.toTypedArray()) { _, i ->
                val old = FurnitureCatalog.byId(type).label
                type = list[i].id
                if (name == old) name = list[i].label
                formStep()
            }.show()
        }, 0)
        add(Ui.section(this, "Cotes du plan"))
        add(Ui.numberField(this, "Largeur", wCm, "cm") { wCm = it.coerceIn(2f, 1000f); rebuild() }, 0)
        add(Ui.numberField(this, "Profondeur", dCm, "cm") { dCm = it.coerceIn(2f, 1000f); rebuild() }, 0)
        add(Ui.numberField(this, "Hauteur", hCm, "cm") { hCm = it.coerceIn(1f, 500f); rebuild() }, 0)
        val missing = views.indices.filter { masks[it] == null }.joinToString(", ") { views[it].title.lowercase() }
        if (missing.isNotEmpty()) add(Ui.tip(this, "Sans $missing, le meuble est prolongé tout droit dans cette direction."), 8)
        add(Ui.section(this, "Couleur"))
        val colors = (palette.toList() + FurnitureCatalog.furnitureColors.toList()).distinct().take(12).toIntArray()
        val box = FrameLayout(this)
        fun sw() {
            box.removeAllViews()
            box.addView(Ui.swatches(this, colors, color) { c -> color = c; sw(); rebuild() })
        }
        sw()
        add(box, 0)
        add(Ui.button(this, "➕  Ajouter au plan et à Mes meubles", Ui.Style.PRIMARY) { save() }, 18)
        actions.removeAllViews()
        actions.addView(Ui.buttonRow(this, Ui.button(this, "‹  Revoir les vues") { frameStep(0) }), Ui.lp(-1, -2))
        rebuild()
    }

    /** Reconstruit le volume (enveloppe des silhouettes) et met à jour l'aperçu. */
    private fun rebuild() {
        val maxD = max(wCm, max(dCm, hCm))
        val n = 44
        val nx = (n * wCm / maxD).roundToInt().coerceIn(6, n)
        val ny = (n * hCm / maxD).roundToInt().coerceIn(6, n)
        val nz = (n * dCm / maxD).roundToInt().coerceIn(6, n)
        val c = color
        Thread {
            val g = VoxelGrid.visualHull(masks[0], masks[1], masks[2], nx, ny, nz, 0)
            g.keepLargest()
            if (g.count == 0) return@Thread
            val (mb, _) = g.toMesh(intArrayOf(c))
            val m = mb.build(1f)
            main.post {
                mesh = m
                preview?.show(m, wCm / 100f, hCm / 100f, dCm / 100f)
            }
        }.start()
    }

    private fun save() {
        val m = mesh ?: return
        currentFocus?.clearFocus()
        val id = UserLibrary.newId()
        val modelId = "m_$id"
        val t = FurnitureCatalog.byId(type)
        val pv = preview
        val finish = { thumb: String? ->
            Thread {
                ModelStore.save(modelId, m)
                main.post {
                    UserLibrary.add(this, LibItem(id, name.ifBlank { t.label }, type, t.category, wCm / 100f, dCm / 100f, hCm / 100f,
                        color, ColorTools.mix(color, Color.BLACK, 0.3f), null, 0.5f, 0, thumb, "Plan coté", null, null, modelId))
                    UserLibrary.pushRecent(this, "lib:$id")
                    setResult(RESULT_OK, Intent().putExtra(RES_LIB_ID, id))
                    finish()
                }
            }.start()
        }
        if (pv == null) { finish(null); return }
        pv.capture { shot ->
            val thumb = try {
                val side = minOf(shot.width, shot.height)
                val sq = Bitmap.createBitmap(shot, (shot.width - side) / 2, (shot.height - side) / 2, side, side)
                val n = "thumb_$id.jpg"
                FileOutputStream(File(UserLibrary.dir(this), n)).use { Bitmap.createScaledBitmap(sq, 256, 256, true).compress(Bitmap.CompressFormat.JPEG, 88, it) }
                n
            } catch (e: Exception) {
                null
            }
            finish(thumb)
        }
    }
}
