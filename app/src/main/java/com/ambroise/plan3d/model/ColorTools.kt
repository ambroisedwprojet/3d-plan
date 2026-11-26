package com.ambroise.plan3d.model

import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Outils couleur purs (sans Android) : palette, noms en français, styles, peinture. */
object ColorTools {

    fun rgb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    fun r(c: Int) = (c shr 16) and 0xFF
    fun g(c: Int) = (c shr 8) and 0xFF
    fun b(c: Int) = c and 0xFF

    fun hex(c: Int): String = String.format(Locale.ROOT, "#%02X%02X%02X", r(c), g(c), b(c))

    /** [teinte 0..360, saturation (au sens TSV, fiable près du blanc) 0..1, luminosité 0..1] */
    fun hsl(c: Int): FloatArray {
        val rf = r(c) / 255f
        val gf = g(c) / 255f
        val bf = b(c) / 255f
        val mx = max(rf, max(gf, bf))
        val mn = min(rf, min(gf, bf))
        val l = (mx + mn) / 2f
        if (mx - mn < 1e-5f) return floatArrayOf(0f, 0f, l)
        val d = mx - mn
        val s = d / mx
        var h = when (mx) {
            rf -> (gf - bf) / d + (if (gf < bf) 6f else 0f)
            gf -> (bf - rf) / d + 2f
            else -> (rf - gf) / d + 4f
        }
        h *= 60f
        return floatArrayOf(h, s, l)
    }

    fun dist(a: Int, b: Int): Float {
        // distance perceptuelle simple (« redmean »)
        val rm = (r(a) + r(b)) / 2f
        val dr = (r(a) - r(b)).toFloat()
        val dg = (g(a) - g(b)).toFloat()
        val db = (b(a) - b(b)).toFloat()
        return sqrt((2f + rm / 256f) * dr * dr + 4f * dg * dg + (2f + (255f - rm) / 256f) * db * db)
    }

    fun mix(a: Int, b: Int, t: Float): Int = rgb(
        (r(a) * (1 - t) + r(b) * t).toInt(), (g(a) * (1 - t) + g(b) * t).toInt(), (b(a) * (1 - t) + b(b) * t).toInt()
    )

    /** Couleurs dominantes (k-means). Renvoie les couleurs et leur part, de la plus présente à la moins présente. */
    fun palette(pixels: IntArray, k: Int = 6, iterations: Int = 12): Pair<IntArray, FloatArray> {
        if (pixels.isEmpty()) return Pair(IntArray(0), FloatArray(0))
        val kk = min(k, pixels.size)
        // initialisation déterministe « la plus éloignée »
        val centers = ArrayList<Int>()
        centers.add(pixels[pixels.size / 2])
        while (centers.size < kk) {
            var best = pixels[0]
            var bd = -1f
            var i = 0
            while (i < pixels.size) {
                val p = pixels[i]
                var d = Float.MAX_VALUE
                for (c in centers) d = min(d, dist(p, c))
                if (d > bd) { bd = d; best = p }
                i += 3
            }
            centers.add(best)
        }
        val cr = FloatArray(kk) { r(centers[it]).toFloat() }
        val cg = FloatArray(kk) { g(centers[it]).toFloat() }
        val cb = FloatArray(kk) { b(centers[it]).toFloat() }
        val assign = IntArray(pixels.size)
        repeat(iterations) {
            val sr = DoubleArray(kk)
            val sg = DoubleArray(kk)
            val sb = DoubleArray(kk)
            val n = IntArray(kk)
            for (i in pixels.indices) {
                val p = pixels[i]
                val pr = r(p).toFloat()
                val pg = g(p).toFloat()
                val pb = b(p).toFloat()
                var bi = 0
                var bd = Float.MAX_VALUE
                for (j in 0 until kk) {
                    val d = (pr - cr[j]) * (pr - cr[j]) + (pg - cg[j]) * (pg - cg[j]) * 1.3f + (pb - cb[j]) * (pb - cb[j])
                    if (d < bd) { bd = d; bi = j }
                }
                assign[i] = bi
                sr[bi] += pr.toDouble(); sg[bi] += pg.toDouble(); sb[bi] += pb.toDouble(); n[bi]++
            }
            for (j in 0 until kk) if (n[j] > 0) {
                cr[j] = (sr[j] / n[j]).toFloat(); cg[j] = (sg[j] / n[j]).toFloat(); cb[j] = (sb[j] / n[j]).toFloat()
            }
        }
        val counts = IntArray(kk)
        for (a in assign) counts[a]++
        // fusion des couleurs presque identiques
        val cols = ArrayList<Int>()
        val ws = ArrayList<Float>()
        val order = (0 until kk).sortedByDescending { counts[it] }
        for (j in order) {
            if (counts[j] == 0) continue
            val c = rgb(cr[j].toInt(), cg[j].toInt(), cb[j].toInt())
            val w = counts[j].toFloat() / pixels.size
            val near = cols.indexOfFirst { dist(it, c) < 40f }
            if (near >= 0) ws[near] += w else { cols.add(c); ws.add(w) }
        }
        return Pair(cols.toIntArray(), ws.toFloatArray())
    }

