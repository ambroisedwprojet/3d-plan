package com.ambroise.plan3d.model

import java.util.Locale

/**
 * Habillage propre à une pièce : peinture ou revêtement des murs (côté pièce) et sol.
 * key = clé de la pièce (murs qui la bordent) ; (ax, ay) = un point de la pièce, pour la retrouver
 * si ses murs changent un peu.
 */
class RoomStyle(
    var key: String,
    var level: Int,
    var ax: Float,
    var ay: Float,
    var label: String = "",
    /** "all" (toutes les inspirations), "insp:<id>" ou "preset:<id>". */
    var source: String? = null,
    var wallColor: Int? = null,
    var wallTexture: String? = null,
    var wallTexScale: Float = 0.5f,
    var floorColor: Int? = null,
    var floorTexture: String? = null,
    var floorTexScale: Float = 0.6f
) {
    fun copy() = RoomStyle(key, level, ax, ay, label, source, wallColor, wallTexture, wallTexScale, floorColor, floorTexture, floorTexScale)
    val hasWalls: Boolean get() = wallColor != null || wallTexture != null
    val hasFloor: Boolean get() = floorColor != null || floorTexture != null
}

/** Finition d'une surface : couleur, matière éventuelle et taille du motif. */
class Finish(val color: Int, val texture: String?, val texScale: Float) {
    val key: String get() = "$color|$texture|$texScale"
}

/** Ce qu'une inspiration (ou un style tout prêt) donne pour une pièce. */
class Look(
    val label: String,
    val wall: Int?,
    val floor: Int?,
    val floorTexture: String?,
    val wood: Int?,
    val textiles: List<Int>,
    val metal: Int?,
    val palette: IntArray,
    val items: List<DetectedItem>,
    val tags: List<String>
)

/** Inspirations → ambiance d'une pièce (couleurs, sol, meubles repérés), sans dépendre d'Android. */
object RoomLooks {

    fun palette(insps: List<Inspiration>, extra: List<Int>): Pair<IntArray, FloatArray> {
        val cols = ArrayList<Int>()
        val ws = ArrayList<Float>()
        fun addC(c: Int, w: Float) {
            val i = cols.indexOfFirst { ColorTools.dist(it, c) < 40f }
            if (i >= 0) ws[i] += w else { cols.add(c); ws.add(w) }
        }
        val analyzed = insps.filter { it.analyzed }
        val n = maxOf(1, analyzed.size)
        for (insp in analyzed) insp.palette.forEachIndexed { i, c -> addC(c, insp.weights.getOrElse(i) { 0f } / n) }
        for (c in extra) addC(c, 0.12f)
        val order = cols.indices.sortedByDescending { ws[it] }.take(8)
        return Pair(IntArray(order.size) { cols[order[it]] }, FloatArray(order.size) { ws[order[it]] })
    }

    fun tags(insps: List<Inspiration>): List<String> {
        val count = HashMap<String, Int>()
        for (i in insps) for (t in i.tags) count[t] = (count[t] ?: 0) + 1
        return count.entries.sortedByDescending { it.value }.map { it.key }.take(12)
    }

    fun items(insps: List<Inspiration>): List<DetectedItem> {
        val m = LinkedHashMap<String, DetectedItem>()
        for (i in insps) for (item in i.items) {
            val prev = m[item.type]
            if (prev == null || prev.confidence < item.confidence) m[item.type] = item
        }
        return m.values.sortedByDescending { it.confidence }
    }

    /** Sol déduit des matières repérées et de la couleur du bois. */
    fun floorTextureFor(tags: Collection<String>, wood: Int?): String? {
        val t = tags.map { it.lowercase(Locale.FRANCE) }
        fun has(vararg k: String) = k.any { key -> t.any { it.contains(key) } }
        return when {
            has("béton", "beton", "concrete") -> "b:beton"
            has("marbre") -> "b:marbre"
            has("terrazzo") -> "b:terrazzo"
            has("carrelage", "tile") -> "b:carrelage"
            has("parquet", "bois") || wood != null -> if (wood != null && ColorTools.hsl(wood)[2] < 0.36f) "b:parquet_fonce" else "b:parquet"
            else -> null
        }
    }

