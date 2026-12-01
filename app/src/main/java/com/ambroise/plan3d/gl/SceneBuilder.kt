package com.ambroise.plan3d.gl

import android.opengl.Matrix
import com.ambroise.plan3d.model.FixtureCatalog
import com.ambroise.plan3d.model.FurnitureCatalog
import com.ambroise.plan3d.model.Mount
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.OpeningType
import com.ambroise.plan3d.model.Part
import com.ambroise.plan3d.model3d.ModelStore
import com.ambroise.plan3d.model.Project
import com.ambroise.plan3d.model.Outdoor
import com.ambroise.plan3d.model.Vec2
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

/**
 * Une forme à dessiner : matrice modèle (T·R·S du cube ou du cylindre unité), couleur, surbrillance.
 * size = dimensions réelles (pour plaquer la matière), texOff = décalage de la matière (murs continus).
 */
class Box3(
    val model: FloatArray, val color: Int, val alpha: Float, val highlight: Boolean,
    val shape: Int = Part.BOX,
    val tex: String? = null,
    val texScale: Float = 0.5f,
    val size: FloatArray? = null,
    val texOff: FloatArray? = null,
    val emissive: Boolean = false,
    val shadow: Boolean = false
)

/** Triangles (position + normale) d'une même couleur ; la matière est plaquée en coordonnées du monde. */
class MeshBatch(val color: Int, val data: FloatArray, val tex: String? = null, val texScale: Float = 1f) {
    val vertexCount: Int get() = data.size / 6
}

/** Modèle 3D importé placé dans la scène (maillage normalisé, mis à l'échelle w × h × d). */
class ModelInst(val model: FloatArray, val key: String, val highlight: Boolean, val w: Float, val h: Float, val d: Float)

/** lights = positions (x, y, z) des lampes allumées en vue de nuit. */
class SceneData(
    val boxes: List<Box3>, val meshes: List<MeshBatch>, val version: Int,
    val lights: FloatArray = FloatArray(0), val models: List<ModelInst> = emptyList()
) {
    companion object {
        val EMPTY = SceneData(emptyList(), emptyList(), -1)
    }
}

object SceneBuilder {
    private var counter = 0

