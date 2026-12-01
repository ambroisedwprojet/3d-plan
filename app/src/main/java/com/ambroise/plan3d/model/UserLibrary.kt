package com.ambroise.plan3d.model

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * « Mes meubles » : meubles créés depuis une photo, un plan coté, un scan ou un modèle 3D importé.
 * Chaque entrée garde sa source et sa licence (pour les modèles téléchargés).
 */
class LibItem(
    val id: String,
    var name: String,
    var type: String,
    var category: String,
    var w: Float,
    var d: Float,
    var h: Float,
    var color: Int,
    var color2: Int,
    var tex: String? = null,
    var texScale: Float = 0.5f,
    var texColor: Int = 0,
    var thumb: String? = null,
    var source: String? = null,
    var license: String? = null,
    var author: String? = null,
    var model: String? = null,
    val added: Long = System.currentTimeMillis()
) {
    fun toFurniture(id: Long, x: Float, y: Float): Furniture =
        Furniture(id, type, x, y, 0f, w, d, h, color, color2, false, FurnitureCatalog.byId(type).elevation, tex, texScale, name, model, texColor)
}

object UserLibrary {
    private const val PREFS = "plan3d"
    const val ORIGIN_CATEGORY = "Mes meubles"

    fun dir(ctx: Context): File = File(ctx.filesDir, "library").apply { mkdirs() }
    private fun file(ctx: Context) = File(dir(ctx), "library.json")

    @Volatile private var cache: MutableList<LibItem>? = null

    fun all(ctx: Context): List<LibItem> {
        cache?.let { return it }
        val list = ArrayList<LibItem>()
        try {
            val f = file(ctx)
            if (f.exists()) {
                val arr = JSONArray(f.readText())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    list.add(LibItem(
                        o.getString("id"), o.optString("name", "Meuble"), o.optString("type", "commode"),
                        o.optString("category", ORIGIN_CATEGORY),
                        o.optDouble("w", 1.0).toFloat(), o.optDouble("d", 0.5).toFloat(), o.optDouble("h", 0.8).toFloat(),
                        o.optInt("color", 0xFFB98A5E.toInt()), o.optInt("color2", 0xFF2E2B28.toInt()),
                        if (o.has("tex")) o.optString("tex") else null, o.optDouble("texScale", 0.5).toFloat(), o.optInt("texColor", 0),
                        if (o.has("thumb")) o.optString("thumb") else null,
                        if (o.has("source")) o.optString("source") else null,
                        if (o.has("license")) o.optString("license") else null,
                        if (o.has("author")) o.optString("author") else null,
                        if (o.has("model")) o.optString("model") else null,
                        o.optLong("added", 0L)
                    ))
                }
            }
        } catch (_: Exception) {
        }
        cache = list
        return list
    }

    private fun save(ctx: Context) {
        val arr = JSONArray()
        for (it in all(ctx)) {
            arr.put(JSONObject().apply {
                put("id", it.id); put("name", it.name); put("type", it.type); put("category", it.category)
                put("w", it.w.toDouble()); put("d", it.d.toDouble()); put("h", it.h.toDouble())
                put("color", it.color); put("color2", it.color2)
                if (it.tex != null) { put("tex", it.tex); put("texScale", it.texScale.toDouble()); put("texColor", it.texColor) }
                if (it.thumb != null) put("thumb", it.thumb)
                if (it.source != null) put("source", it.source)
                if (it.license != null) put("license", it.license)
                if (it.author != null) put("author", it.author)
                if (it.model != null) put("model", it.model)
                put("added", it.added)
            })
        }
        file(ctx).writeText(arr.toString())
    }

    fun get(ctx: Context, id: String): LibItem? = all(ctx).firstOrNull { it.id == id }

    fun add(ctx: Context, item: LibItem) {
        (all(ctx) as MutableList<LibItem>).add(0, item)
        save(ctx)
    }

    fun update(ctx: Context) = save(ctx)

    fun remove(ctx: Context, id: String) {
        val item = get(ctx, id) ?: return
        (all(ctx) as MutableList<LibItem>).remove(item)
        item.thumb?.let { File(dir(ctx), it).delete() }
        save(ctx)
    }

    fun newId(): String = "u" + System.currentTimeMillis().toString(36)

    // ---------------------------------------------------------------- favoris et récents
    // Clés : identifiant du catalogue ("canape") ou "lib:<id>" pour Mes meubles.

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun favorites(ctx: Context): Set<String> =
        prefs(ctx).getString("favorites", "")!!.split(',').filter { it.isNotBlank() }.toSet()

    fun toggleFavorite(ctx: Context, key: String): Boolean {
        val f = favorites(ctx).toMutableSet()
        val on = if (key in f) { f.remove(key); false } else { f.add(key); true }
        prefs(ctx).edit().putString("favorites", f.joinToString(",")).apply()
        return on
    }

    fun recents(ctx: Context): List<String> =
        prefs(ctx).getString("recents", "")!!.split(',').filter { it.isNotBlank() }

    fun pushRecent(ctx: Context, key: String) {
        val r = recents(ctx).toMutableList()
        r.remove(key)
        r.add(0, key)
        prefs(ctx).edit().putString("recents", r.take(12).joinToString(",")).apply()
    }
}
