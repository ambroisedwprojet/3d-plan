package com.ambroise.plan3d.model

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

object ProjectJson {
    fun inspToJson(i: Inspiration): JSONObject = JSONObject().apply {
        put("id", i.id)
        put("file", i.file)
        if (i.source != null) put("source", i.source)
        put("palette", JSONArray().apply { for (c in i.palette) put(c) })
        put("weights", JSONArray().apply { for (w in i.weights) put(w.toDouble()) })
        put("tags", JSONArray().apply { for (t in i.tags) put(t) })
        put("items", JSONArray().apply {
            for (it in i.items) put(JSONObject().apply {
                put("type", it.type); put("label", it.label); put("color", it.color); put("conf", it.confidence.toDouble())
            })
        })
        put("analyzed", i.analyzed)
        put("added", i.added)
        i.ai?.let { a -> put("ai", JSONArray().apply { for (v in a) put(v.toDouble()) }) }
    }

    fun inspFromJson(i: JSONObject): Inspiration {
        val pal = i.optJSONArray("palette") ?: JSONArray()
        val ws = i.optJSONArray("weights") ?: JSONArray()
        val tg = i.optJSONArray("tags") ?: JSONArray()
        val its = i.optJSONArray("items") ?: JSONArray()
        return Inspiration(
            i.optString("id", UUID.randomUUID().toString()),
            i.optString("file", ""),
            if (i.has("source")) i.optString("source") else null,
            IntArray(pal.length()) { pal.optInt(it) },
            FloatArray(ws.length()) { ws.optDouble(it, 0.0).toFloat() },
            List(tg.length()) { tg.optString(it) },
            List(its.length()) {
                val d = its.getJSONObject(it)
                DetectedItem(d.optString("type", ""), d.optString("label", ""), d.optInt("color", 0), d.optDouble("conf", 0.0).toFloat())
            },
            i.optBoolean("analyzed", false),
            i.optLong("added", System.currentTimeMillis()),
            i.optJSONArray("ai")?.let { a -> FloatArray(a.length()) { a.optDouble(it, 0.0).toFloat() } }
        )
    }

