package com.ambroise.plan3d.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Affiche une photo et un cadre de sélection à déplacer et redimensionner (carré si [square]). */
@SuppressLint("ViewConstructor")
class CropView(context: Context, val bitmap: Bitmap, var square: Boolean) : View(context) {

    /** Sélection en coordonnées de l'image. */
    val sel = RectF()
    private val img = RectF()
    private val tmp = RectF()
    private val dimPaint = Paint().apply { color = Color.argb(150, 0, 0, 0) }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val d = resources.displayMetrics.density
    private var mode = 0 // 0 rien, 1 déplacer, 2..5 coins
    private var lx = 0f
    private var ly = 0f

    init {
        resetSelection()
    }

    fun resetSelection() {
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        if (square) {
            val s = min(w, h) * 0.5f
            sel.set((w - s) / 2f, (h - s) / 2f, (w + s) / 2f, (h + s) / 2f)
        } else sel.set(w * 0.12f, h * 0.12f, w * 0.88f, h * 0.88f)
        invalidate()
    }

    fun setSquare(sq: Boolean, around: RectF? = null) {
        square = sq
        if (around != null) {
            val s = min(around.width(), around.height()) * 0.5f
            sel.set(around.centerX() - s / 2f, around.centerY() - s / 2f, around.centerX() + s / 2f, around.centerY() + s / 2f)
            clamp()
        } else resetSelection()
        invalidate()
    }

    fun selectionRect(): Rect = Rect(sel.left.toInt(), sel.top.toInt(), sel.right.toInt(), sel.bottom.toInt())

    private fun layoutImage() {
        val vw = width.toFloat()
        val vh = height.toFloat()
        val k = min(vw / bitmap.width, vh / bitmap.height)
        val w = bitmap.width * k
        val h = bitmap.height * k
        img.set((vw - w) / 2f, (vh - h) / 2f, (vw + w) / 2f, (vh + h) / 2f)
    }

    private fun scale() = img.width() / bitmap.width
    private fun toView(r: RectF, out: RectF) {
        val k = scale()
        out.set(img.left + r.left * k, img.top + r.top * k, img.left + r.right * k, img.top + r.bottom * k)
    }

    override fun onDraw(c: Canvas) {
        layoutImage()
        c.drawColor(Color.rgb(20, 22, 24))
        c.drawBitmap(bitmap, null, img, bmpPaint)
        toView(sel, tmp)
        c.drawRect(img.left, img.top, img.right, tmp.top, dimPaint)
        c.drawRect(img.left, tmp.bottom, img.right, img.bottom, dimPaint)
        c.drawRect(img.left, tmp.top, tmp.left, tmp.bottom, dimPaint)
        c.drawRect(tmp.right, tmp.top, img.right, tmp.bottom, dimPaint)
        linePaint.strokeWidth = 2.5f * d
        c.drawRect(tmp, linePaint)
        linePaint.strokeWidth = 1f * d
        for (i in 1..2) {
            val x = tmp.left + tmp.width() * i / 3f
            val y = tmp.top + tmp.height() * i / 3f
            c.drawLine(x, tmp.top, x, tmp.bottom, linePaint)
            c.drawLine(tmp.left, y, tmp.right, y, linePaint)
        }
        val r = 9f * d
        for (p in corners(tmp)) c.drawCircle(p[0], p[1], r, handlePaint)
    }

    private fun corners(r: RectF) = arrayOf(
        floatArrayOf(r.left, r.top), floatArrayOf(r.right, r.top), floatArrayOf(r.right, r.bottom), floatArrayOf(r.left, r.bottom)
    )

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        layoutImage()
        toView(sel, tmp)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mode = 0
                val cs = corners(tmp)
                for (i in cs.indices) if (abs(e.x - cs[i][0]) < 32f * d && abs(e.y - cs[i][1]) < 32f * d) mode = 2 + i
                if (mode == 0 && tmp.contains(e.x, e.y)) mode = 1
                lx = e.x
                ly = e.y
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val k = scale()
                val dx = (e.x - lx) / k
                val dy = (e.y - ly) / k
                lx = e.x
                ly = e.y
                val minS = max(24f, bitmap.width / 40f)
                when (mode) {
                    1 -> sel.offset(dx, dy)
                    2 -> { sel.left = min(sel.left + dx, sel.right - minS); sel.top = min(sel.top + (if (square) dx else dy), sel.bottom - minS) }
                    3 -> { sel.right = max(sel.right + dx, sel.left + minS); sel.top = min(sel.top + (if (square) -dx else dy), sel.bottom - minS) }
                    4 -> { sel.right = max(sel.right + dx, sel.left + minS); sel.bottom = max(sel.bottom + (if (square) dx else dy), sel.top + minS) }
                    5 -> { sel.left = min(sel.left + dx, sel.right - minS); sel.bottom = max(sel.bottom + (if (square) -dx else dy), sel.top + minS) }
                }
                if (square && mode in 2..5) {
                    val s = min(sel.width(), sel.height())
                    when (mode) {
                        2 -> { sel.left = sel.right - s; sel.top = sel.bottom - s }
                        3 -> { sel.right = sel.left + s; sel.top = sel.bottom - s }
                        4 -> { sel.right = sel.left + s; sel.bottom = sel.top + s }
                        5 -> { sel.left = sel.right - s; sel.bottom = sel.top + s }
                    }
                }
                clamp()
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> mode = 0
        }
        return true
    }

    private fun clamp() {
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        if (sel.width() > w) { sel.left = 0f; sel.right = w }
        if (sel.height() > h) { sel.top = 0f; sel.bottom = h }
        if (square) {
            val s = min(sel.width(), sel.height())
            sel.right = sel.left + s
            sel.bottom = sel.top + s
        }
        if (sel.left < 0) sel.offset(-sel.left, 0f)
        if (sel.top < 0) sel.offset(0f, -sel.top)
        if (sel.right > w) sel.offset(w - sel.right, 0f)
        if (sel.bottom > h) sel.offset(0f, h - sel.bottom)
    }
}
