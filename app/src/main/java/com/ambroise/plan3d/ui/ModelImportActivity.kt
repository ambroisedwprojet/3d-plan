package com.ambroise.plan3d.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.ambroise.plan3d.gl.ModelPreviewView
import com.ambroise.plan3d.model.FurnitureCatalog
import com.ambroise.plan3d.model.LibItem
import com.ambroise.plan3d.model.UserLibrary
import com.ambroise.plan3d.model3d.ImportException
import com.ambroise.plan3d.model3d.MeshBuilder
import com.ambroise.plan3d.model3d.MeshData
import com.ambroise.plan3d.model3d.ModelImporter
import com.ambroise.plan3d.model3d.ModelStore
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

/**
 * Import d'un modèle 3D : aperçu, orientation, unité, dimensions réelles, catégorie,
 * source et licence ; il rejoint « Mes meubles ».
 */
class ModelImportActivity : Activity() {

    companion object {
        const val EXTRA_PATH = "path"
        const val EXTRA_NAME = "name"
        const val EXTRA_SOURCE = "source"
        const val EXTRA_LICENSE = "license"
        const val EXTRA_AUTHOR = "author"
        const val EXTRA_TITLE = "title"
        const val RES_LIB_ID = "libId"
        private const val REQ_PICK = 1

        val LICENSES = listOf(
            "CC0 (domaine public)", "CC BY (citer l'auteur)", "CC BY-SA", "CC BY-NC (pas d'usage commercial)",
            "Licence du site (libre de droits)", "Usage personnel", "Inconnue"
        )

        /** Devine la licence d'après le site et le texte de la page. */
        fun guessLicense(url: String?, pageText: String?): String? {
            val t = (pageText ?: "").lowercase()
            when {
                "attribution-noncommercial" in t || "cc by-nc" in t || "cc-by-nc" in t -> return LICENSES[3]
                "attribution-sharealike" in t || "cc by-sa" in t || "cc-by-sa" in t -> return LICENSES[2]
                "cc0" in t || "public domain" in t || "domaine public" in t -> return LICENSES[0]
                "cc attribution" in t || "creative commons attribution" in t || "cc by 4" in t || "cc-by" in t || "cc by" in t -> return LICENSES[1]
                "royalty free" in t || "royalty-free" in t -> return LICENSES[4]
                "personal use" in t -> return LICENSES[5]
            }
            val u = (url ?: "").lowercase()
            return when {
                "kenney.nl" in u || "quaternius" in u || "polyhaven" in u -> LICENSES[0]
                "3dwarehouse" in u -> LICENSES[4]
                else -> null
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var stage: FrameLayout
    private lateinit var form: LinearLayout
    private lateinit var preview: ModelPreviewView
    private var builder: MeshBuilder? = null
    private var mesh: MeshData? = null
    private var unit = 1f
    private var raw = floatArrayOf(1f, 1f, 1f) // taille dans les unités du fichier
    private var w = 1f
    private var h = 1f
    private var d = 1f
    private var keepRatio = true
    private var type = "commode"
    private var name = "Modèle 3D"
    private var source: String? = null
    private var license: String? = null
    private var author: String? = null
    private var format = ""
    private var notes: List<String> = emptyList()
    private var useFileName = false

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Palette.BG) }
        val bar = Ui.row(this).apply { setBackgroundColor(Palette.BAR); setPadding(dp(8), 0, dp(10), 0) }
        bar.addView(Ui.button(this, "‹  Annuler", Ui.Style.DARK) { finish() }, Ui.lp(-2, dp(44)).apply { leftMargin = dp(6) })
        bar.addView(Ui.text(this, "Importer un modèle 3D", 18f, Color.WHITE, true).apply { setPadding(dp(14), 0, dp(8), 0) }, Ui.lp(0, -2, 1f))
        root.addView(bar, Ui.lp(-1, dp(60)))
        stage = FrameLayout(this)
        root.addView(stage, Ui.lp(-1, 0, 1f))
        setContentView(root)

        source = intent.getStringExtra(EXTRA_SOURCE)
        license = intent.getStringExtra(EXTRA_LICENSE)
        author = intent.getStringExtra(EXTRA_AUTHOR)
        intent.getStringExtra(EXTRA_TITLE)?.let { name = it }
        val path = intent.getStringExtra(EXTRA_PATH)
        if (path != null) {
            load(File(path), intent.getStringExtra(EXTRA_NAME) ?: File(path).name)
        } else {
            val pick = Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
            try {
                startActivityForResult(Intent.createChooser(pick, "Choisir un modèle 3D (GLB, OBJ, FBX, DAE, 3DS, STL, ZIP)"), REQ_PICK)
            } catch (e: Exception) {
                Ui.toast(this, "Aucun gestionnaire de fichiers")
                finish()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK) return
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) { finish(); return }
        val display = displayName(uri)
        message("Copie du fichier…")
        Thread {
            val f = File(File(cacheDir, "import").apply { mkdirs() }, "fichier_" + display.replace(Regex("[^A-Za-z0-9._-]"), "_"))
            val ok = try {
                contentResolver.openInputStream(uri)?.use { i -> FileOutputStream(f).use { i.copyTo(it) } } != null
            } catch (e: Exception) {
                false
            }
            main.post { if (ok) load(f, display) else { Ui.toast(this, "Impossible de lire ce fichier"); finish() } }
        }.start()
    }