    fun toJson(p: Project, withLevels: Boolean = true): JSONObject {
        val o = JSONObject()
        o.put("format", 1)
        o.put("id", p.id)
        o.put("name", p.name)
        o.put("wallHeight", p.wallHeight.toDouble())
        o.put("wallColor", p.wallColor)
        o.put("floorColor", p.floorColor)
        if (p.floorTexture != null) { o.put("floorTex", p.floorTexture); o.put("floorTexScale", p.floorTexScale.toDouble()) }
        if (p.wallTexture != null) { o.put("wallTex", p.wallTexture); o.put("wallTexScale", p.wallTexScale.toDouble()) }
        p.facadeColor?.let { o.put("facadeColor", it) }
        p.facadeTexture?.let { o.put("facadeTex", it) }
        p.frameColor?.let { o.put("frameColor", it) }
        o.put("created", p.created)
        o.put("modified", p.modified)
        o.put("nextId", p.nextId)
        val walls = JSONArray()
        for (w in p.walls) {
            walls.put(JSONObject().apply {
                put("id", w.id)
                put("ax", w.a.x.toDouble()); put("ay", w.a.y.toDouble())
                put("bx", w.b.x.toDouble()); put("by", w.b.y.toDouble())
                put("t", w.thickness.toDouble())
                if (w.kind != "mur") put("kind", w.kind)
                if (w.height > 0f) put("h", w.height.toDouble())
            })
        }
        o.put("walls", walls)
        val zs = JSONArray()
        for (z in p.zones) {
            zs.put(JSONObject().apply {
                put("id", z.id); put("type", z.type); put("mat", z.material)
                put("depth", z.depth.toDouble()); put("height", z.height.toDouble()); put("shape", z.shape)
                put("border", z.border.toDouble()); put("stairs", z.stairs)
                if (z.name != null) put("name", z.name)
                val pts = JSONArray()
                for (q in z.points) { pts.put(q.x.toDouble()); pts.put(q.y.toDouble()) }
                put("pts", pts)
                if (z.alts.isNotEmpty()) { val al = JSONArray(); for (v in z.alts) al.put(v.toDouble()); put("alts", al) }
                if (z.props.isNotEmpty()) put("props", JSONObject().apply { for ((k, v) in z.props) put(k, v) })
            })
        }
        o.put("zones", zs)
        if (p.shutterClose > 0f) o.put("shutterClose", p.shutterClose.toDouble())
        if (p.roomStyles.isNotEmpty()) {
            val rs = JSONArray()
            for (st in p.roomStyles) rs.put(JSONObject().apply {
                put("key", st.key); put("lvl", st.level); put("ax", st.ax.toDouble()); put("ay", st.ay.toDouble())
                put("label", st.label)
                if (st.source != null) put("src", st.source)
                st.wallColor?.let { put("wc", it) }
                if (st.wallTexture != null) { put("wt", st.wallTexture); put("wts", st.wallTexScale.toDouble()) }
                st.floorColor?.let { put("fc", it) }
                if (st.floorTexture != null) { put("ft", st.floorTexture); put("fts", st.floorTexScale.toDouble()) }
            })
            o.put("roomStyles", rs)
        }
        if (p.acoustics.isNotEmpty()) {
            val ac = JSONArray()
            for (a in p.acoustics) ac.put(JSONObject().apply {
                put("key", a.key); put("lvl", a.level); put("ax", a.ax.toDouble()); put("ay", a.ay.toDouble())
                put("usage", a.usage); put("floor", a.floor); put("walls", a.walls); put("ceiling", a.ceiling)
                put("clutter", a.clutter); put("part", a.partitions); put("calib", a.calib.toDouble())
                put("meas", JSONArray().apply { for (v in a.measured) put(v.toDouble()) })
            })
            o.put("acoustics", ac)
        }
        if (p.cinemas.isNotEmpty()) o.put("cinemas", JSONArray().apply { for (c in p.cinemas) put(c.toJson()) })
        o.put("kind", p.kind)
        o.put("north", p.north.toDouble())
        o.put("lat", p.latitude.toDouble())
        o.put("lon", p.longitude.toDouble())
        o.put("sunMonth", p.sunMonth)
        o.put("sunHour", p.sunHour.toDouble())
        if (p.prices.isNotEmpty()) o.put("prices", JSONObject().apply { for ((k, v) in p.prices) put(k, v.toDouble()) })
        val ops = JSONArray()
        for (op in p.openings) {
            ops.put(JSONObject().apply {
                put("id", op.id)
                put("wall", op.wallId)
                put("t", op.t.toDouble())
                put("w", op.width.toDouble())
                put("h", op.height.toDouble())
                put("sill", op.sill.toDouble())
                if (op.shutter.isNotEmpty()) put("shutter", op.shutter)
                put("type", op.type.name)
            })
        }
        o.put("openings", ops)
        val fs = JSONArray()
        for (f in p.furniture) {
            fs.put(JSONObject().apply {
                put("id", f.id)
                put("type", f.type)
                put("x", f.x.toDouble()); put("y", f.y.toDouble())
                put("rot", f.rotation.toDouble())
                put("w", f.w.toDouble()); put("d", f.d.toDouble()); put("h", f.h.toDouble())
                put("c1", f.color); put("c2", f.color2)
                put("locked", f.locked)
                put("elev", f.elevation.toDouble())
                if (f.texture != null) { put("tex", f.texture); put("texScale", f.texScale.toDouble()); put("texColor", f.texColor) }
                if (f.name != null) put("name", f.name)
                if (f.model != null) put("model", f.model)
            })
        }
        o.put("furniture", fs)
        val fx = JSONArray()
        for (f in p.fixtures) {
            fx.put(JSONObject().apply {
                put("id", f.id)
                put("type", f.type)
                put("x", f.x.toDouble()); put("y", f.y.toDouble()); put("z", f.z.toDouble())
                put("w", f.w.toDouble()); put("h", f.h.toDouble()); put("d", f.d.toDouble())
                put("rot", f.rotation.toDouble())
                put("mount", f.mount.name)
                if (f.photo != null) put("photo", f.photo)
            })
        }
        o.put("fixtures", fx)
        val insp = JSONArray()
        for (i in p.inspirations) insp.put(inspToJson(i))
        o.put("inspirations", insp)
        o.put("palette", JSONArray().apply { for (c in p.palette) put(c) })
        val names = JSONObject()
        for ((k, v) in p.roomNames) names.put(k, v)
        o.put("roomNames", names)
        if (withLevels) {
            p.ensureLevels()
            val lv = JSONArray()
            p.levels.forEachIndexed { i, l ->
                val lo = JSONObject()
                lo.put("name", l.name)
                lo.put("elev", l.elevation.toDouble())
                lo.put("height", p.levelHeight(i).toDouble())
                if (i != p.activeLevel) {
                    val tmp = Project("tmp", "tmp")
                    tmp.walls.addAll(l.walls); tmp.openings.addAll(l.openings); tmp.furniture.addAll(l.furniture)
                    tmp.fixtures.addAll(l.fixtures); tmp.roomNames.putAll(l.roomNames)
                    val tj = toJson(tmp, false)
                    for (k in listOf("walls", "openings", "furniture", "fixtures", "roomNames")) lo.put(k, tj.opt(k))
                }
                lv.put(lo)
            }
            o.put("levels", lv)
            o.put("activeLevel", p.activeLevel)
        }
        return o
    }

