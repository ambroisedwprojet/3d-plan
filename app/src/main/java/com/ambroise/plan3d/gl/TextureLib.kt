package com.ambroise.plan3d.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.LruCache
import java.io.File
import java.io.FileOutputStream
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Matières (textures) : générées par le code (parquet, carrelage, lin…) ou prises sur une photo.
 * Clés : "b:<nom>" pour une matière intégrée, "f:<fichier>" pour une photo importée.
 * Une matière « teintée » est en niveaux de gris : elle prend la couleur choisie pour le meuble, le mur ou le sol.
 */
object TextureLib {
    const val SIZE = 512
    private const val GEN = 3

    const val FLOOR = 1
    const val WALL = 2
    const val FURN = 4
    const val OUT = 8

    class Builtin(val key: String, val label: String, val uses: Int, val scale: Float, val tinted: Boolean)

    val builtins: List<Builtin> = listOf(
        Builtin("b:parquet", "Parquet chêne", FLOOR, 1.6f, false),
        Builtin("b:parquet_fonce", "Parquet foncé", FLOOR, 1.6f, false),
        Builtin("b:chevron", "Point de Hongrie", FLOOR, 1.2f, false),
        Builtin("b:carrelage", "Grands carreaux", FLOOR or WALL, 1.2f, true),
        Builtin("b:carreaux_ciment", "Carreaux de ciment", FLOOR or WALL, 0.8f, false),
        Builtin("b:beton", "Béton ciré", FLOOR or WALL or FURN, 2.0f, true),
        Builtin("b:marbre", "Marbre", FLOOR or WALL or FURN, 1.2f, false),
        Builtin("b:terrazzo", "Terrazzo", FLOOR or WALL or FURN, 1.0f, false),
        Builtin("b:brique", "Briques", WALL or OUT, 1.0f, false),
        Builtin("b:pierre", "Pierre", WALL or OUT, 1.6f, false),
        Builtin("b:lambris", "Lambris", WALL, 0.8f, true),
        Builtin("b:papier_peint", "Papier peint rayé", WALL, 0.8f, true),
        Builtin("b:zellige", "Zellige", WALL, 0.8f, true),
        Builtin("b:mosaique", "Mosaïque", WALL or FLOOR, 0.4f, true),
        Builtin("b:lin", "Lin", FURN, 0.25f, true),
        Builtin("b:velours", "Velours", FURN, 0.6f, true),
        Builtin("b:bouclette", "Bouclette", FURN, 0.25f, true),
        Builtin("b:cuir", "Cuir", FURN, 0.4f, true),
        Builtin("b:bois", "Bois", FURN or FLOOR, 0.8f, true),
        Builtin("b:cannage", "Cannage", FURN, 0.2f, false),
        Builtin("b:rotin", "Rotin tressé", FURN or OUT, 0.3f, false),
        Builtin("b:metal", "Métal brossé", FURN, 0.5f, true),
        Builtin("b:herbe", "Pelouse", OUT, 1.5f, false),
        Builtin("b:gravier", "Gravier", OUT, 0.8f, false),
        Builtin("b:bois_terrasse", "Lames de bois", OUT or FLOOR, 1.8f, false),
        Builtin("b:composite", "Lames composite", OUT or FLOOR, 1.8f, false),
        Builtin("b:dalles", "Dalles de pierre", OUT or FLOOR, 1.2f, false),
        Builtin("b:paves", "Pavés", OUT, 1.0f, false),
        Builtin("b:eau", "Eau", OUT, 2.0f, false),
        Builtin("b:terre", "Terre", OUT, 1.5f, false)
    )

    fun builtin(key: String?): Builtin? = if (key == null) null else builtins.firstOrNull { it.key == key }

    fun isTinted(key: String?): Boolean = builtin(key)?.tinted ?: false

    fun label(key: String?): String = when {
        key == null -> "Aucune"
        key.startsWith("f:") -> "Photo"
        else -> builtin(key)?.label ?: "Matière"
    }

    fun defaultScale(key: String?, fallback: Float): Float = builtin(key)?.scale ?: fallback

    fun photoDir(ctx: Context): File = File(ctx.filesDir, "textures").apply { mkdirs() }
    private fun cacheDir(ctx: Context): File = File(ctx.cacheDir, "tex$GEN").apply { mkdirs() }

    private val thumbs = LruCache<String, Bitmap>(64)

