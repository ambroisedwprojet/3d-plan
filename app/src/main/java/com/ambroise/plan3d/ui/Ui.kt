package com.ambroise.plan3d.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.roundToInt

/** Petits outils pour construire l'interface en code (pas de XML). */
object Ui {
    enum class Style { PRIMARY, SECONDARY, DARK, TOOL, TOOL_ON, DANGER, CHIP, CHIP_ON }

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).roundToInt()

    fun rounded(color: Int, radius: Float, strokeColor: Int = 0, strokeWidth: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(color)
            if (strokeWidth > 0) setStroke(strokeWidth, strokeColor)
        }

    private fun ripple(content: Drawable, dark: Boolean): Drawable =
        RippleDrawable(ColorStateList.valueOf(if (dark) 0x40FFFFFF else 0x22000000), content, null)

    fun styleButton(b: Button, style: Style) {
        val ctx = b.context
        val r = dp(ctx, 12).toFloat()
        when (style) {
            Style.PRIMARY -> {
                b.background = ripple(rounded(Palette.ACCENT, r), true)
                b.setTextColor(Color.WHITE)
            }
            Style.SECONDARY -> {
                b.background = ripple(rounded(Palette.PANEL, r, Palette.LINE, dp(ctx, 1)), false)
                b.setTextColor(Palette.TEXT)
            }
            Style.DARK -> {
                b.background = ripple(rounded(Color.argb(46, 255, 255, 255), r), true)
                b.setTextColor(Color.WHITE)
            }
            Style.TOOL -> {
                b.background = ripple(rounded(Color.TRANSPARENT, r), true)
                b.setTextColor(Color.argb(220, 255, 255, 255))
            }
            Style.TOOL_ON -> {
                b.background = ripple(rounded(Palette.ACCENT, r), true)
                b.setTextColor(Color.WHITE)
            }
            Style.DANGER -> {
                b.background = ripple(rounded(Palette.PANEL, r, Palette.DANGER, dp(ctx, 1)), false)
                b.setTextColor(Palette.DANGER)
            }
            Style.CHIP -> {
                b.background = ripple(rounded(Palette.BG, dp(ctx, 18).toFloat(), Palette.LINE, dp(ctx, 1)), false)
                b.setTextColor(Palette.TEXT)
            }
            Style.CHIP_ON -> {
                b.background = ripple(rounded(Palette.ACCENT_SOFT, dp(ctx, 18).toFloat(), Palette.ACCENT, dp(ctx, 2)), false)
                b.setTextColor(Palette.ACCENT)
            }
        }
    }

    fun button(ctx: Context, text: String, style: Style = Style.SECONDARY, onClick: () -> Unit): Button {
        val b = Button(ctx)
        b.text = text
        b.isAllCaps = false
        b.textSize = 15f
        b.stateListAnimator = null
        b.minHeight = 0
        b.minimumHeight = 0
        b.minWidth = 0
        b.minimumWidth = 0
        b.setPadding(dp(ctx, 14), dp(ctx, 8), dp(ctx, 14), dp(ctx, 8))
        styleButton(b, style)
        b.setOnClickListener { onClick() }
        return b
    }

    fun text(ctx: Context, s: String, size: Float = 14f, color: Int = Palette.TEXT, bold: Boolean = false): TextView =
        TextView(ctx).apply {
            text = s
            textSize = size
            setTextColor(color)
            if (bold) paint.isFakeBoldText = true
        }

    fun section(ctx: Context, s: String): TextView = text(ctx, s.uppercase(Locale.FRANCE), 12f, Palette.TEXT_SOFT, true).apply {
        letterSpacing = 0.08f
        setPadding(0, dp(ctx, 18), 0, dp(ctx, 8))
    }

    fun tip(ctx: Context, s: String): TextView = text(ctx, s, 13.5f, Palette.TEXT).apply {
        background = rounded(Palette.ACCENT_SOFT, dp(ctx, 12).toFloat())
        setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
        setLineSpacing(0f, 1.15f)
    }

    fun warn(ctx: Context, s: String): TextView = text(ctx, s, 13.5f, Palette.DANGER).apply {
        background = rounded(Palette.DANGER_SOFT, dp(ctx, 12).toFloat())
        setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
        setLineSpacing(0f, 1.15f)
    }

    fun lp(w: Int, h: Int, weight: Float = 0f): LinearLayout.LayoutParams = LinearLayout.LayoutParams(w, h, weight)

    fun row(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    /** Rangée de boutons de même largeur. */
    fun buttonRow(ctx: Context, vararg buttons: Button): LinearLayout {
        val r = row(ctx)
        buttons.forEachIndexed { i, b ->
            val p = lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            if (i > 0) p.leftMargin = dp(ctx, 8)
            b.minHeight = dp(ctx, 44)
            b.minimumHeight = dp(ctx, 44)
            b.maxLines = 2
            b.setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
            r.addView(b, p)
        }
        r.gravity = Gravity.CENTER_VERTICAL
        return r
    }

    fun swatch(ctx: Context, color: Int, selected: Boolean, onClick: () -> Unit): View {
        val v = View(ctx)
        v.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(dp(ctx, if (selected) 3 else 1), if (selected) Palette.ACCENT else Palette.LINE)
        }
        v.setOnClickListener { onClick() }
        return v
    }

    /** Grille de pastilles de couleur. */
    fun swatches(ctx: Context, colors: IntArray, current: Int, onPick: (Int) -> Unit): LinearLayout {
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val perRow = 6
        var r: LinearLayout? = null
        colors.forEachIndexed { i, c ->
            if (i % perRow == 0) {
                val newRow = row(ctx)
                r = newRow
                col.addView(newRow, lp(-1, -2).apply { bottomMargin = dp(ctx, 8) })
            }
            val s = dp(ctx, 34)
            r?.addView(swatch(ctx, c, c == current) { onPick(c) }, lp(s, s).apply { rightMargin = dp(ctx, 8) })
        }
        return col
    }

    fun hideKeyboard(v: View) {
        val imm = v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(v.windowToken, 0)
    }

    fun fmt(v: Float): String =
        if (abs1(v - v.roundToInt()) < 0.05f) v.roundToInt().toString() else String.format(Locale.FRANCE, "%.1f", v)

    private fun abs1(v: Float) = if (v < 0) -v else v

    /** Champ numérique : la valeur est validée avec « OK » du clavier ou en quittant le champ. */
    fun numberField(ctx: Context, label: String, value: Float, unit: String, onCommit: (Float) -> Unit): LinearLayout {
        val r = row(ctx)
        r.setPadding(0, dp(ctx, 4), 0, dp(ctx, 4))
        r.addView(text(ctx, label, 14f), lp(0, -2, 1f))
        val et = EditText(ctx)
        et.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        et.imeOptions = EditorInfo.IME_ACTION_DONE
        et.setSingleLine(true)
        et.setText(fmt(value))
        et.textSize = 15f
        et.setTextColor(Palette.TEXT)
        et.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        et.setSelectAllOnFocus(true)
        et.background = rounded(Palette.BG, dp(ctx, 8).toFloat(), Palette.LINE, dp(ctx, 1))
        et.setPadding(dp(ctx, 10), dp(ctx, 6), dp(ctx, 10), dp(ctx, 6))
        var last = et.text.toString()
        fun commit() {
            val s = et.text.toString()
            if (s == last) return
            val v = s.replace(',', '.').toFloatOrNull() ?: return
            last = s
            onCommit(v)
        }
        et.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                commit()
                hideKeyboard(et)
                et.clearFocus()
                true
            } else false
        }
        et.setOnFocusChangeListener { _, has -> if (!has) commit() }
        r.addView(et, lp(dp(ctx, 96), -2))
        r.addView(text(ctx, unit, 13f, Palette.TEXT_SOFT).apply { setPadding(dp(ctx, 6), 0, 0, 0) }, lp(dp(ctx, 34), -2))
        return r
    }

    /** Boîte de dialogue au thème clair ou sombre. */
    fun dialog(ctx: Context): android.app.AlertDialog.Builder = android.app.AlertDialog.Builder(
        ctx, if (Palette.dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert
    )

    /** Champ de saisie lisible dans les deux thèmes. */
    fun edit(ctx: Context): EditText = EditText(ctx).apply {
        setTextColor(Palette.TEXT)
        setHintTextColor(Palette.TEXT_SOFT)
    }

    fun toast(a: Activity, s: String) {
        android.widget.Toast.makeText(a, s, android.widget.Toast.LENGTH_SHORT).show()
    }
}
