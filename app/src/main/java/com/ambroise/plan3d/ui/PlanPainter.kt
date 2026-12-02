package com.ambroise.plan3d.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.ambroise.plan3d.editor.Selection
import com.ambroise.plan3d.model.FixtureCatalog
import com.ambroise.plan3d.model.FurnitureCatalog
import com.ambroise.plan3d.model.Mount
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.OpeningType
import com.ambroise.plan3d.model.Project
import com.ambroise.plan3d.model.Zone
import com.ambroise.plan3d.model.Outdoor
import com.ambroise.plan3d.model.Bounds
import com.ambroise.plan3d.model.Vec2
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot

class PlanTransform(var scale: Float, var offX: Float, var offY: Float) {
    fun sx(x: Float) = offX + x * scale
    fun sy(y: Float) = offY + y * scale
    fun toPlan(px: Float, py: Float) = Vec2((px - offX) / scale, (py - offY) / scale)
}

/** Dessine un plan (écran, image PNG ou PDF). [dp] = taille d'un dp en pixels de sortie. */
class PlanPainter(private val dp: Float) {

    class Opts {
        var grid = true
        var dimensions = true
        var selection: Selection = Selection.None
        var background = Palette.PLAN_BG
        var viewW = 0
        var viewH = 0
        var showFixtures = true
        var hidden: Set<Long> = emptySet()
        /** Murs du niveau du dessous, dessinés en filigrane. */
        var ghost: List<com.ambroise.plan3d.model.Wall> = emptyList()
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val rect = RectF()

    fun draw(c: Canvas, p: Project, t: PlanTransform, o: Opts) {
        c.drawColor(o.background)
        if (o.grid) drawGrid(c, t, o)
        if (o.ghost.isNotEmpty()) {
            stroke.color = Palette.withAlpha(Palette.WALL, 45)
            stroke.pathEffect = null
            for (w in o.ghost) {
                stroke.strokeWidth = maxOf(2f, w.thickness * t.scale)
                c.drawLine(t.sx(w.a.x), t.sy(w.a.y), t.sx(w.b.x), t.sy(w.b.y), stroke)
            }
        }
        drawZones(c, p, t, o)
        drawRooms(c, p, t, o)
        drawFurniture(c, p, t, o)
        drawWalls(c, p, t, o)
        drawOpenings(c, p, t, o)
        if (o.showFixtures) drawFixtures(c, p, t, o)
        if (o.dimensions) drawDimensions(c, p, t)
    }

    private fun zoneColor(z: Zone): Int = when (z.type) {
        "terrasse" -> when (z.material) { "composite" -> 0xFF8A7E74.toInt(); "dalles" -> 0xFFD6CCB8.toInt(); "carrelage" -> 0xFFD9D2C6.toInt(); "beton" -> 0xFFBDBAB4.toInt(); else -> 0xFFC49A6C.toInt() }
        "allee" -> when (z.material) { "dalles" -> 0xFFD6CCB8.toInt(); "paves" -> 0xFFA8A49E.toInt(); "beton" -> 0xFFBDBAB4.toInt(); else -> 0xFFDCD3C2.toInt() }
        "pelouse" -> if (z.material == "synthetique") 0xFF6FB04F.toInt() else 0xFF9CCB6E.toInt()
        else -> Outdoor.zoneType(z.type).color
    }

    private fun polyPath(pts: List<Vec2>, t: PlanTransform) {
        path.reset()
        pts.forEachIndexed { i, q -> if (i == 0) path.moveTo(t.sx(q.x), t.sy(q.y)) else path.lineTo(t.sx(q.x), t.sy(q.y)) }
        path.close()
    }