    /** Bitmap 512×512 de la matière (null si introuvable). Peut prendre un peu de temps : hors du fil principal. */
    fun load(ctx: Context, key: String): Bitmap? {
        try {
            if (key.startsWith("f:")) {
                val f = File(photoDir(ctx), key.substring(2))
                if (!f.exists()) return null
                val b = BitmapFactory.decodeFile(f.absolutePath) ?: return null
                if (b.width == SIZE && b.height == SIZE) return b
                val s = Bitmap.createScaledBitmap(b, SIZE, SIZE, true)
                if (s != b) b.recycle()
                return s
            }
            val name = key.removePrefix("b:")
            val cached = File(cacheDir(ctx), "$name.png")
            if (cached.exists()) BitmapFactory.decodeFile(cached.absolutePath)?.let { return it }
            val px = generate(name) ?: return null
            val bmp = Bitmap.createBitmap(px, SIZE, SIZE, Bitmap.Config.ARGB_8888)
            try {
                FileOutputStream(cached).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } catch (_: Exception) {
            }
            return bmp
        } catch (e: OutOfMemoryError) {
            return null
        }
    }

    /** Vignette carrée pour les listes (mise en cache). */
    fun thumb(ctx: Context, key: String, size: Int): Bitmap? {
        val k = "$key@$size"
        thumbs.get(k)?.let { return it }
        val full = load(ctx, key) ?: return null
        val t = Bitmap.createScaledBitmap(full, size, size, true)
        if (t != full) full.recycle()
        thumbs.put(k, t)
        return t
    }

    /** Couleur moyenne d'une matière (pour le plan 2D). */
    fun average(bmp: Bitmap): Int {
        val s = Bitmap.createScaledBitmap(bmp, 8, 8, true)
        var r = 0L
        var g = 0L
        var b = 0L
        for (y in 0 until 8) for (x in 0 until 8) {
            val c = s.getPixel(x, y)
            r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF
        }
        if (s != bmp) s.recycle()
        return rgb((r / 64).toInt(), (g / 64).toInt(), (b / 64).toInt())
    }

    /**
     * Crée une matière à partir d'une zone d'une photo. Si [seamless], les bords sont fondus
     * pour que la matière se répète sans couture visible.
     */
    fun importPhoto(ctx: Context, src: Bitmap, r: Rect, seamless: Boolean): String {
        val crop = Bitmap.createBitmap(src, r.left.coerceAtLeast(0), r.top.coerceAtLeast(0),
            r.width().coerceAtMost(src.width - r.left.coerceAtLeast(0)).coerceAtLeast(1),
            r.height().coerceAtMost(src.height - r.top.coerceAtLeast(0)).coerceAtLeast(1))
        val sq = Bitmap.createScaledBitmap(crop, SIZE, SIZE, true)
        val out = if (seamless) makeSeamless(sq) else sq
        val name = "tex_${System.currentTimeMillis()}.jpg"
        FileOutputStream(File(photoDir(ctx), name)).use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return "f:$name"
    }

    fun makeSeamless(b: Bitmap): Bitmap {
        val n = SIZE
        val src = IntArray(n * n)
        b.getPixels(src, 0, n, 0, 0, n, n)
        val out = IntArray(n * n)
        val h = n / 2
        for (y in 0 until n) {
            val wy = 1f - abs(2f * (y + 0.5f) / n - 1f)
            for (x in 0 until n) {
                val wx = 1f - abs(2f * (x + 0.5f) / n - 1f)
                var w = min(wx, wy) * 2.2f
                w = w.coerceIn(0f, 1f)
                w = w * w * (3f - 2f * w)
                val a = src[y * n + x]
                val s = src[((y + h) % n) * n + (x + h) % n]
                out[y * n + x] = lerpC(s, a, w)
            }
        }
        return Bitmap.createBitmap(out, n, n, Bitmap.Config.ARGB_8888)
    }

    // ================================================================= outils de génération

    private fun rgb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    private fun c(v: Long): Int = v.toInt()

    private fun shade(c: Int, k: Float): Int = rgb(
        (((c shr 16) and 0xFF) * k).toInt(), (((c shr 8) and 0xFF) * k).toInt(), ((c and 0xFF) * k).toInt()
    )

    private fun lerpC(a: Int, b: Int, t: Float): Int = rgb(
        (((a shr 16) and 0xFF) * (1 - t) + ((b shr 16) and 0xFF) * t).toInt(),
        (((a shr 8) and 0xFF) * (1 - t) + ((b shr 8) and 0xFF) * t).toInt(),
        ((a and 0xFF) * (1 - t) + (b and 0xFF) * t).toInt()
    )

    private fun gray(v: Float): Int {
        val g = (v * 255f).toInt()
        return rgb(g, g, g)
    }

    /** Bruit de valeur périodique (px × py mailles sur la tuile). */
    private class Noise(seed: Long, val px: Int, val py: Int) {
        private val v = FloatArray(px * py).also { val r = Random(seed); for (i in it.indices) it[i] = r.nextFloat() }
        private fun g(i: Int, j: Int) = v[Math.floorMod(j, py) * px + Math.floorMod(i, px)]

