package com.ambroise.plan3d.model3d

import java.util.ArrayDeque

/** Masque binaire (w × h), ligne par ligne, y vers le bas. */
class Mask(val w: Int, val h: Int, val data: BooleanArray) {
    operator fun get(x: Int, y: Int): Boolean = x in 0 until w && y in 0 until h && data[y * w + x]

    /** Échantillon à des coordonnées relatives (u, v) dans [0, 1]. */
    fun at(u: Float, v: Float): Boolean = get((u * w).toInt().coerceIn(0, w - 1), (v * h).toInt().coerceIn(0, h - 1))

    fun mirrored(): Mask {
        val out = BooleanArray(w * h)
        for (y in 0 until h) for (x in 0 until w) out[y * w + x] = data[y * w + (w - 1 - x)]
        return Mask(w, h, out)
    }

    fun inverted(): Mask = Mask(w, h, BooleanArray(w * h) { !data[it] })

    val filled: Int get() = data.count { it }

    companion object {
        /**
         * Silhouette d'un dessin ou d'une photo sur fond clair : on remplit l'extérieur depuis les bords,
         * on efface les traits fins (cotes, flèches), on garde la plus grande forme et on la recadre.
         * gray = niveaux de gris 0..255 (w × h).
         */
        fun silhouette(gray: IntArray, w: Int, h: Int): Mask? {
            if (w < 8 || h < 8) return null
            val t = otsu(gray).coerceIn(60, 215)
            var dark = BooleanArray(w * h) { gray[it] < t }
            dark = dilate(dark, w, h, 1)
            // extérieur = clair et relié au bord
            val outside = BooleanArray(w * h)
            val q = ArrayDeque<Int>()
            fun seed(i: Int) { if (!dark[i] && !outside[i]) { outside[i] = true; q.add(i) } }
            for (x in 0 until w) { seed(x); seed((h - 1) * w + x) }
            for (y in 0 until h) { seed(y * w); seed(y * w + w - 1) }
            while (q.isNotEmpty()) {
                val i = q.poll()
                val x = i % w
                val y = i / w
                if (x > 0) seed(i - 1)
                if (x < w - 1) seed(i + 1)
                if (y > 0) seed(i - w)
                if (y < h - 1) seed(i + w)
            }
            var sil = BooleanArray(w * h) { !outside[it] }
            // ouverture : supprime les traits fins (lignes de cote, textes)
            val r = maxOf(2, minOf(w, h) / 60)
            sil = dilate(erode(sil, w, h, r), w, h, r)
            // plus grande composante
            val comp = largest(sil, w, h) ?: return null
            var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
            for (i in comp.indices) if (comp[i]) {
                val x = i % w; val y = i / w
                if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
            }
            if (x1 < x0 || y1 < y0) return null
            val mw = x1 - x0 + 1
            val mh = y1 - y0 + 1
            val out = BooleanArray(mw * mh)
            for (y in 0 until mh) for (x in 0 until mw) out[y * mw + x] = comp[(y + y0) * w + (x + x0)]
            return Mask(mw, mh, out)
        }

        /** Seuil d'Otsu sur un histogramme de niveaux de gris. */
        fun otsu(gray: IntArray): Int {
            val hist = IntArray(256)
            for (g in gray) hist[g.coerceIn(0, 255)]++
            val total = gray.size
            var sum = 0.0
            for (i in 0..255) sum += i * hist[i].toDouble()
            var sumB = 0.0
            var wB = 0
            var best = 0.0
            var th = 128
            for (i in 0..255) {
                wB += hist[i]
                if (wB == 0) continue
                val wF = total - wB
                if (wF == 0) break
                sumB += i * hist[i].toDouble()
                val mB = sumB / wB
                val mF = (sum - sumB) / wF
                val between = wB.toDouble() * wF * (mB - mF) * (mB - mF)
                if (between > best) { best = between; th = i }
            }
            return th
        }

        internal fun dilate(a: BooleanArray, w: Int, h: Int, r: Int): BooleanArray {
            // séparable : horizontal puis vertical
            val t = BooleanArray(w * h)
            for (y in 0 until h) {
                var last = -10_000
                for (x in 0 until w) { if (a[y * w + x]) last = x; if (x - last <= r) t[y * w + x] = true }
                last = 10_000
                for (x in w - 1 downTo 0) { if (a[y * w + x]) last = x; if (last - x <= r) t[y * w + x] = true }
            }
            val o = BooleanArray(w * h)
            for (x in 0 until w) {
                var last = -10_000
                for (y in 0 until h) { if (t[y * w + x]) last = y; if (y - last <= r) o[y * w + x] = true }
                last = 10_000
                for (y in h - 1 downTo 0) { if (t[y * w + x]) last = y; if (last - y <= r) o[y * w + x] = true }
            }
            return o
        }

        internal fun erode(a: BooleanArray, w: Int, h: Int, r: Int): BooleanArray {
            val inv = BooleanArray(w * h) { !a[it] }
            val d = dilate(inv, w, h, r)
            return BooleanArray(w * h) { !d[it] }
        }

        internal fun largest(a: BooleanArray, w: Int, h: Int): BooleanArray? {
            val label = IntArray(w * h) { -1 }
            var best = -1
            var bestSize = 0
            var cur = 0
            val q = ArrayDeque<Int>()
            for (s in a.indices) {
                if (!a[s] || label[s] >= 0) continue
                var size = 0
                label[s] = cur
                q.add(s)
                while (q.isNotEmpty()) {
                    val i = q.poll()
                    size++
                    val x = i % w
                    val y = i / w
                    if (x > 0 && a[i - 1] && label[i - 1] < 0) { label[i - 1] = cur; q.add(i - 1) }
                    if (x < w - 1 && a[i + 1] && label[i + 1] < 0) { label[i + 1] = cur; q.add(i + 1) }
                    if (y > 0 && a[i - w] && label[i - w] < 0) { label[i - w] = cur; q.add(i - w) }
                    if (y < h - 1 && a[i + w] && label[i + w] < 0) { label[i + w] = cur; q.add(i + w) }
                }
                if (size > bestSize) { bestSize = size; best = cur }
                cur++
            }
            if (best < 0) return null
            return BooleanArray(w * h) { label[it] == best }
        }
    }
}

