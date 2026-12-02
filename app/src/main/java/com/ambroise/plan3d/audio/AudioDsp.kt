package com.ambroise.plan3d.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Traitement du son, sans Android : réponse impulsionnelle synthétique d'une pièce, convolution,
 * sons de test (claquement, musique) et mesure du temps de réverbération à partir d'un claquement de mains.
 */
object AudioDsp {

    val bands = floatArrayOf(125f, 250f, 500f, 1000f, 2000f, 4000f)

    // ================================================================== FFT

    /** FFT en place (taille puissance de 2) ; inverse = true pour la transformée inverse (non normalisée). */
    fun fft(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val ang = 2.0 * PI / len * (if (inverse) 1.0 else -1.0)
            val wr = cos(ang); val wi = sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) {
                    val a = i + k; val b = a + len / 2
                    val xr = re[b] * cr - im[b] * ci
                    val xi = re[b] * ci + im[b] * cr
                    re[b] = re[a] - xr; im[b] = im[a] - xi
                    re[a] += xr; im[a] += xi
                    val nr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }

    private fun pow2(n: Int): Int { var s = 1; while (s < n) s = s shl 1; return s }

    /** Convolution d'un signal par une ou plusieurs réponses impulsionnelles (le spectre du signal est calculé une fois). */
    fun convolve(x: FloatArray, irs: List<FloatArray>): List<FloatArray> {
        val len = x.size + (irs.maxOfOrNull { it.size } ?: 1) - 1
        val n = pow2(len)
        val xr = DoubleArray(n); val xi = DoubleArray(n)
        for (i in x.indices) xr[i] = x[i].toDouble()
        fft(xr, xi, false)
        return irs.map { h ->
            val hr = DoubleArray(n); val hi = DoubleArray(n)
            for (i in h.indices) hr[i] = h[i].toDouble()
            fft(hr, hi, false)
            for (i in 0 until n) {
                val r = xr[i] * hr[i] - xi[i] * hi[i]
                val im = xr[i] * hi[i] + xi[i] * hr[i]
                hr[i] = r; hi[i] = im
            }
            fft(hr, hi, true)
            FloatArray(x.size + h.size - 1) { (hr[it] / n).toFloat() }
        }
    }

    /** Convolution directe (pour vérifier la FFT sur de petits signaux). */
    fun convolveDirect(x: FloatArray, h: FloatArray): FloatArray {
        val out = FloatArray(x.size + h.size - 1)
        for (i in x.indices) for (k in h.indices) out[i + k] += x[i] * h[k]
        return out
    }

    // ================================================================== filtres

    /** Filtre biquad (RBJ). */
    class Biquad(private val b0: Double, private val b1: Double, private val b2: Double, private val a1: Double, private val a2: Double) {
        private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
        fun step(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }
        fun run(x: FloatArray): FloatArray = FloatArray(x.size) { step(x[it].toDouble()).toFloat() }

