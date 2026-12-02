package com.ambroise.plan3d.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Rose des vents du plan : le N indique où est le nord par rapport au haut du plan.
 * La faire tourner au doigt règle l'orientation du projet ; le point jaune montre le soleil.
 */
@SuppressLint("ViewConstructor")
class CompassView(context: Context, private val onChange: (Float) -> Unit) : View(context) {
    var north = 0f
        set(v) { field = ((v % 360f) + 360f) % 360f; invalidate() }
    /** Azimut du soleil (depuis le nord, sens horaire) ou null s'il est couché. */
    var sunAz: Float? = null
        set(v) { field = v; invalidate() }

    private val dp = context.resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(185, 18, 24, 28) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * dp; color = Color.argb(150, 255, 255, 255) }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = 13f * dp; isFakeBoldText = true }
    private val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(232, 70, 60) }
    private val sun = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 205, 60) }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(cx, cy) - 2f * dp
        c.drawCircle(cx, cy, r, bg)
        c.drawCircle(cx, cy, r * 0.72f, ring)
        fun at(deg: Float, rr: Float): Pair<Float, Float> {
            val a = Math.toRadians(deg.toDouble())
            return (cx + sin(a) * rr).toFloat() to (cy - cos(a) * rr).toFloat()
        }
        for (k in 0 until 4) {
            val (x, y) = at(north + k * 90f, r * 0.72f)
            val lab = listOf("N", "E", "S", "O")[k]
            if (k == 0) c.drawCircle(x, y, 10f * dp, red)
            c.drawText(lab, x, y + txt.textSize * 0.36f, txt)
        }
        val (nx, ny) = at(north, r * 0.5f)
        c.drawLine(cx, cy, nx, ny, red.apply { strokeWidth = 3f * dp })
        sunAz?.let { az ->
            val (sx, sy) = at(north + az, r * 0.9f)
            c.drawCircle(sx, sy, 6f * dp, sun)
        }
        txt.textSize = 10f * dp
        txt.isFakeBoldText = false
        c.drawText("plan", cx, cy + r * 0.32f, txt)
        txt.textSize = 13f * dp
        txt.isFakeBoldText = true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val a = Math.toDegrees(atan2((e.x - width / 2f).toDouble(), (height / 2f - e.y).toDouble())).toFloat()
                north = (Math.round(a / 5f) * 5f)
                onChange(north)
            }
        }
        return true
    }
}
