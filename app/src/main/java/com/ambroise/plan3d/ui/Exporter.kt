package com.ambroise.plan3d.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.ambroise.plan3d.model.FixtureCatalog
import com.ambroise.plan3d.model.FurnitureCatalog
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.Project
import com.ambroise.plan3d.model.ProjectJson
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** Exports enregistrés dans Téléchargements/Plan3D. */
object Exporter {

    /** Les exports (PNG, PDF) sont toujours rendus en thème clair, comme une feuille de papier. */
    inline fun <T> light(block: () -> T): T {
        val was = Palette.dark
        Palette.dark = false
        try {
            return block()
        } finally {
            Palette.dark = was
        }
    }

    fun saveToDownloads(ctx: Context, name: String, mime: String, write: (OutputStream) -> Unit): Uri? {
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Plan3D")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            val os = resolver.openOutputStream(uri) ?: throw IllegalStateException("flux indisponible")
            os.use { write(it) }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            null
        }
    }

    fun safeName(name: String): String =
        name.replace(Regex("[^A-Za-z0-9À-ÿ _-]"), "_").trim().ifEmpty { "plan" }

    private fun stamp(): String = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.FRANCE).format(Date())

    fun fitTransform(p: Project, w: Int, h: Int, margin: Float): PlanTransform {
        val b = p.bounds() ?: return PlanTransform(50f, w / 2f, h / 2f)
        val s = min((w - 2 * margin) / max(b.width, 0.5f), (h - 2 * margin) / max(b.height, 0.5f))
        return PlanTransform(s, w / 2f - b.center.x * s, h / 2f - b.center.y * s)
    }

    fun planBitmap(p: Project, w: Int, h: Int, dp: Float, grid: Boolean = false): Bitmap = light { planBitmapRaw(p, w, h, dp, grid) }

    private fun planBitmapRaw(p: Project, w: Int, h: Int, dp: Float, grid: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val painter = PlanPainter(dp)
        val t = fitTransform(p, w, h, 34f * dp)
        val o = PlanPainter.Opts().apply {
            this.grid = grid
            viewW = w
            viewH = h
            background = Color.WHITE
        }
        painter.draw(c, p, t, o)
        return bmp
    }

    fun exportPng(ctx: Context, p: Project): Boolean = light { exportPngRaw(ctx, p) }

    private fun exportPngRaw(ctx: Context, p: Project): Boolean {
        val bmp = planBitmap(p, 3200, 2200, 3f, grid = true)
        val c = Canvas(bmp)
        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 64f; color = Palette.TEXT; isFakeBoldText = true }
        c.drawText(p.name, 60f, 100f, title)
        PlanPainter(3f).drawScaleBar(c, fitTransform(p, 3200, 2200, 102f), 60f, 2140f)
        val ok = saveToDownloads(ctx, "${safeName(p.name)}_plan_${stamp()}.png", "image/png") {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        } != null
        bmp.recycle()
        return ok
    }

    fun exportPdf(ctx: Context, p: Project): Boolean = light { exportPdfRaw(ctx, p) }

    private fun exportPdfRaw(ctx: Context, p: Project): Boolean {
        val doc = PdfDocument()
        val info = PdfDocument.PageInfo.Builder(842, 595, 1).create()
        val page = doc.startPage(info)
        val c = page.canvas
        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 20f; color = Palette.TEXT; isFakeBoldText = true }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = Palette.TEXT_SOFT }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = Palette.TEXT }
        val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = Palette.ACCENT; isFakeBoldText = true }

        c.drawText(p.name, 28f, 40f, title)
        c.drawText("Plan coté — " + SimpleDateFormat("d MMMM yyyy", Locale.FRANCE).format(Date()), 28f, 56f, small)

        val pw = 560
        val ph = 500
        c.save()
        c.translate(24f, 70f)
        c.clipRect(0f, 0f, pw.toFloat(), ph.toFloat())
        val painter = PlanPainter(0.72f)
        val t = fitTransform(p, pw, ph, 24f)
        val o = PlanPainter.Opts().apply { grid = false; viewW = pw; viewH = ph; background = Color.WHITE }
        painter.draw(c, p, t, o)
        painter.drawScaleBar(c, t, 14f, ph - 14f)
        c.restore()

        val bx = Paint().apply { style = Paint.Style.STROKE; color = Palette.LINE; strokeWidth = 0.8f }
        c.drawRect(24f, 70f, 24f + pw, 70f + ph, bx)

        var y = 84f
        val x = 604f
        c.drawText("PIÈCES", x, y, head); y += 16f
        val rooms = p.rooms()
        if (rooms.isEmpty()) { c.drawText("Aucune pièce fermée", x, y, body); y += 14f }
        for (r in rooms) {
            c.drawText("${p.roomName(r)} — ${Geo.area(r.area)}", x, y, body)
            y += 14f
            if (y > 300f) break
        }
        y += 4f
        c.drawText("Surface totale : ${Geo.area(p.totalArea())}", x, y, body); y += 14f
        c.drawText("Hauteur sous plafond : ${Geo.length(p.wallHeight)}", x, y, body); y += 24f

        if (p.fixtures.isNotEmpty()) {
            c.drawText("ÉQUIPEMENTS", x, y, head); y += 16f
            val counts = p.fixtures.groupingBy { it.type }.eachCount()
            for ((type, n) in counts) {
                c.drawText("${FixtureCatalog.byId(type).label} : $n", x, y, body)
                y += 13f
                if (y > 420f) break
            }
            y += 10f
        }
        c.drawText("MOBILIER", x, y, head); y += 16f
        if (p.furniture.isEmpty()) { c.drawText("Aucun meuble", x, y, body); y += 14f }
        for (f in p.furniture) {
            val type = FurnitureCatalog.byId(f.type)
            c.drawText("${FurnitureCatalog.labelOf(f)} — ${Geo.cm(f.w)} × ${Geo.cm(f.d)} × ${Geo.cm(f.h)} cm", x, y, body)
            y += 13f
            if (y > 560f) { c.drawText("…", x, y, body); break }
        }
        c.drawText("Créé avec Plan 3D", x, 578f, small)
        doc.finishPage(page)

        val ok = saveToDownloads(ctx, "${safeName(p.name)}_plan_${stamp()}.pdf", "application/pdf") {
            doc.writeTo(it)
        } != null
        doc.close()
        return ok
    }

    fun exportProject(ctx: Context, p: Project): Boolean =
        saveToDownloads(ctx, "${safeName(p.name)}_${stamp()}.plan3d.json", "application/json") {
            it.write(ProjectJson.toJson(p).toString(2).toByteArray(Charsets.UTF_8))
        } != null

    fun saveBitmap(ctx: Context, bmp: Bitmap, baseName: String): Boolean =
        saveToDownloads(ctx, "${safeName(baseName)}_3D_${stamp()}.png", "image/png") {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        } != null
}
