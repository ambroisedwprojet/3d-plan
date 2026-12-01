package com.ambroise.plan3d.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.ambroise.plan3d.gl.TextureLib
import com.ambroise.plan3d.inspi.InspirationAnalyzer
import com.ambroise.plan3d.inspi.InspirationImporter
import com.ambroise.plan3d.model.ColorTools
import com.ambroise.plan3d.model.FurnitureCatalog
import com.ambroise.plan3d.model.LibItem
import com.ambroise.plan3d.model.UserLibrary
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

/**
 * Photo → matière, ou photo d'un produit → meuble.
 * Matière : on choisit un carré de la photo, il devient une matière répétable (sol, mur, tissu…).
 * Meuble : on encadre le meuble, on choisit un morceau de sa matière, puis son type et ses dimensions.
 */
class PhotoCropActivity : Activity() {

    companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_TEXTURE = 0
        const val MODE_FURNITURE = 1
        const val RES_KEY = "key"
        const val RES_COLOR = "color"
        const val RES_LIB_ID = "libId"
        private const val REQ_PICK = 1
    }

    private var mode = MODE_TEXTURE
    private var bitmap: Bitmap? = null
    private var crop: CropView? = null
    private lateinit var root: LinearLayout
    private lateinit var title: TextView
    private lateinit var stage: FrameLayout
    private lateinit var actions: LinearLayout
    private val main = Handler(Looper.getMainLooper())
    private var seamless = true

    // Meuble
    private var furnRect: RectF? = null
    private var materialKey: String? = null
    private var materialColor = 0
    private var colors = IntArray(0)
    private var suggestions = ArrayList<String>()
    private var type = "commode"
    private var color1 = FurnitureCatalog.WOOD
    private var color2 = FurnitureCatalog.DARK
    private var useMaterial = true

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = intent.getIntExtra(EXTRA_MODE, MODE_TEXTURE)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Palette.BG) }
        val bar = Ui.row(this).apply { setBackgroundColor(Palette.BAR); setPadding(dp(8), 0, dp(10), 0) }
        bar.addView(Ui.button(this, "‹  Annuler", Ui.Style.DARK) { finish() }, Ui.lp(-2, dp(44)).apply { leftMargin = dp(6) })
        title = Ui.text(this, "", 18f, Color.WHITE, true).apply { setPadding(dp(14), 0, dp(8), 0) }
        bar.addView(title, Ui.lp(0, -2, 1f))
        root.addView(bar, Ui.lp(-1, dp(60)))
        stage = FrameLayout(this)
        root.addView(stage, Ui.lp(-1, 0, 1f))
        actions = Ui.row(this).apply { setPadding(dp(14), dp(10), dp(14), dp(14)); setBackgroundColor(Palette.PANEL) }
        root.addView(actions, Ui.lp(-1, -2))
        setContentView(root)
        title.text = if (mode == MODE_TEXTURE) "Matière depuis une photo" else "Meuble depuis une photo"
        val pick = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        try {
            startActivityForResult(Intent.createChooser(pick, "Choisir une photo"), REQ_PICK)
        } catch (e: Exception) {
            Ui.toast(this, "Aucune galerie disponible")
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK) return
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) { finish(); return }
        busy("Ouverture de la photo…")
        Thread {
            val bmp = load(uri)
            main.post {
                if (bmp == null) {
                    Ui.toast(this, "Impossible d'ouvrir cette image")
                    finish()
                } else {
                    bitmap = bmp
                    if (mode == MODE_TEXTURE) stepTexture() else stepFrame()
                }
            }
        }.start()
    }

    private fun load(uri: Uri): Bitmap? = try {
        contentResolver.openInputStream(uri)?.use { InspirationImporter.decode(it.readBytes(), 2000) }
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    private fun busy(msg: String) {
        stage.removeAllViews()
        actions.removeAllViews()
        stage.addView(Ui.text(this, msg, 16f, Palette.TEXT_SOFT).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1))
    }

    private fun showCrop(square: Boolean, around: RectF? = null): CropView {
        stage.removeAllViews()
        val bmp = bitmap!!
        val cv = crop?.takeIf { it.bitmap == bmp } ?: CropView(this, bmp, square)
        if (cv.square != square || around != null) cv.setSquare(square, around)
        crop = cv
        (cv.parent as? FrameLayout)?.removeView(cv)
        stage.addView(cv, FrameLayout.LayoutParams(-1, -1))
        return cv
    }

    private fun hint(s: String) {
        stage.addView(Ui.text(this, s, 14f, Color.WHITE).apply {
            background = Ui.rounded(Color.argb(170, 20, 28, 30), dp(10).toFloat())
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(12) })
    }

    private fun setActions(vararg b: android.widget.Button) {
        actions.removeAllViews()
        actions.addView(Ui.buttonRow(this, *b), Ui.lp(-1, -2))
    }

    // ------------------------------------------------------------------ matière seule

    private fun stepTexture() {
        val cv = showCrop(true)
        hint("Cadre un morceau de matière bien de face (parquet, carrelage, tissu…)")
        lateinit var seam: android.widget.Button
        seam = Ui.button(this, "🔁  Raccord invisible : oui", Ui.Style.CHIP_ON) {
            seamless = !seamless
            seam.text = if (seamless) "🔁  Raccord invisible : oui" else "🔁  Raccord invisible : non"
            Ui.styleButton(seam, if (seamless) Ui.Style.CHIP_ON else Ui.Style.CHIP)
        }
        setActions(seam, Ui.button(this, "✔  Utiliser cette matière", Ui.Style.PRIMARY) {
            val r = cv.selectionRect()
            busy("Création de la matière…")
            Thread {
                val key = try { TextureLib.importPhoto(this, bitmap!!, r, seamless) } catch (e: Exception) { null }
                val avg = key?.let { TextureLib.load(this, it) }?.let { b -> TextureLib.average(b).also { b.recycle() } } ?: 0
                main.post {
                    if (key == null) {
                        Ui.toast(this, "Impossible de créer la matière")
                        stepTexture()
                    } else {
                        setResult(RESULT_OK, Intent().putExtra(RES_KEY, key).putExtra(RES_COLOR, avg))
                        finish()
                    }
                }
            }.start()
        })
    }

    // ------------------------------------------------------------------ meuble

    private fun stepFrame() {
        val cv = showCrop(false)
        furnRect?.let { cv.sel.set(it); cv.invalidate() }
        hint("1/3 · Encadre le meuble au plus près")
        setActions(Ui.button(this, "Suivant  ›", Ui.Style.PRIMARY) {
            furnRect = RectF(cv.sel)
            analyzeFurniture(cv.selectionRect())
        })
    }

    private fun analyzeFurniture(r: Rect) {
        busy("Analyse des couleurs et du type de meuble…")
        val bmp = bitmap!!
        Thread {
            // Couleurs : on écarte celles du fond (bords du cadre)
            val (pal, w) = InspirationAnalyzer.paletteOf(bmp, r, 5)
            val border = borderColor(bmp, r)
            val order = pal.indices.sortedByDescending { w[it] }
            val kept = order.filter { ColorTools.dist(pal[it], border) > 34f }.ifEmpty { order }
            val cols = kept.map { pal[it] } + order.filter { it !in kept }.map { pal[it] }
            // Type : étiquettes ML Kit (hors ligne)
            val found = ArrayList<String>()
            try {
                val sub = Bitmap.createBitmap(bmp, r.left.coerceAtLeast(0), r.top.coerceAtLeast(0),
                    r.width().coerceAtMost(bmp.width - r.left.coerceAtLeast(0)).coerceAtLeast(1),
                    r.height().coerceAtMost(bmp.height - r.top.coerceAtLeast(0)).coerceAtLeast(1))
                val labeler = ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.35f).build())
                val labels = Tasks.await(labeler.process(InputImage.fromBitmap(sub, 0)))
                for (l in labels.sortedByDescending { it.confidence }) {
                    val t = InspirationAnalyzer.typeFor(l.text) ?: continue
                    if (t !in found) found.add(t)
                }
            } catch (_: Exception) {
            }
            main.post {
                colors = cols.toIntArray()
                suggestions = found
                if (found.isNotEmpty()) type = found[0]
                val t = FurnitureCatalog.byId(type)
                color1 = colors.getOrNull(0) ?: t.color
                color2 = colors.getOrNull(1) ?: t.color2
                stepMaterial()
            }
        }.start()
    }

    private fun borderColor(bmp: Bitmap, r: Rect): Int {
        var rs = 0L; var gs = 0L; var bs = 0L; var n = 0
        val steps = 24
        for (i in 0..steps) {
            val x = r.left + (r.width() - 1) * i / steps
            val y = r.top + (r.height() - 1) * i / steps
            for ((px, py) in listOf(x to r.top + 2, x to r.bottom - 3, r.left + 2 to y, r.right - 3 to y)) {
                val c = bmp.getPixel(px.coerceIn(0, bmp.width - 1), py.coerceIn(0, bmp.height - 1))
                rs += (c shr 16) and 0xFF; gs += (c shr 8) and 0xFF; bs += c and 0xFF; n++
            }
        }
        return ColorTools.rgb((rs / n).toInt(), (gs / n).toInt(), (bs / n).toInt())
    }

    private fun stepMaterial() {
        val cv = showCrop(true, furnRect)
        hint("2/3 · Choisis un morceau de la matière (tissu, bois…)")
        setActions(
            Ui.button(this, "Couleurs seulement") {
                useMaterial = false
                materialKey = null
                stepForm()
            },
            Ui.button(this, "✔  Prendre cette matière", Ui.Style.PRIMARY) {
                val r = cv.selectionRect()
                busy("Création de la matière…")
                Thread {
                    val key = try { TextureLib.importPhoto(this, bitmap!!, r, true) } catch (e: Exception) { null }
                    val avg = key?.let { TextureLib.load(this, it) }?.let { b -> TextureLib.average(b).also { b.recycle() } } ?: 0
                    main.post {
                        materialKey = key
                        materialColor = avg
                        useMaterial = key != null
                        stepForm()
                    }
                }.start()
            }
        )
    }

    private fun stepForm() {
        stage.removeAllViews()
        val scroll = ScrollView(this).apply { setBackgroundColor(Palette.PANEL) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(12), dp(24), dp(24)) }
        scroll.addView(col)
        stage.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        fun add(v: View, top: Int = 8) = col.addView(v, Ui.lp(-1, -2).apply { topMargin = dp(top) })

        val t = FurnitureCatalog.byId(type)
        add(Ui.section(this, "3/3 · Ton meuble"), 0)
        val head = Ui.row(this)
        furnRect?.let { fr ->
            val bmp = bitmap!!
            val r = Rect(fr.left.toInt(), fr.top.toInt(), fr.right.toInt(), fr.bottom.toInt())
            try {
                val sub = Bitmap.createBitmap(bmp, r.left.coerceAtLeast(0), r.top.coerceAtLeast(0),
                    r.width().coerceAtMost(bmp.width - r.left.coerceAtLeast(0)).coerceAtLeast(1),
                    r.height().coerceAtMost(bmp.height - r.top.coerceAtLeast(0)).coerceAtLeast(1))
                head.addView(ImageView(this).apply { setImageBitmap(sub); scaleType = ImageView.ScaleType.FIT_CENTER }, Ui.lp(dp(150), dp(150)))
            } catch (_: Exception) {
            }
        }
        val name = Ui.edit(this).apply {
            hint = "Nom (ex. Commode Hemnes)"
            setText(t.label)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val headCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, 0, 0) }
        headCol.addView(Ui.text(this, "Nom", 13f, Palette.TEXT_SOFT))
        headCol.addView(name, Ui.lp(-1, -2))
        head.addView(headCol, Ui.lp(0, -2, 1f))
        add(head, 4)

        add(Ui.section(this, "Type de meuble"))
        if (suggestions.isNotEmpty()) add(Ui.text(this, "Reconnu sur la photo : " + suggestions.take(3).joinToString(", ") { FurnitureCatalog.byId(it).label.lowercase() }, 13f, Palette.TEXT_SOFT), 0)
        lateinit var typeBtn: android.widget.Button
        var wField: LinearLayout? = null
        var dField: LinearLayout? = null
        var hField: LinearLayout? = null
        var w = t.w * 100f
        var dd = t.d * 100f
        var h = t.h * 100f
        val dims = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun buildDims() {
            dims.removeAllViews()
            wField = Ui.numberField(this, "Largeur", w, "cm") { v -> w = v }
            dField = Ui.numberField(this, "Profondeur", dd, "cm") { v -> dd = v }
            hField = Ui.numberField(this, "Hauteur", h, "cm") { v -> h = v }
            dims.addView(wField); dims.addView(dField); dims.addView(hField)
        }
        typeBtn = Ui.button(this, "${t.emoji}  ${t.label}  ▾") {
            val ordered = suggestions.map { FurnitureCatalog.byId(it) } + FurnitureCatalog.types.filter { it.id !in suggestions }
            Ui.dialog(this).setTitle("Type de meuble")
                .setItems(ordered.map { (if (it.id in suggestions) "✨ " else "") + "${it.emoji}  ${it.label}  ·  ${it.category}" }.toTypedArray()) { _, i ->
                    val nt = ordered[i]
                    val oldLabel = FurnitureCatalog.byId(type).label
                    type = nt.id
                    typeBtn.text = "${nt.emoji}  ${nt.label}  ▾"
                    if (name.text.toString() == oldLabel) name.setText(nt.label)
                    w = nt.w * 100f; dd = nt.d * 100f; h = nt.h * 100f
                    buildDims()
                }.show()
        }
        add(typeBtn, 0)
        add(Ui.section(this, "Dimensions (lues sur la fiche produit)"))
        buildDims()
        add(dims, 0)

        add(Ui.section(this, "Couleur principale"))
        val palette = (colors.toList() + listOf(t.color, t.color2, FurnitureCatalog.WHITE, FurnitureCatalog.DARK)).distinct().take(9).toIntArray()
        val c1Box = FrameLayout(this)
        val c2Box = FrameLayout(this)
        fun swatchRows() {
            c1Box.removeAllViews(); c2Box.removeAllViews()
            c1Box.addView(Ui.swatches(this, palette, color1) { c -> color1 = c; swatchRows() })
            c2Box.addView(Ui.swatches(this, palette, color2) { c -> color2 = c; swatchRows() })
        }
        swatchRows()
        add(c1Box, 0)
        add(Ui.section(this, "Couleur secondaire (pieds, poignées…)"))
        add(c2Box, 0)

        if (materialKey != null) {
            add(Ui.section(this, "Matière"))
            val r = Ui.row(this)
            val iv = ImageView(this)
            Thread { val b = TextureLib.thumb(this, materialKey!!, dp(72)); main.post { iv.setImageBitmap(b) } }.start()
            r.addView(iv, Ui.lp(dp(72), dp(72)))
            lateinit var mb: android.widget.Button
            mb = Ui.button(this, "Appliquer la matière : oui", Ui.Style.CHIP_ON) {
                useMaterial = !useMaterial
                mb.text = if (useMaterial) "Appliquer la matière : oui" else "Appliquer la matière : non"
                Ui.styleButton(mb, if (useMaterial) Ui.Style.CHIP_ON else Ui.Style.CHIP)
            }
            r.addView(mb, Ui.lp(0, dp(48), 1f).apply { leftMargin = dp(12) })
            add(r, 0)
        }

        setActions(
            Ui.button(this, "‹  Retour") { stepMaterial() },
            Ui.button(this, "➕  Ajouter au plan et à Mes meubles", Ui.Style.PRIMARY) {
                currentFocus?.clearFocus()
                val id = UserLibrary.newId()
                val thumbName = saveThumb(id)
                val nt = FurnitureCatalog.byId(type)
                val item = LibItem(
                    id, name.text.toString().ifBlank { nt.label }, type, nt.category,
                    (w / 100f).coerceIn(0.05f, 8f), (dd / 100f).coerceIn(0.02f, 8f), (h / 100f).coerceIn(0.01f, 4f),
                    color1, color2,
                    if (useMaterial) materialKey else null, 0.5f, if (useMaterial) materialColor else 0,
                    thumbName, "Photo", null
                )
                UserLibrary.add(this, item)
                UserLibrary.pushRecent(this, "lib:$id")
                setResult(RESULT_OK, Intent().putExtra(RES_LIB_ID, id))
                finish()
            }
        )
    }

    private fun saveThumb(id: String): String? {
        val bmp = bitmap ?: return null
        val fr = furnRect ?: return null
        return try {
            val r = Rect(fr.left.toInt().coerceAtLeast(0), fr.top.toInt().coerceAtLeast(0), fr.right.toInt().coerceAtMost(bmp.width), fr.bottom.toInt().coerceAtMost(bmp.height))
            val sub = Bitmap.createBitmap(bmp, r.left, r.top, r.width().coerceAtLeast(1), r.height().coerceAtLeast(1))
            val k = 256f / max(sub.width, sub.height)
            val sc = if (k < 1f) Bitmap.createScaledBitmap(sub, (sub.width * k).toInt().coerceAtLeast(1), (sub.height * k).toInt().coerceAtLeast(1), true) else sub
            val name = "thumb_$id.jpg"
            FileOutputStream(File(UserLibrary.dir(this), name)).use { sc.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            name
        } catch (e: Exception) {
            null
        }
    }
}
