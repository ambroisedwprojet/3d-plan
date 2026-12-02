package com.ambroise.plan3d.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.Toast
import com.ambroise.plan3d.editor.EditorState
import com.ambroise.plan3d.editor.Selection
import com.ambroise.plan3d.editor.Snap
import com.ambroise.plan3d.editor.Tool
import com.ambroise.plan3d.model.Fixture
import com.ambroise.plan3d.model.Furniture
import com.ambroise.plan3d.model.Mount
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.Opening
import com.ambroise.plan3d.model.OpeningType
import com.ambroise.plan3d.model.Vec2
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Plan 2D interactif. S Pen = dessin, doigts = navigation (rejet de la paume).
 * Bouton du S Pen maintenu = gomme.
 */
@SuppressLint("ViewConstructor")
class PlanView(context: Context, private val state: EditorState) : View(context) {

    private val dp = resources.displayMetrics.density
    private val painter = PlanPainter(dp)
    val tr = PlanTransform(55f * dp, 0f, 0f)
    private val opts = PlanPainter.Opts()
    private var fitted = false

    private enum class G { NONE, TOOL, PAN, PINCH, IGNORE }

    private var g = G.NONE
    private var toolPointerId = -1
    private var toolIsStylus = false
    private var eraserStroke = false
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var moved = false
    private var lastMidX = 0f
    private var lastMidY = 0f
    private var lastDist = 1f
    private var lastStylusSeen = 0L
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    private var startPt: Vec2? = null
    private var curPt: Vec2? = null
    private var snapKind = Snap.GRID
    private var measureA: Vec2? = null
    private var measureB: Vec2? = null
    private var dragFurn: Furniture? = null
    private var dragOffset = Vec2(0f, 0f)
    private var dragRotate = false
    private var dragNode: Vec2? = null
    private var dragOpening: Opening? = null
    private var dragFixture: Fixture? = null
    private var selectPanning = false
    /** Zone en cours de modification : sommet déplacé (≥ 0), ou -1 = toute la zone. */
    private var dragZone: com.ambroise.plan3d.model.Zone? = null
    private var dragZoneVertex = -1
    private var dragZoneLast: Vec2? = null
    private var checkpointed = false