    /** Zones d'extérieur : terrain (pointillés), plages de piscine, puis zones ; poignées de la zone sélectionnée. */
    private fun drawZones(c: Canvas, p: Project, t: PlanTransform, o: Opts) {
        if (p.zones.isEmpty()) return
        val sel = (o.selection as? Selection.ZoneSel)?.id
        val ordered = p.zones.sortedBy { if (it.type == "terrain") 0 else 1 }
        for (z in ordered) {
            if (z.points.size < 3) continue
            if (z.type == "piscine") {
                com.ambroise.plan3d.model.Pool.init(z)
                if (z.border > 0.3f && com.ambroise.plan3d.model.Pool.plage(z) != "aucune") {
                    polyPath(Geo.offsetPolygon(z.points, z.border), t)
                    fill.color = when (z.material) { "bois" -> 0xFFC49A6C.toInt(); "composite" -> 0xFF8A7E74.toInt(); "carrelage" -> 0xFFE6E0D6.toInt(); "beton" -> 0xFFC9C3B8.toInt(); else -> 0xFFE3DACA.toInt() }
                    c.drawPath(path, fill)
                }
                polyPath(Geo.offsetPolygon(z.points, 0.3f), t)
                fill.color = com.ambroise.plan3d.model.Pool.copingColor(z)
                c.drawPath(path, fill)
            }
            polyPath(z.points, t)
            fill.color = if (z.type == "piscine") com.ambroise.plan3d.model.Pool.waterColor(z) else Palette.mix(zoneColor(z), Palette.PLAN_BG, if (z.type == "terrain") 0.35f else 0.05f)
            c.drawPath(path, fill)
            if (z.type == "piscine") drawPoolDetails(c, z, t)
            when (z.type) {
                "terrain" -> {
                    stroke.color = 0xFF5A7A3A.toInt()
                    stroke.strokeWidth = 2f * dp
                    stroke.pathEffect = DashPathEffect(floatArrayOf(14f * dp, 6f * dp, 3f * dp, 6f * dp), 0f)
                    c.drawPath(path, stroke)
                    stroke.pathEffect = null
                }
                "terrasse", "allee" -> if (z.material == "bois" || z.material == "composite") {
                    // lames
                    val b = Bounds.of(z.points)
                    if (b != null && t.scale > 25f * dp) {
                        c.save(); c.clipPath(path)
                        stroke.color = 0x33000000; stroke.strokeWidth = 1f
                        var y = b.minY
                        while (y < b.maxY) { c.drawLine(t.sx(b.minX), t.sy(y), t.sx(b.maxX), t.sy(y), stroke); y += 0.15f }
                        c.restore()
                    }
                }
                "potager" -> {
                    val b = Bounds.of(z.points)
                    if (b != null) {
                        c.save(); c.clipPath(path)
                        stroke.color = 0x995E8C3A.toInt(); stroke.strokeWidth = maxOf(2f, 0.08f * t.scale)
                        var x = b.minX + 0.2f
                        while (x < b.maxX) { c.drawLine(t.sx(x), t.sy(b.minY), t.sx(x), t.sy(b.maxY), stroke); x += 0.4f }
                        c.restore()
                    }
                }
                "massif" -> {
                    val b = Bounds.of(z.points)
                    if (b != null) {
                        fill.color = 0xFF5E8C3E.toInt()
                        var k = 0
                        var y = b.minY + 0.25f
                        while (y < b.maxY && k < 400) {
                            var x = b.minX + if ((k / 7) % 2 == 0) 0.2f else 0.45f
                            while (x < b.maxX) {
                                if (Geo.pointInPolygon(Vec2(x, y), z.points)) c.drawCircle(t.sx(x), t.sy(y), maxOf(2f * dp, 0.12f * t.scale), fill)
                                x += 0.5f; k++
                            }
                            y += 0.45f
                        }
                    }
                }
            }
            if (z.type != "terrain") {
                stroke.color = 0x44000000
                stroke.strokeWidth = maxOf(1f, 1f * dp)
                c.drawPath(path, stroke)
            }
            // libellé
            val cen = Geo.centroid(z.points)
            text.color = if (z.type == "piscine" || z.type == "bassin") Color.WHITE else Palette.ROOM_TEXT
            text.isFakeBoldText = true
            text.textSize = 12.5f * dp
            val zt = Outdoor.zoneType(z.type)
            val title = "${zt.emoji} ${z.name ?: zt.label}"
            val cy = if (z.type == "terrain") t.sy(z.points.minOf { it.y }) + 18f * dp else t.sy(cen.y)
            val cx = if (z.type == "terrain") t.sx(z.points.minOf { it.x }) + 80f * dp else t.sx(cen.x)
            c.drawText(title, cx, cy, text)
            text.isFakeBoldText = false
            text.textSize = 11f * dp
            c.drawText(Geo.area(z.area) + if (z.type == "piscine") " · ${String.format(java.util.Locale.FRANCE, "%.1f", z.area * z.depth)} m³" else "", cx, cy + 14f * dp, text)
            if (sel == z.id) {
                stroke.color = Palette.ACCENT
                stroke.strokeWidth = 2.5f * dp
                stroke.pathEffect = DashPathEffect(floatArrayOf(8f * dp, 5f * dp), 0f)
                polyPath(z.points, t)
                c.drawPath(path, stroke)
                stroke.pathEffect = null
                if (z.shape == "rect" || z.type != "piscine") {
                    for (i in z.points.indices) {
                        val q = z.points[i]
                        fill.color = Color.WHITE
                        c.drawCircle(t.sx(q.x), t.sy(q.y), 8f * dp, fill)
                        c.drawCircle(t.sx(q.x), t.sy(q.y), 8f * dp, stroke)
                        val m = (q + z.points[(i + 1) % z.points.size]) * 0.5f
                        fill.color = Palette.ACCENT_SOFT
                        c.drawCircle(t.sx(m.x), t.sy(m.y), 5.5f * dp, fill)
                        c.drawCircle(t.sx(m.x), t.sy(m.y), 5.5f * dp, stroke)
                    }
                }
            }
        }
    }