    private fun displayName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0) ?: "modele"
            }
        } catch (_: Exception) {
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "modele"
    }

    private fun message(s: String) {
        stage.removeAllViews()
        stage.addView(Ui.text(this, s, 16f, Palette.TEXT_SOFT).apply { gravity = Gravity.CENTER; setPadding(dp(30), 0, dp(30), 0) }, FrameLayout.LayoutParams(-1, -1))
    }

    /** Couleur moyenne d'une image (textures des modèles). */
    private fun imageColor(bytes: ByteArray): Int? {
        val o = BitmapFactory.Options().apply { inSampleSize = 8 }
        val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o) ?: return null
        val s = Bitmap.createScaledBitmap(b, 8, 8, true)
        var r = 0L; var g = 0L; var bl = 0L
        for (y in 0 until 8) for (x in 0 until 8) { val c = s.getPixel(x, y); r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; bl += c and 0xFF }
        if (s != b) s.recycle()
        b.recycle()
        return (0xFF shl 24) or ((r / 64).toInt() shl 16) or ((g / 64).toInt() shl 8) or (bl / 64).toInt()
    }

    private fun load(f: File, display: String) {
        message("Ouverture…\n$display")
        Thread {
            try {
                val list = ModelImporter.candidates(f, display, File(cacheDir, "import_work"))
                main.post {
                    if (list.size == 1) parse(list[0].first, list[0].second)
                    else {
                        useFileName = true
                        val shown = list.take(300)
                        Ui.dialog(this).setTitle("${list.size} modèles dans l'archive : lequel ?")
                            .setItems(shown.map { it.second }.toTypedArray()) { _, i -> parse(shown[i].first, shown[i].second) }
                            .setOnCancelListener { finish() }
                            .show()
                    }
                }
            } catch (e: ImportException) {
                main.post { fail(e.message ?: "Import impossible") }
            } catch (e: Exception) {
                main.post { fail("Import impossible : ${e.javaClass.simpleName} ${e.message ?: ""}") }
            }
        }.start()
    }

    private fun parse(f: File, display: String) {
        message("Lecture du modèle…\n$display")
        if (useFileName || name == "Modèle 3D" || intent.getStringExtra(EXTRA_TITLE) == null) name = display.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim().ifEmpty { "Modèle 3D" }.replaceFirstChar { it.uppercase() }
        Thread {
            try {
                val parsed = ModelImporter.readOne(f, display, ::imageColor)
                val u = ModelImporter.unitFor(parsed)
                val m = parsed.builder.build(u)
                main.post {
                    builder = parsed.builder
                    format = parsed.format
                    notes = parsed.notes
                    unit = u
                    raw = floatArrayOf(m.size[0] / u, m.size[1] / u, m.size[2] / u)
                    mesh = m
                    w = m.size[0]; h = m.size[1]; d = m.size[2]
                    showForm()
                }
            } catch (e: ImportException) {
                main.post { fail(e.message ?: "Import impossible") }
            } catch (e: OutOfMemoryError) {
                main.post { fail("Modèle trop lourd pour la tablette") }
            } catch (e: Exception) {
                main.post { fail("Import impossible : ${e.javaClass.simpleName} ${e.message ?: ""}") }
            }
        }.start()
    }

    private fun fail(msg: String) {
        message("⚠  $msg")
        val back = Ui.button(this, "Fermer", Ui.Style.PRIMARY) { finish() }
        stage.addView(back, FrameLayout.LayoutParams(-2, dp(48), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(30) })
    }

    private fun showForm() {
        stage.removeAllViews()
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        preview = ModelPreviewView(this)
        val pv = FrameLayout(this)
        pv.addView(preview, FrameLayout.LayoutParams(-1, -1))
        pv.addView(Ui.text(this, "Glisse pour tourner · pince pour zoomer · la face avant regarde vers toi", 12.5f, Color.WHITE).apply {
            background = Ui.rounded(Color.argb(150, 20, 28, 30), dp(10).toFloat())
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(12) })
        row.addView(pv, Ui.lp(0, -1, 1f))
        val scroll = ScrollView(this).apply { setBackgroundColor(Palette.PANEL) }
        form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(6), dp(18), dp(24)) }
        scroll.addView(form)
        row.addView(scroll, Ui.lp(dp(380), -1))
        stage.addView(row, FrameLayout.LayoutParams(-1, -1))
        mesh?.let { preview.show(it, w, h, d) }
        buildForm()
    }

    private fun add(v: View, top: Int = 8) = form.addView(v, Ui.lp(-1, -2).apply { topMargin = dp(top) })

    private fun buildForm() {
        form.removeAllViews()
        val m = mesh ?: return
        add(Ui.section(this, "Modèle"), 0)
        add(Ui.text(this, "$format · ${m.triangles} triangles · ${m.batches.size} couleur(s)", 13f, Palette.TEXT_SOFT), 0)
        for (n in notes) add(Ui.tip(this, n), 6)
        val nameField = Ui.edit(this).apply {
            setText(name)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) { name = e?.toString() ?: "" }
            })
        }
        add(nameField, 4)

        add(Ui.section(this, "Orientation"))
        add(Ui.text(this, "Le modèle doit être debout, face avant vers toi.", 12.5f, Palette.TEXT_SOFT), 0)
        val o1 = Ui.button(this, "↥  Redresser") { rotate(floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, -1f, 0f)) }
        val o2 = Ui.button(this, "↻  Tourner 90°") { rotate(floatArrayOf(0f, 0f, 1f, 0f, 1f, 0f, -1f, 0f, 0f)) }
        val o3 = Ui.button(this, "⇅  Retourner") { rotate(floatArrayOf(1f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, -1f)) }
        for (b in listOf(o1, o2, o3)) b.textSize = 13f
        form.addView(Ui.buttonRow(this, o1, o2, o3), Ui.lp(-1, -2).apply { topMargin = dp(6) })

        add(Ui.section(this, "Unité du fichier  ·  ${ModelImporter.unitLabel(unit)}"))
        val units = listOf(1f to "m", 0.01f to "cm", 0.001f to "mm", 0.0254f to "pouces")
        val ub = units.map { (u, l) ->
            Ui.button(this, l, if (kotlin.math.abs(u - unit) < 1e-5f) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
                unit = u
                w = raw[0] * u; h = raw[1] * u; d = raw[2] * u
                preview.show(m, w, h, d)
                buildForm()
            }.apply { textSize = 13f }
        }
        form.addView(Ui.buttonRow(this, *ub.toTypedArray()), Ui.lp(-1, -2).apply { topMargin = dp(4) })

        add(Ui.section(this, "Dimensions réelles"))
        lateinit var lockBtn: Button
        lockBtn = Ui.button(this, if (keepRatio) "🔗  Proportions gardées" else "⛓  Proportions libres", if (keepRatio) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
            keepRatio = !keepRatio
            buildForm()
        }
        lockBtn.textSize = 13f
        add(lockBtn, 0)
        fun setDim(axis: Int, v: Float) {
            val nv = (v / 100f).coerceIn(0.01f, 30f)
            if (keepRatio) {
                val k = nv / when (axis) { 0 -> w; 1 -> h; else -> d }
                w *= k; h *= k; d *= k
            } else when (axis) { 0 -> w = nv; 1 -> h = nv; else -> d = nv }
            preview.show(m, w, h, d)
            form.post { buildForm() }
        }
        add(Ui.numberField(this, "Largeur", w * 100f, "cm") { setDim(0, it) }, 0)
        add(Ui.numberField(this, "Profondeur", d * 100f, "cm") { setDim(2, it) }, 0)
        add(Ui.numberField(this, "Hauteur", h * 100f, "cm") { setDim(1, it) }, 0)

        add(Ui.section(this, "Catégorie"))
        val t = FurnitureCatalog.byId(type)
        add(Ui.button(this, "${t.emoji}  ${t.label}  ·  ${t.category}  ▾") {
            val list = FurnitureCatalog.types
            Ui.dialog(this).setTitle("Ce modèle est un…")
                .setItems(list.map { "${it.emoji}  ${it.label}  ·  ${it.category}" }.toTypedArray()) { _, i ->
                    type = list[i].id
                    buildForm()
                }.show()
        }, 0)
        add(Ui.text(this, "Sert à le ranger, au filtre de recherche et à sa hauteur de pose (TV, suspension…).", 12.5f, Palette.TEXT_SOFT), 4)

        add(Ui.section(this, "Source et licence"))
        val src = Ui.edit(this).apply { hint = "Lien de la page du modèle"; setText(source ?: ""); setSingleLine(true); textSize = 13.5f }
        add(src, 0)
        val auth = Ui.edit(this).apply { hint = "Auteur (pour le citer si la licence le demande)"; setText(author ?: ""); setSingleLine(true); textSize = 13.5f }
        add(auth, 4)
        val lic = Ui.row(this)
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(lic) }
        for (l in LICENSES) {
            lic.addView(Ui.button(this, l, if (license == l) Ui.Style.CHIP_ON else Ui.Style.CHIP) {
                source = src.text.toString().ifBlank { null }
                author = auth.text.toString().ifBlank { null }
                license = l
                buildForm()
            }.apply { textSize = 12.5f }, Ui.lp(-2, dp(40)).apply { rightMargin = dp(6) })
        }
        add(hs, 8)
        if (license == LICENSES[1] || license == LICENSES[2]) add(Ui.tip(this, "Licence CC BY : cite l'auteur si tu publies une image du projet. Le crédit est gardé dans Mes meubles › Infos."), 6)
        if (license == LICENSES[3] || license == LICENSES[5]) add(Ui.warn(this, "Usage non commercial ou personnel seulement."), 6)

        val go = Ui.button(this, "➕  Ajouter au plan et à Mes meubles", Ui.Style.PRIMARY) {
            source = src.text.toString().ifBlank { null }
            author = auth.text.toString().ifBlank { null }
            save()
        }
        add(go, 18)
    }

    private fun rotate(r: FloatArray) {
        val b = builder ?: return
        message("Rotation…")
        Thread {
            b.rotate(r)
            val m = b.build(unit)
            main.post {
                mesh = m
                raw = floatArrayOf(m.size[0] / unit, m.size[1] / unit, m.size[2] / unit)
                w = m.size[0]; h = m.size[1]; d = m.size[2]
                showForm()
            }
        }.start()
    }

    private fun save() {
        val m = mesh ?: return
        currentFocus?.clearFocus()
        val id = UserLibrary.newId()
        val modelId = "m_$id"
        // Couleurs dominantes (par nombre de triangles)
        val byColor = m.batches.groupBy { it.color }.mapValues { e -> e.value.sumOf { it.vertexCount } }.entries.sortedByDescending { it.value }
        val c1 = byColor.getOrNull(0)?.key ?: FurnitureCatalog.byId(type).color
        val c2 = byColor.getOrNull(1)?.key ?: c1
        Ui.toast(this, "Enregistrement…")
        preview.capture { shot ->
            Thread {
                ModelStore.save(modelId, m)
                val thumb = try {
                    val side = minOf(shot.width, shot.height)
                    val sq = Bitmap.createBitmap(shot, (shot.width - side) / 2, (shot.height - side) / 2, side, side)
                    val sc = Bitmap.createScaledBitmap(sq, 256, 256, true)
                    val n = "thumb_$id.jpg"
                    FileOutputStream(File(UserLibrary.dir(this), n)).use { sc.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                    n
                } catch (e: Exception) {
                    null
                }
                val t = FurnitureCatalog.byId(type)
                val item = LibItem(
                    id, name.ifBlank { t.label }, type, t.category, w, d, h, c1, c2,
                    null, 0.5f, 0, thumb, source ?: "Fichier importé ($format)", license, author, modelId
                )
                main.post {
                    UserLibrary.add(this, item)
                    UserLibrary.pushRecent(this, "lib:$id")
                    setResult(RESULT_OK, Intent().putExtra(RES_LIB_ID, id))
                    finish()
                }
            }.start()
        }
    }

    @Suppress("unused")
    private fun maxDim() = max(w, max(h, d))
    @Suppress("unused")
    private fun TextView.soft() = setTextColor(Palette.TEXT_SOFT)
}