    fun fromJson(o: JSONObject, withLevels: Boolean = true): Project {
        val p = Project(o.optString("id", UUID.randomUUID().toString()), o.optString("name", "Projet"))
        p.wallHeight = o.optDouble("wallHeight", 2.5).toFloat()
        p.wallColor = o.optInt("wallColor", p.wallColor)
        if (o.has("facadeColor")) p.facadeColor = o.optInt("facadeColor")
        if (o.has("facadeTex")) p.facadeTexture = o.optString("facadeTex")
        if (o.has("frameColor")) p.frameColor = o.optInt("frameColor")
        p.floorColor = o.optInt("floorColor", p.floorColor)
        if (o.has("floorTex")) p.floorTexture = o.optString("floorTex")
        p.floorTexScale = o.optDouble("floorTexScale", 0.6).toFloat()
        if (o.has("wallTex")) p.wallTexture = o.optString("wallTex")
        p.wallTexScale = o.optDouble("wallTexScale", 0.5).toFloat()
        p.created = o.optLong("created", System.currentTimeMillis())
        p.modified = o.optLong("modified", p.created)
        var maxId = 0L
        p.kind = o.optString("kind", "interieur")
        p.shutterClose = o.optDouble("shutterClose", 0.0).toFloat()
        o.optJSONArray("roomStyles")?.let { rs ->
            for (k in 0 until rs.length()) {
                val r = rs.getJSONObject(k)
                p.roomStyles.add(RoomStyle(
                    r.optString("key", ""), r.optInt("lvl", 0), r.optDouble("ax", 0.0).toFloat(), r.optDouble("ay", 0.0).toFloat(),
                    r.optString("label", ""), if (r.has("src")) r.optString("src") else null,
                    if (r.has("wc")) r.optInt("wc") else null,
                    if (r.has("wt")) r.optString("wt") else null, r.optDouble("wts", 0.5).toFloat(),
                    if (r.has("fc")) r.optInt("fc") else null,
                    if (r.has("ft")) r.optString("ft") else null, r.optDouble("fts", 0.6).toFloat()
                ))
            }
        }
        o.optJSONArray("acoustics")?.let { ac ->
            for (k in 0 until ac.length()) {
                val a = ac.getJSONObject(k)
                val meas = FloatArray(3)
                a.optJSONArray("meas")?.let { m -> for (q in 0 until minOf(3, m.length())) meas[q] = m.optDouble(q, 0.0).toFloat() }
                p.acoustics.add(RoomAcoustic(
                    a.optString("key", ""), a.optInt("lvl", 0), a.optDouble("ax", 0.0).toFloat(), a.optDouble("ay", 0.0).toFloat(),
                    a.optString("usage", "auto"), a.optString("floor", "auto"), a.optString("walls", "auto"), a.optString("ceiling", "auto"),
                    a.optInt("clutter", 1), a.optString("part", "auto"), a.optDouble("calib", 1.0).toFloat(), meas
                ))
            }
        }
        o.optJSONArray("cinemas")?.let { cs -> for (k in 0 until cs.length()) p.cinemas.add(CinemaSetup.fromJson(cs.getJSONObject(k))) }
        p.north = o.optDouble("north", 0.0).toFloat()
        p.latitude = o.optDouble("lat", 46.5).toFloat()
        p.longitude = o.optDouble("lon", 2.5).toFloat()
        p.sunMonth = o.optInt("sunMonth", 6)
        p.sunHour = o.optDouble("sunHour", 15.0).toFloat()
        o.optJSONObject("prices")?.let { pr -> val it = pr.keys(); while (it.hasNext()) { val k = it.next(); p.prices[k] = pr.optDouble(k, 0.0).toFloat() } }
        val zs = o.optJSONArray("zones") ?: JSONArray()
        for (i in 0 until zs.length()) {
            val z = zs.getJSONObject(i)
            val id = z.getLong("id")
            maxId = maxOf(maxId, id)
            val arr = z.optJSONArray("pts") ?: JSONArray()
            val pts = ArrayList<Vec2>()
            var k = 0
            while (k + 1 < arr.length()) { pts.add(Vec2(arr.getDouble(k).toFloat(), arr.getDouble(k + 1).toFloat())); k += 2 }
            val alts = ArrayList<Float>()
            z.optJSONArray("alts")?.let { al -> for (j in 0 until al.length()) alts.add(al.getDouble(j).toFloat()) }
            val props = HashMap<String, String>()
            z.optJSONObject("props")?.let { pr -> val it = pr.keys(); while (it.hasNext()) { val k = it.next(); props[k] = pr.optString(k) } }
            p.zones.add(Zone(id, z.optString("type", "terrasse"), pts, z.optString("mat", ""), z.optDouble("depth", 0.0).toFloat(),
                z.optDouble("height", 0.0).toFloat(), z.optString("shape", "rect"), z.optDouble("border", 0.0).toFloat(),
                z.optBoolean("stairs", false), if (z.has("name")) z.optString("name") else null, alts, props))
        }
        val walls = o.optJSONArray("walls") ?: JSONArray()
        for (i in 0 until walls.length()) {
            val w = walls.getJSONObject(i)
            val id = w.getLong("id")
            maxId = maxOf(maxId, id)
            p.walls.add(
                Wall(
                    id,
                    Vec2(w.getDouble("ax").toFloat(), w.getDouble("ay").toFloat()),
                    Vec2(w.getDouble("bx").toFloat(), w.getDouble("by").toFloat()),
                    w.optDouble("t", 0.12).toFloat(),
                    w.optString("kind", "mur"),
                    w.optDouble("h", 0.0).toFloat()
                )
            )
        }
        val ops = o.optJSONArray("openings") ?: JSONArray()
        for (i in 0 until ops.length()) {
            val op = ops.getJSONObject(i)
            val id = op.getLong("id")
            maxId = maxOf(maxId, id)
            val type = runCatching { OpeningType.valueOf(op.optString("type", "DOOR")) }.getOrDefault(OpeningType.DOOR)
            p.openings.add(
                Opening(
                    id, op.getLong("wall"), op.getDouble("t").toFloat(),
                    op.optDouble("w", 0.83).toFloat(), op.optDouble("h", 2.04).toFloat(),
                    op.optDouble("sill", 0.0).toFloat(), type, op.optString("shutter", "")
                )
            )
        }
        val fs = o.optJSONArray("furniture") ?: JSONArray()
        for (i in 0 until fs.length()) {
            val f = fs.getJSONObject(i)
            val id = f.getLong("id")
            maxId = maxOf(maxId, id)
            val t = FurnitureCatalog.byId(f.optString("type", "canape"))
            p.furniture.add(
                Furniture(
                    id, f.optString("type", t.id),
                    f.getDouble("x").toFloat(), f.getDouble("y").toFloat(),
                    f.optDouble("rot", 0.0).toFloat(),
                    f.optDouble("w", t.w.toDouble()).toFloat(),
                    f.optDouble("d", t.d.toDouble()).toFloat(),
                    f.optDouble("h", t.h.toDouble()).toFloat(),
                    f.optInt("c1", t.color), f.optInt("c2", t.color2),
                    f.optBoolean("locked", false),
                    f.optDouble("elev", 0.0).toFloat(),
                    if (f.has("tex")) f.optString("tex") else null,
                    f.optDouble("texScale", 0.5).toFloat(),
                    if (f.has("name")) f.optString("name") else null,
                    if (f.has("model")) f.optString("model") else null,
                    f.optInt("texColor", 0)
                )
            )
        }
        val fx = o.optJSONArray("fixtures") ?: JSONArray()
        for (i in 0 until fx.length()) {
            val f = fx.getJSONObject(i)
            val id = f.getLong("id")
            maxId = maxOf(maxId, id)
            val t = FixtureCatalog.byId(f.optString("type", "prise"))
            val mount = runCatching { Mount.valueOf(f.optString("mount", t.mount.name)) }.getOrDefault(t.mount)
            p.fixtures.add(
                Fixture(
                    id, f.optString("type", t.id),
                    f.getDouble("x").toFloat(), f.getDouble("y").toFloat(),
                    f.optDouble("z", t.z.toDouble()).toFloat(),
                    f.optDouble("w", t.w.toDouble()).toFloat(),
                    f.optDouble("h", t.h.toDouble()).toFloat(),
                    f.optDouble("d", t.d.toDouble()).toFloat(),
                    f.optDouble("rot", 0.0).toFloat(),
                    mount,
                    if (f.has("photo")) f.optString("photo") else null
                )
            )
        }
        val insp = o.optJSONArray("inspirations") ?: JSONArray()
        for (k in 0 until insp.length()) p.inspirations.add(inspFromJson(insp.getJSONObject(k)))
        val pp = o.optJSONArray("palette")
        if (pp != null) for (k in 0 until pp.length()) p.palette.add(pp.optInt(k))
        val names = o.optJSONObject("roomNames")
        if (names != null) {
            val it = names.keys()
            while (it.hasNext()) {
                val k = it.next()
                p.roomNames[k] = names.optString(k)
            }
        }
        p.nextId = maxOf(o.optLong("nextId", 1L), maxId + 1)
        if (withLevels) {
            val lv = o.optJSONArray("levels")
            if (lv != null) {
                for (i in 0 until lv.length()) {
                    val lo = lv.getJSONObject(i)
                    val l = LevelData(lo.optString("name", if (i == 0) "Rez-de-chaussée" else "Étage $i"), lo.optDouble("elev", 0.0).toFloat(), lo.optDouble("height", 2.5).toFloat())
                    if (lo.has("walls")) {
                        val src = JSONObject()
                        for (k in listOf("walls", "openings", "furniture", "fixtures", "roomNames")) lo.opt(k)?.let { src.put(k, it) }
                        val tmp = fromJson(src, false)
                        l.walls.addAll(tmp.walls); l.openings.addAll(tmp.openings); l.furniture.addAll(tmp.furniture)
                        l.fixtures.addAll(tmp.fixtures); l.roomNames.putAll(tmp.roomNames)
                        p.nextId = maxOf(p.nextId, tmp.nextId)
                    }
                    p.levels.add(l)
                }
            }
            p.activeLevel = o.optInt("activeLevel", 0)
            p.ensureLevels()
            p.wallHeight = p.levels[p.activeLevel].height.takeIf { lv != null } ?: p.wallHeight
        }
        return p
    }
}