/**
 * Grille de voxels : x = largeur (gauche → droite), y = hauteur (bas → haut), z = profondeur (avant → arrière).
 * cells = indice de couleur dans [palette], -1 = vide.
 */
class VoxelGrid(val nx: Int, val ny: Int, val nz: Int) {
    val cells = IntArray(nx * ny * nz) { -1 }
    fun idx(x: Int, y: Int, z: Int) = x + nx * (y + ny * z)
    operator fun get(x: Int, y: Int, z: Int) = if (x in 0 until nx && y in 0 until ny && z in 0 until nz) cells[idx(x, y, z)] else -1
    operator fun set(x: Int, y: Int, z: Int, v: Int) { cells[idx(x, y, z)] = v }
    val count: Int get() = cells.count { it >= 0 }

    /** Ne garde que le plus grand ensemble de voxels reliés (supprime les poussières). */
    fun keepLargest() {
        val label = IntArray(cells.size) { -1 }
        var best = -1
        var bestSize = 0
        var cur = 0
        val q = ArrayDeque<Int>()
        for (s in cells.indices) {
            if (cells[s] < 0 || label[s] >= 0) continue
            var size = 0
            label[s] = cur
            q.add(s)
            while (q.isNotEmpty()) {
                val i = q.poll()
                size++
                val x = i % nx
                val y = (i / nx) % ny
                val z = i / (nx * ny)
                for ((dx, dy, dz) in N6) {
                    val xx = x + dx; val yy = y + dy; val zz = z + dz
                    if (xx !in 0 until nx || yy !in 0 until ny || zz !in 0 until nz) continue
                    val j = idx(xx, yy, zz)
                    if (cells[j] >= 0 && label[j] < 0) { label[j] = cur; q.add(j) }
                }
            }
            if (size > bestSize) { bestSize = size; best = cur }
            cur++
        }
        for (i in cells.indices) if (label[i] != best) cells[i] = -1
    }

