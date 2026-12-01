package com.ambroise.plan3d.ui

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.ambroise.plan3d.gl.TextureLib

/** Fenêtre de choix d'une matière : intégrées, photos déjà importées, nouvelle photo ou aucune. */
object MaterialPicker {

    fun show(a: Activity, title: String, use: Int, current: String?, onPick: (String?) -> Unit, onPhoto: () -> Unit) {
        fun dp(v: Int) = Ui.dp(a, v)
        val main = Handler(Looper.getMainLooper())
        val scroll = ScrollView(a)
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8)) }
        scroll.addView(col)
        var dialog: AlertDialog? = null

        val photos = (TextureLib.photoDir(a).listFiles() ?: emptyArray())
            .filter { it.name.startsWith("tex_") }.sortedByDescending { it.lastModified() }.take(12).map { "f:" + it.name }
        val entries = ArrayList<Pair<String?, String>>()
        entries.add(null to "Aucune")
        for (b in TextureLib.forUse(use)) entries.add(b.key to b.label)
        for (p in photos) entries.add(p to "Ma photo")

        val perRow = 4
        val size = dp(66)
        var row: LinearLayout? = null
        entries.forEachIndexed { i, (key, label) ->
            if (i % perRow == 0) {
                row = Ui.row(a).apply { gravity = Gravity.TOP }
                col.addView(row, Ui.lp(-1, -2).apply { bottomMargin = dp(10) })
            }
            val cell = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(3), dp(3), dp(3), dp(3))
                background = Ui.rounded(if (key == current) Palette.ACCENT_SOFT else Color.TRANSPARENT, dp(10).toFloat(),
                    if (key == current) Palette.ACCENT else Color.TRANSPARENT, dp(2))
            }
            val img = ImageView(a).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = Ui.rounded(Palette.BG, dp(8).toFloat(), Palette.LINE, dp(1))
                clipToOutline = true
            }
            val frame = FrameLayout(a)
            frame.addView(img, FrameLayout.LayoutParams(size, size))
            if (key == null) frame.addView(Ui.text(a, "∅", 26f, Palette.TEXT_SOFT).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(size, size))
            cell.addView(frame, Ui.lp(size, size))
            cell.addView(Ui.text(a, label, 11.5f, Palette.TEXT).apply { gravity = Gravity.CENTER; maxLines = 2 }, Ui.lp(size + dp(8), -2))
            cell.setOnClickListener {
                dialog?.dismiss()
                onPick(key)
            }
            if (key != null) Thread {
                val b = TextureLib.thumb(a, key, size)
                main.post { if (b != null) img.setImageBitmap(b) }
            }.start()
            row?.addView(cell, Ui.lp(0, -2, 1f))
        }
        val rest = entries.size % perRow
        if (rest != 0) repeat(perRow - rest) { row?.addView(android.view.View(a), Ui.lp(0, 1, 1f)) }

        dialog = Ui.dialog(a)
            .setTitle(title)
            .setView(scroll)
            .setPositiveButton("📷  Depuis une photo") { _, _ -> onPhoto() }
            .setNegativeButton("Fermer", null)
            .show()
    }
}