    /** Nom de couleur en français (pour les listes d'achats et la peinture). */
    fun name(c: Int): String {
        val (h, s, l) = hsl(c).let { Triple(it[0], it[1], it[2]) }
        if (l > 0.93f) return "blanc"
        if (l < 0.1f) return "noir"
        if (s < 0.1f) return when {
            l > 0.84f -> if (warm(h)) "blanc cassé" else "gris perle"
            l > 0.65f -> "gris clair"
            l > 0.4f -> "gris"
            l > 0.2f -> "gris anthracite"
            else -> "noir"
        }
        if (s < 0.3f && (h < 20f || h > 330f)) return if (l > 0.7f) "rose poudré" else "vieux rose"
        if (s < 0.28f && warm(h)) return when {
            l > 0.82f -> "crème"
            l > 0.68f -> "beige"
            l > 0.55f -> "sable"
            l > 0.4f -> "taupe"
            else -> "brun"
        }
        if (s < 0.25f) return when {
            h in 70f..170f -> if (l > 0.6f) "vert sauge" else "vert de gris"
            h in 170f..260f -> when { l > 0.7f -> "gris bleuté clair"; l > 0.45f -> "gris bleuté"; else -> "ardoise" }
            l > 0.7f -> "gris lilas"
            else -> "gris"
        }
        return when {
            h < 12f || h >= 345f -> when { l < 0.3f -> "bordeaux"; l > 0.75f -> "rose poudré"; else -> "rouge" }
            h < 28f -> when { l < 0.35f -> "brun rouille"; l > 0.72f -> "pêche"; s < 0.72f -> "terracotta"; else -> "orange brûlé" }
            h < 42f -> when { l < 0.3f -> "chocolat"; l < 0.45f -> "noyer"; l > 0.75f -> "lin"; s < 0.5f -> "bois clair"; else -> "caramel" }
            h < 55f -> when { l < 0.4f -> "bronze"; s > 0.55f -> "ocre"; else -> "chêne doré" }
            h < 68f -> when { l > 0.7f -> "jaune pâle"; s > 0.6f -> "jaune moutarde"; else -> "kaki" }
            h < 95f -> when { l < 0.35f -> "vert olive foncé"; else -> "vert olive" }
            h < 150f -> when { l < 0.28f -> "vert forêt"; s < 0.4f && l > 0.5f -> "vert sauge"; l > 0.72f -> "vert d'eau"; else -> "vert" }
            h < 175f -> when { l < 0.35f -> "vert émeraude"; else -> "vert menthe" }
            h < 195f -> when { l < 0.35f -> "bleu canard"; else -> "turquoise" }
            h < 215f -> when { l > 0.72f -> "bleu ciel"; l < 0.3f -> "bleu pétrole"; else -> "bleu" }
            h < 245f -> when { l < 0.28f -> "bleu nuit"; l > 0.72f -> "bleu lavande"; else -> "bleu roi" }
            h < 275f -> when { l > 0.7f -> "lavande"; else -> "indigo" }
            h < 310f -> when { l < 0.35f -> "prune"; l > 0.7f -> "mauve"; else -> "violet" }
            else -> when { l > 0.75f -> "rose pâle"; l < 0.35f -> "framboise"; else -> "rose" }
        }
    }

    private fun warm(h: Float) = h < 70f || h > 330f

    // ------------------------------------------------------------------ styles

    class StyleScore(val id: String, val label: String, val score: Float)

