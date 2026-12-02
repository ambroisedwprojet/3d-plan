package com.ambroise.plan3d.audio

import com.ambroise.plan3d.model.AcResult
import com.ambroise.plan3d.model.AcRoom
import com.ambroise.plan3d.model.Acoustics
import com.ambroise.plan3d.model.Furniture
import com.ambroise.plan3d.model.Vec2
import kotlin.math.max
import kotlin.math.sqrt

/** Passe un son « sec » dans une pièce analysée : premières réflexions et réverbération. */
object RoomSound {

    /** Source (télé, enceintes) et auditeur (place principale) de la pièce. */
    fun positions(r: AcRoom, furniture: List<Furniture>, res: AcResult): Pair<Vec2, Vec2> {
        val inRoom = Acoustics.furnitureIn(r, furniture)
        val src = Acoustics.mainSources(r, inRoom).first.let { s -> if (s.isEmpty()) null else Vec2(s.map { it.x }.average().toFloat(), s.map { it.y }.average().toFloat()) }
        val rcv = res.seat ?: r.centroid
        val s = src ?: r.world(r.dimL * 0.15f, r.dimW * 0.5f).let { if (r.inside(it)) it else r.centroid }
        return if (s.dist(rcv) < 0.8f) s to (rcv + (rcv - s).normalized() * 1.5f).let { if (r.inside(it)) it else r.centroid } else s to rcv
    }

    /** Réflexions sur les six parois (sources images d'une pièce rectangulaire équivalente). */
    fun early(r: AcRoom, src: Vec2, rcv: Vec2, alpha: Float, sz: Float = 1.0f, rz: Float = 1.15f): List<AudioDsp.Early> {
        val s = r.local(src); val q = r.local(rcv)
        val L = r.dimL; val W = r.dimW; val H = r.height
        fun d(x: Float, y: Float, z: Float) = sqrt((x - q.x) * (x - q.x) + (y - q.y) * (y - q.y) + (z - rz) * (z - rz))
        val d0 = max(0.3f, d(s.x, s.y, sz))
        val imgs = listOf(
            Triple(-s.x, s.y, sz), Triple(2 * L - s.x, s.y, sz), Triple(s.x, -s.y, sz), Triple(s.x, 2 * W - s.y, sz),
            Triple(s.x, s.y, -sz), Triple(s.x, s.y, 2 * H - sz),
            // deux réflexions (sol puis plafond, murs opposés)
            Triple(s.x, s.y, 2 * H + sz), Triple(-s.x, -s.y, sz), Triple(2 * L - s.x, 2 * W - s.y, sz)
        )
        val refl = sqrt(max(0f, 1f - alpha))
        return imgs.mapIndexed { i, (x, y, z) ->
            val di = d(x, y, z)
            val order = if (i >= 6) 2 else 1
            AudioDsp.Early((di - d0) / 343f, d0 / di * (if (order == 2) refl * refl else refl))
        }.filter { it.delay > 0.0005f }
    }

    /** Rendu stéréo d'un son sec dans la pièce. */
    fun render(dry: FloatArray, sr: Int, r: AcRoom, res: AcResult, furniture: List<Furniture>): Pair<FloatArray, FloatArray> {
        val (src, rcv) = positions(r, furniture, res)
        val aMid = (res.absorption[2] + res.absorption[3]) / 2f
        val surfaces = r.area * 2f + r.perimeter * r.height
        val alpha = (aMid / max(1f, surfaces)).coerceIn(0.02f, 0.9f)
        val dist = max(0.8f, src.dist(rcv))
        val ratio = AudioDsp.reverbRatio(aMid, dist)
        return AudioDsp.render(dry, sr, res.rt, ratio, early(r, src, rcv, alpha))
    }
}