    /** Escalier, toboggan, plongeoir, spa… dessinés sur la piscine. */
    private fun drawPoolDetails(c: Canvas, z: Zone, t: PlanTransform) {
        val P = com.ambroise.plan3d.model.Pool
        val local = P.localPoints(z)
        if (local.size < 3) return
        val minX = local.minOf { it.x }; val maxX = local.maxOf { it.x }
        val minY = local.minOf { it.y }; val maxY = local.maxOf { it.y }
        val left = P.s(z, "sens", "gauche") == "gauche"
        val shallowX = if (left) minX else maxX
        val deepX = if (left) maxX else minX
        val dirIn = if (left) 1f else -1f
        fun sp(lx: Float, ly: Float): Pair<Float, Float> { val q = P.localToPlan(z, Vec2(lx, ly)); return t.sx(q.x) to t.sy(q.y) }
        stroke.pathEffect = null
        stroke.color = 0xCCFFFFFF.toInt()
        stroke.strokeWidth = maxOf(1.5f, 0.03f * t.scale)
        c.save()
        polyPath(z.points, t)
        c.clipPath(path)
        when (P.s(z, "escalier", "roman")) {
            "roman", "angle" -> {
                val corner = P.s(z, "escalier", "roman") == "angle"
                val r0 = if (P.shape(z) == "romaine") minOf(P.width(z) * 0.32f, 1.3f) else minOf(1.2f, (maxY - minY) * 0.45f)
                val cx = if (P.shape(z) == "romaine") shallowX + dirIn * r0 else shallowX
                val (sx, sy) = sp(cx, if (corner) minY else (minY + maxY) / 2f)
                for (k in 0 until 3) c.drawCircle(sx, sy, r0 * (1f - k * 0.3f) * t.scale, stroke)
            }
            "droit" -> for (k in 1..3) {
                val (ax, ay) = sp(shallowX + dirIn * 0.35f * k, minY)
                val (bx, by) = sp(shallowX + dirIn * 0.35f * k, maxY)
                c.drawLine(ax, ay, bx, by, stroke)
            }
        }
        if (P.b(z, "banquette")) {
            val (ax, ay) = sp((minX + maxX) / 2f - (maxX - minX) * 0.25f, maxY - 0.45f)
            val (bx, by) = sp((minX + maxX) / 2f + (maxX - minX) * 0.25f, maxY - 0.45f)
            c.drawLine(ax, ay, bx, by, stroke)
        }
        if (P.b(z, "plage_immergee")) {
            val (ax, ay) = sp(shallowX + dirIn * 1.8f, minY)
            val (bx, by) = sp(shallowX + dirIn * 1.8f, maxY)
            c.drawLine(ax, ay, bx, by, stroke)
        }
        c.restore()
        // équipements autour
        text.textSize = 15f * dp
        val sg = if (P.s(z, "toboggan_cote", "droite") == "droite") 1f else -1f
        val sideY = if (sg > 0) maxY else minY
        if (P.s(z, "toboggan", "aucun") != "aucun") {
            val (sx, sy) = sp(deepX - dirIn * 1.6f, sideY + sg * (z.border + 1.2f))
            c.drawText("🛝", sx, sy + 5f * dp, text)
        }
        if (P.b(z, "plongeoir")) {
            val (sx, sy) = sp(deepX, (minY + maxY) / 2f)
            c.drawText("🤿", sx, sy + 5f * dp, text)
        }
        if (P.b(z, "spa")) {
            val (sx, sy) = sp(shallowX - dirIn * 1.05f, minY - 0.45f)
            fill.color = P.waterColor(z)
            c.drawCircle(sx, sy, 0.85f * t.scale, fill)
            stroke.color = P.copingColor(z)
            c.drawCircle(sx, sy, 0.95f * t.scale, stroke)
        }
        if (P.s(z, "cascade", "aucune") != "aucune") {
            val (sx, sy) = sp((minX + maxX) / 2f, if (sg > 0) minY - 0.3f else maxY + 0.3f)
            c.drawText("💦", sx, sy + 5f * dp, text)
        }
    }