    /** Devine le style d'ambiance à partir de la palette (et des mots-clés reconnus dans les images). */
    fun styles(colors: IntArray, weights: FloatArray, tags: Collection<String>): List<StyleScore> {
        var white = 0f; var dark = 0f; var darkNeutral = 0f; var grey = 0f; var wood = 0f; var beige = 0f; var terra = 0f
        var green = 0f; var blue = 0f; var gold = 0f; var jewel = 0f; var sat = 0f; var light = 0f; var warmth = 0f
        var total = 0f
        for (i in colors.indices) {
            val w = weights.getOrElse(i) { 0f }
            val hs = hsl(colors[i])
            val h = hs[0]; val s = hs[1]; val l = hs[2]
            total += w
            sat += s * w
            light += l * w
            if (s > 0.15f && warm(h)) warmth += w
            if (l > 0.82f && s < 0.18f) white += w
            if (l < 0.28f) dark += w
            if (l < 0.3f && s < 0.25f) darkNeutral += w
            if (s < 0.12f && l in 0.25f..0.7f) grey += w
            if (h in 18f..48f && s in 0.18f..0.65f && l in 0.25f..0.72f) wood += w
            if (warm(h) && s < 0.3f && l in 0.6f..0.88f) beige += w
            if (h in 8f..30f && s > 0.4f && l in 0.3f..0.62f) terra += w
            if (h in 70f..170f && s > 0.15f) green += w
            if (h in 185f..250f && s > 0.25f) blue += w
            if (h in 38f..56f && s > 0.5f && l in 0.4f..0.72f) gold += w
            if (s > 0.35f && l < 0.42f && (h in 150f..330f)) jewel += w
        }
        if (total > 0f) { sat /= total; light /= total }
        val distinctSat = colors.filter { hsl(it)[1] > 0.35f }.map { (hsl(it)[0] / 40f).toInt() }.distinct().size
        val t = tags.map { it.lowercase(Locale.ROOT) }.toSet()
        fun has(vararg k: String) = if (k.any { it in t }) 1f else 0f
        val list = listOf(
            StyleScore("scandinave", "Scandinave", white * 2f + light + wood * 1.5f - sat * 1.5f - dark + has("wood", "bois") * 0.2f),
            StyleScore("japandi", "Japandi", beige * 2.2f + wood * 1.2f + dark * 0.6f - sat * 1.2f + has("wood", "bois", "plant", "plante") * 0.15f),
            StyleScore("industriel", "Industriel", darkNeutral * 2.2f + grey * 1.4f + terra * 0.5f - white - jewel + has("metal", "métal", "brick", "brique", "concrete", "béton") * 0.35f),
            StyleScore("boheme", "Bohème", terra * 2.2f + warmth * 1.3f + green * 0.8f + sat * 0.8f + has("plant", "plante", "wicker", "rotin", "rug", "tapis") * 0.3f),
            StyleScore("minimaliste", "Minimaliste", white * 2.6f + (1f - sat) * 0.8f - wood * 0.4f - distinctSat * 0.1f),
            StyleScore("artdeco", "Art déco", gold * 2.6f + jewel * 2f + dark * 0.8f + has("velvet", "velours", "marble", "marbre", "brass", "laiton") * 0.3f),
            StyleScore("mediterraneen", "Méditerranéen", white * 1.4f + blue * 2.2f + terra * 1f),
            StyleScore("colore", "Moderne coloré", sat * 2f + distinctSat * 0.25f),
            StyleScore("campagne", "Campagne chic", wood * 1.4f + green * 1.1f + beige * 0.8f + white * 0.4f)
        )
        val sorted = list.sortedByDescending { it.score }
        val maxS = max(sorted.first().score, 1e-3f)
        return sorted.map { StyleScore(it.id, it.label, (it.score / maxS).coerceIn(0f, 1f)) }
    }

    // ------------------------------------------------------------------ peinture

    /** Litres de peinture pour une surface (2 couches, 10 m² par litre), arrondi au demi-litre supérieur. */
    fun paintLiters(area: Float, coats: Int = 2, coverage: Float = 10f): Float =
        ceil(area * coats / coverage * 2f) / 2f

    /** Surface de murs à peindre : périmètre × hauteur des pièces, moins les portes et fenêtres. */
    fun wallArea(p: Project): Float {
        var a = 0f
        val rooms = p.rooms()
        if (rooms.isEmpty()) {
            for (w in p.walls) a += w.length * p.wallHeight
        } else {
            for (r in rooms) a += r.perimeter * p.wallHeight
        }
        for (o in p.openings) a -= o.width * o.height
        return max(a, 0f)
    }

    /** Couleur claire et neutre de la palette (pour les murs). */
    fun wallCandidate(colors: IntArray): Int? =
        colors.filter { val h = hsl(it); h[2] > 0.62f && h[1] < 0.35f }.maxByOrNull { hsl(it)[2] }

    /** Ton boisé de la palette (pour les meubles en bois), s'il y en a un. */
    fun woodCandidate(colors: IntArray): Int? =
        colors.firstOrNull { val h = hsl(it); h[0] in 18f..48f && h[1] in 0.18f..0.7f && h[2] in 0.25f..0.72f }

    /** Couleurs « d'accent » (saturées ou foncées) pour les textiles. */
    fun accents(colors: IntArray): List<Int> =
        colors.filter { val h = hsl(it); h[1] > 0.22f || h[2] < 0.35f }

    fun nearest(c: Int, choices: IntArray): Int = choices.minByOrNull { dist(it, c) } ?: c

}