    fun fromInspirations(insps: List<Inspiration>, projectPalette: List<Int>, label: String? = null): Look? {
        val (cols, ws) = palette(insps, projectPalette)
        if (cols.isEmpty()) return null
        val tags = tags(insps)
        val wall = ColorTools.wallCandidate(cols)
        val wood = ColorTools.woodCandidate(cols)
        val textiles = ColorTools.accents(cols).ifEmpty { cols.toList() }
        val metal = cols.filter { ColorTools.hsl(it)[2] < 0.3f }.minByOrNull { ColorTools.hsl(it)[2] }
        val floor = wood?.let { ColorTools.nearest(it, FurnitureCatalog.floorColors) }
        // style reconnu par le modèle entraîné s'il est assez sûr, sinon déduit des couleurs
        val aiTop = AiStyle.styleRanking(AiStyle.mean(insps)).firstOrNull()?.takeIf { it.second >= 0.35f }
        val style = label ?: aiTop?.let { AiStyle.styleLabel(it.first) } ?: ColorTools.styles(cols, ws, tags).firstOrNull()?.label ?: "Inspiration"
        val floorTex = floorTextureFor(tags, wood) ?: if (aiTop?.first == "industrial") "b:beton" else null
        return Look(style, wall, floor, if (aiTop?.first == "industrial" && tags.none { it.contains("bois") || it.contains("parquet") }) "b:beton" else floorTex,
            wood, textiles, metal, cols, items(insps), tags)
    }

    private val presetFloors = mapOf(
        "scandinave" to "b:parquet", "japandi" to "b:parquet", "industriel" to "b:beton", "boheme" to "b:carreaux_ciment",
        "minimaliste" to "b:beton", "artdeco" to "b:chevron", "mediterraneen" to "b:carreaux_ciment", "haussmannien" to "b:chevron"
    )

    fun fromPreset(ps: StylePreset): Look {
        val pal = (listOf(ps.wall, ps.floor, ps.wood, ps.metal) + ps.textiles.toList()).toIntArray()
        val items = ps.suggested.mapIndexed { i, t ->
            DetectedItem(t, FurnitureCatalog.byId(t).label, if (t in StylePresets.woodTypes) ps.wood else ps.textiles[i % ps.textiles.size], 1f)
        }
        return Look(ps.label, ps.wall, ps.floor, presetFloors[ps.id], ps.wood, ps.textiles.toList(), ps.metal, pal, items, emptyList())
    }

    /** Couleur conseillée pour un meuble de ce type dans cette ambiance. */
    fun colorFor(type: String, look: Look, k: Int): Pair<Int, Int> {
        val t = FurnitureCatalog.byId(type)
        val tex = look.textiles
        return when (type) {
            "lit", "lit_simple", "lit_enfant" -> Pair(look.wood ?: t.color, tex.getOrNull(k % maxOf(1, tex.size)) ?: t.color2)
            in StylePresets.textileTypes -> {
                val c = tex.getOrNull(k % maxOf(1, tex.size)) ?: t.color
                Pair(c, ColorTools.mix(c, 0xFFFFFFFF.toInt(), 0.2f))
            }
            in StylePresets.woodTypes -> Pair(look.wood ?: t.color, look.metal ?: t.color2)
            in StylePresets.metalTypes -> Pair(look.metal ?: t.color, t.color2)
            else -> Pair(t.color, t.color2)
        }
    }

    /** Recolore des meubles existants (ceux d'une pièce) aux couleurs de l'ambiance. */
    fun recolor(list: List<Furniture>, look: Look) {
        var k = 0
        for (f in list) {
            if (f.model != null) continue
            when (f.type) {
                "lit", "lit_simple", "lit_enfant" -> {
                    look.wood?.let { f.color = it }
                    if (look.textiles.isNotEmpty()) f.color2 = look.textiles[k++ % look.textiles.size]
                }
                in StylePresets.textileTypes -> if (look.textiles.isNotEmpty()) {
                    val c = look.textiles[k++ % look.textiles.size]
                    f.color = c
                    f.color2 = ColorTools.mix(c, 0xFFFFFFFF.toInt(), 0.2f)
                }
                in StylePresets.woodTypes -> look.wood?.let { f.color = it }
                in StylePresets.metalTypes -> look.metal?.let { f.color = it }
                else -> {}
            }
        }
    }
}