    /**
     * Découpe en pavés (fusion gloutonne par couleur) puis en triangles,
     * coordonnées normalisées : x ∈ [-0,5 ; 0,5], y ∈ [0 ; 1], z ∈ [-0,5 ; 0,5] (avant = +0,5).
     * Renvoie le maillage et le nombre de pavés.
     */
    fun toMesh(palette: IntArray): Pair<MeshBuilder, Int> {
        val used = BooleanArray(cells.size)
        val b = MeshBuilder()
        var boxes = 0
        for (z in 0 until nz) for (y in 0 until ny) for (x in 0 until nx) {
            val i = idx(x, y, z)
            val c = cells[i]
            if (c < 0 || used[i]) continue
            fun free(xx: Int, yy: Int, zz: Int) = cells[idx(xx, yy, zz)] == c && !used[idx(xx, yy, zz)]
            var x1 = x
            while (x1 + 1 < nx && free(x1 + 1, y, z)) x1++
            var y1 = y
            grow@ while (y1 + 1 < ny) {
                for (xx in x..x1) if (!free(xx, y1 + 1, z)) break@grow
                y1++
            }
            var z1 = z
            growZ@ while (z1 + 1 < nz) {
                for (yy in y..y1) for (xx in x..x1) if (!free(xx, yy, z1 + 1)) break@growZ
                z1++
            }
            for (zz in z..z1) for (yy in y..y1) for (xx in x..x1) used[idx(xx, yy, zz)] = true
            addBox(b, palette.getOrElse(c) { Colors.DEFAULT },
                x.toFloat() / nx - 0.5f, (x1 + 1).toFloat() / nx - 0.5f,
                y.toFloat() / ny, (y1 + 1).toFloat() / ny,
                0.5f - (z1 + 1).toFloat() / nz, 0.5f - z.toFloat() / nz)
            boxes++
        }
        return b to boxes
    }

    companion object {
        private val N6 = listOf(Triple(1, 0, 0), Triple(-1, 0, 0), Triple(0, 1, 0), Triple(0, -1, 0), Triple(0, 0, 1), Triple(0, 0, -1))

        fun addBox(b: MeshBuilder, color: Int, x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float) {
            val p = arrayOf(
                floatArrayOf(x0, y0, z0), floatArrayOf(x1, y0, z0), floatArrayOf(x1, y1, z0), floatArrayOf(x0, y1, z0),
                floatArrayOf(x0, y0, z1), floatArrayOf(x1, y0, z1), floatArrayOf(x1, y1, z1), floatArrayOf(x0, y1, z1)
            )
            fun q(a: Int, c: Int, d: Int, e: Int) { b.tri(color, p[a], p[c], p[d]); b.tri(color, p[a], p[d], p[e]) }
            q(4, 5, 6, 7) // avant (+z)
            q(1, 0, 3, 2) // arrière
            q(0, 4, 7, 3) // gauche
            q(5, 1, 2, 6) // droite
            q(3, 7, 6, 2) // dessus
            q(0, 1, 5, 4) // dessous
        }

        /**
         * Enveloppe visuelle : un voxel est plein si sa projection tombe dans chaque silhouette fournie.
         * Vue de face : largeur × hauteur. Vue de côté (droit) : profondeur (avant → arrière) × hauteur.
         * Vue de dessus : largeur × profondeur (arrière en haut de l'image).
         */
        fun visualHull(front: Mask?, side: Mask?, top: Mask?, nx: Int, ny: Int, nz: Int, color: Int = 0): VoxelGrid {
            val g = VoxelGrid(nx, ny, nz)
            for (z in 0 until nz) for (y in 0 until ny) for (x in 0 until nx) {
                val u = (x + 0.5f) / nx
                val v = 1f - (y + 0.5f) / ny
                val dz = (z + 0.5f) / nz
                val ok = (front?.at(u, v) ?: true) && (side?.at(dz, v) ?: true) && (top?.at(u, 1f - dz) ?: true)
                if (ok) g[x, y, z] = color
            }
            return g
        }
    }
}