    /** Rose des vents : flèche du nord. */
    fun drawCompass(c: Canvas, north: Float, x: Float, y: Float) {
        val r = 22f * dp
        fill.color = Palette.withAlpha(Palette.PANEL, 225)
        c.drawCircle(x, y, r + 8f * dp, fill)
        stroke.color = Palette.LINE
        stroke.strokeWidth = 1.5f * dp
        stroke.pathEffect = null
        c.drawCircle(x, y, r + 8f * dp, stroke)
        c.save()
        c.rotate(north, x, y)
        path.reset()
        path.moveTo(x, y - r); path.lineTo(x + 7f * dp, y + 4f * dp); path.lineTo(x, y); path.lineTo(x - 7f * dp, y + 4f * dp); path.close()
        fill.color = Palette.DANGER
        c.drawPath(path, fill)
        path.reset()
        path.moveTo(x, y + r); path.lineTo(x + 7f * dp, y - 4f * dp + 8f * dp); path.lineTo(x - 7f * dp, y + 4f * dp); path.close()
        fill.color = Palette.TEXT_SOFT
        c.drawPath(path, fill)
        text.color = Palette.DANGER
        text.isFakeBoldText = true
        text.textSize = 11f * dp
        c.drawText("N", x, y - r - 2f * dp, text)
        text.isFakeBoldText = false
        c.restore()
    }

    private fun drawGrid(c: Canvas, t: PlanTransform, o: Opts) {
        val tl = t.toPlan(0f, 0f)
        val br = t.toPlan(o.viewW.toFloat(), o.viewH.toFloat())
        val minor = when {
            t.scale > 140f * dp -> 0.1f
            t.scale > 35f * dp -> 0.5f
            else -> 1f
        }
        val major = if (t.scale < 12f * dp) 5f else 1f
        stroke.strokeWidth = 1f
        stroke.pathEffect = null
        val count = ((br.x - tl.x) / minor + (br.y - tl.y) / minor)
        if (count < 600f) {
            stroke.color = Palette.GRID_MINOR
            var x = floor(tl.x / minor) * minor
            while (x <= br.x) { c.drawLine(t.sx(x), 0f, t.sx(x), o.viewH.toFloat(), stroke); x += minor }
            var y = floor(tl.y / minor) * minor
            while (y <= br.y) { c.drawLine(0f, t.sy(y), o.viewW.toFloat(), t.sy(y), stroke); y += minor }
        }
        stroke.color = Palette.GRID_MAJOR
        var x = floor(tl.x / major) * major
        while (x <= br.x) { c.drawLine(t.sx(x), 0f, t.sx(x), o.viewH.toFloat(), stroke); x += major }
        var y = floor(tl.y / major) * major
        while (y <= br.y) { c.drawLine(0f, t.sy(y), o.viewW.toFloat(), t.sy(y), stroke); y += major }
    }

