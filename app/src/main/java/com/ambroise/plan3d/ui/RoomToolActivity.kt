package com.ambroise.plan3d.ui

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.ambroise.plan3d.gl.MeshBatch
import com.ambroise.plan3d.gl.ScenePreviewView
import com.ambroise.plan3d.model.Acoustics
import com.ambroise.plan3d.model.Bounds
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.Project
import com.ambroise.plan3d.model.ProjectStore
import com.ambroise.plan3d.model.RoomDetector
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max

/** Écran d'outil pour une pièce : panneau de réglages à gauche, aperçu 3D à droite. */
abstract class RoomToolActivity : Activity() {

    companion object {
        const val EXTRA_PROJECT = "project"
        const val EXTRA_ROOM = "room"
    }

    protected lateinit var store: ProjectStore
    protected lateinit var project: Project
    protected var li = 0
    protected var roomKey = ""
    protected var roomName = "Pièce"
    protected lateinit var panel: LinearLayout
    protected lateinit var preview: ScenePreviewView
    protected lateinit var summary: TextView
    protected lateinit var status: TextView
    protected lateinit var ctrl: LinearLayout
    protected lateinit var legend: LinearLayout
    protected val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile protected var closed = false

    protected fun dp(v: Int) = Ui.dp(this, v)
    protected fun face(): RoomDetector.Face? = project.roomsOf(li).firstOrNull { it.key == roomKey }

