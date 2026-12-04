package com.ambroise.plan3d.scenarios.t09

import com.ambroise.plan3d.model.*
import com.ambroise.plan3d.model3d.*
import kotlin.math.*

var fails = 0
fun check(name: String, ok: Boolean) { println((if (ok) "ok   " else "FAIL ") + name); if (!ok) fails++ }

fun partsOf(type: String, w: Float, d: Float, h: Float, c1: Int, c2: Int): List<Part> {
    val t = FurnitureCatalog.byId(type)
    return FurnitureCatalog.parts(Furniture(1, type, 0f, 0f, 0f, w, d, h, c1, c2))
}

/** Photo de synthèse : forme type vue sous (yaw, pitch), fond clair, ombre douce, bruit. */
fun render(type: String, w: Float, d: Float, h: Float, c1: Int, c2: Int, yaw: Float, pitch: Float, W: Int, H: Int,
           bg: (Int, Int) -> Int, alpha: Boolean = false, shadow: Boolean = true): Img {
    val parts = partsOf(type, w, d, h, c1, c2)
    val gr = PhotoModeler.template(parts, w, h, d, 90)
    val pose = PhotoModeler.Pose(yaw, pitch)
    val px = IntArray(W * H) { bg(it % W, it / W) }
    if (alpha) for (i in px.indices) px[i] = px[i] and 0x00FFFFFF
    val depth = FloatArray(W * H) { -1e9f }
    val surf = gr.surface()
    var u0 = 1e9f; var u1 = -1e9f; var v0 = 1e9f; var v1 = -1e9f
    for (i in surf) { val x = i % gr.nx; val y = (i / gr.nx) % gr.ny; val z = i / (gr.nx * gr.ny)
        val u = pose.u(gr.cx(x), gr.cz(z)); val v = pose.v(gr.cx(x), gr.cy(y), gr.cz(z))
        u0 = min(u0, u); u1 = max(u1, u); v0 = min(v0, v); v1 = max(v1, v) }
    val k = min(W * 0.72f / (u1 - u0), H * 0.72f / (v1 - v0))
    val ox = W / 2f - (u0 + u1) / 2f * k
    val oy = H / 2f + (v0 + v1) / 2f * k
    if (shadow) {
        // ombre portée douce sous le meuble
        val sy = oy - v0 * k + 4
        for (y in 0 until H) for (x in 0 until W) {
            val dx = (x - W / 2f) / ((u1 - u0) * k * 0.55f); val dy = (y - sy) / (H * 0.035f)
            val e = dx * dx + dy * dy
            if (e < 1f) { val c = px[y * W + x]; val f = 1f - 0.12f * (1f - e)
                px[y * W + x] = (c and (0xFF shl 24)) or ((((c shr 16) and 255) * f).toInt() shl 16) or ((((c shr 8) and 255) * f).toInt() shl 8) or (((c and 255) * f).toInt()) }
        }
    }
    val half = (max(gr.vx, max(gr.vy, gr.vz)) * k * 0.75f).toInt() + 1
    for (i in surf) {
        val x = i % gr.nx; val y = (i / gr.nx) % gr.ny; val z = i / (gr.nx * gr.ny)
        val X = gr.cx(x); val Y = gr.cy(y); val Z = gr.cz(z)
        val sx = ox + pose.u(X, Z) * k
        val sy = oy - pose.v(X, Y, Z) * k
        val dep = X * pose.kx + Y * pose.ky + Z * pose.kz
        val part = parts.firstOrNull { p -> abs(Y - p.cy) <= p.sy / 2 + gr.vy && abs(X - p.cx) <= p.sx / 2 + gr.vx && abs(Z - p.cz) <= p.sz / 2 + gr.vz }
        val base = part?.color ?: c1
        val shade = 0.82f + 0.18f * (Y / h)
        val col = (0xFF shl 24) or ((((base shr 16) and 255) * shade).toInt() shl 16) or ((((base shr 8) and 255) * shade).toInt() shl 8) or (((base and 255) * shade).toInt())
        for (yy in (sy - half).toInt()..(sy + half).toInt()) for (xx in (sx - half).toInt()..(sx + half).toInt()) {
            if (xx !in 0 until W || yy !in 0 until H) continue
            if (dep > depth[yy * W + xx]) { depth[yy * W + xx] = dep; px[yy * W + xx] = col }
        }
    }
    return Img(W, H, px)
}