    private fun drawRooms(c: Canvas, p: Project, t: PlanTransform, o: Opts) {
        val floorTint = Palette.mix(p.floorColor, Palette.PLAN_BG, 0.6f)
        for (face in p.rooms()) {
            path.reset()
            face.points.forEachIndexed { i, q ->
                if (i == 0) path.moveTo(t.sx(q.x), t.sy(q.y)) else path.lineTo(t.sx(q.x), t.sy(q.y))
            }
            path.close()
            val st = p.styleOf(face)
            fill.color = if (st != null && st.hasFloor) Palette.mix(p.floorFinish(st).color, Palette.PLAN_BG, 0.6f) else floorTint
            c.drawPath(path, fill)
            val sel = o.selection
            if (sel is Selection.Room && sel.key == face.key) {
                fill.color = Palette.withAlpha(Palette.ACCENT, 40)
                c.drawPath(path, fill)
            }
            val cen = face.centroid
            text.color = Palette.ROOM_TEXT
            text.isFakeBoldText = true
            text.textSize = 14f * dp
            c.drawText(p.roomName(face), t.sx(cen.x), t.sy(cen.y), text)
            text.isFakeBoldText = false
            text.textSize = 12f * dp
            c.drawText(Geo.area(face.area) + if (st != null && st.label.isNotBlank()) "  ·  ✨ ${st.label}" else "", t.sx(cen.x), t.sy(cen.y) + 16f * dp, text)
        }
    }

    private fun drawFurniture(c: Canvas, p: Project, t: PlanTransform, o: Opts) {
        val sel = o.selection
        for (f in p.furniture) {
            val hull = f.model?.let { com.ambroise.plan3d.model3d.ModelStore.hull(it) }
            if (hull != null && hull.size >= 6) {
                path.reset()
                var k = 0
                while (k < hull.size) {
                    val q = f.localToPlan(hull[k] * f.w, hull[k + 1] * f.d)
                    if (k == 0) path.moveTo(t.sx(q.x), t.sy(q.y)) else path.lineTo(t.sx(q.x), t.sy(q.y))
                    k += 2
                }
                path.close()
                fill.color = Palette.mix(f.color, Color.WHITE, 0.12f)
                c.drawPath(path, fill)
                stroke.color = 0x55000000
                stroke.strokeWidth = maxOf(1f, 0.8f * dp)
                stroke.pathEffect = null
                c.drawPath(path, stroke)
            }
            val parts = if (hull != null) emptyList() else FurnitureCatalog.parts(f).sortedBy { it.cy + it.sy / 2f }
            for (part in parts) {
                val ol = FurnitureCatalog.outline(part)
                path.reset()
                var i = 0
                while (i < ol.size) {
                    val q = f.localToPlan(ol[i], ol[i + 1])
                    if (i == 0) path.moveTo(t.sx(q.x), t.sy(q.y)) else path.lineTo(t.sx(q.x), t.sy(q.y))
                    i += 2
                }
                path.close()
                val pc = if (part.tex != null && f.texColor != 0) f.texColor else part.color
                fill.color = Palette.mix(pc, Color.WHITE, 0.12f)
                c.drawPath(path, fill)
                stroke.color = 0x33000000
                stroke.strokeWidth = maxOf(1f, 0.6f * dp)
                stroke.pathEffect = null
                c.drawPath(path, stroke)
            }
            val selected = sel is Selection.Furn && sel.id == f.id
            if (selected) {
                val cs = f.corners()
                path.reset()
                cs.forEachIndexed { i, q -> if (i == 0) path.moveTo(t.sx(q.x), t.sy(q.y)) else path.lineTo(t.sx(q.x), t.sy(q.y)) }
                path.close()
                stroke.color = Palette.ACCENT
                stroke.strokeWidth = 2.5f * dp
                stroke.pathEffect = DashPathEffect(floatArrayOf(8f * dp, 5f * dp), 0f)
                c.drawPath(path, stroke)
                stroke.pathEffect = null
                if (!f.locked) {
                    val front = f.localToPlan(0f, f.d / 2f)
                    val h = rotationHandle(f)
                    stroke.strokeWidth = 1.5f * dp
                    c.drawLine(t.sx(front.x), t.sy(front.y), t.sx(h.x), t.sy(h.y), stroke)
                    fill.color = Palette.ACCENT
                    c.drawCircle(t.sx(h.x), t.sy(h.y), 9f * dp, fill)
                    fill.color = Color.WHITE
                    c.drawCircle(t.sx(h.x), t.sy(h.y), 4f * dp, fill)
                }
            }
            if (f.locked) {
                text.textSize = 13f * dp
                text.color = Palette.ROOM_TEXT
                c.drawText("🔒", t.sx(f.x), t.sy(f.y) + 5f * dp, text)
            }
        }
    }

