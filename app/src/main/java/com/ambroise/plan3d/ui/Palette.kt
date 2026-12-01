package com.ambroise.plan3d.ui

import android.content.Context
import android.graphics.Color

/** Couleurs de l'interface, en thème clair ou sombre. */
object Palette {
    private fun c(v: Long): Int = v.toInt()

    /** Thème sombre actif (enregistré dans les préférences). */
    @Volatile var dark = false

    fun load(ctx: Context) {
        dark = ctx.getSharedPreferences("plan3d", Context.MODE_PRIVATE).getBoolean("dark", false)
    }

    fun setDark(ctx: Context, value: Boolean) {
        dark = value
        ctx.getSharedPreferences("plan3d", Context.MODE_PRIVATE).edit().putBoolean("dark", value).apply()
    }

    private fun t(light: Long, darkV: Long): Int = if (dark) c(darkV) else c(light)

    val BG get() = t(0xFFF6F3EE, 0xFF1B1E20)
    val PANEL get() = t(0xFFFFFFFF, 0xFF24282B)
    val BAR get() = t(0xFF1E2A2C, 0xFF111416)
    val ACCENT get() = t(0xFF1F6F78, 0xFF3FA6B0)
    val ACCENT_SOFT get() = t(0xFFDCEBEC, 0xFF1D3538)
    val TEXT get() = t(0xFF2B2724, 0xFFECE8E3)
    val TEXT_SOFT get() = t(0xFF7A716A, 0xFFA59E96)
    val LINE get() = t(0xFFE4DED6, 0xFF3A3F43)
    val DANGER get() = t(0xFFB4473A, 0xFFE0705F)
    val DANGER_SOFT get() = t(0xFFFAE8E5, 0xFF3A2422)

    val PLAN_BG get() = t(0xFFFBFAF7, 0xFF1F2326)
    val GRID_MINOR get() = t(0x12000000, 0x14FFFFFF)
    val GRID_MAJOR get() = t(0x26000000, 0x2AFFFFFF)
    val WALL get() = t(0xFF3B3734, 0xFFD9D3CB)
    val WINDOW get() = t(0xFFBFDDEB, 0xFF3D6E85)
    val DOOR get() = t(0xFF8A6D50, 0xFFC9A27E)
    val ROOM_TEXT get() = t(0xFF5A534C, 0xFFD3CCC4)
    val DIM_TEXT get() = t(0xFF8A6D50, 0xFFD8B994)
    val FIXTURE get() = t(0xFFD9822B, 0xFFE89A4C)

    fun mix(a: Int, b: Int, t: Float): Int {
        val r = (Color.red(a) * (1 - t) + Color.red(b) * t).toInt()
        val g = (Color.green(a) * (1 - t) + Color.green(b) * t).toInt()
        val bl = (Color.blue(a) * (1 - t) + Color.blue(b) * t).toInt()
        return Color.rgb(r, g, bl)
    }

    fun withAlpha(color: Int, alpha: Int): Int = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
}