        /** u, v dans [0, 1) : position sur la tuile. */
        fun at(u: Float, w: Float): Float {
            val x = u * px
            val y = w * py
            val xi = floor(x).toInt()
            val yi = floor(y).toInt()
            val fx = x - xi
            val fy = y - yi
            val sx = fx * fx * (3 - 2 * fx)
            val sy = fy * fy * (3 - 2 * fy)
            val a = g(xi, yi) + (g(xi + 1, yi) - g(xi, yi)) * sx
            val b = g(xi, yi + 1) + (g(xi + 1, yi + 1) - g(xi, yi + 1)) * sx
            return a + (b - a) * sy
        }
    }

    /** Bruit fractal périodique, valeur ~ [0, 1]. */
    private class Fbm(seed: Long, bx: Int, by: Int, octaves: Int) {
        private val n = Array(octaves) { Noise(seed + it * 101, bx shl it, by shl it) }
        fun at(u: Float, v: Float): Float {
            var s = 0f
            var a = 0.5f
            var tot = 0f
            for (o in n) {
                s += o.at(u, v) * a
                tot += a
                a *= 0.5f
            }
            return s / tot
        }
    }

    private inline fun fill(f: (x: Int, y: Int) -> Int): IntArray {
        val out = IntArray(SIZE * SIZE)
        for (y in 0 until SIZE) for (x in 0 until SIZE) out[y * SIZE + x] = f(x, y)
        return out
    }