    private fun drawWalls(c: Canvas, p: Project, t: PlanTransform, o: Opts) {
        val sel = o.selection
        for (w in p.walls) {
            val n = w.dir.perp() * (w.thickness / 2f)
            path.reset()
            val a1 = w.a + n
            val a2 = w.a - n
            val b1 = w.b + n
            val b2 = w.b - n
            path.moveTo(t.sx(a1.x), t.sy(a1.y))
            path.lineTo(t.sx(b1.x), t.sy(b1.y))
            path.lineTo(t.sx(b2.x), t.sy(b2.y))
            path.lineTo(t.sx(a2.x), t.sy(a2.y))
            path.close()
            val selected = sel is Selection.WallSel && sel.id == w.id
            fill.color = if (selected) Palette.ACCENT else when (w.kind) {
                "cloture" -> Palette.mix(Palette.WALL, Palette.PLAN_BG, 0.25f)
                "muret" -> 0xFFA89A86.toInt()
                "haie" -> 0xFF4E7A3E.toInt()
                "soutenement" -> 0xFF8E8A84.toInt()
                "garde_corps" -> Palette.withAlpha(Palette.WINDOW, 220)
                else -> Palette.WALL
            }
            c.drawPath(path, fill)
            if (w.kind == "cloture" && !selected) {
                // poteaux tous les 2,5 m
                fill.color = Palette.WALL
                val n2 = (w.length / 2.5f).toInt() + 1
                for (k in 0..n2) {
                    val q = w.a + (w.b - w.a) * (k.toFloat() / n2)
                    c.drawCircle(t.sx(q.x), t.sy(q.y), maxOf(2.5f * dp, 0.05f * t.scale), fill)
                }
            }
            val r = w.thickness / 2f * t.scale
            c.drawCircle(t.sx(w.a.x), t.sy(w.a.y), r, fill)
            c.drawCircle(t.sx(w.b.x), t.sy(w.b.y), r, fill)
            if (selected) {
                for (q in arrayOf(w.a, w.b)) {
                    fill.color = Color.WHITE
                    c.drawCircle(t.sx(q.x), t.sy(q.y), 8f * dp, fill)
                    stroke.color = Palette.ACCENT
                    stroke.strokeWidth = 2.5f * dp
                    c.drawCircle(t.sx(q.x), t.sy(q.y), 8f * dp, stroke)
                }
            }
        }
    }