class ProjectStore(context: Context) {
    private val dir = File(context.filesDir, "projects").apply { mkdirs() }

    fun list(): List<Project> {
        val files = dir.listFiles { f -> f.name.endsWith(".json") } ?: return emptyList()
        return files.mapNotNull { f ->
            runCatching { ProjectJson.fromJson(JSONObject(f.readText())) }.getOrNull()
        }.sortedByDescending { it.modified }
    }

    fun load(id: String): Project? {
        val f = File(dir, "$id.json")
        if (!f.exists()) return null
        return runCatching { ProjectJson.fromJson(JSONObject(f.readText())) }.getOrNull()
    }

    fun save(p: Project) {
        p.modified = System.currentTimeMillis()
        val tmp = File(dir, "${p.id}.json.tmp")
        tmp.writeText(ProjectJson.toJson(p).toString())
        val dst = File(dir, "${p.id}.json")
        if (!tmp.renameTo(dst)) {
            dst.writeText(tmp.readText())
            tmp.delete()
        }
    }

    fun delete(id: String) {
        File(dir, "$id.json").delete()
        File(dir, "$id.avant").delete()
    }

    /** Mémorise l'état actuel comme version « avant » (pour comparer avant / après). */
    fun saveSnapshot(p: Project) {
        File(dir, "${p.id}.avant").writeText(ProjectJson.toJson(p).toString())
    }