        companion object {
            /** Passe-bande d'une octave centré sur [f]. */
            fun bandpass(f: Float, sr: Int, q: Double = 1.414): Biquad {
                val w = 2.0 * PI * f / sr
                val alpha = sin(w) / (2.0 * q)
                val a0 = 1.0 + alpha
                return Biquad(alpha / a0, 0.0, -alpha / a0, -2.0 * cos(w) / a0, (1.0 - alpha) / a0)
            }
            fun lowpass(f: Float, sr: Int, q: Double = 0.707): Biquad {
                val w = 2.0 * PI * f / sr
                val alpha = sin(w) / (2.0 * q)
                val c = cos(w)
                val a0 = 1.0 + alpha
                return Biquad((1 - c) / 2 / a0, (1 - c) / a0, (1 - c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
            }
        }
    }

    // ================================================================== réponse impulsionnelle

    /** Réflexion précoce : retard (s) et gain. */
    class Early(val delay: Float, val gain: Float)

    /**
     * Réponse impulsionnelle synthétique : son direct, premières réflexions, puis queue de bruit filtré
     * qui décroît selon le temps de réverbération de chaque bande. [ratio] = énergie de la queue / énergie du son direct.
     */
    fun impulse(rt: FloatArray, sr: Int, ratio: Float, early: List<Early>, seed: Long, maxLen: Float = 2.2f): FloatArray {
        val tmax = min(maxLen, max(0.25f, rt.maxOrNull() ?: 0.5f) * 1.2f)
        val n = (tmax * sr).toInt()
        val out = FloatArray(n)
        out[0] = 1f
        for (r in early) {
            val i = (r.delay * sr).toInt()
            if (i in 1 until n) out[i] += r.gain
        }
        val rnd = java.util.Random(seed)
        val tail = FloatArray(n)
        val onset = (early.minOfOrNull { it.delay } ?: 0.004f).coerceAtLeast(0.002f)
        val fade = (0.012f * sr).toInt().coerceAtLeast(1)
        for (b in bands.indices) {
            val noise = FloatArray(n) { rnd.nextGaussian().toFloat() }
            val bp = Biquad.bandpass(bands[b], sr)
            val f = bp.run(noise)
            val t60 = max(0.05f, rt[b])
            val k = 6.91f / t60
            val start = (onset * sr).toInt()
            for (i in 0 until n) {
                if (i < start) continue
                val t = i.toFloat() / sr
                val ramp = min(1f, (i - start).toFloat() / fade)
                tail[i] += f[i] * exp(-k * t) * ramp
            }
        }
        // énergie de la queue réglée sur le rapport champ réverbéré / son direct
        var e = 0.0
        for (v in tail) e += v * v
        val g = if (e > 0.0) sqrt(ratio / e).toFloat() else 0f
        for (i in 0 until n) out[i] += tail[i] * g
        return out
    }

    /** Rapport d'énergie réverbérée / directe (théorie de Sabine) à [dist] m, pour une absorption [a] m². */
    fun reverbRatio(a: Float, dist: Float, directivity: Float = 2f): Float =
        (16f * PI.toFloat() * dist * dist / (directivity * max(0.5f, a))).coerceIn(0.3f, 40f)

    // ================================================================== sons de test

    /** Claquement de mains synthétique. */
    fun clap(sr: Int): FloatArray {
        val n = (0.5f * sr).toInt()
        val out = FloatArray(n)
        val rnd = java.util.Random(7)
        val bp = Biquad.bandpass(1600f, sr, 0.9)
        for (burst in 0 until 3) {
            val o = (burst * 0.006f * sr).toInt()
            for (i in 0 until (0.03f * sr).toInt()) {
                if (o + i >= n) break
                out[o + i] += (rnd.nextGaussian() * exp(-i / (0.004 * sr)) * (1.0 - burst * 0.25)).toFloat()
            }
        }
        val f = bp.run(out)
        return normalize(f, 0.8f)
    }

    /** Petite phrase musicale (notes pincées et une basse) pour entendre le grave et l'aigu. */
    fun music(sr: Int): FloatArray {
        val dur = 3.2f
        val n = (dur * sr).toInt()
        val out = FloatArray(n)
        val notes = listOf(0f to 261.6f, 0.35f to 329.6f, 0.7f to 392f, 1.05f to 523.3f, 1.6f to 392f, 1.95f to 440f, 2.3f to 349.2f)
        val bass = listOf(0f to 65.4f, 1.6f to 87.3f)
        fun pluck(t0: Float, f: Float, amp: Float, decay: Float, harmonics: Int) {
            val s = (t0 * sr).toInt()
            val len = min(n - s, (decay * 5f * sr).toInt())
            for (i in 0 until len) {
                val t = i.toFloat() / sr
                var v = 0.0
                for (h in 1..harmonics) v += sin(2.0 * PI * f * h * t) / (h * h)
                out[s + i] += (amp * v * exp(-t / decay) * min(1f, i / (0.003f * sr))).toFloat()
            }
        }
        for ((t, f) in notes) pluck(t, f, 0.5f, 0.35f, 6)
        for ((t, f) in bass) pluck(t, f, 0.7f, 0.6f, 3)
        return normalize(out, 0.8f)
    }

    /** Nappe musicale douce qui boucle sans coupure (accords la mineur, fa, do, sol), en stéréo. */
    fun ambient(sr: Int, chordSeconds: Float = 4f): Pair<FloatArray, FloatArray> {
        val chords = listOf(floatArrayOf(110f, 130.81f, 164.81f, 220f, 329.63f), floatArrayOf(87.31f, 130.81f, 174.61f, 220f, 349.23f),
            floatArrayOf(130.81f, 164.81f, 196f, 261.63f, 392f), floatArrayOf(98f, 146.83f, 196f, 246.94f, 293.66f))
        val T = (chordSeconds * sr).toInt()
        val n = T * chords.size
        val l = FloatArray(n); val r = FloatArray(n)
        for (layer in 0..1) {
            val off = layer * T / 2
            for ((ci, ch) in chords.withIndex()) {
                val start = ci * T + off
                for (k in 0 until T) {
                    val idx = (start + k) % n
                    val env = sin(PI * k / T).let { it * it }.toFloat()
                    val tt = (start + k).toDouble() / sr
                    var vl = 0.0; var vr = 0.0
                    for ((j, f) in ch.withIndex()) {
                        val a = if (j == 0) 0.32 else 0.18 / (1 + j * 0.25)
                        vl += a * sin(2.0 * PI * f * tt + j)
                        vr += a * sin(2.0 * PI * f * 1.003 * tt + j * 1.7)
                    }
                    l[idx] += (vl * env * 0.5).toFloat()
                    r[idx] += (vr * env * 0.5).toFloat()
                }
            }
        }
        var m = 0f
        for (i in 0 until n) m = max(m, max(abs(l[i]), abs(r[i])))
        val g = if (m > 0f) 0.55f / m else 1f
        for (i in 0 until n) { l[i] *= g; r[i] *= g }
        return l to r
    }

    fun normalize(x: FloatArray, peak: Float): FloatArray {
        var m = 0f
        for (v in x) m = max(m, abs(v))
        if (m < 1e-9f) return x
        val g = peak / m
        return FloatArray(x.size) { x[it] * g }
    }

    /** Signal sec passé dans la pièce, en stéréo (queues de réverbération décorrélées). */
    fun render(dry: FloatArray, sr: Int, rt: FloatArray, ratio: Float, early: List<Early>): Pair<FloatArray, FloatArray> {
        val l = impulse(rt, sr, ratio, early, 11L)
        val r = impulse(rt, sr, ratio, early.map { Early(it.delay * 1.03f, it.gain) }, 29L)
        val (a, b) = convolve(dry, listOf(l, r)).let { it[0] to it[1] }
        var m = 0f
        for (v in a) m = max(m, abs(v))
        for (v in b) m = max(m, abs(v))
        val g = if (m > 1e-9f) 0.85f / m else 1f
        return FloatArray(a.size) { a[it] * g } to FloatArray(b.size) { b[it] * g }
    }

    // ================================================================== mesure

    class Measure(val rt: FloatArray, val broadband: Float, val range: Float, val ok: Boolean, val message: String)

    /** Courbe de décroissance de Schroeder (dB) d'une énergie, en soustrayant le bruit de fond. */
    fun schroeder(energy: DoubleArray, noise: Double, end: Int): DoubleArray {
        val out = DoubleArray(end)
        var acc = 0.0
        for (i in end - 1 downTo 0) { acc += max(0.0, energy[i] - noise); out[i] = acc }
        val e0 = max(out[0], 1e-20)
        for (i in 0 until end) out[i] = 10.0 * log10(max(out[i], 1e-20) / e0)
        return out
    }

    /** Temps de réverbération (s) d'un signal enregistré qui commence par un claquement ; NaN si la mesure échoue. */
    fun t60(x: FloatArray, sr: Int, band: Float?): Pair<Float, Float> {
        var y = x
        if (band != null) {
            y = Biquad.bandpass(band, sr).run(y)
            y = Biquad.bandpass(band, sr).run(y)
        }
        var peak = 0; var pm = 0f
        for (i in y.indices) if (abs(y[i]) > pm) { pm = abs(y[i]); peak = i }
        val block = max(1, sr / 100)
        val nb = (y.size - peak) / block
        if (nb < 20) return Float.NaN to 0f
        val env = DoubleArray(nb)
        for (b in 0 until nb) {
            var s = 0.0
            for (i in 0 until block) { val v = y[peak + b * block + i].toDouble(); s += v * v }
            env[b] = s / block
        }
        val tailN = max(5, nb / 5)
        val noise = env.takeLast(tailN).average()
        val envDb = env.map { 10.0 * log10(max(it, 1e-20)) }
        val noiseDb = 10.0 * log10(max(noise, 1e-20))
        val range = (envDb.take(3).maxOrNull() ?: noiseDb) - noiseDb
        var end = nb - tailN
        for (b in 2 until nb - tailN) if (envDb[b] < noiseDb + 4.0) { end = b; break }
        if (end < 8) return Float.NaN to range.toFloat()
        val edc = schroeder(env, noise, end)
        fun fitBetween(a: Double, b: Double): Float {
            val pts = (0 until end).filter { edc[it] <= a && edc[it] >= b }
            if (pts.size < 4) return Float.NaN
            val mx = pts.map { it.toDouble() }.average(); val my = pts.map { edc[it] }.average()
            var num = 0.0; var den = 0.0
            for (i in pts) { num += (i - mx) * (edc[i] - my); den += (i - mx) * (i - mx) }
            if (den <= 0.0 || num >= 0.0) return Float.NaN
            val slope = num / den / (block.toDouble() / sr)
            return (-60.0 / slope).toFloat()
        }
        val t20 = if (range > 32.0) fitBetween(-5.0, -25.0) else Float.NaN
        val t = if (!t20.isNaN()) t20 else fitBetween(-5.0, -15.0)
        return t to range.toFloat()
    }

    /** Mesure complète : bandes 500, 1000, 2000 Hz et large bande. */
    fun measure(x: FloatArray, sr: Int): Measure {
        var pm = 0f
        for (v in x) pm = max(pm, abs(v))
        if (pm < 0.02f) return Measure(FloatArray(3), Float.NaN, 0f, false, "Claquement trop faible : rapproche-toi ou claque plus fort.")
        if (pm > 0.999f) return Measure(FloatArray(3), Float.NaN, 0f, false, "Son saturé : éloigne un peu la tablette ou claque moins fort.")
        val rt = FloatArray(3)
        var minRange = 99f
        for ((i, b) in listOf(500f, 1000f, 2000f).withIndex()) {
            val (t, r) = t60(x, sr, b)
            rt[i] = if (t.isNaN()) 0f else t.coerceIn(0.05f, 5f)
            minRange = min(minRange, r)
        }
        val (bb, rr) = t60(x, sr, null)
        val ok = rt.count { it > 0f } >= 2
        val msg = when {
            !ok -> "Mesure impossible : trop de bruit de fond. Fais le silence et recommence."
            minRange < 30f -> "Mesure approximative (bruit de fond) : recommence dans le silence pour plus de précision."
            else -> "Mesure réussie."
        }
        return Measure(rt, if (bb.isNaN()) 0f else bb, min(minRange, rr), ok, msg)
    }

    /** Décroissance synthétique d'un claquement dans une pièce (pour vérifier la mesure). */
    fun syntheticRecording(t60: Float, sr: Int, noise: Float = 0.0005f, seconds: Float = 3f): FloatArray {
        val rt = FloatArray(6) { t60 }
        val ir = impulse(rt, sr, 6f, emptyList(), 3L, seconds)
        val rnd = java.util.Random(5)
        val n = (seconds * sr).toInt()
        val pre = (0.3f * sr).toInt()
        val out = FloatArray(n)
        for (i in 0 until n) out[i] = (rnd.nextGaussian() * noise).toFloat()
        for (i in ir.indices) if (pre + i < n) out[pre + i] += ir[i] * 0.5f
        return out
    }

    /** Temps (s) pour que l'énergie d'une réponse baisse de 60 dB, estimé sur la queue (pour les tests). */
    fun decayTime(ir: FloatArray, sr: Int): Float = t60(ir, sr, 1000f).first

    fun ln10(): Double = ln(10.0)
}