    private fun drawOpenings(c: Canvas, p: Project, t: PlanTransform, o: Opts) {
        val sel = o.selection
        for (op in p.openings) {
            val w = p.wall(op.wallId) ?: continue
            val len = w.length
            val dir = w.dir
            val center = op.t * len
            val s0 = w.a + dir * (center - op.width / 2f)
            val s1 = w.a + dir * (center + op.width / 2f)
            val n = dir.perp() * (w.thickness / 2f + 0.01f)
            path.reset()
            path.moveTo(t.sx((s0 + n).x), t.sy((s0 + n).y))
            path.lineTo(t.sx((s1 + n).x), t.sy((s1 + n).y))
            path.lineTo(t.sx((s1 - n).x), t.sy((s1 - n).y))
            path.lineTo(t.sx((s0 - n).x), t.sy((s0 - n).y))
            path.close()
            val selected = sel is Selection.OpeningSel && sel.id == op.id
            if (op.type == OpeningType.WINDOW) {
                fill.color = Palette.WINDOW
                c.drawPath(path, fill)
                stroke.color = Palette.WALL
                stroke.strokeWidth = maxOf(1f, 1.2f * dp)
                c.drawPath(path, stroke)
                c.drawLine(t.sx(s0.x), t.sy(s0.y), t.sx(s1.x), t.sy(s1.y), stroke)
            } else {
                fill.color = Palette.PLAN_BG
                c.drawPath(path, fill)
                val nn = dir.perp()
                val leafEnd = s0 + nn * op.width
                stroke.color = Palette.DOOR
                stroke.strokeWidth = 2f * dp
                c.drawLine(t.sx(s0.x), t.sy(s0.y), t.sx(leafEnd.x), t.sy(leafEnd.y), stroke)
                val rad = op.width * t.scale
                rect.set(t.sx(s0.x) - rad, t.sy(s0.y) - rad, t.sx(s0.x) + rad, t.sy(s0.y) + rad)
                val a1 = Geo.deg(atan2(dir.y, dir.x))
                val a2 = Geo.deg(atan2(nn.y, nn.x))
                val sweep = Geo.normDeg(a2 - a1)
                stroke.strokeWidth = 1f * dp
                stroke.pathEffect = DashPathEffect(floatArrayOf(5f * dp, 4f * dp), 0f)
                c.drawArc(rect, a1, sweep, false, stroke)
                stroke.pathEffect = null
            }
            if (selected) {
                stroke.color = Palette.ACCENT
                stroke.strokeWidth = 3f * dp
                c.drawPath(path, stroke)
            }
        }
    }

    private fun drawFixtures(c: Canvas, p: Project, t: PlanTransform, o: Opts) {
        val sel = o.selection
        for (fx in p.fixtures) {
            val type = FixtureCatalog.byId(fx.type)
            val fp = if (fx.mount == Mount.WALL) {
                val dd = maxOf(fx.d, 0.05f)
                listOf(fx.localToPlan(-fx.w / 2f, 0f), fx.localToPlan(fx.w / 2f, 0f), fx.localToPlan(fx.w / 2f, dd), fx.localToPlan(-fx.w / 2f, dd))
            } else fx.footprint()
            path.reset()
            fp.forEachIndexed { i, q -> if (i == 0) path.moveTo(t.sx(q.x), t.sy(q.y)) else path.lineTo(t.sx(q.x), t.sy(q.y)) }
            path.close()
            when (fx.mount) {
                Mount.FLOOR -> {
                    fill.color = Palette.WALL
                    c.drawPath(path, fill)
                }
                Mount.CEILING -> {
                    stroke.color = Palette.withAlpha(Palette.TEXT_SOFT, 200)
                    stroke.strokeWidth = 1.2f * dp
                    stroke.pathEffect = DashPathEffect(floatArrayOf(4f * dp, 3f * dp), 0f)
                    c.drawPath(path, stroke)
                    stroke.pathEffect = null
                }
                Mount.WALL -> {
                    fill.color = Palette.mix(type.color, Palette.FIXTURE, 0.35f)
                    c.drawPath(path, fill)
                    stroke.color = Palette.FIXTURE
                    stroke.strokeWidth = 1.2f * dp
                    stroke.pathEffect = null
                    c.drawPath(path, stroke)
                }
            }
            val labelPos = if (fx.mount == Mount.WALL) fx.localToPlan(0f, maxOf(fx.d, 0.05f) + 13f * dp / t.scale) else fx.pos
            val lx = t.sx(labelPos.x)
            val ly = t.sy(labelPos.y)
            val selected = sel is Selection.FixtureSel && sel.id == fx.id
            val hidden = fx.id in o.hidden
            fill.color = if (selected) Palette.ACCENT else if (hidden) Palette.DANGER else Palette.PANEL
            c.drawCircle(lx, ly, 10f * dp, fill)
            stroke.color = if (hidden) Palette.DANGER else Palette.FIXTURE
            stroke.strokeWidth = 1.5f * dp
            c.drawCircle(lx, ly, 10f * dp, stroke)
            text.textSize = 11f * dp
            text.color = Palette.TEXT
            c.drawText(type.emoji, lx, ly + 4f * dp, text)
            if (hidden) {
                stroke.color = Palette.DANGER
                stroke.strokeWidth = 2f * dp
                stroke.pathEffect = DashPathEffect(floatArrayOf(4f * dp, 3f * dp), 0f)
                c.drawCircle(lx, ly, 16f * dp, stroke)
                stroke.pathEffect = null
            }
        }
    }