    private val overlayStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val overlayFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }

    init {
        isFocusable = true
    }

    fun fitToProject() {
        if (width == 0 || height == 0) return
        val b = state.project.bounds()
        if (b == null || (b.width < 0.1f && b.height < 0.1f)) {
            tr.scale = 55f * dp
            tr.offX = width / 2f
            tr.offY = height / 2f
        } else {
            val margin = 70f * dp
            val s = min((width - 2 * margin) / max(b.width, 1f), (height - 2 * margin) / max(b.height, 1f))
            tr.scale = s.coerceIn(10f * dp, 400f * dp)
            tr.offX = width / 2f - b.center.x * tr.scale
            tr.offY = height / 2f - b.center.y * tr.scale
        }
        invalidate()
    }

    fun clearMeasure() {
        measureA = null
        measureB = null
        invalidate()
    }

    /** Centre de la vue en coordonnées du plan (pour poser un meuble). */
    fun centerPoint(): Vec2 = tr.toPlan(width / 2f, height / 2f)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!fitted && w > 0 && h > 0) {
            fitted = true
            fitToProject()
        }
    }

    override fun onDraw(canvas: Canvas) {
        opts.selection = state.selection
        opts.viewW = width
        opts.viewH = height
        opts.showFixtures = state.showFixtures
        opts.hidden = if (state.showFixtures) state.hiddenFixtures().keys else emptySet()
        val pr = state.project
        opts.ghost = if (pr.activeLevel > 0) pr.wallsOf(pr.activeLevel - 1) else emptyList()
        painter.draw(canvas, state.project, tr, opts)
        drawOverlay(canvas)
        painter.drawScaleBar(canvas, tr, 20f * dp, height - 22f * dp)
        if (state.project.exterior || state.project.zones.isNotEmpty()) painter.drawCompass(canvas, state.project.north, 44f * dp, 44f * dp)
    }

    private fun label(c: Canvas, text: String, x: Float, y: Float) {
        labelPaint.textSize = 13f * dp
        val w = labelPaint.measureText(text) + 14f * dp
        overlayFill.color = Palette.BAR
        c.drawRoundRect(x - w / 2f, y - 15f * dp, x + w / 2f, y + 6f * dp, 6f * dp, 6f * dp, overlayFill)
        labelPaint.color = Color.WHITE
        c.drawText(text, x, y, labelPaint)
    }

    private fun drawOverlay(c: Canvas) {
        val a = startPt
        val b = curPt
        if (a != null && b != null) {
            when (state.tool) {
                Tool.WALL -> {
                    overlayStroke.color = Palette.withAlpha(Palette.ACCENT, 170)
                    overlayStroke.strokeWidth = max(4f * dp, 0.12f * tr.scale)
                    overlayStroke.pathEffect = null
                    c.drawLine(tr.sx(a.x), tr.sy(a.y), tr.sx(b.x), tr.sy(b.y), overlayStroke)
                    label(c, Geo.length(a.dist(b)), (tr.sx(a.x) + tr.sx(b.x)) / 2f, (tr.sy(a.y) + tr.sy(b.y)) / 2f - 14f * dp)
                }
                Tool.ROOM, Tool.ZONE -> {
                    overlayStroke.color = Palette.ACCENT
                    overlayStroke.strokeWidth = 3f * dp
                    overlayStroke.pathEffect = DashPathEffect(floatArrayOf(10f * dp, 6f * dp), 0f)
                    c.drawRect(min(tr.sx(a.x), tr.sx(b.x)), min(tr.sy(a.y), tr.sy(b.y)), max(tr.sx(a.x), tr.sx(b.x)), max(tr.sy(a.y), tr.sy(b.y)), overlayStroke)
                    overlayStroke.pathEffect = null
                    val wM = abs(b.x - a.x)
                    val hM = abs(b.y - a.y)
                    label(c, "${Geo.cm(wM)} × ${Geo.cm(hM)} cm  ·  ${Geo.area(wM * hM)}", (tr.sx(a.x) + tr.sx(b.x)) / 2f, (tr.sy(a.y) + tr.sy(b.y)) / 2f)
                }
                else -> {}
            }
            drawSnap(c, b)
        }
        val ma = measureA
        val mb = measureB
        if (ma != null && mb != null && ma.dist(mb) > 0.005f) {
            overlayStroke.color = Palette.DANGER
            overlayStroke.strokeWidth = 2.5f * dp
            overlayStroke.pathEffect = null
            c.drawLine(tr.sx(ma.x), tr.sy(ma.y), tr.sx(mb.x), tr.sy(mb.y), overlayStroke)
            overlayFill.color = Palette.DANGER
            c.drawCircle(tr.sx(ma.x), tr.sy(ma.y), 4f * dp, overlayFill)
            c.drawCircle(tr.sx(mb.x), tr.sy(mb.y), 4f * dp, overlayFill)
            label(c, Geo.length(ma.dist(mb)), (tr.sx(ma.x) + tr.sx(mb.x)) / 2f, (tr.sy(ma.y) + tr.sy(mb.y)) / 2f - 12f * dp)
        }
    }

    private fun drawSnap(c: Canvas, p: Vec2) {
        val color = when (snapKind) {
            Snap.NODE -> Palette.DANGER
            Snap.SEGMENT -> Color.rgb(230, 140, 40)
            Snap.ANGLE -> Palette.ACCENT
            else -> Palette.TEXT_SOFT
        }
        overlayStroke.color = color
        overlayStroke.strokeWidth = 2f * dp
        overlayStroke.pathEffect = null
        c.drawCircle(tr.sx(p.x), tr.sy(p.y), 9f * dp, overlayStroke)
    }

    // ------------------------------------------------------------------ entrées

    private fun isStylus(e: MotionEvent, i: Int): Boolean {
        val t = e.getToolType(i)
        return t == MotionEvent.TOOL_TYPE_STYLUS || t == MotionEvent.TOOL_TYPE_ERASER
    }

    private fun isPalm(e: MotionEvent, i: Int): Boolean = e.getTouchMajor(i) > 60f * dp

    private fun fingerIndices(e: MotionEvent): List<Int> = (0 until e.pointerCount).filter { !isStylus(e, it) }

    private fun tol(): Float = 16f * dp / tr.scale

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (isStylus(event, 0)) lastStylusSeen = SystemClock.uptimeMillis()
        return super.onHoverEvent(event)
    }

    private fun drawingTool(): Boolean = state.tool == Tool.WALL || state.tool == Tool.ROOM || state.tool == Tool.ZONE ||
        state.tool == Tool.ERASER || state.tool == Tool.MEASURE

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastX = e.x; lastY = e.y
                moved = false
                checkpointed = false
                if (isStylus(e, 0)) {
                    lastStylusSeen = SystemClock.uptimeMillis()
                    g = G.TOOL
                    toolPointerId = e.getPointerId(0)
                    toolIsStylus = true
                    eraserStroke = (e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0 ||
                        e.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER
                    toolDown(tr.toPlan(e.x, e.y))
                } else {
                    toolIsStylus = false
                    eraserStroke = false
                    if (isPalm(e, 0) || SystemClock.uptimeMillis() - lastStylusSeen < 350) {
                        g = G.IGNORE
                        return true
                    }
                    if ((drawingTool() && state.fingerDraw) || state.tool == Tool.SELECT) {
                        g = G.TOOL
                        toolPointerId = e.getPointerId(0)
                        toolDown(tr.toPlan(e.x, e.y))
                    } else {
                        g = G.PAN
                    }
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (g == G.IGNORE) return true
                if (g == G.TOOL && toolIsStylus) return true
                val f = fingerIndices(e)
                if (f.size >= 2) {
                    if (g == G.TOOL) cancelTool()
                    g = G.PINCH
                    initPinch(e, f[0], f[1])
                }
            }
            MotionEvent.ACTION_MOVE -> {
                when (g) {
                    G.TOOL -> {
                        val i = e.findPointerIndex(toolPointerId)
                        if (i < 0) return true
                        val x = e.getX(i)
                        val y = e.getY(i)
                        if (!moved && hypot(x - downX, y - downY) > slop) moved = true
                        if (moved) toolMove(tr.toPlan(x, y), x, y)
                    }
                    G.PAN -> {
                        if (!moved && hypot(e.x - downX, e.y - downY) > slop) moved = true
                        if (moved) {
                            tr.offX += e.x - lastX
                            tr.offY += e.y - lastY
                            invalidate()
                        }
                        lastX = e.x; lastY = e.y
                    }
                    G.PINCH -> {
                        val f = fingerIndices(e)
                        if (f.size >= 2) doPinch(e, f[0], f[1])
                    }
                    else -> {}
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (g == G.PINCH) g = G.IGNORE
            }
            MotionEvent.ACTION_UP -> {
                when (g) {
                    G.TOOL -> toolUp(tr.toPlan(e.x, e.y), !moved)
                    G.PAN -> if (!moved) fingerTap(tr.toPlan(e.x, e.y))
                    else -> {}
                }
                g = G.NONE
                toolPointerId = -1
                eraserStroke = false
            }
            MotionEvent.ACTION_CANCEL -> {
                if (g == G.TOOL) cancelTool()
                g = G.NONE
                eraserStroke = false
            }
        }
        return true
    }

    private fun initPinch(e: MotionEvent, i0: Int, i1: Int) {
        lastMidX = (e.getX(i0) + e.getX(i1)) / 2f
        lastMidY = (e.getY(i0) + e.getY(i1)) / 2f
        lastDist = max(1f, hypot(e.getX(i0) - e.getX(i1), e.getY(i0) - e.getY(i1)))
    }

    private fun doPinch(e: MotionEvent, i0: Int, i1: Int) {
        val mx = (e.getX(i0) + e.getX(i1)) / 2f
        val my = (e.getY(i0) + e.getY(i1)) / 2f
        val d = max(1f, hypot(e.getX(i0) - e.getX(i1), e.getY(i0) - e.getY(i1)))
        val p = tr.toPlan(lastMidX, lastMidY)
        tr.scale = (tr.scale * d / lastDist).coerceIn(6f * dp, 900f * dp)
        tr.offX = mx - p.x * tr.scale
        tr.offY = my - p.y * tr.scale
        lastMidX = mx; lastMidY = my; lastDist = d
        invalidate()
    }

    private fun ensureCheckpoint() {
        if (!checkpointed) {
            state.checkpoint()
            checkpointed = true
        }
    }

    private fun cancelTool() {
        startPt = null
        curPt = null
        dragFurn = null
        dragNode = null
        dragOpening = null
        dragFixture = null
        selectPanning = false
        invalidate()
    }

    /** Tap au doigt avec un outil de dessin : pose (porte, fenêtre, meuble) ou sélection. */
    private fun fingerTap(p: Vec2) {
        when (state.tool) {
            Tool.DOOR, Tool.WINDOW, Tool.FURNITURE, Tool.FIXTURE -> {
                toolDown(p)
                toolUp(p, true)
            }
            else -> selectAt(p)
        }
    }

    private fun selectAt(p: Vec2) {
        val t = tol()
        val f = state.hitFurniture(p)
        val fx = if (state.showFixtures) state.hitFixture(p, t) else null
        when {
            fx != null -> state.select(Selection.FixtureSel(fx.id))
            f != null -> state.select(Selection.Furn(f.id))
            else -> {
                val o = state.hitOpening(p, t)
                val w = if (o == null) state.hitWall(p, t) else null
                val r = if (o == null && w == null) state.hitRoom(p) else null
                val z = if (o == null && w == null && r == null) state.hitZone(p) else null
                state.select(
                    when {
                        o != null -> Selection.OpeningSel(o.id)
                        w != null -> Selection.WallSel(w.id)
                        r != null -> Selection.Room(r.key)
                        z != null -> Selection.ZoneSel(z.id)
                        else -> Selection.None
                    }
                )
            }
        }
        invalidate()
    }

    private fun erase(p: Vec2) {
        val t = tol()
        val hit = (state.showFixtures && state.hitFixture(p, t) != null) || state.hitFurniture(p) != null ||
            state.hitOpening(p, t) != null || state.hitWall(p, t) != null || state.hitZone(p)?.let { it.type != "terrain" } == true
        if (!hit) return
        ensureCheckpoint()
        if (state.eraseAt(p, t)) {
            state.validateSelection()
            state.changed()
        }
    }

    private fun toolDown(p: Vec2) {
        val t = tol()
        if (eraserStroke || state.tool == Tool.ERASER) {
            erase(p)
            return
        }
        when (state.tool) {
            Tool.SELECT -> selectDown(p, t)
            Tool.WALL, Tool.ROOM, Tool.ZONE -> {
                val s = state.snapPoint(p, t)
                startPt = s.p; curPt = s.p; snapKind = s.kind
            }
            Tool.MEASURE -> {
                val s = state.snapPoint(p, t)
                startPt = s.p; curPt = s.p; snapKind = s.kind
                measureA = s.p; measureB = s.p
            }
            else -> {}
        }
        invalidate()
    }

    private fun selectDown(p: Vec2, t: Float) {
        selectPanning = false
        dragFurn = null
        dragNode = null
        dragOpening = null
        dragFixture = null
        dragRotate = false
        dragZone = null
        val sz = state.selectedZone()
        if (sz != null) {
            val editable = sz.type != "piscine" || com.ambroise.plan3d.model.Pool.shape(sz) in setOf("rect", "libre", "couloir", "L")
            if (editable) {
                val vi = sz.points.indices.minByOrNull { sz.points[it].dist(p) }
                if (vi != null && sz.points[vi].dist(p) < t * 1.3f) {
                    dragZone = sz; dragZoneVertex = vi; dragZoneLast = p
                    return
                }
                for (i in sz.points.indices) {
                    val m = (sz.points[i] + sz.points[(i + 1) % sz.points.size]) * 0.5f
                    if (m.dist(p) < t * 1.1f) {
                        ensureCheckpoint()
                        sz.points.add(i + 1, m)
                        if (sz.alts.isNotEmpty()) sz.alts.add(i + 1, (sz.alt(i) + sz.alt((i + 1) % sz.alts.size)) / 2f)
                        state.changed()
                        dragZone = sz; dragZoneVertex = i + 1; dragZoneLast = p
                        return
                    }
                }
            }
            if (Geo.pointInPolygon(p, sz.points) && state.hitFurniture(p) == null && state.hitWall(p, t) == null) {
                dragZone = sz; dragZoneVertex = -1; dragZoneLast = p
                return
            }
        }
        if (state.showFixtures) {
            val fx = state.hitFixture(p, t)
            if (fx != null && (state.selectedFixture()?.id == fx.id || state.hitFurniture(p) == null)) {
                state.select(Selection.FixtureSel(fx.id))
                dragFixture = fx
                dragOffset = p - fx.pos
                return
            }
        }
        val sel = state.selectedFurniture()
        if (sel != null && !sel.locked && painter.rotationHandle(sel).dist(p) < t * 1.6f) {
            dragFurn = sel
            dragRotate = true
            return
        }
        val selWall = state.selectedWall()
        val node = state.nodes().minByOrNull { it.dist(p) }
        if (node != null && node.dist(p) < t && (selWall != null || state.hitFurniture(p) == null)) {
            dragNode = node
            if (selWall == null || (selWall.a.dist(node) > 0.01f && selWall.b.dist(node) > 0.01f)) {
                state.hitWall(node, t)?.let { state.select(Selection.WallSel(it.id)) }
            }
            return
        }
        val f = state.hitFurniture(p)
        if (f != null) {
            state.select(Selection.Furn(f.id))
            if (!f.locked) {
                dragFurn = f
                dragOffset = p - f.center
            }
            return
        }
        val o = state.hitOpening(p, t)
        if (o != null) {
            state.select(Selection.OpeningSel(o.id))
            dragOpening = o
            return
        }
        val w = state.hitWall(p, t)
        if (w != null) {
            state.select(Selection.WallSel(w.id))
            return
        }
        selectPanning = true
    }

    private fun toolMove(p: Vec2, sx: Float, sy: Float) {
        val t = tol()
        if (eraserStroke || state.tool == Tool.ERASER) {
            erase(p)
            lastX = sx; lastY = sy
            return
        }
        when (state.tool) {
            Tool.SELECT -> {
                val df = dragFurn
                val dn = dragNode
                val dop = dragOpening
                val dfx = dragFixture
                val dz = dragZone
                when {
                    dz != null -> {
                        ensureCheckpoint()
                        val last = dragZoneLast ?: p
                        if (dragZoneVertex >= 0) {
                            val to = if (state.snapping) state.snapPoint(p, t).p else p
                            dz.points[dragZoneVertex] = to
                            if (dz.type == "piscine") {
                                com.ambroise.plan3d.model.Pool.set(dz, "forme", "libre")
                                com.ambroise.plan3d.model.Pool.updateDepth(dz)
                            }
                        } else {
                            val d = p - last
                            for (i in dz.points.indices) dz.points[i] = dz.points[i] + d
                            if (dz.type == "piscine") {
                                val P = com.ambroise.plan3d.model.Pool
                                P.set(dz, "cx", P.f(dz, "cx", 0f) + d.x)
                                P.set(dz, "cy", P.f(dz, "cy", 0f) + d.y)
                            }
                        }
                        dragZoneLast = p
                        state.changed()
                    }
                    dfx != null -> {
                        ensureCheckpoint()
                        val c = p - dragOffset
                        dfx.x = c.x
                        dfx.y = c.y
                        if (dfx.mount == Mount.WALL) state.snapFixtureToWall(dfx, 2f)
                        state.changed()
                    }
                    selectPanning -> {
                        tr.offX += sx - lastX
                        tr.offY += sy - lastY
                    }
                    df != null -> {
                        ensureCheckpoint()
                        if (dragRotate) {
                            var a = Geo.deg(atan2(-(p.x - df.x), p.y - df.y))
                            val snapped = (a / 15f).roundToInt() * 15f
                            if (abs(a - snapped) < 4f) a = snapped
                            df.rotation = a
                        } else {
                            var c = p - dragOffset
                            if (state.snapping) c = Vec2((c.x * 100f).roundToInt() / 100f, (c.y * 100f).roundToInt() / 100f)
                            df.x = c.x
                            df.y = c.y
                            if (state.snapping) state.snapFurnitureToWall(df, 0.1f)
                        }
                        state.changed()
                    }
                    dn != null -> {
                        ensureCheckpoint()
                        val to = if (state.snapping) Vec2((p.x * 100f).roundToInt() / 100f, (p.y * 100f).roundToInt() / 100f) else p
                        state.moveNode(dn, to)
                        dragNode = to
                        state.changed()
                    }
                    dop != null -> {
                        val w = state.project.wall(dop.wallId)
                        if (w != null && w.length > 0.05f) {
                            ensureCheckpoint()
                            dop.t = Geo.projectT(p, w.a, w.b)
                            state.clampOpening(dop)
                            state.changed()
                        }
                    }
                }
            }
            Tool.WALL, Tool.MEASURE -> {
                val st = startPt
                if (st != null) {
                    val s = state.snapEnd(st, p, t)
                    curPt = s.p
                    snapKind = s.kind
                    if (state.tool == Tool.MEASURE) measureB = s.p
                }
            }
            Tool.ROOM, Tool.ZONE -> {
                val s = state.snapPoint(p, t)
                curPt = s.p
                snapKind = s.kind
            }
            else -> {}
        }
        lastX = sx; lastY = sy
        invalidate()
    }

    private fun toolUp(p: Vec2, isTap: Boolean) {
        val t = tol()
        if (eraserStroke || state.tool == Tool.ERASER) {
            invalidate()
            return
        }
        when (state.tool) {
            Tool.SELECT -> {
                val dn = dragNode
                if (dn != null && moved) {
                    val s = state.snapPoint(dn, t, dn)
                    if (s.kind == Snap.NODE) {
                        state.moveNode(dn, s.p)
                        state.changed()
                    }
                }
                if (isTap && (selectPanning || (dragZone != null && !moved))) {
                    val r = state.hitRoom(p)
                    val z = if (r == null) state.hitZone(p) else null
                    state.select(when {
                        r != null -> Selection.Room(r.key)
                        z != null -> Selection.ZoneSel(z.id)
                        else -> Selection.None
                    })
                }
                dragFurn = null; dragNode = null; dragOpening = null; dragFixture = null; selectPanning = false; dragRotate = false; dragZone = null
            }
            Tool.WALL -> {
                val a = startPt
                val b = curPt
                if (a != null && b != null && a.dist(b) >= 0.1f) {
                    state.checkpoint()
                    state.addWall(a, b)
                    state.changed()
                }
                startPt = null; curPt = null
            }
            Tool.ROOM -> {
                val a = startPt
                val b = curPt
                if (a != null && b != null && abs(a.x - b.x) >= 0.3f && abs(a.y - b.y) >= 0.3f) {
                    state.checkpoint()
                    state.addRect(a, b)
                    state.changed()
                }
                startPt = null; curPt = null
            }
            Tool.ZONE -> {
                val a = startPt
                val b = curPt
                if (a != null && b != null && abs(a.x - b.x) >= 0.2f && abs(a.y - b.y) >= 0.2f) {
                    state.checkpoint()
                    val z = state.addZone(a, b)
                    state.changed()
                    state.select(Selection.ZoneSel(z.id))
                    state.setTool(Tool.SELECT)
                }
                startPt = null; curPt = null
            }
            Tool.MEASURE -> {
                startPt = null; curPt = null
            }
            Tool.DOOR, Tool.WINDOW -> {
                if (isTap) {
                    if (state.hitWall(p, t * 2f) != null) {
                        state.checkpoint()
                        val type = if (state.tool == Tool.DOOR) OpeningType.DOOR else OpeningType.WINDOW
                        val o = state.addOpening(type, p, t * 2f)
                        if (o != null) {
                            state.changed()
                            state.select(Selection.OpeningSel(o.id))
                        } else {
                            Toast.makeText(context, "Ce mur est trop court", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        Toast.makeText(context, "Touche un mur pour poser l'ouverture", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            Tool.FIXTURE -> {
                if (isTap) {
                    state.checkpoint()
                    val fx = state.addFixture(state.pendingFixture, p)
                    state.showFixtures = true
                    state.changed()
                    state.select(Selection.FixtureSel(fx.id))
                    state.setTool(Tool.SELECT)
                }
            }
            Tool.FURNITURE -> {
                if (isTap) {
                    state.checkpoint()
                    val f = state.addFurniture(state.pendingType, p)
                    state.changed()
                    state.select(Selection.Furn(f.id))
                    state.setTool(Tool.SELECT)
                }
            }
            else -> {}
        }
        invalidate()
    }
}
