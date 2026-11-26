package com.ambroise.plan3d.ui

import android.graphics.Color

object Palette {
    private fun c(v: Long): Int = v.toInt()

    val BG = c(0xFFF6F3EE)
    val PANEL = c(0xFFFFFFFF)
    val BAR = c(0xFF1E2A2C)
    val ACCENT = c(0xFF1F6F78)
    val ACCENT_SOFT = c(0xFFDCEBEC)
    val TEXT = c(0xFF2B2724)
    val TEXT_SOFT = c(0xFF7A716A)
    val LINE = c(0xFFE4DED6)
    val DANGER = c(0xFFB4473A)

    val PLAN_BG = c(0xFFFBFAF7)
    val GRID_MINOR = c(0x12000000)
    val GRID_MAJOR = c(0x26000000)
    val WALL = c(0xFF3B3734)
    val WINDOW = c(0xFFBFDDEB)
    val DOOR = c(0xFF8A6D50)
    val ROOM_TEXT = c(0xFF5A534C)
    val DIM_TEXT = c(0xFF8A6D50)
    val FIXTURE = c(0xFFD9822B)

    fun mix(a: Int, b: Int, t: Float): Int {
        val r = (Color.red(a) * (1 - t) + Color.red(b) * t).toInt()
        val g = (Color.green(a) * (1 - t) + Color.green(b) * t).toInt()
        val bl = (Color.blue(a) * (1 - t) + Color.blue(b) * t).toInt()
        return Color.rgb(r, g, bl)
    }

    fun withAlpha(color: Int, alpha: Int): Int = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
}