    private fun drawDimensions(c: Canvas, p: Project, t: PlanTransform) {
        text.textSize = 11.5f * dp
        text.isFakeBoldText = false
        val rooms = p.rooms()
        for (w in p.walls) {
            val len = w.length
            val screenLen = len * t.scale
            if (screenLen < 55f * dp) continue
            val mid = (w.a + w.b) * 0.5f
            var n = w.dir.perp()
            // la cote se place du côté extérieur de la pièce, pour ne pas chevaucher les meubles
            val probe = mid + n * (w.thickness / 2f + 0.2f)
            if (rooms.any { Geo.pointInPolygon(probe, it.points) }) n = n * -1f
            val off = w.thickness / 2f * t.scale + 13f * dp
            val mx = t.sx(mid.x) + n.x * off
            val my = t.sy(mid.y) + n.y * off
            var ang = Geo.deg(atan2(w.dir.y, w.dir.x))
            if (ang > 90f || ang < -90f) ang += 180f
            val label = Geo.length(len)
            val tw = text.measureText(label)
            c.save()
            c.rotate(ang, mx, my)
            fill.color = Palette.withAlpha(Palette.PLAN_BG, 235)
            rect.set(mx - tw / 2f - 6f * dp, my - 9f * dp, mx + tw / 2f + 6f * dp, my + 8f * dp)
            c.drawRoundRect(rect, 6f * dp, 6f * dp, fill)
            text.color = Palette.DIM_TEXT
            c.drawText(label, mx, my + 4f * dp, text)
            c.restore()
        }
    }

    fun rotationHandle(f: com.ambroise.plan3d.model.Furniture): Vec2 = f.localToPlan(0f, f.d / 2f + 0.35f)

    /** Barre d'échelle en bas à gauche. */
    fun drawScaleBar(c: Canvas, t: PlanTransform, x: Float, y: Float) {
        val candidates = floatArrayOf(0.1f, 0.25f, 0.5f, 1f, 2f, 5f, 10f, 20f)
        var meters = candidates.last()
        for (m in candidates) if (m * t.scale >= 70f * dp) { meters = m; break }
        val px = meters * t.scale
        stroke.color = Palette.ROOM_TEXT
        stroke.strokeWidth = 2f * dp
        stroke.pathEffect = null
        c.drawLine(x, y, x + px, y, stroke)
        c.drawLine(x, y - 5f * dp, x, y + 5f * dp, stroke)
        c.drawLine(x + px, y - 5f * dp, x + px, y + 5f * dp, stroke)
        text.color = Palette.ROOM_TEXT
        text.textSize = 11f * dp
        c.drawText("${(meters * 100f).toInt()} cm", x + px / 2f, y - 8f * dp, text)
    }

    fun distancePx(a: Vec2, b: Vec2, t: PlanTransform): Float = hypot(t.sx(a.x) - t.sx(b.x), t.sy(a.y) - t.sy(b.y))
}
