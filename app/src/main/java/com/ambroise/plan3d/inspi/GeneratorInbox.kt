package com.ambroise.plan3d.inspi

import android.content.Context
import com.ambroise.plan3d.model.GenInspiration
import com.ambroise.plan3d.model.HouseInspi
import com.ambroise.plan3d.model.Inspiration
import com.ambroise.plan3d.model.ProjectJson
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Inspirations en attente pour le générateur de maison (partagées depuis Pinterest, importées d'un lien ou de la galerie),
 * gardées d'une ouverture à l'autre avec leur usage (extérieur, séjour, chambres…).
 */
object GeneratorInbox {

    private fun file(ctx: Context) = File(ctx.filesDir, "generateur_inspirations.json")

    @Synchronized
    fun load(ctx: Context): MutableList<GenInspiration> {
        val f = file(ctx)
        if (!f.exists()) return ArrayList()
        return try {
            val a = JSONArray(f.readText())
            MutableList(a.length()) { k ->
                val o = a.getJSONObject(k)
                val insp = ProjectJson.inspFromJson(o.getJSONObject("insp"))
                GenInspiration(insp, o.optString("target", HouseInspi.guessTarget(insp)))
            }.filter { InspirationImporter.file(ctx, it.insp).exists() }.toMutableList()
        } catch (e: Exception) { ArrayList() }
    }

    @Synchronized
    fun save(ctx: Context, list: List<GenInspiration>) {
        val a = JSONArray()
        for (g in list) a.put(JSONObject().apply { put("insp", ProjectJson.inspToJson(g.insp)); put("target", g.target) })
        file(ctx).writeText(a.toString())
    }

    /** Ajoute des inspirations déjà analysées (usage deviné). */
    @Synchronized
    fun add(ctx: Context, added: List<Inspiration>) {
        val list = load(ctx)
        for (i in added) if (list.none { it.insp.id == i.id }) list.add(GenInspiration(i, HouseInspi.guessTarget(i)))
        save(ctx, list)
    }
}
