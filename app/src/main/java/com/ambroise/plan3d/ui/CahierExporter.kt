package com.ambroise.plan3d.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import com.ambroise.plan3d.model.ColorTools
import com.ambroise.plan3d.model.FixtureCatalog
import com.ambroise.plan3d.model.FurnitureCatalog
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.Outdoor
import com.ambroise.plan3d.model.Project
import com.ambroise.plan3d.model.UserLibrary
import com.ambroise.plan3d.gl.TextureLib
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Cahier des charges en PDF (A4) : couverture et vue 3D, plans cotés de chaque niveau, pièces et surfaces,
 * peinture et sols, mobilier, éléments techniques, palette, extérieur (quantités, budget, démarches),
 * crédits des modèles 3D.
 */
object CahierExporter {
    private const val W = 595
    private const val H = 842
    private const val M = 42f

    private class Writer(val ctx: Context, val doc: PdfDocument, val title: String) {
        var page: PdfDocument.Page? = null
        var c: Canvas? = null
        var y = 0f
        var n = 0
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = Color.rgb(43, 39, 36) }
        val soft = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = Color.rgb(122, 113, 106) }
        val h1 = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 20f; isFakeBoldText = true; color = Color.rgb(31, 111, 120) }
        val h2 = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13f; isFakeBoldText = true; color = Color.rgb(31, 42, 44) }
        val bold = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; isFakeBoldText = true; color = Color.rgb(43, 39, 36) }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(228, 222, 214); strokeWidth = 0.8f }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)

        fun newPage() {
            finishPage()
            n++
            val pg = doc.startPage(PdfDocument.PageInfo.Builder(W, H, n).create())
            page = pg
            c = pg.canvas
            y = M
            // pied de page
            pg.canvas.drawText("$title · page $n", M, H - 22f, soft)
            pg.canvas.drawText("Plan 3D", W - M - soft.measureText("Plan 3D"), H - 22f, soft)
        }

        fun finishPage() {
            page?.let { doc.finishPage(it) }
            page = null
        }

        fun need(h: Float) { if (page == null || y + h > H - 50f) newPage() }

        fun heading(s: String) {
            need(40f)
            y += 10f
            c!!.drawText(s, M, y + 13f, h2)
            y += 20f
            c!!.drawLine(M, y, W - M, y, line)
            y += 8f
        }

        /** Texte avec retour à la ligne automatique. */
        fun text(s: String, p: Paint = body, indent: Float = 0f) {
            for (para in s.split('\n')) {
                val words = para.split(' ')
                var cur = ""
                val maxW = W - 2 * M - indent
                fun flush() {
                    need(p.textSize + 4f)
                    c!!.drawText(cur, M + indent, y + p.textSize, p)
                    y += p.textSize + 4f
                    cur = ""
                }
                for (w in words) {
                    val t = if (cur.isEmpty()) w else "$cur $w"
                    if (p.measureText(t) > maxW && cur.isNotEmpty()) { flush(); cur = w } else cur = t
                }
                flush()
            }
        }

        /** Tableau simple : colonnes en fractions de la largeur. */
        fun table(headers: List<String>, rows: List<List<String>>, cols: List<Float>) {
            val tw = W - 2 * M
            fun row(cells: List<String>, p: Paint, shade: Boolean) {
                need(16f)
                if (shade) { fill.color = Color.rgb(246, 243, 238); c!!.drawRect(M, y, W - M, y + 15f, fill) }
                var x = M
                cells.forEachIndexed { i, s ->
                    val cw = tw * cols.getOrElse(i) { 0.2f }
                    var t = s
                    while (t.length > 1 && p.measureText(t) > cw - 6f) t = t.dropLast(2) + "…"
                    val right = i > 0 && (s.firstOrNull()?.isDigit() == true || s.endsWith("€"))
                    c!!.drawText(t, if (right) x + cw - 4f - p.measureText(t) else x + 3f, y + 11f, p)
                    x += cw
                }
                y += 15f
            }
            row(headers, bold, true)
            rows.forEachIndexed { i, r -> row(r, body, i % 2 == 1) }
            y += 6f
        }

        fun image(b: Bitmap, maxH: Float) {
            val k = min((W - 2 * M) / b.width, maxH / b.height)
            val w = b.width * k
            val h = b.height * k
            need(h + 8f)
            c!!.drawBitmap(b, null, RectF(M + (W - 2 * M - w) / 2f, y, M + (W - 2 * M + w) / 2f, y + h), Paint(Paint.FILTER_BITMAP_FLAG))
            y += h + 8f
        }

        fun swatches(colors: List<Int>) {
            need(46f)
            var x = M
            for (col in colors.take(10)) {
                fill.color = col
                c!!.drawRoundRect(RectF(x, y, x + 40f, y + 24f), 4f, 4f, fill)
                c!!.drawText(ColorTools.hex(col), x, y + 34f, soft)
                x += 50f
            }
            y += 44f
        }
    }

    private fun f1(v: Float) = String.format(Locale.FRANCE, "%.1f", v)
    private fun euros(v: Float) = String.format(Locale.FRANCE, "%,d €", v.toInt())

    /** Projet temporaire ne contenant qu'un niveau (pour dessiner son plan). */
    private fun levelView(p: Project, li: Int): Project {
        val t = Project(p.id, p.name)
        t.walls.addAll(p.wallsOf(li)); t.openings.addAll(p.openingsOf(li)); t.furniture.addAll(p.furnitureOf(li))
        t.fixtures.addAll(p.fixturesOf(li)); t.roomNames.putAll(p.roomNamesOf(li))
        if (li == 0) t.zones.addAll(p.zones)
        t.wallHeight = p.levelHeight(li)
        t.wallColor = p.wallColor; t.floorColor = p.floorColor; t.kind = p.kind
        t.roomStyles.addAll(p.roomStyles.filter { it.level == li }.map { it.copy().also { c -> c.level = 0 } })
        return t
    }

    fun export(ctx: Context, p: Project, view3d: Bitmap?): Uri? = Exporter.light { exportRaw(ctx, p, view3d) }

    private fun exportRaw(ctx: Context, p: Project, view3d: Bitmap?): Uri? {
        p.ensureLevels()
        val doc = PdfDocument()
        val date = SimpleDateFormat("d MMMM yyyy", Locale.FRANCE).format(Date())
        val wr = Writer(ctx, doc, p.name)
        try {
            // ---------------------------------------------------------------- couverture
            wr.newPage()
            wr.c!!.drawText("Cahier des charges", M, wr.y + 22f, wr.h1)
            wr.y += 34f
            wr.text("${p.name} · ${if (p.exterior) "Extérieur" else "Intérieur"} · $date", wr.h2)
            wr.y += 6f
            val levels = p.levels.indices.toList()
            val rooms = levels.flatMap { li -> p.roomsOf(li).map { li to it } }
            val totalArea = rooms.sumOf { it.second.area.toDouble() }.toFloat()
            val furnCount = levels.sumOf { p.furnitureOf(it).size }
            val fxCount = levels.sumOf { p.fixturesOf(it).size }
            wr.text("${levels.size} niveau(x) · ${rooms.size} pièce(s) · ${Geo.area(totalArea)} habitables · $furnCount meuble(s) · $fxCount élément(s) technique(s)" +
                if (p.zones.isNotEmpty()) " · ${p.zones.size} zone(s) extérieure(s)" else "")
            wr.y += 10f
            if (view3d != null) wr.image(view3d, 430f)

            // ---------------------------------------------------------------- plans
            for (li in levels) {
                val lv = levelView(p, li)
                if (lv.walls.isEmpty() && lv.zones.isEmpty() && lv.furniture.isEmpty()) continue
                wr.newPage()
                wr.heading("Plan · ${p.level(li).name}" + if (li > 0) "  (sol à ${Geo.length(p.level(li).elevation)})" else "")
                val bmp = Exporter.planBitmap(lv, 1600, 1900, 2f, false)
                wr.image(bmp, 640f)
                bmp.recycle()
                wr.text("Hauteur sous plafond : ${Geo.length(p.levelHeight(li))}. Cotes en centimètres.", wr.soft)
            }

            // ---------------------------------------------------------------- pièces
            if (rooms.isNotEmpty()) {
                wr.newPage()
                wr.heading("Pièces et surfaces")
                wr.table(
                    listOf("Niveau", "Pièce", "Surface", "Périmètre", "Murs (≈)", "Peinture"),
                    rooms.map { (li, r) ->
                        val wallArea = r.perimeter * p.levelHeight(li) * 0.88f
                        listOf(p.level(li).name, p.roomNamesOf(li)[r.key] ?: "Pièce", Geo.area(r.area), "${f1(r.perimeter)} m", "${f1(wallArea)} m²", "${f1(ColorTools.paintLiters(wallArea))} L")
                    },
                    listOf(0.2f, 0.24f, 0.13f, 0.14f, 0.14f, 0.15f)
                )
                val wallTotal = rooms.sumOf { (li, r) -> (r.perimeter * p.levelHeight(li) * 0.88f).toDouble() }.toFloat()
                wr.text("Peinture des murs (${ColorTools.name(p.wallColor)}, ${ColorTools.hex(p.wallColor)}) : ${f1(wallTotal)} m² en 2 couches, environ ${f1(ColorTools.paintLiters(wallTotal))} L" +
                    (if (p.wallTexture != null) " · revêtement : ${TextureLib.label(p.wallTexture)}" else "") + ".")
                wr.text("Sol : ${if (p.floorTexture != null) TextureLib.label(p.floorTexture) else ColorTools.name(p.floorColor)} · ${Geo.area(totalArea)} + 10 % de chutes = ${Geo.area(totalArea * 1.1f)}.")
                val styled = rooms.mapNotNull { (li, r) -> p.styleOf(r, li)?.let { st -> Triple(li, r, st) } }
                for ((li, r, st) in styled) {
                    val name = p.roomNamesOf(li)[r.key] ?: "Pièce"
                    val parts = ArrayList<String>()
                    if (st.hasWalls) parts.add("murs ${p.wallFinish(st).let { f -> f.texture?.let { TextureLib.label(it) } ?: "${ColorTools.name(f.color)} (${ColorTools.hex(f.color)})" }}")
                    if (st.hasFloor) parts.add("sol ${p.floorFinish(st).let { f -> f.texture?.let { TextureLib.label(it) } ?: ColorTools.name(f.color) }}")
                    wr.text("$name — style ${st.label.ifBlank { "personnalisé" }}" + if (parts.isNotEmpty()) " : " + parts.joinToString(", ") + "." else ".")
                }
                wr.text("Surfaces des murs estimées : périmètre × hauteur, portes et fenêtres déduites forfaitairement (12 %).", wr.soft)
            }

            // ---------------------------------------------------------------- mobilier
            val furn = levels.flatMap { li -> p.furnitureOf(li).map { li to it } }
            if (furn.isNotEmpty()) {
                wr.heading("Mobilier et équipements")
                val lib = UserLibrary.all(ctx)
                wr.table(
                    listOf("Niveau", "Meuble", "Catégorie", "L × P × H (cm)", "Couleur / matière"),
                    furn.map { (li, f) ->
                        val t = FurnitureCatalog.byId(f.type)
                        val mat = when {
                            f.model != null -> "modèle 3D"
                            f.texture != null -> TextureLib.label(f.texture)
                            else -> ColorTools.name(f.color)
                        }
                        listOf(p.level(li).name, FurnitureCatalog.labelOf(f), t.category, "${Geo.cm(f.w)} × ${Geo.cm(f.d)} × ${Geo.cm(f.h)}", mat)
                    },
                    listOf(0.16f, 0.27f, 0.19f, 0.19f, 0.19f)
                )
                val credits = furn.mapNotNull { (_, f) -> f.model?.let { m -> lib.firstOrNull { it.model == m } } }.distinctBy { it.id }
                    .filter { it.license != null || it.author != null }
                if (credits.isNotEmpty()) {
                    wr.heading("Crédits des modèles 3D")
                    for (it in credits) wr.text("• ${it.name} — ${it.author ?: "auteur non précisé"} · ${it.license ?: "licence non précisée"} · ${it.source ?: ""}")
                }
            }

            // ---------------------------------------------------------------- éléments techniques
            val fixtures = levels.flatMap { li -> p.fixturesOf(li).map { li to it } }
            if (fixtures.isNotEmpty()) {
                wr.heading("Électricité, chauffage, eau et structure")
                val grouped = fixtures.groupBy { it.first to it.second.type }
                wr.table(
                    listOf("Niveau", "Élément", "Nombre"),
                    grouped.map { (k, v) -> listOf(p.level(k.first).name, FixtureCatalog.byId(k.second).label, "${v.size}") },
                    listOf(0.3f, 0.5f, 0.2f)
                )
            }

            // ---------------------------------------------------------------- ambiance
            if (p.palette.isNotEmpty()) {
                wr.heading("Palette d'ambiance")
                wr.swatches(p.palette)
                wr.text(p.palette.take(10).joinToString(" · ") { ColorTools.name(it) }, wr.soft)
            }

            // ---------------------------------------------------------------- extérieur
            val q = Outdoor.quantities(p)
            if (q.isNotEmpty()) {
                wr.newPage()
                wr.heading("Extérieur · quantités et budget")
                wr.table(
                    listOf("Poste", "Détail", "Quantité", "Prix unit.", "Total"),
                    q.map { l ->
                        listOf(l.group, l.label,
                            when (l.unit) { "" -> ""; "u", "sacs" -> "${kotlin.math.ceil(l.qty).toInt()}"; "L" -> String.format(Locale.FRANCE, "%,d L", l.qty.toInt()); else -> "${f1(l.qty)} ${l.unit}" },
                            if (l.unitPrice > 0f) euros(l.unitPrice) else "", if (l.unitPrice > 0f) euros(l.total) else "")
                    },
                    listOf(0.18f, 0.40f, 0.14f, 0.13f, 0.15f)
                )
                val total = q.sumOf { it.total.toDouble() }.toFloat()
                wr.text("Budget matériaux estimé : ${euros(total)} (prix indicatifs, fournitures seules, hors pose et livraison).", wr.bold)
                val s = Outdoor.sun(p.latitude, p.longitude, 6, 21, 12f)
                wr.text("Orientation : nord à ${p.north.toInt()}° du haut du plan · latitude ${f1(p.latitude)}° · soleil le 21 juin à midi au ${Outdoor.compass(s[0])}, ${s[1].toInt()}° de haut.", wr.soft)
                val sunny = p.zones.filter { it.type in setOf("terrasse", "piscine", "potager", "pelouse") }
                if (sunny.isNotEmpty()) {
                    wr.heading("Ensoleillement (21 juin · 21 décembre)")
                    for (z in sunny) {
                        val cen = Geo.centroid(z.points)
                        wr.text("• ${z.name ?: Outdoor.zoneType(z.type).label} : ${Outdoor.hhmm(Outdoor.sunHours(p, cen, 6))} · ${Outdoor.hhmm(Outdoor.sunHours(p, cen, 12))} de soleil direct")
                    }
                }
                val r = Outdoor.reminders(p)
                if (r.isNotEmpty()) {
                    wr.heading("Démarches (indicatif)")
                    for (it in r) { wr.text(it); wr.y += 2f }
                }
            }

            wr.heading("Notes")
            wr.text("Document généré par Plan 3D le $date. Les quantités et prix sont des estimations à confirmer avec les fournisseurs et artisans.", wr.soft)
            wr.finishPage()
            val name = Exporter.safeName(p.name) + "_cahier_des_charges.pdf"
            return Exporter.saveToDownloads(ctx, name, "application/pdf") { doc.writeTo(it) }
        } catch (e: Exception) {
            return null
        } finally {
            doc.close()
        }
    }
}