    private fun box(cx: Float, cy: Float, cz: Float, angleDeg: Float, sx: Float, sy: Float, sz: Float): FloatArray {
        val m = FloatArray(16)
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, cx, cy, cz)
        Matrix.rotateM(m, 0, -angleDeg, 0f, 1f, 0f)
        Matrix.scaleM(m, 0, sx, sy, sz)
        return m
    }

    private fun outdoorWall(p: Project, w: com.ambroise.plan3d.model.Wall, ang: Float, boxes: ArrayList<Box3>) {
        val h = Outdoor.wallHeight(p, w)
        val len = w.length
        val mid = (w.a + w.b) * 0.5f
        when (w.kind) {
            "cloture" -> {
                val n = maxOf(1, kotlin.math.ceil(len / 2.5f).toInt())
                for (k in 0..n) {
                    val q = w.a + (w.b - w.a) * (k.toFloat() / n)
                    boxes.add(Box3(box(q.x, h / 2f, q.y, ang, 0.08f, h, 0.08f), 0xFF34373B.toInt(), 1f, false, shadow = true))
                }
                for (k in 0 until n) {
                    val q = w.a + (w.b - w.a) * ((k + 0.5f) / n)
                    val seg = len / n - 0.08f
                    // panneau à lames horizontales
                    val slats = maxOf(3, (h / 0.18f).toInt())
                    for (j in 0 until slats) {
                        val y = 0.08f + (h - 0.12f) * (j + 0.5f) / slats
                        boxes.add(Box3(box(q.x, y, q.y, ang, seg, (h - 0.12f) / slats * 0.8f, 0.03f), 0xFF4A4E53.toInt(), 1f, false, shadow = true))
                    }
                }
            }
            "muret" -> {
                boxes.add(Box3(box(mid.x, (h - 0.05f) / 2f, mid.y, ang, len, h - 0.05f, w.thickness), 0xFFB9AE9E.toInt(), 1f, false,
                    tex = "b:pierre", texScale = 1.2f, size = floatArrayOf(len, h - 0.05f, w.thickness), shadow = true))
                boxes.add(Box3(box(mid.x, h - 0.025f, mid.y, ang, len + 0.04f, 0.05f, w.thickness + 0.06f), 0xFFE9E4DA.toInt(), 1f, false, shadow = true))
            }
            "haie" -> boxes.add(Box3(box(mid.x, h / 2f, mid.y, ang, len, h, w.thickness), 0xFF4F7F3F.toInt(), 1f, false,
                tex = "b:herbe", texScale = 0.7f, size = floatArrayOf(len, h, w.thickness), shadow = true))
            "soutenement" -> boxes.add(Box3(box(mid.x, h / 2f, mid.y, ang, len, h, w.thickness), 0xFFB5B2AC.toInt(), 1f, false,
                tex = "b:beton", texScale = 1.5f, size = floatArrayOf(len, h, w.thickness), shadow = true))
        }
    }

    /** Ajoute un prisme (polygone extrudé de y0 à y1) ; altitudes facultatives pour le dessus. */
    private fun prism(pts: List<Vec2>, y0: Float, y1: Float, color: Int, tex: String?, scale: Float, meshes: ArrayList<MeshBatch>, alts: List<Float>? = null, sides: Boolean = true) {
        if (pts.size < 3) return
        val d = ArrayList<Float>()
        fun v(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float) { d.add(x); d.add(y); d.add(z); d.add(nx); d.add(ny); d.add(nz) }
        val idx = Geo.triangulate(pts)
        for (i in idx) {
            val q = pts[i]
            v(q.x, y1 + (alts?.getOrNull(i) ?: 0f), q.y, 0f, 1f, 0f)
        }
        if (sides) {
            for (i in pts.indices) {
                val a = pts[i]
                val bb = pts[(i + 1) % pts.size]
                val e = (bb - a).normalized()
                val nx = e.y
                val nz = -e.x
                val ta = y1 + (alts?.getOrNull(i) ?: 0f)
                val tb = y1 + (alts?.getOrNull((i + 1) % pts.size) ?: 0f)
                if (ta - y0 < 0.002f && tb - y0 < 0.002f) continue
                v(a.x, y0, a.y, nx, 0f, nz); v(bb.x, y0, bb.y, nx, 0f, nz); v(bb.x, tb, bb.y, nx, 0f, nz)
                v(a.x, y0, a.y, nx, 0f, nz); v(bb.x, tb, bb.y, nx, 0f, nz); v(a.x, ta, a.y, nx, 0f, nz)
            }
        }
        meshes.add(MeshBatch(color, d.toFloatArray(), tex, scale))
    }

    private fun hash01(i: Int, seed: Int): Float {
        var h = i * 374761393 + seed * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
    }

    /** Zones d'extérieur : terrain, terrasses, piscines, pelouses, massifs, potagers, allées, bassins, dalles. */
    private fun buildZones(p: Project, boxes: ArrayList<Box3>, meshes: ArrayList<MeshBatch>) {
        for (z in p.zones) {
            if (z.points.size < 3) continue
            when (z.type) {
                "terrain" -> {
                    val sloped = z.alts.any { kotlin.math.abs(it) > 0.005f }
                    prism(z.points, 0f, 0.004f, 0xFFA5C985.toInt(), "b:herbe", 2.0f, meshes, if (sloped) z.alts else null, sides = false)
                    if (sloped) {
                        // talus : bords du terrain en terre
                        val d = ArrayList<Float>()
                        for (i in z.points.indices) {
                            val a = z.points[i]; val bb = z.points[(i + 1) % z.points.size]
                            val ta = z.alt(i); val tb = z.alt((i + 1) % z.points.size)
                            val e = (bb - a).normalized()
                            for (q in floatArrayOf(a.x, 0f, a.y, bb.x, 0f, bb.y, bb.x, tb, bb.y, a.x, 0f, a.y, bb.x, tb, bb.y, a.x, ta, a.y).toList().chunked(3)) {
                                d.add(q[0]); d.add(q[1]); d.add(q[2]); d.add(e.y); d.add(0f); d.add(-e.x)
                            }
                        }
                        meshes.add(MeshBatch(0xFF8A6A4A.toInt(), d.toFloatArray(), "b:terre", 1.5f))
                    }
                }
                "terrasse" -> {
                    val (tex, col) = when (z.material) {
                        "composite" -> "b:composite" to 0xFF7A6E66.toInt()
                        "dalles" -> "b:dalles" to 0xFFD8C7A8.toInt()
                        "carrelage" -> "b:carrelage" to 0xFFE6E0D6.toInt()
                        "beton" -> "b:beton" to 0xFFD0CCC4.toInt()
                        else -> "b:bois_terrasse" to 0xFF9A7452.toInt()
                    }
                    prism(z.points, 0f, maxOf(0.02f, z.height), col, tex, if (tex == "b:carrelage") 1.2f else 1.8f, meshes)
                }
                "piscine" -> {
                    if (z.border > 0f) {
                        val (tex, col) = when (z.material) {
                            "bois" -> "b:bois_terrasse" to 0xFF9A7452.toInt()
                            "composite" -> "b:composite" to 0xFF7A6E66.toInt()
                            else -> "b:dalles" to 0xFFD8C7A8.toInt()
                        }
                        prism(Geo.offsetPolygon(z.points, z.border), 0f, 0.05f, col, tex, 1.2f, meshes)
                    }
                    prism(Geo.offsetPolygon(z.points, 0.3f), 0f, 0.065f, 0xFFF1EEE8.toInt(), null, 1f, meshes)
                    prism(z.points, 0f, 0.07f, 0xFF4FA3C7.toInt(), "b:eau", 2.0f, meshes)
                    if (z.stairs) {
                        val bb = com.ambroise.plan3d.model.Bounds.of(z.points)
                        if (bb != null) {
                            val sw = minOf(1.6f, bb.width * 0.35f, bb.height * 0.6f)
                            for (k in 0 until 3) {
                                val x = bb.minX + 0.35f + k * 0.3f + 0.15f
                                if (Geo.pointInPolygon(Vec2(x, bb.center.y), z.points)) {
                                    boxes.add(Box3(box(x, 0.072f, bb.center.y, 0f, 0.28f, 0.004f, sw), 0xFFDDF2F8.toInt(), 0.55f, false))
                                }
                            }
                        }
                    }
                }
                "pelouse" -> prism(z.points, 0f, 0.012f, if (z.material == "synthetique") 0xFF7DBA55.toInt() else 0xFF9CC07A.toInt(), "b:herbe", 1.6f, meshes, sides = false)
                "massif", "potager" -> {
                    val pot = z.type == "potager"
                    prism(z.points, 0f, if (pot) 0.15f else 0.06f, 0xFF6B4E35.toInt(), "b:terre", 1.2f, meshes)
                    val bb = com.ambroise.plan3d.model.Bounds.of(z.points) ?: continue
                    var n = 0
                    var y = bb.minY + 0.25f
                    var row = 0
                    while (y < bb.maxY - 0.1f && n < 140) {
                        var x = bb.minX + if (pot) 0.2f else (if (row % 2 == 0) 0.25f else 0.5f)
                        while (x < bb.maxX - 0.1f && n < 140) {
                            val jx = if (pot) 0f else (hash01(n, z.id.toInt()) - 0.5f) * 0.2f
                            val jy = if (pot) 0f else (hash01(n, z.id.toInt() + 7) - 0.5f) * 0.2f
                            val q = Vec2(x + jx, y + jy)
                            if (Geo.pointInPolygon(q, z.points)) {
                                val r = if (pot) 0.18f else 0.3f + hash01(n, 3) * 0.2f
                                val hh = if (pot) 0.18f else 0.25f + hash01(n, 5) * 0.35f
                                val col = if (pot) 0xFF5E8F45.toInt() else listOf(0xFF4E7A3E, 0xFF6A9A4A, 0xFFB8577A, 0xFFE0B040, 0xFF8E6FB8)[(hash01(n, 9) * 5).toInt().coerceIn(0, 4)].toInt()
                                val base = if (pot) 0.15f else 0.06f
                                boxes.add(Box3(box(q.x, base + hh / 2f, q.y, 0f, r, hh, r), col, 1f, false, shape = Part.CYL, shadow = true))
                                n++
                            }
                            x += if (pot) 0.3f else 0.5f
                        }
                        y += if (pot) 0.4f else 0.45f
                        row++
                    }
                }
                "allee" -> {
                    val (tex, col, sc) = when (z.material) {
                        "dalles" -> Triple("b:dalles", 0xFFD8C7A8.toInt(), 1.2f)
                        "paves" -> Triple("b:paves", 0xFFA8A49E.toInt(), 1.0f)
                        "beton" -> Triple("b:beton", 0xFFC9C3B8.toInt(), 2.0f)
                        else -> Triple("b:gravier", 0xFFD9D2C3.toInt(), 0.8f)
                    }
                    prism(z.points, 0f, 0.02f, col, tex, sc, meshes)
                }
                "bassin" -> {
                    prism(Geo.offsetPolygon(z.points, 0.25f), 0f, 0.1f, 0xFFB9AE9E.toInt(), "b:pierre", 1.0f, meshes)
                    prism(z.points, 0f, 0.105f, 0xFF3E7F98.toInt(), "b:eau", 1.5f, meshes, sides = false)
                }
                "dalle" -> prism(z.points, 0f, maxOf(0.02f, z.depth), 0xFFD0CCC4.toInt(), "b:beton", 2.0f, meshes)
            }
        }
    }

    fun build(p: Project, wallsCut: Boolean, ceiling: Boolean, selectedFurniture: Long, showFixtures: Boolean = true, selectedFixture: Long = -1L): SceneData {
        val boxes = ArrayList<Box3>()
        val meshes = ArrayList<MeshBatch>()
        val H = p.wallHeight
        val cutH = if (wallsCut) min(1.05f, H) else H

        // Sol extérieur (gazon pour un projet d'extérieur)
        val b = p.bounds()
        val gc = b?.center ?: Vec2(0f, 0f)
        val gw = (b?.width ?: 0f) + 30f
        val gd = (b?.height ?: 0f) + 30f
        if (p.exterior) {
            boxes.add(Box3(box(gc.x, -0.03f, gc.y, 0f, gw, 0.04f, gd), 0xFF9CC07A.toInt(), 1f, false,
                tex = "b:herbe", texScale = 2.5f, size = floatArrayOf(gw, 0.04f, gd)))
        } else {
            boxes.add(Box3(box(gc.x, -0.03f, gc.y, 0f, gw, 0.04f, gd), 0xFFE7E3DC.toInt(), 1f, false))
        }
        buildZones(p, boxes, meshes)

        // Murs, découpés autour des portes et fenêtres
        for (w in p.walls) {
            val len = w.length
            if (len < 0.02f) continue
            val dir = w.dir
            val ang = Geo.deg(atan2(dir.y, dir.x))
            if (w.kind != "mur") {
                outdoorWall(p, w, ang, boxes)
                continue
            }
            val ops = p.openings.filter { it.wallId == w.id }.sortedBy { it.t }
            val ext = w.thickness / 2f
            fun piece(s0: Float, s1: Float, y0: Float, y1: Float, color: Int, alpha: Float = 1f, thick: Float = w.thickness) {
                if (s1 - s0 < 0.002f || y1 - y0 < 0.002f) return
                val mid = w.a + dir * ((s0 + s1) / 2f)
                val isWall = color == p.wallColor && thick == w.thickness
                val tex = if (isWall) p.wallTexture else null
                boxes.add(Box3(
                    box(mid.x, (y0 + y1) / 2f, mid.y, ang, s1 - s0, y1 - y0, thick), color, alpha, false,
                    tex = tex, texScale = p.wallTexScale,
                    size = if (tex != null) floatArrayOf(s1 - s0, y1 - y0, thick) else null,
                    texOff = if (tex != null) floatArrayOf((s0 + s1) / 2f, (y0 + y1) / 2f, 0f) else null
                ))
            }
            var cursor = -ext
            for (o in ops) {
                val c = o.t * len
                val s0 = max(cursor, c - o.width / 2f)
                val s1 = min(len + ext, c + o.width / 2f)
                piece(cursor, s0, 0f, cutH, p.wallColor)
                val bottom = if (o.type == OpeningType.DOOR) 0f else o.sill
                val top = min(H, bottom + o.height)
                if (bottom > 0f) piece(s0, s1, 0f, min(bottom, cutH), p.wallColor)
                if (top < cutH) piece(s0, s1, top, cutH, p.wallColor)
                if (o.type == OpeningType.WINDOW) {
                    val gy1 = min(top, cutH)
                    if (gy1 > bottom) {
                        piece(s0, s1, bottom, bottom + 0.03f, 0xFFFFFFFF.toInt(), 1f, w.thickness + 0.04f)
                        piece(s0, s1, bottom, gy1, 0xFF9EC9DE.toInt(), 0.35f, 0.02f)
                    }
                } else {
                    val leafTop = min(top, cutH)
                    piece(s0, s0 + 0.04f, 0f, leafTop, 0xFFFFFFFF.toInt(), 1f, w.thickness + 0.02f)
                    piece(s1 - 0.04f, s1, 0f, leafTop, 0xFFFFFFFF.toInt(), 1f, w.thickness + 0.02f)
                }
                cursor = max(cursor, s1)
            }
            piece(cursor, len + ext, 0f, cutH, p.wallColor)
        }

        // Sols (et plafonds) de chaque pièce
        val floorData = ArrayList<Float>()
        val ceilData = ArrayList<Float>()
        for (face in p.rooms()) {
            val idx = Geo.triangulate(face.points)
            for (i in idx) {
                val q: Vec2 = face.points[i]
                floorData.add(q.x); floorData.add(0.002f); floorData.add(q.y)
                floorData.add(0f); floorData.add(1f); floorData.add(0f)
                if (ceiling) {
                    ceilData.add(q.x); ceilData.add(H); ceilData.add(q.y)
                    ceilData.add(0f); ceilData.add(-1f); ceilData.add(0f)
                }
            }
        }
        if (floorData.isNotEmpty()) meshes.add(MeshBatch(p.floorColor, floorData.toFloatArray(), p.floorTexture, p.floorTexScale))
        if (ceilData.isNotEmpty()) meshes.add(MeshBatch(0xFFF7F6F3.toInt(), ceilData.toFloatArray()))

        // Meubles, pièce par pièce
        val lights = ArrayList<Float>()
        val models = ArrayList<ModelInst>()
        for (f in p.furniture) {
            val hl = f.id == selectedFurniture
            val mid = f.model
            if (mid != null && ModelStore.exists(mid)) {
                val m = FloatArray(16)
                Matrix.setIdentityM(m, 0)
                Matrix.translateM(m, 0, f.x, f.elevation, f.y)
                Matrix.rotateM(m, 0, -f.rotation, 0f, 1f, 0f)
                Matrix.scaleM(m, 0, f.w, f.h, f.d)
                models.add(ModelInst(m, mid, hl, f.w, f.h, f.d))
                continue
            }
            val lamp = FurnitureCatalog.lightOf(f)
            if (lamp != null) {
                val q = f.localToPlan(lamp[0], lamp[2])
                lights.add(q.x); lights.add(f.elevation + lamp[1]); lights.add(q.y)
            }
            val lampColor = if (lamp != null) f.color2 else 0
            for (part in FurnitureCatalog.parts(f)) {
                val pos = f.localToPlan(part.cx, part.cz)
                boxes.add(Box3(
                    box(pos.x, f.elevation + part.cy, pos.y, f.rotation + part.ry, part.sx, part.sy, part.sz), part.color, part.alpha, hl,
                    shape = part.shape, tex = part.tex, texScale = part.texScale,
                    size = if (part.tex != null) floatArrayOf(part.sx, part.sy, part.sz) else null,
                    emissive = lamp != null && part.color == lampColor,
                    shadow = part.alpha > 0.99f && part.sy > 0.02f
                ))
            }
        }

        // Éléments techniques et muraux
        if (showFixtures) {
            for (fx0 in p.fixtures) {
                val fx = fx0.copy()
                when (fx.mount) {
                    Mount.CEILING -> fx.z = H - fx.h / 2f
                    Mount.FLOOR -> { fx.h = H; fx.z = H / 2f }
                    Mount.WALL -> {}
                }
                if (wallsCut && fx.z - fx.h / 2f > cutH) continue
                val hl = fx.id == selectedFixture
                if (fx.type == "plafonnier" || fx.type == "spot") {
                    lights.add(fx.x); lights.add(fx.z - fx.h / 2f - 0.05f); lights.add(fx.y)
                }
                val glow = fx.type == "plafonnier" || fx.type == "spot"
                for (part in FixtureCatalog.parts(fx)) {
                    val pos = fx.localToPlan(part.cx, part.cz)
                    boxes.add(Box3(box(pos.x, fx.z + part.cy, pos.y, fx.rotation, part.sx, part.sy, part.sz), part.color, part.alpha, hl, emissive = glow))
                }
            }
        }

        counter++
        return SceneData(boxes, meshes, counter, lights.toFloatArray(), models)
    }
}
