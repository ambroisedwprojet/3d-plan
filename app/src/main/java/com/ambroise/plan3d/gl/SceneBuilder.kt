package com.ambroise.plan3d.gl

import android.opengl.Matrix
import com.ambroise.plan3d.model.FixtureCatalog
import com.ambroise.plan3d.model.FurnitureCatalog
import com.ambroise.plan3d.model.Mount
import com.ambroise.plan3d.model.Finish
import com.ambroise.plan3d.model.Geo
import com.ambroise.plan3d.model.OpeningType
import com.ambroise.plan3d.model.Part
import com.ambroise.plan3d.model3d.ModelStore
import com.ambroise.plan3d.model.Project
import com.ambroise.plan3d.model.Outdoor
import com.ambroise.plan3d.model.Pool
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
    val shadow: Boolean = false,
    /** Effet : 3 = image projetée (écran allumé, sans éclairage). */
    val fx: Int = 0
)

/**
 * Triangles (position + normale) d'une même couleur ; la matière est plaquée en coordonnées du monde.
 * fx : effet en mode cinéma (1 = surface de l'eau animée, 2 = reflets de lumière au fond d'une piscine).
 */
class MeshBatch(val color: Int, val data: FloatArray, val tex: String? = null, val texScale: Float = 1f, val alpha: Float = 1f, val fx: Int = 0) {
    val vertexCount: Int get() = data.size / 6
}

/** Modèle 3D importé placé dans la scène (maillage normalisé, mis à l'échelle w × h × d). */
class ModelInst(val model: FloatArray, val key: String, val highlight: Boolean, val w: Float, val h: Float, val d: Float)

/** lights = positions (x, y, z) des lampes allumées en vue de nuit. */
class SceneData(
    val boxes: List<Box3>, val meshes: List<MeshBatch>, val version: Int,
    val lights: FloatArray = FloatArray(0), val models: List<ModelInst> = emptyList(),
    /** Couleur (r, g, b) de chaque lampe ; chaude par défaut. */
    val lightColors: FloatArray = FloatArray(0)
) {
    companion object {
        val EMPTY = SceneData(emptyList(), emptyList(), -1)
    }
}

/** Réglages de construction de la scène. */
class SceneOptions(
    /** Piscine dont un équipement est surligné, et numéro de cet équipement. */
    val poolZone: Long = -1L,
    val poolEquip: Int = -1,
    /** Les murs portent ombre (mode cinéma : taches de soleil par les fenêtres). */
    val wallShadows: Boolean = false,
    /** Séance : écrans allumés (image de film) ; les lampes s'éteignent et seul l'écran éclaire. */
    val screenOn: Boolean = false
) {
    companion object { val DEFAULT = SceneOptions() }
}

object SceneBuilder {
    private var counter = 0
    /** Marqueur « surface de mur » (jamais une vraie couleur : transparente). */
    private const val WALL = 0x00010203

    /** Nouveau numéro de version (force le renvoi des sols à la carte graphique). */
    fun nextVersion(): Int = ++counter

    /** Même scène avec des surfaces en plus (carte d'ensoleillement…). */
    fun withMeshes(s: SceneData, extra: List<MeshBatch>): SceneData =
        SceneData(s.boxes, s.meshes + extra, nextVersion(), s.lights, s.models, s.lightColors)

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
    /** Trous à percer dans une surface pour les piscines qu'elle contient. */
    private var poolHoles: List<List<Vec2>> = emptyList()

    private fun holesIn(pts: List<Vec2>): List<List<Vec2>> = poolHoles.filter { h -> h.all { Geo.pointInPolygon(it, pts) } }