    fun loadSnapshot(id: String): Project? {
        val f = File(dir, "$id.avant")
        if (!f.exists()) return null
        return runCatching { ProjectJson.fromJson(JSONObject(f.readText())) }.getOrNull()
    }

    fun hasSnapshot(id: String): Boolean = File(dir, "$id.avant").exists()

    fun snapshotDate(id: String): Long = File(dir, "$id.avant").lastModified()

    fun create(name: String): Project {
        val p = Project(UUID.randomUUID().toString(), name)
        save(p)
        return p
    }

    /** Importe un projet (nouvel identifiant pour ne rien écraser). */
    fun importJson(text: String): Project {
        val p = ProjectJson.fromJson(JSONObject(text))
        p.id = UUID.randomUUID().toString()
        save(p)
        return p
    }
}

class History(private val limit: Int = 80) {
    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()

    fun push(state: String) {
        if (undoStack.isNotEmpty() && undoStack.last() == state) return
        undoStack.addLast(state)
        while (undoStack.size > limit) undoStack.removeFirst()
        redoStack.clear()
    }

    fun canUndo() = undoStack.isNotEmpty()
    fun canRedo() = redoStack.isNotEmpty()

    fun undo(current: String): String? {
        if (undoStack.isEmpty()) return null
        redoStack.addLast(current)
        return undoStack.removeLast()
    }

    fun redo(current: String): String? {
        if (redoStack.isEmpty()) return null
        undoStack.addLast(current)
        return redoStack.removeLast()
    }
}