    protected abstract val titleText: String
    protected abstract val applyText: String
    protected abstract fun onReady()
    protected abstract fun apply()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ProjectStore(this)
        val p = store.load(intent.getStringExtra(EXTRA_PROJECT) ?: "")
        if (p == null) { finish(); return }
        project = p
        li = project.activeLevel
        roomKey = intent.getStringExtra(EXTRA_ROOM) ?: ""
        val f = face()
        if (f == null) { Ui.toast(this, "Pièce introuvable"); finish(); return }
        roomName = project.roomName(f)
        buildUi()
        onReady()
        frame()
    }

    override fun onResume() { super.onResume(); if (::preview.isInitialized) preview.onResume() }
    override fun onPause() { if (::preview.isInitialized) preview.onPause(); super.onPause() }

    override fun onDestroy() {
        closed = true
        worker.shutdownNow()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { setResult(RESULT_CANCELED); finish() }

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Palette.BG) }
        val bar = Ui.row(this).apply { setBackgroundColor(Palette.BAR); setPadding(dp(8), 0, dp(10), 0) }
        bar.addView(Ui.button(this, "‹  Annuler", Ui.Style.DARK) { setResult(RESULT_CANCELED); finish() }, Ui.lp(-2, dp(44)).apply { leftMargin = dp(6) })
        bar.addView(Ui.text(this, "$titleText · $roomName", 18f, Color.WHITE, true).apply { setPadding(dp(14), 0, dp(8), 0); setSingleLine(true) }, Ui.lp(0, -2, 1f))
        bar.addView(Ui.button(this, applyText, Ui.Style.PRIMARY) { apply() }, Ui.lp(-2, dp(44)))
        root.addView(bar, Ui.lp(-1, dp(60)))

        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val scroll = ScrollView(this).apply { setBackgroundColor(Palette.PANEL) }
        panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(10), dp(18), dp(30)) }
        scroll.addView(panel)
        body.addView(scroll, Ui.lp(dp(470), -1))

        val stage = FrameLayout(this)
        preview = ScenePreviewView(this)
        stage.addView(preview, FrameLayout.LayoutParams(-1, -1))
        ctrl = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = Ui.rounded(Palette.withAlpha(Palette.PANEL, 225), dp(14).toFloat())
        }
        stage.addView(ctrl, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(dp(12), dp(12), dp(12), dp(12)) })
        summary = Ui.text(this, "", 13.5f, Color.WHITE).apply {
            background = Ui.rounded(Color.argb(175, 20, 28, 30), dp(12).toFloat())
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        stage.addView(summary, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(12), dp(12), dp(12), dp(12)) })
        legend = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            background = Ui.rounded(Color.argb(175, 20, 28, 30), dp(12).toFloat())
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        stage.addView(legend, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(dp(12), dp(12), dp(12), dp(12)) })
        status = Ui.text(this, "", 14f, Color.WHITE).apply {
            background = Ui.rounded(Color.argb(200, 31, 111, 120), dp(12).toFloat())
            setPadding(dp(14), dp(9), dp(14), dp(9))
            visibility = View.GONE
        }
        stage.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(12), dp(12), dp(12), dp(12)) })
        body.addView(stage, Ui.lp(0, -1, 1f))
        root.addView(body, Ui.lp(-1, 0, 1f))
        setContentView(root)
    }

    protected fun ctrlButton(label: String, on: Boolean = false, onClick: () -> Unit): Button =
        Ui.button(this, label, if (on) Ui.Style.CHIP_ON else Ui.Style.CHIP, onClick).apply {
            textSize = 13.5f
            ctrl.addView(this, Ui.lp(-1, dp(40)).apply { bottomMargin = dp(6) })
        }

    protected fun setStatus(s: String?) {
        status.text = s ?: ""
        status.visibility = if (s == null) View.GONE else View.VISIBLE
    }

    protected fun frame() {
        val f = face() ?: return
        val b = Bounds.of(f.points) ?: return
        val c = Geo.centroid(f.points)
        preview.cam.mode = com.ambroise.plan3d.gl.Camera3D.Mode.ORBIT
        preview.cam.fovOverride = 0f
        preview.cam.tx = c.x
        preview.cam.tz = c.y
        preview.cam.ty = project.level(li).elevation + 0.4f
        preview.cam.pitch = 55f
        preview.cam.dist = (max(b.width, b.height) * 1.6f).coerceIn(4f, 30f)
        preview.requestRender()
    }

    protected fun add(v: View, top: Int = 8) {
        panel.addView(v, Ui.lp(-1, -2).apply { topMargin = dp(top) })
    }

    protected fun section(s: String) = add(Ui.section(this, s), 18)

    protected fun text(s: String, size: Float = 14f, color: Int = Palette.TEXT, bold: Boolean = false, top: Int = 6) = add(Ui.text(this, s, size, color, bold), top)

    /** Rangées de pastilles à choix unique. */
    protected fun chips(options: List<Pair<String, String>>, selected: String, perRow: Int = 3, onPick: (String) -> Unit) {
        options.chunked(perRow).forEach { row ->
            val buttons = row.map { (id, label) ->
                Ui.button(this, label, if (id == selected) Ui.Style.CHIP_ON else Ui.Style.CHIP) { onPick(id) }.apply { textSize = 12.5f }
            }.toMutableList()
            while (buttons.size < perRow) buttons.add(Ui.button(this, "", Ui.Style.CHIP) {}.apply { visibility = View.INVISIBLE })
            panel.addView(Ui.buttonRow(this, *buttons.toTypedArray()), Ui.lp(-1, -2).apply { topMargin = dp(6) })
        }
    }

    protected fun buttons(vararg b: Button) {
        panel.addView(Ui.buttonRow(this, *b), Ui.lp(-1, -2).apply { topMargin = dp(8) })
    }

    /** Carte encadrée (pour une proposition, un équipement…). */
    protected fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.rounded(Palette.BG, dp(12).toFloat(), Palette.LINE, dp(1))
        setPadding(dp(12), dp(10), dp(12), dp(10))
    }

    /** Calcul en arrière-plan ; le résultat revient sur le fil principal. */
    protected fun <T> background(task: () -> T, done: (T) -> Unit) {
        worker.execute {
            var res: T? = null
            var err: Throwable? = null
            try { res = task() } catch (e: Throwable) { err = e }
            main.post {
                if (closed) return@post
                if (err != null) { setStatus(null); Ui.toast(this, "Calcul impossible : ${err?.message ?: err?.javaClass?.simpleName}") }
                else @Suppress("UNCHECKED_CAST") done(res as T)
            }
        }
    }

    /** Cases colorées au sol (carte des basses). */
    protected fun gridMeshes(g: Acoustics.BassGrid, y: Float): List<MeshBatch> {
        val bins = LinkedHashMap<Int, ArrayList<Float>>()
        for (j in 0 until g.ny) for (i in 0 until g.nx) {
            val k = j * g.nx + i
            if (g.skip[k]) continue
            val col = Acoustics.bassColor(g.values[k])
            val d = bins.getOrPut(col) { ArrayList() }
            val x0 = g.x0 + i * g.step; val z0 = g.y0 + j * g.step
            val x1 = x0 + g.step; val z1 = z0 + g.step
            for ((x, z) in listOf(x0 to z0, x1 to z0, x1 to z1, x0 to z0, x1 to z1, x0 to z1)) {
                d.add(x); d.add(y); d.add(z); d.add(0f); d.add(1f); d.add(0f)
            }
        }
        return bins.map { (c, d) -> MeshBatch(c, d.toFloatArray(), null, 1f, 0.6f) }
    }

    protected fun showBassLegend(show: Boolean) {
        legend.removeAllViews()
        legend.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return
        legend.addView(Ui.text(this, "Basses : ", 12f, Color.WHITE, true))
        for ((v, lab) in Acoustics.bassLegend) legend.addView(Ui.text(this, lab, 11f, Color.WHITE).apply {
            background = Ui.rounded(Acoustics.bassColor(v), dp(4).toFloat())
            setPadding(dp(5), dp(3), dp(5), dp(3))
        }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(4) })
    }

    protected fun f1(v: Float) = String.format(Locale.FRANCE, "%.1f", v)
    protected fun f2(v: Float) = String.format(Locale.FRANCE, "%.2f", v)
}