internal fun occN(g: PhotoModeler.Grid, u: Float, v: Float, w: Float): Boolean {
    val x = (u * g.nx).toInt(); val y = (v * g.ny).toInt(); val z = (w * g.nz).toInt()
    return g.on(x, y, z)
}

internal fun volumeIoU(a: PhotoModeler.Grid, b: PhotoModeler.Grid): Float {
    var i = 0; var u = 0
    val n = 48
    for (z in 0 until n) for (y in 0 until n) for (x in 0 until n) {
        val p = occN(a, (x + .5f) / n, (y + .5f) / n, (z + .5f) / n)
        val q = occN(b, (x + .5f) / n, (y + .5f) / n, (z + .5f) / n)
        if (p && q) i++; if (p || q) u++
    }
    return if (u == 0) 0f else i.toFloat() / u
}

fun white(x: Int, y: Int): Int { val n = ((x * 7919 + y * 104729) % 9) - 4; val v = 248 + n; return (0xFF shl 24) or (v shl 16) or (v shl 8) or v }

fun main() {
    val sofa = 0xFF5B7086.toInt(); val legs = 0xFF2E2B28.toInt()
    // 1. canapé de trois quarts
    run {
        val img = render("canape", 2.2f, 0.9f, 0.85f, sofa, sofa, 28f, 14f, 420, 300, ::white)
        val cut = PhotoModeler.cutout(img)
        check("détourage trouvé", cut != null)
        cut!!
        println("   qualité ${"%.2f".format(cut.quality)}  cadre ${cut.bw}×${cut.bh}  couleur ${Integer.toHexString(cut.main)}")
        check("détourage net (> 0,7)", cut.quality > 0.7f)
        check("ombre douce écartée (cadre ≤ 80 % de la hauteur)", cut.bh < 300 * 0.8f)
        val t0 = System.currentTimeMillis()
        val m = PhotoModeler.model(img, cut, { w -> partsOf("canape", w, 0.9f, 0.85f, sofa, legs) }, 1.9f, 0.9f, 0.85f)
        println("   ${System.currentTimeMillis() - t0} ms · angle ${m.yaw}° plongée ${m.pitch}° · ${"%.2f".format(m.w)} × ${"%.2f".format(m.d)} × ${"%.2f".format(m.h)} m · ressemblance ${"%.2f".format(m.fit)} · ${m.mesh.triangles} triangles")
        check("angle retrouvé (|28°| ± 10°)", abs(abs(m.yaw) - 28f) <= 10f)
        check("largeur adaptée aux proportions (2,2 m ± 12 %)", abs(m.w - 2.2f) / 2.2f < 0.12f)
        check("hauteur conservée", abs(m.h - 0.85f) < 0.06f)
        check("taillé d'après la photo", m.carved)
        check("maillage assez fin", m.mesh.triangles in 2000..200000)
        check("une couleur par sommet", m.mesh.batches.all { it.stride == 9 })
        val truth = PhotoModeler.template(partsOf("canape", 2.2f, 0.9f, 0.85f, sofa, legs), 2.2f, 0.85f, 0.9f, 64)
        val io = volumeIoU(m.voxels!!, truth)
        println("   volume commun avec le vrai canapé : ${"%.2f".format(io)}")
        check("volume proche du vrai (> 0,6)", io > 0.6f)
        // couleurs des sommets du haut ≈ tissu, du bas ≈ pieds
        val d = m.mesh.batches[0].data
        var rTop = 0f; var gTop = 0f; var bTop = 0f; var nTop = 0
        var i = 0
        while (i < d.size) { if (d[i + 1] > 0.4f) { rTop += d[i + 6]; gTop += d[i + 7]; bTop += d[i + 8]; nTop++ }; i += 9 }
        val top = (0xFF shl 24) or (((rTop / nTop) * 255).toInt() shl 16) or (((gTop / nTop) * 255).toInt() shl 8) or ((bTop / nTop) * 255).toInt()
        println("   couleur moyenne du dessus ${Integer.toHexString(top)}")
        check("couleur du tissu reprise", ColorTools.dist(top, sofa) < 60f)
        // normales sortantes : en haut du modèle, la normale moyenne monte
        var ny = 0f; i = 0
        while (i < d.size) { if (d[i + 1] > 0.97f) ny += d[i + 4]; i += 9 }
        check("normales vers l'extérieur", ny > 0f)
        // fichier v2
        val f = java.io.File.createTempFile("p3m", ".p3m")
        m.mesh.save(f)
        val back = MeshData.load(f)
        check("enregistrement avec couleurs par sommet", back != null && back.batches[0].stride == 9 && back.batches[0].data.size == d.size)
        f.delete()
    }
    // 2. table basse de face : pieds aux coins, vide au centre
    run {
        val wood = 0xFFB98A5E.toInt()
        val img = render("table_basse", 1.1f, 0.6f, 0.42f, wood, legs, 0f, 6f, 400, 260, ::white)
        val cut = PhotoModeler.cutout(img)!!
        val m = PhotoModeler.model(img, cut, { w -> partsOf("table_basse", w, 0.6f, 0.42f, wood, legs) }, 1.1f, 0.6f, 0.42f)
        val g = m.voxels!!
        var centre = 0; var coins = 0
        for (z in 0 until g.nz) for (x in 0 until g.nx) for (y in 0 until g.ny / 5) {
            if (!g.on(x, y, z)) continue
            val fx = (x + .5f) / g.nx; val fz = (z + .5f) / g.nz
            if (abs(fx - 0.5f) < 0.2f && abs(fz - 0.5f) < 0.2f) centre++ else coins++
        }
        println("   table : angle ${m.yaw}° · bas : $coins voxels aux coins, $centre au centre")
        check("pieds de table conservés", coins > 0)
        check("vide sous le plateau", centre < coins / 3 + 1)
    }
    // 3. PNG détouré (transparence)
    run {
        val img = render("fauteuil", 0.85f, 0.85f, 0.85f, 0xFFC0714A.toInt(), legs, -20f, 10f, 300, 300, ::white, alpha = true, shadow = false)
        val cut = PhotoModeler.cutout(img)
        check("PNG transparent détouré", cut != null && cut.quality > 0.8f)
    }
    // 4. photo d'ambiance (fond chargé) : mauvaise note
    run {
        fun busy(x: Int, y: Int): Int { val v = ((sin(x * 0.11) * cos(y * 0.07) + 1) * 90 + ((x * 31 + y * 17) % 50)).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (v shl 16) or (((v * 7) % 256) shl 8) or ((255 - v)) }
        val room = render("canape", 2.2f, 0.9f, 0.85f, sofa, legs, 20f, 10f, 420, 300, ::busy)
        val prod = render("canape", 2.2f, 0.9f, 0.85f, sofa, legs, 20f, 10f, 420, 300, ::white)
        val parts = partsOf("canape", 2.0f, 0.9f, 0.85f, sofa, legs)
        val a = PhotoModeler.rate(prod, parts, 2.0f, 0.9f, 0.85f, sofa)
        val b = PhotoModeler.rate(room, parts, 2.0f, 0.9f, 0.85f, sofa)
        println("   note fiche produit ${"%.2f".format(a)} · photo d'ambiance ${"%.2f".format(b)}")
        check("la fiche produit est préférée", a > b + 0.15f)
        val lampe = render("lampadaire", 0.4f, 0.4f, 1.6f, 0xFFC9A54C.toInt(), legs, 0f, 5f, 260, 420, ::white)
        val c = PhotoModeler.rate(lampe, parts, 2.0f, 0.9f, 0.85f, sofa)
        println("   lampadaire noté comme canapé : ${"%.2f".format(c)}")
        check("un autre meuble est moins bien noté", a > c + 0.1f)
    }
    // 5. tous les types de meubles se modélisent sans erreur
    run {
        var n = 0; var bad = ArrayList<String>()
        for (t in FurnitureCatalog.types) {
            if (t.category == "Extérieur" || t.id.startsWith("escalier")) continue
            val img = render(t.id, t.w, t.d, t.h, t.color, t.color2, 22f, 12f, 200, 200, ::white)
            val cut = PhotoModeler.cutout(img)
            if (cut == null) { bad.add(t.id + " (détourage)"); continue }
            try {
                val m = PhotoModeler.model(img, cut, { w -> partsOf(t.id, w, t.d, t.h, t.color, t.color2) }, t.w, t.d, t.h, res = 40)
                if (m.mesh.triangles < 12 || m.w <= 0f || m.h <= 0f) bad.add(t.id)
                n++
            } catch (e: Exception) { bad.add(t.id + " " + e) }
        }
        println("   $n types modélisés ; problèmes : $bad")
        check("tous les types intérieurs se modélisent", bad.isEmpty())
    }
    println(if (fails == 0) "TOUS LES TESTS PHOTO → 3D PASSENT" else "$fails ÉCHEC(S)")
}