    /** Dessin sur Canvas répété 9 fois pour que les bords se raccordent. */
    private fun canvasTex(bg: Int, draw: (Canvas, (Float, Float, (Float, Float) -> Unit) -> Unit) -> Unit): IntArray {
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(bg)
        val cv = Canvas(bmp)
        val s = SIZE.toFloat()
        draw(cv) { x, y, d ->
            for (dx in -1..1) for (dy in -1..1) d(x + dx * s, y + dy * s)
        }
        val px = IntArray(SIZE * SIZE)
        bmp.getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)
        bmp.recycle()
        return px
    }

    /** Diagramme de Voronoï périodique sur une grille cells × cells (distance au plus proche, au second, et indice de cellule). */
    private class Voronoi(seed: Long, val cells: Int, jitter: Float = 0.9f) {
        private val px = FloatArray(cells * cells)
        private val py = FloatArray(cells * cells)
        init {
            val r = Random(seed)
            for (i in 0 until cells * cells) {
                px[i] = 0.5f + (r.nextFloat() - 0.5f) * jitter
                py[i] = 0.5f + (r.nextFloat() - 0.5f) * jitter
            }
        }
        var d1 = 0f
        var d2 = 0f
        var id = 0
        fun eval(u: Float, v: Float) {
            val x = u * cells
            val y = v * cells
            val cx = floor(x).toInt()
            val cy = floor(y).toInt()
            d1 = 9f; d2 = 9f; id = 0
            for (j in -1..1) for (i in -1..1) {
                val gx = cx + i
                val gy = cy + j
                val k = Math.floorMod(gy, cells) * cells + Math.floorMod(gx, cells)
                val dx = gx + px[k] - x
                val dy = gy + py[k] - y
                val d = sqrt(dx * dx + dy * dy)
                if (d < d1) { d2 = d1; d1 = d; id = k } else if (d < d2) d2 = d
            }
        }
    }

    private fun hash(i: Int, seed: Int = 0): Float {
        var h = i * 374761393 + seed * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFF) / 65535f
    }

    // ================================================================= matières

    /** Pour les tests : génère les pixels d'une matière intégrée. */
    fun generatePixels(name: String): IntArray? = generate(name)

    private fun generate(name: String): IntArray? = when (name) {
        "parquet" -> planks(c(0xFFC9A27E), 8, 0.10f, c(0xFF7A5A3E), 11)
        "parquet_fonce" -> planks(c(0xFF7A5338), 8, 0.12f, c(0xFF3A2618), 12)
        "bois_terrasse" -> planks(c(0xFF9A7452), 6, 0.14f, c(0xFF2E2418), 13, gap = 5)
        "composite" -> planks(c(0xFF6E625A), 6, 0.05f, c(0xFF262220), 14, gap = 5, grooves = true)
        "chevron" -> chevron()
        "carrelage" -> tiles(2, 3, gray(0.86f), gray(0.70f), 0.03f, 21)
        "zellige" -> zellige()
        "mosaique" -> mosaic()
        "carreaux_ciment" -> cementTiles()
        "beton" -> beton()
        "marbre" -> marble()
        "terrazzo" -> terrazzo()
        "brique" -> bricks()
        "pierre" -> stones(6, c(0xFFB9AE9E), c(0xFF8C8478), 0.09f, 31)
        "gravier" -> pebbles()
        "dalles" -> slabs()
        "paves" -> cobbles()
        "lambris" -> lambris()
        "papier_peint" -> stripes()
        "lin" -> linen()
        "velours" -> velvet()
        "bouclette" -> boucle()
        "cuir" -> leather()
        "bois" -> woodGrain()
        "cannage" -> cane()
        "rotin" -> rattan()
        "metal" -> brushed()
        "herbe" -> grass()
        "eau" -> water()
        "film" -> film()
        "terre" -> soil()
        else -> null
    }

    private fun planks(base: Int, rows: Int, vary: Float, gapColor: Int, seed: Long, gap: Int = 2, grooves: Boolean = false): IntArray {
        val r = Random(seed)
        val rowH = SIZE / rows
        val offsets = IntArray(rows) { r.nextInt(SIZE) }
        val counts = IntArray(rows) { if (grooves) 1 else 2 + r.nextInt(2) }
        val grain = Fbm(seed, 2, 48, 3)
        val fine = Noise(seed + 7, 8, 256)
        return fill { x, y ->
            val row = min(y / rowH, rows - 1)
            val len = SIZE / counts[row]
            val lx = Math.floorMod(x - offsets[row], SIZE)
            val idx = lx / len
            val plankId = row * 8 + idx
            val inX = lx - idx * len
            val inY = y - row * rowH
            if (inY < gap || (!grooves && inX < gap)) return@fill gapColor
            val k = 1f + (hash(plankId, seed.toInt()) - 0.5f) * 2f * vary
            val u = (x / SIZE.toFloat() + hash(plankId, 3) ) % 1f
            val g = grain.at(u, y / SIZE.toFloat())
            val f = fine.at(u, y / SIZE.toFloat())
            var col = shade(base, k * (0.82f + 0.3f * g + 0.08f * f))
            if (grooves) {
                val gy = (inY - gap) % 8
                if (gy < 2) col = shade(col, 0.82f)
            }
            if (inY < gap + 2 || (!grooves && inX < gap + 2)) col = shade(col, 0.9f)
            col
        }
    }

    private fun chevron(): IntArray {
        val a = 64
        val h = 32
        val base = c(0xFFB88A5C)
        val grain = Fbm(41, 4, 32, 3)
        return fill { x, y ->
            val col = x / (2 * a)
            val u = x % (2 * a)
            val left = u < a
            val s = if (left) y + u else y + (2 * a - u)
            val k = Math.floorMod(s, SIZE) / h
            val ins = Math.floorMod(s, h)
            if (ins < 2 || u == 0 || u == a) return@fill c(0xFF5E4330)
            val id = (col * 2 + if (left) 0 else 1) * 64 + k
            val v = 1f + (hash(id, 5) - 0.5f) * 0.22f
            val g = grain.at(((x + y) % SIZE) / SIZE.toFloat(), ((y - x + SIZE * 2) % SIZE) / SIZE.toFloat())
            shade(base, v * (0.84f + 0.26f * g))
        }
    }

    private fun tiles(n: Int, joint: Int, tile: Int, jointColor: Int, vary: Float, seed: Long): IntArray {
        val ts = SIZE / n
        val nz = Fbm(seed, 8, 8, 3)
        return fill { x, y ->
            val ix = x / ts
            val iy = y / ts
            val lx = x % ts
            val ly = y % ts
            if (lx < joint || ly < joint) return@fill jointColor
            val k = 1f + (hash(iy * 16 + ix, seed.toInt()) - 0.5f) * 2f * vary
            shade(tile, k * (0.96f + 0.06f * nz.at(x / SIZE.toFloat(), y / SIZE.toFloat())))
        }
    }

    private fun zellige(): IntArray {
        val ts = SIZE / 8
        val nz = Fbm(61, 16, 16, 3)
        return fill { x, y ->
            val ix = x / ts
            val iy = y / ts
            val lx = x % ts
            val ly = y % ts
            if (lx < 2 || ly < 2) return@fill gray(0.93f)
            val k = 0.62f + hash(iy * 8 + ix, 9) * 0.38f
            val gloss = 1f - ((lx + ly) / (2f * ts))
            val n = nz.at(x / SIZE.toFloat(), y / SIZE.toFloat())
            val edge = min(min(lx, ly), min(ts - lx, ts - ly)) / 6f
            gray((k * (0.85f + 0.2f * n) + 0.12f * gloss * gloss - 0.08f * (1f - edge.coerceAtMost(1f))).coerceIn(0f, 1f))
        }
    }

    /** Petits carreaux de pâte de verre (piscine, salle de bain), teintés. */
    private fun mosaic(): IntArray {
        val ts = SIZE / 16
        val nz = Noise(66, 64, 64)
        return fill { x, y ->
            val ix = x / ts
            val iy = y / ts
            val lx = x % ts
            val ly = y % ts
            if (lx < 2 || ly < 2) return@fill gray(0.95f)
            val k = 0.7f + hash(iy * 16 + ix, 13) * 0.3f
            val gloss = if (lx + ly < ts / 2) 0.08f else 0f
            gray((k + gloss + 0.03f * (nz.at(x / SIZE.toFloat(), y / SIZE.toFloat()) - 0.5f)).coerceIn(0f, 1f))
        }
    }

    private fun cementTiles(): IntArray {
        val ts = 128
        val navy = c(0xFF2F4A6B)
        val cream = c(0xFFEDE6D8)
        val grey = c(0xFF9AA3A8)
        val nz = Fbm(71, 8, 8, 3)
        return fill { x, y ->
            val lx = x % ts
            val ly = y % ts
            if (lx < 2 || ly < 2) return@fill c(0xFFCFC8BA)
            val cx = lx - ts / 2f
            val cy = ly - ts / 2f
            val d = sqrt(cx * cx + cy * cy)
            val corner = min(min(sqrt((lx * lx + ly * ly).toFloat()), sqrt(((ts - lx) * (ts - lx) + ly * ly).toFloat())),
                min(sqrt((lx * lx + (ts - ly) * (ts - ly)).toFloat()), sqrt(((ts - lx) * (ts - lx) + (ts - ly) * (ts - ly)).toFloat())))
            val diamond = abs(cx) + abs(cy)
            val col = when {
                corner < 34f -> navy
                corner < 40f -> cream
                diamond < 30f -> navy
                diamond < 36f -> cream
                d < 54f && (abs(cx) < 6f || abs(cy) < 6f) -> grey
                else -> cream
            }
            shade(col, 0.95f + 0.08f * nz.at(x / SIZE.toFloat(), y / SIZE.toFloat()))
        }
    }

    private fun beton(): IntArray {
        val big = Fbm(81, 3, 3, 5)
        val fine = Noise(82, 128, 128)
        return fill { x, y ->
            val u = x / SIZE.toFloat()
            val v = y / SIZE.toFloat()
            gray((0.74f + 0.2f * (big.at(u, v) - 0.5f) + 0.05f * (fine.at(u, v) - 0.5f)).coerceIn(0f, 1f))
        }
    }

    private fun marble(): IntArray {
        val t = Fbm(91, 4, 4, 5)
        val fine = Fbm(92, 16, 16, 2)
        val white = c(0xFFF3F1ED)
        val vein = c(0xFF8E8A86)
        return fill { x, y ->
            val u = x / SIZE.toFloat()
            val v = y / SIZE.toFloat()
            val s = abs(sin(2f * PI.toFloat() * (u * 2f + v + 2.6f * t.at(u, v))))
            val k = (1f - s).let { it * it * it * it * it * it * it * it }
            lerpC(shade(white, 0.96f + 0.05f * fine.at(u, v)), vein, (k * 0.9f).coerceIn(0f, 1f))
        }
    }

    private fun terrazzo(): IntArray {
        val chips = intArrayOf(c(0xFFC4704E), c(0xFF8E9A86), c(0xFF5A5A5A), c(0xFFE0B98A), c(0xFFFFFFFF), c(0xFF3A4D63))
        val r = Random(101)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        return canvasTex(c(0xFFE9E4DC)) { cv, wrap ->
            repeat(1100) {
                val x = r.nextFloat() * SIZE
                val y = r.nextFloat() * SIZE
                val rad = 1.5f + r.nextFloat() * r.nextFloat() * 8f
                p.color = chips[r.nextInt(chips.size)]
                val ang = r.nextFloat() * 180f
                val e = 0.5f + r.nextFloat() * 0.5f
                wrap(x, y) { a, b ->
                    cv.save(); cv.rotate(ang, a, b)
                    cv.drawOval(a - rad, b - rad * e, a + rad, b + rad * e, p)
                    cv.restore()
                }
            }
        }
    }

    private fun bricks(): IntArray {
        val rows = 16
        val rh = SIZE / rows
        val bw = SIZE / 4
        val nz = Fbm(111, 32, 32, 2)
        val mortar = c(0xFFD7D0C4)
        val tones = intArrayOf(c(0xFFA45A3F), c(0xFF9A4E36), c(0xFFB46A4C), c(0xFF8E4A35), c(0xFFB9775A))
        return fill { x, y ->
            val row = y / rh
            val off = if (row % 2 == 0) 0 else bw / 2
            val lx = Math.floorMod(x - off, SIZE)
            val idx = lx / bw
            if (y % rh < 5 || lx % bw < 5) return@fill shade(mortar, 0.94f + 0.08f * nz.at(x / SIZE.toFloat(), y / SIZE.toFloat()))
            val t = tones[(hash(row * 8 + idx, 4) * tones.size).toInt().coerceIn(0, tones.size - 1)]
            shade(t, 0.86f + 0.24f * nz.at(x / SIZE.toFloat(), y / SIZE.toFloat()))
        }
    }

    private fun stones(cells: Int, a: Int, b: Int, edge: Float, seed: Long): IntArray {
        val vo = Voronoi(seed, cells)
        val nz = Fbm(seed + 1, 16, 16, 3)
        return fill { x, y ->
            val u = x / SIZE.toFloat()
            val v = y / SIZE.toFloat()
            vo.eval(u, v)
            val e = vo.d2 - vo.d1
            if (e < edge) return@fill c(0xFF6E675E)
            val base = lerpC(a, b, hash(vo.id, seed.toInt()))
            shade(base, (0.84f + 0.24f * nz.at(u, v)) * (0.9f + 0.1f * min(1f, (e - edge) * 8f)))
        }
    }

    private fun pebbles(): IntArray {
        val vo = Voronoi(121, 26)
        val tones = intArrayOf(c(0xFFD9D2C3), c(0xFFB8AE9C), c(0xFF9A9286), c(0xFFE8E2D6), c(0xFFC9B79A))
        return fill { x, y ->
            vo.eval(x / SIZE.toFloat(), y / SIZE.toFloat())
            val e = vo.d2 - vo.d1
            if (e < 0.08f) return@fill c(0xFF5E584F)
            val t = tones[(hash(vo.id, 2) * tones.size).toInt().coerceIn(0, tones.size - 1)]
            shade(t, 1.05f - vo.d1 * 0.5f)
        }
    }

    private fun slabs(): IntArray {
        val nz = Fbm(131, 6, 6, 4)
        val pits = Noise(132, 128, 128)
        val base = c(0xFFD8C7A8)
        return fill { x, y ->
            val lx = x % 256
            val ly = y % 256
            if (lx < 4 || ly < 4) return@fill c(0xFF9C8F7A)
            val u = x / SIZE.toFloat()
            val v = y / SIZE.toFloat()
            val k = 1f + (hash((y / 256) * 2 + x / 256, 6) - 0.5f) * 0.1f
            var col = shade(base, k * (0.9f + 0.16f * nz.at(u, v)))
            if (pits.at(u, v) > 0.86f) col = shade(col, 0.82f)
            col
        }
    }

    private fun cobbles(): IntArray {
        val rows = 8
        val rh = SIZE / rows
        val bw = 64
        val nz = Fbm(141, 32, 32, 2)
        return fill { x, y ->
            val row = y / rh
            val off = if (row % 2 == 0) 0 else bw / 2
            val lx = Math.floorMod(x - off, SIZE)
            val idx = lx / bw
            val ix = lx % bw
            val iy = y % rh
            if (ix < 4 || iy < 4) return@fill c(0xFF4A4744)
            val g = 0.45f + hash(row * 16 + idx, 8) * 0.25f
            val bevel = min(min(ix - 4, iy - 4), min(bw - ix, rh - iy)) / 6f
            gray((g * (0.85f + 0.25f * nz.at(x / SIZE.toFloat(), y / SIZE.toFloat())) * (0.8f + 0.2f * bevel.coerceAtMost(1f))).coerceIn(0f, 1f))
        }
    }

    private fun lambris(): IntArray {
        val bw = SIZE / 8
        val nz = Fbm(151, 2, 32, 3)
        return fill { x, y ->
            val lx = x % bw
            if (lx < 3) return@fill gray(0.56f)
            val k = if (lx < 7) 0.88f else if (lx > bw - 4) 0.93f else 1f
            gray((0.86f * k * (0.97f + 0.05f * nz.at(x / SIZE.toFloat(), y / SIZE.toFloat()))).coerceIn(0f, 1f))
        }
    }

    private fun stripes(): IntArray {
        val sw = SIZE / 16
        val nz = Noise(161, 64, 64)
        return fill { x, y ->
            val s = (x / sw) % 2
            val fine = 0.97f + 0.04f * nz.at(x / SIZE.toFloat(), y / SIZE.toFloat())
            gray(((if (s == 0) 0.9f else 0.78f) * fine).coerceIn(0f, 1f))
        }
    }

    private fun linen(): IntArray {
        val slub = Fbm(171, 4, 96, 3)
        val slubV = Fbm(172, 96, 4, 3)
        val fine = Noise(173, 256, 256)
        return fill { x, y ->
            val u = x / SIZE.toFloat()
            val v = y / SIZE.toFloat()
            val weave = if (((x / 2) + (y / 2)) % 2 == 0) 0.03f else -0.03f
            gray((0.82f + weave + 0.08f * (slub.at(u, v) - 0.5f) + 0.06f * (slubV.at(u, v) - 0.5f) + 0.04f * (fine.at(u, v) - 0.5f)).coerceIn(0f, 1f))
        }
    }

    private fun velvet(): IntArray {
        val big = Fbm(181, 3, 5, 4)
        val fine = Noise(182, 200, 200)
        return fill { x, y ->
            val u = x / SIZE.toFloat()
            val v = y / SIZE.toFloat()
            gray((0.8f + 0.16f * (big.at(u, v) - 0.5f) + 0.03f * (fine.at(u, v) - 0.5f)).coerceIn(0f, 1f))
        }
    }

    private fun boucle(): IntArray {
        val r = Random(191)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val base = canvasTex(gray(0.74f)) { cv, wrap ->
            repeat(2600) {
                val x = r.nextFloat() * SIZE
                val y = r.nextFloat() * SIZE
                val rad = 4f + r.nextFloat() * 5f
                wrap(x, y) { a, b ->
                    p.color = gray(0.7f)
                    cv.drawCircle(a + 1.5f, b + 1.5f, rad, p)
                    p.color = gray(0.86f + r.nextFloat() * 0.06f)
                    cv.drawCircle(a, b, rad * 0.8f, p)
                }
            }
        }
        return base
    }

    private fun leather(): IntArray {
        val vo = Voronoi(201, 40)
        val big = Fbm(202, 4, 4, 4)
        return fill { x, y ->
            val u = x / SIZE.toFloat()
            val v = y / SIZE.toFloat()
            vo.eval(u, v)
            val crease = if (vo.d2 - vo.d1 < 0.06f) -0.06f else 0f
            gray((0.8f + 0.12f * (big.at(u, v) - 0.5f) + crease + 0.04f * (1f - vo.d1)).coerceIn(0f, 1f))
        }
    }

    private fun woodGrain(): IntArray {
        val warp = Fbm(211, 2, 6, 4)
        val fine = Noise(212, 4, 256)
        return fill { x, y ->
            val u = x / SIZE.toFloat()
            val v = y / SIZE.toFloat()
            val rings = sin(2f * PI.toFloat() * (v * 12f + 1.8f * warp.at(u, v)))
            gray((0.8f + 0.07f * rings + 0.06f * (fine.at(u, v) - 0.5f)).coerceIn(0f, 1f))
        }
    }

    private fun cane(): IntArray {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.BUTT }
        val strand = c(0xFFD9B98A)
        val dark = c(0xFFB08F62)
        val per = 64f
        return canvasTex(c(0xFF3A2A1C)) { cv, _ ->
            p.strokeWidth = 5f
            var i = 0f
            while (i < SIZE) {
                for (o in floatArrayOf(-4f, 4f)) {
                    p.color = strand
                    cv.drawLine(0f, i + o, SIZE.toFloat(), i + o, p)
                    cv.drawLine(i + o, 0f, i + o, SIZE.toFloat(), p)
                }
                i += per
            }
            p.strokeWidth = 6f
            var k = -SIZE.toFloat()
            while (k < SIZE * 2) {
                p.color = dark
                cv.drawLine(k, 0f, k + SIZE, SIZE.toFloat(), p)
                p.color = strand
                cv.drawLine(k + SIZE, 0f, k, SIZE.toFloat(), p)
                k += per
            }
        }
    }

    private fun rattan(): IntArray {
        val blk = 32
        val base = c(0xFFC9A16B)
        val nz = Noise(221, 64, 64)
        return fill { x, y ->
            val bx = x / blk
            val by = y / blk
            val horiz = (bx + by) % 2 == 0
            val t = if (horiz) y % blk else x % blk
            val strand = t % 8
            val edge = if (strand < 1 || strand > 6) 0.72f else 1f - abs(strand - 3.5f) * 0.04f
            val along = if (horiz) x % blk else y % blk
            val curve = 0.92f + 0.08f * sin(PI.toFloat() * along / blk)
            shade(base, edge * curve * (0.94f + 0.1f * nz.at(x / SIZE.toFloat(), y / SIZE.toFloat())))
        }
    }

    private fun brushed(): IntArray {
        val streak = Fbm(231, 2, 512, 2)
        val big = Fbm(232, 2, 2, 3)
        return fill { x, y ->
            val u = x / SIZE.toFloat()
            val v = y / SIZE.toFloat()
            gray((0.8f + 0.1f * (streak.at(u, v) - 0.5f) + 0.06f * (big.at(u, v) - 0.5f)).coerceIn(0f, 1f))
        }
    }

    private fun grass(): IntArray {
        val nz = Fbm(241, 6, 6, 4)
        val g1 = c(0xFF5E8C3E)
        val g2 = c(0xFF7BA34F)
        val r = Random(242)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1.6f; strokeCap = Paint.Cap.ROUND }
        val bg = fill { x, y -> lerpC(g1, g2, nz.at(x / SIZE.toFloat(), y / SIZE.toFloat())) }
        val bmp = Bitmap.createBitmap(bg, SIZE, SIZE, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true)
        val cv = Canvas(bmp)
        repeat(9000) {
            val x = r.nextFloat() * SIZE
            val y = r.nextFloat() * SIZE
            val len = 4f + r.nextFloat() * 7f
            val dx = (r.nextFloat() - 0.5f) * 4f
            p.color = if (r.nextBoolean()) shade(g2, 1.1f + r.nextFloat() * 0.15f) else shade(g1, 0.75f + r.nextFloat() * 0.15f)
            for (ox in -1..1) for (oy in -1..1) cv.drawLine(x + ox * SIZE, y + oy * SIZE, x + dx + ox * SIZE, y - len + oy * SIZE, p)
        }
        val px = IntArray(SIZE * SIZE)
        bmp.getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)
        bmp.recycle()
        return px
    }

    private fun water(): IntArray {
        val n1 = Fbm(251, 3, 3, 4)
        val n2 = Fbm(252, 3, 3, 4)
        val deep = c(0xFF2F7FAE)
        val light = c(0xFF9ED8EE)
        return fill { x, y ->
            val u = x / SIZE.toFloat()
            val v = y / SIZE.toFloat()
            val a = sin(2f * PI.toFloat() * (u * 3f + 1.2f * n1.at(u, v)))
            val b = sin(2f * PI.toFloat() * (v * 3f + 1.2f * n2.at(u, v)))
            val caustic = (1f - abs(a * b)).let { it * it * it * it * it * it }
            lerpC(deep, light, (caustic * 0.55f + 0.1f * n1.at(v, u)).coerceIn(0f, 1f))
        }
    }

    /** Image de film (coucher de soleil sur la mer et les montagnes) pour l'écran allumé en mode séance. */
    private fun film(): IntArray {
        val hills = Fbm(301, 2, 6, 4)
        val far = Fbm(302, 2, 4, 3)
        val waves = Fbm(303, 3, 40, 3)
        val skyTop = c(0xFF1B2A55); val skyMid = c(0xFFB0507A); val skyLow = c(0xFFF6A35A)
        return fill { x, y ->
            val u = x / SIZE.toFloat()
            val v = y / SIZE.toFloat()
            val horizon = 0.34f
            val sunX = 0.68f; val sunY = 0.27f
            val ds = kotlin.math.sqrt((u - sunX) * (u - sunX) * 3.2f + (v - sunY) * (v - sunY))
            val ridgeFar = 0.255f + 0.05f * far.at(u * 1.3f, 0.2f)
            val ridge = 0.29f + 0.07f * hills.at(u * 1.1f, 0.7f) - 0.04f * kotlin.math.exp(-(u - 0.2f) * (u - 0.2f) * 30f)
            when {
                v < horizon -> {
                    var col = if (v < 0.2f) lerpC(skyTop, skyMid, v / 0.2f) else lerpC(skyMid, skyLow, ((v - 0.2f) / (horizon - 0.2f)).coerceIn(0f, 1f))
                    if (ds < 0.045f) col = c(0xFFFFE9B0)
                    else if (ds < 0.16f) col = lerpC(col, c(0xFFFFD080), (1f - (ds - 0.045f) / 0.115f) * 0.6f)
                    if (v > ridgeFar) col = lerpC(col, c(0xFF5A3D5C), 0.75f)
                    if (v > ridge) col = lerpC(c(0xFF2A1E33), c(0xFF3A2A44), far.at(u * 4f, v * 4f))
                    col
                }
                else -> {
                    val depth = (v - horizon) / (1f - horizon)
                    val w = waves.at(u * 2f, depth * 6f)
                    var col = lerpC(c(0xFF6A4A78), c(0xFF142338), kotlin.math.sqrt(depth).coerceIn(0f, 1f))
                    val streak = kotlin.math.exp(-(u - sunX) * (u - sunX) / (0.002f + depth * 0.02f)) * (0.55f + 0.45f * w)
                    col = lerpC(col, c(0xFFFFC27A), (streak * (1f - depth * 0.8f)).coerceIn(0f, 1f))
                    lerpC(col, c(0xFF0C1626), (w - 0.5f).coerceIn(0f, 0.5f) * 0.4f)
                }
            }
        }
    }

    private fun soil(): IntArray {
        val nz = Fbm(261, 8, 8, 4)
        val sp = Noise(262, 160, 160)
        val base = c(0xFF6B4E35)
        return fill { x, y ->
            val u = x / SIZE.toFloat()
            val v = y / SIZE.toFloat()
            var col = shade(base, 0.8f + 0.35f * nz.at(u, v))
            val s = sp.at(u, v)
            if (s > 0.8f) col = shade(col, 1.25f) else if (s < 0.15f) col = shade(col, 0.75f)
            col
        }
    }

    /** Liste des matières pour un usage (sol, mur, meuble, extérieur). */
    fun forUse(use: Int): List<Builtin> = builtins.filter { it.uses and use != 0 }

    @Suppress("unused")
    private fun clamp01(v: Float) = max(0f, min(1f, v))
}