/** Barres du temps de réverbération par bande, avec la plage idéale. */
class RtChartView(ctx: Context) : View(ctx) {
    var rt: FloatArray = FloatArray(6)
    var after: FloatArray? = null
    var lo = 0.4f
    var hi = 0.6f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = ctx.resources.displayMetrics.density

    fun set(rt: FloatArray, after: FloatArray?, lo: Float, hi: Float) {
        this.rt = rt; this.after = after; this.lo = lo; this.hi = hi
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val top = 16f * d; val bottom = h - 18f * d; val leftPad = 4f * d
        val maxV = max(1.0f, max(rt.maxOrNull() ?: 0f, after?.maxOrNull() ?: 0f) * 1.15f)
        fun y(v: Float) = bottom - (bottom - top) * (v / maxV)
        p.style = Paint.Style.FILL
        p.color = Palette.ACCENT_SOFT
        c.drawRect(leftPad, y(hi), w, y(lo), p)
        p.textSize = 10f * d
        p.color = Palette.TEXT_SOFT
        c.drawText(String.format(Locale.FRANCE, "idéal %.1f–%.1f s", lo, hi), leftPad + 2f * d, y(hi) - 3f * d, p)
        val n = rt.size
        val slot = (w - leftPad) / n
        for (i in 0 until n) {
            val x0 = leftPad + i * slot + slot * 0.18f
            val bw = slot * (if (after != null) 0.3f else 0.64f)
            val v = rt[i]
            p.color = if (v > hi * 1.1f) Palette.DANGER else if (v < lo * 0.85f) 0xFF9AA5B1.toInt() else Palette.ACCENT
            c.drawRoundRect(RectF(x0, y(v), x0 + bw, bottom), 3f * d, 3f * d, p)
            after?.let { a ->
                p.color = 0xFF3FAE6A.toInt()
                c.drawRoundRect(RectF(x0 + bw + 2f * d, y(a[i]), x0 + 2 * bw + 2f * d, bottom), 3f * d, 3f * d, p)
            }
            p.color = Palette.TEXT_SOFT
            p.textSize = 10f * d
            val lab = Acoustics.bandLabels[i]
            c.drawText(lab, x0 + (slot * 0.64f - p.measureText(lab)) / 2f, h - 4f * d, p)
            p.color = Palette.TEXT
            val vt = String.format(Locale.FRANCE, "%.2f", v)
            c.drawText(vt, x0, y(v) - 3f * d, p)
        }
    }
}
