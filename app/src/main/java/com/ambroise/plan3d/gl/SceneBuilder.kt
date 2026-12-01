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

    fun build(p: Project, wallsCut: Boolean, ceiling: Boolean, selectedFurniture: Long, showFixtures: Boolean = true, selectedFixture: Long = -1L): SceneData {
        val boxes = ArrayList<Box3>()
        val meshes = ArrayList<MeshBatch>()
        val H = p.wallHeight
        val cutH = if (wallsCut) min(1.05f, H) else H

        // Sol extérieur
        val b = p.bounds()
        if (b != null) {
            val c = b.center
            boxes.add(Box3(box(c.x, -0.03f, c.y, 0f, b.width + 30f, 0.04f, b.height + 30f), 0xFFE7E3DC.toInt(), 1f, false))
        } else {
            boxes.add(Box3(box(0f, -0.03f, 0f, 0f, 30f, 0.04f, 30f), 0xFFE7E3DC.toInt(), 1f, false))
        }

        // Murs, découpés autour des portes et fenêtres
        for (w in p.walls) {
            val len = w.length
            if (len < 0.02f) continue
            val dir = w.dir
            val ang = Geo.deg(atan2(dir.y, dir.x))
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