    private fun prism(pts: List<Vec2>, y0: Float, y1: Float, color: Int, tex: String?, scale: Float, meshes: ArrayList<MeshBatch>, alts: List<Float>? = null, sides: Boolean = true) {
        if (pts.size < 3) return
        val d = ArrayList<Float>()
        fun v(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float) { d.add(x); d.add(y); d.add(z); d.add(nx); d.add(ny); d.add(nz) }
        val holes = holesIn(pts)
        if (holes.isEmpty()) {
            val idx = Geo.triangulate(pts)
            for (i in idx) {
                val q = pts[i]
                v(q.x, y1 + (alts?.getOrNull(i) ?: 0f), q.y, 0f, 1f, 0f)
            }
        } else {
            var poly: List<Vec2> = pts
            var idx: List<Int> = Geo.triangulate(pts)
            for (h in holes) { val r = Geo.withHole(poly, h); poly = r.first; idx = r.second }
            // altitude : celle du sommet d'origine le plus proche
            for (i in idx) {
                val q = poly[i]
                val k = pts.indices.minByOrNull { pts[it].dist(q) } ?: 0
                val alt = if (q.dist(pts[k]) < 1e-3f) (alts?.getOrNull(k) ?: 0f) else 0f
                v(q.x, y1 + alt, q.y, 0f, 1f, 0f)
            }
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
    private var opts = SceneOptions.DEFAULT

    private fun buildZones(p: Project, boxes: ArrayList<Box3>, meshes: ArrayList<MeshBatch>, lights: ArrayList<Float>, lightCols: ArrayList<Float>) {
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
                "piscine" -> PoolBuilder.build(z, boxes, meshes, lights, lightCols, if (z.id == opts.poolZone) opts.poolEquip else -1)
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

    /**
     * Construit la scène. Les niveaux au-dessus du niveau actif sont masqués sauf si [allLevels].
     */
    fun build(p: Project, wallsCut: Boolean, ceiling: Boolean, selectedFurniture: Long, showFixtures: Boolean = true, selectedFixture: Long = -1L, allLevels: Boolean = false, options: SceneOptions = SceneOptions.DEFAULT): SceneData {
        opts = options
        val boxes = ArrayList<Box3>()
        val meshes = ArrayList<MeshBatch>()
        val lights = ArrayList<Float>()
        val models = ArrayList<ModelInst>()

        // Sol extérieur (gazon pour un projet d'extérieur)
        val b = p.bounds()
        val gc = b?.center ?: Vec2(0f, 0f)
        val gw = (b?.width ?: 0f) + 30f
        val gd = (b?.height ?: 0f) + 30f
        val lightCols = ArrayList<Float>()
        poolHoles = p.zones.filter { it.type == "piscine" && it.points.size >= 3 && Pool.implantation(it) != "horssol" }.map { it.points }
        val outdoor = p.exterior || p.zones.isNotEmpty()
        if (poolHoles.isNotEmpty()) {
            val rect = listOf(Vec2(gc.x - gw / 2f, gc.y - gd / 2f), Vec2(gc.x + gw / 2f, gc.y - gd / 2f), Vec2(gc.x + gw / 2f, gc.y + gd / 2f), Vec2(gc.x - gw / 2f, gc.y + gd / 2f))
            prism(rect, -0.05f, -0.01f, if (outdoor) 0xFF9CC07A.toInt() else 0xFFE7E3DC.toInt(), if (outdoor) "b:herbe" else null, 2.5f, meshes, sides = false)
        } else if (outdoor) {
            boxes.add(Box3(box(gc.x, -0.03f, gc.y, 0f, gw, 0.04f, gd), 0xFF9CC07A.toInt(), 1f, false,
                tex = "b:herbe", texScale = 2.5f, size = floatArrayOf(gw, 0.04f, gd)))
        } else {
            boxes.add(Box3(box(gc.x, -0.03f, gc.y, 0f, gw, 0.04f, gd), 0xFFE7E3DC.toInt(), 1f, false))
        }
        buildZones(p, boxes, meshes, lights, lightCols)

        p.ensureLevels()
        for (li in p.levels.indices) {
            if (li > p.activeLevel && !allLevels) continue
            val active = li == p.activeLevel
            buildLevel(p, li, boxes, meshes, lights, lightCols, models,
                wallsCut && active, ceiling && active, if (active) selectedFurniture else -1L, showFixtures, if (active) selectedFixture else -1L)
        }

        counter++
        while (lightCols.size < lights.size) { lightCols.add(1f); lightCols.add(0.8f); lightCols.add(0.55f) }
        return SceneData(boxes, meshes, counter, lights.toFloatArray(), models, lightCols.toFloatArray())
    }

    /** Trémies : contours des escaliers du niveau du dessous qui montent jusqu'à ce niveau. */
    private fun stairHoles(p: Project, li: Int): List<List<Vec2>> {
        if (li == 0) return emptyList()
        val below = li - 1
        val y0 = p.level(below).elevation
        val top = p.level(li).elevation
        return p.furnitureOf(below).filter { it.type.startsWith("escalier") && y0 + it.elevation + it.h >= top - 0.3f }.map { it.corners() }
    }

    private fun buildLevel(
        p: Project, li: Int, boxes: ArrayList<Box3>, meshes: ArrayList<MeshBatch>, lights: ArrayList<Float>, lightCols: ArrayList<Float>, models: ArrayList<ModelInst>,
        wallsCut: Boolean, ceiling: Boolean, selectedFurniture: Long, showFixtures: Boolean, selectedFixture: Long
    ) {
        val y0 = p.level(li).elevation
        val H = p.levelHeight(li)
        val cutH = if (wallsCut) min(1.05f, H) else H
        val walls = p.wallsOf(li)
        val openings = p.openingsOf(li)
        val faces = p.roomsOf(li)
        val styles = faces.map { p.styleOf(it, li) }
        val anyStyle = styles.any { it != null }
        /** Finition du côté d'un mur : style de la pièce qui s'y trouve, sinon celle du projet. */
        val facade = p.hasFacade && !p.exterior
        fun sideFinish(q: Vec2): Finish {
            if (!anyStyle && !facade) return p.wallFinish(null)
            for (i in faces.indices) if (Geo.pointInPolygon(q, faces[i].points)) return if (styles[i]?.hasWalls == true) p.wallFinish(styles[i]) else p.wallFinish(null)
            // côté extérieur d'un mur : la façade
            return if (facade) p.facadeFinish() else p.wallFinish(null)
        }
        val frame = p.frameColor ?: 0xFFFFFFFF.toInt()

        // Murs, découpés autour des portes et fenêtres
        for (w in walls) {
            val len = w.length
            if (len < 0.02f) continue
            val dir = w.dir
            val ang = Geo.deg(atan2(dir.y, dir.x))
            if (w.kind == "garde_corps") {
                railing(w, ang, y0, boxes)
                continue
            }
            if (w.kind != "mur") {
                outdoorWall(p, w, ang, boxes)
                continue
            }
            val ops = openings.filter { it.wallId == w.id }.sortedBy { it.t }
            val ext = w.thickness / 2f
            // les deux faces du mur peuvent appartenir à des pièces habillées différemment
            val nrm = dir.perp()
            val midW = w.a + dir * (len / 2f)
            val sideA = sideFinish(midW + nrm * (w.thickness / 2f + 0.06f))
            val sideB = sideFinish(midW - nrm * (w.thickness / 2f + 0.06f))
            val split = sideA.key != sideB.key
            fun piece(s0: Float, s1: Float, ya: Float, yb: Float, color: Int, alpha: Float = 1f, thick: Float = w.thickness) {
                if (s1 - s0 < 0.002f || yb - ya < 0.002f) return
                val mid = w.a + dir * ((s0 + s1) / 2f)
                val isWall = color == WALL && thick == w.thickness
                if (!isWall) {
                    boxes.add(Box3(box(mid.x, y0 + (ya + yb) / 2f, mid.y, ang, s1 - s0, yb - ya, thick), color, alpha, false))
                    return
                }
                val parts = if (split) listOf(sideA to nrm * (thick / 4f), sideB to nrm * (-thick / 4f)) else listOf(sideA to Vec2(0f, 0f))
                val t = if (split) thick / 2f else thick
                for ((fin, off) in parts) {
                    val tex = fin.texture
                    val c = mid + off
                    boxes.add(Box3(
                        box(c.x, y0 + (ya + yb) / 2f, c.y, ang, s1 - s0, yb - ya, t), fin.color, alpha, false,
                        tex = tex, texScale = fin.texScale,
                        size = if (tex != null) floatArrayOf(s1 - s0, yb - ya, t) else null,
                        texOff = if (tex != null) floatArrayOf((s0 + s1) / 2f, y0 + (ya + yb) / 2f, 0f) else null,
                        shadow = opts.wallShadows && li == 0
                    ))
                }
            }
            var cursor = -ext
            for (o in ops) {
                val c = o.t * len
                val s0 = max(cursor, c - o.width / 2f)
                val s1 = min(len + ext, c + o.width / 2f)
                piece(cursor, s0, 0f, cutH, WALL)
                val bottom = if (o.type == OpeningType.DOOR) 0f else o.sill
                val top = min(H, bottom + o.height)
                if (bottom > 0f) piece(s0, s1, 0f, min(bottom, cutH), WALL)
                if (top < cutH) piece(s0, s1, top, cutH, WALL)
                if (o.type == OpeningType.WINDOW) {
                    val gy1 = min(top, cutH)
                    if (gy1 > bottom) {
                        piece(s0, s1, bottom, bottom + 0.03f, frame, 1f, w.thickness + 0.04f)
                        // cadre de la fenêtre (côtés et linteau)
                        if (p.frameColor != null) {
                            piece(s0, s0 + 0.05f, bottom, gy1, frame, 1f, 0.07f)
                            piece(s1 - 0.05f, s1, bottom, gy1, frame, 1f, 0.07f)
                            piece(s0, s1, gy1 - 0.05f, gy1, frame, 1f, 0.07f)
                            if (s1 - s0 > 1.6f) piece((s0 + s1) / 2f - 0.025f, (s0 + s1) / 2f + 0.025f, bottom, gy1, frame, 1f, 0.06f)
                        }
                        piece(s0, s1, bottom, gy1, 0xFF9EC9DE.toInt(), 0.35f, 0.02f)
                    }
                } else {
                    val leafTop = min(top, cutH)
                    piece(s0, s0 + 0.04f, 0f, leafTop, frame, 1f, w.thickness + 0.02f)
                    piece(s1 - 0.04f, s1, 0f, leafTop, frame, 1f, w.thickness + 0.02f)
                }
                cursor = max(cursor, s1)
            }
            piece(cursor, len + ext, 0f, cutH, WALL)
        }

        // Volets (côté extérieur des murs)
        if (!wallsCut) for (o in openings) {
            if (o.shutter.isEmpty()) continue
            val w = walls.firstOrNull { it.id == o.wallId } ?: continue
            val dir = w.dir
            val c = w.a + (w.b - w.a) * o.t
            val nrm = dir.perp()
            fun inside(q: Vec2) = faces.any { Geo.pointInPolygon(q, it.points) }
            val sideA = inside(c + nrm * (w.thickness / 2f + 0.3f))
            val sideB = inside(c - nrm * (w.thickness / 2f + 0.3f))
            if (sideA && sideB) continue
            val n = if (sideA) nrm * -1f else nrm
            val bottom = if (o.type == OpeningType.DOOR) 0f else o.sill
            val top = bottom + o.height
            val close = p.shutterClose.coerceIn(0f, 1f)
            val ang = Geo.deg(atan2(dir.y, dir.x))
            val off = w.thickness / 2f + 0.025f
            if (o.shutter == "roulant") {
                val k = c + n * (w.thickness / 2f + 0.09f)
                boxes.add(Box3(box(k.x, y0 + top + 0.1f, k.y, ang, o.width + 0.1f, 0.2f, 0.18f), 0xFFD9D6D0.toInt(), 1f, false, shadow = opts.wallShadows))
                val hA = (top - bottom) * close
                if (hA > 0.01f) {
                    val q = c + n * off
                    boxes.add(Box3(box(q.x, y0 + top - hA / 2f, q.y, ang, o.width + 0.04f, hA, 0.025f), 0xFF8E949A.toInt(), 1f, false,
                        tex = "b:lambris", texScale = 0.3f, size = floatArrayOf(o.width + 0.04f, hA, 0.025f), shadow = opts.wallShadows))
                }
            } else {
                val phi = Math.toRadians(((1f - close) * 180f).toDouble())
                for (side in intArrayOf(-1, 1)) {
                    val hinge = c + dir * (side * o.width / 2f) + n * off
                    val u = dir * (-side * kotlin.math.cos(phi).toFloat()) + n * kotlin.math.sin(phi).toFloat()
                    val q = hinge + u * (o.width / 4f + 0.01f)
                    val la = Geo.deg(atan2(u.y, u.x))
                    boxes.add(Box3(box(q.x, y0 + (bottom + top) / 2f, q.y, la, o.width / 2f + 0.02f, top - bottom, 0.03f), 0xFFE8E2D6.toInt(), 1f, false, shadow = opts.wallShadows))
                }
            }
        }

        // Sols (et plafonds) de chaque pièce ; dalle et trémies pour les étages
        val holes = stairHoles(p, li)
        val floors = LinkedHashMap<String, Pair<Finish, ArrayList<Float>>>()
        val ceilData = ArrayList<Float>()
        val slabData = ArrayList<Float>()
        for ((fi, face) in faces.withIndex()) {
            val fin = p.floorFinish(styles[fi])
            val floorData = floors.getOrPut(fin.key) { fin to ArrayList() }.second
            val hole = holes.firstOrNull { h -> h.all { Geo.pointInPolygon(it, face.points) } }
            val (poly, idx) = if (hole != null) Geo.withHole(face.points, hole) else face.points to Geo.triangulate(face.points)
            for (i in idx) {
                val q: Vec2 = poly[i]
                floorData.add(q.x); floorData.add(y0 + 0.002f); floorData.add(q.y)
                floorData.add(0f); floorData.add(1f); floorData.add(0f)
                if (li > 0) {
                    slabData.add(q.x); slabData.add(y0 - 0.2f); slabData.add(q.y)
                    slabData.add(0f); slabData.add(-1f); slabData.add(0f)
                }
                if (ceiling) {
                    ceilData.add(q.x); ceilData.add(y0 + H); ceilData.add(q.y)
                    ceilData.add(0f); ceilData.add(-1f); ceilData.add(0f)
                }
            }
            if (li > 0) {
                // tranche de la dalle
                for (i in face.points.indices) {
                    val a = face.points[i]
                    val c2 = face.points[(i + 1) % face.points.size]
                    val e = (c2 - a).normalized()
                    for (q in listOf(a to (y0 - 0.2f), c2 to (y0 - 0.2f), c2 to y0, a to (y0 - 0.2f), c2 to y0, a to y0)) {
                        slabData.add(q.first.x); slabData.add(q.second); slabData.add(q.first.y)
                        slabData.add(e.y); slabData.add(0f); slabData.add(-e.x)
                    }
                }
            }
        }
        for ((fin, data) in floors.values) if (data.isNotEmpty()) meshes.add(MeshBatch(fin.color, data.toFloatArray(), fin.texture, fin.texScale))
        if (slabData.isNotEmpty()) meshes.add(MeshBatch(0xFFEDEBE6.toInt(), slabData.toFloatArray()))
        if (ceilData.isNotEmpty()) meshes.add(MeshBatch(0xFFF7F6F3.toInt(), ceilData.toFloatArray()))

        // Meubles, pièce par pièce
        for (f in p.furnitureOf(li)) {
            val hl = f.id == selectedFurniture
            val mid = f.model
            if (mid != null && ModelStore.exists(mid)) {
                val m = FloatArray(16)
                Matrix.setIdentityM(m, 0)
                Matrix.translateM(m, 0, f.x, y0 + f.elevation, f.y)
                Matrix.rotateM(m, 0, -f.rotation, 0f, 1f, 0f)
                Matrix.scaleM(m, 0, f.w, f.h, f.d)
                models.add(ModelInst(m, mid, hl, f.w, f.h, f.d))
                continue
            }
            val lamp = if (opts.screenOn) null else FurnitureCatalog.lightOf(f)
            if (lamp != null) {
                val q = f.localToPlan(lamp[0], lamp[2])
                lights.add(q.x); lights.add(y0 + f.elevation + lamp[1]); lights.add(q.y)
                lightCols.add(1f); lightCols.add(0.8f); lightCols.add(0.55f)
            }
            val lampColor = if (lamp != null) f.color2 else 0
            for (part in FurnitureCatalog.parts(f)) {
                val pos = f.localToPlan(part.cx, part.cz)
                val screen = opts.screenOn && FurnitureCatalog.isScreen(f, part)
                if (screen) {
                    val c = f.localToPlan(part.cx, part.cz + part.sz / 2f + 0.8f)
                    lights.add(c.x); lights.add(y0 + f.elevation + part.cy); lights.add(c.y)
                    lightCols.add(0.55f); lightCols.add(0.6f); lightCols.add(0.75f)
                }
                boxes.add(Box3(
                    box(pos.x, y0 + f.elevation + part.cy, pos.y, f.rotation + part.ry, part.sx, part.sy, part.sz), if (screen) 0xFFFFFFFF.toInt() else part.color, part.alpha, hl,
                    shape = part.shape, tex = if (screen) "b:film" else part.tex, texScale = if (screen) part.sx else part.texScale,
                    size = if (screen || part.tex != null) floatArrayOf(part.sx, part.sy, part.sz) else null,
                    texOff = if (screen) floatArrayOf(part.sx / 2f, -part.sy / 2f, 0f) else null,
                    emissive = (lamp != null && part.color == lampColor) || FurnitureCatalog.glows(f, part) || screen,
                    shadow = part.alpha > 0.99f && part.sy > 0.02f && li == 0,
                    fx = if (screen) 3 else 0
                ))
            }
        }

        // Éléments techniques et muraux
        if (showFixtures) {
            for (fx0 in p.fixturesOf(li)) {
                val fx = fx0.copy()
                when (fx.mount) {
                    Mount.CEILING -> fx.z = H - fx.h / 2f
                    Mount.FLOOR -> { fx.h = H; fx.z = H / 2f }
                    Mount.WALL -> {}
                }
                if (wallsCut && fx.z - fx.h / 2f > cutH) continue
                val hl = fx.id == selectedFixture
                if ((fx.type == "plafonnier" || fx.type == "spot") && !opts.screenOn) {
                    lights.add(fx.x); lights.add(y0 + fx.z - fx.h / 2f - 0.05f); lights.add(fx.y)
                    lightCols.add(1f); lightCols.add(0.8f); lightCols.add(0.55f)
                }
                val glow = (fx.type == "plafonnier" || fx.type == "spot") && !opts.screenOn
                for (part in FixtureCatalog.parts(fx)) {
                    val pos = fx.localToPlan(part.cx, part.cz)
                    boxes.add(Box3(box(pos.x, y0 + fx.z + part.cy, pos.y, fx.rotation, part.sx, part.sy, part.sz), part.color, part.alpha, hl, emissive = glow))
                }
            }
        }
    }

    /** Garde-corps vitré (mezzanine, trémie) : poteaux, vitre et main courante. */
    private fun railing(w: com.ambroise.plan3d.model.Wall, ang: Float, y0: Float, boxes: ArrayList<Box3>) {
        val h = if (w.height > 0f) w.height else 1.0f
        val len = w.length
        val mid = (w.a + w.b) * 0.5f
        val n = maxOf(1, kotlin.math.ceil(len / 1.2f).toInt())
        for (k in 0..n) {
            val q = w.a + (w.b - w.a) * (k.toFloat() / n)
            boxes.add(Box3(box(q.x, y0 + h / 2f, q.y, ang, 0.04f, h, 0.04f), 0xFF34373B.toInt(), 1f, false))
        }
        boxes.add(Box3(box(mid.x, y0 + h - 0.02f, mid.y, ang, len, 0.04f, 0.06f), 0xFF34373B.toInt(), 1f, false))
        boxes.add(Box3(box(mid.x, y0 + (h - 0.06f) / 2f + 0.03f, mid.y, ang, len, h - 0.1f, 0.015f), 0xFF9EC9DE.toInt(), 0.3f, false))
    }
}
