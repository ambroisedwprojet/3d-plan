package com.ambroise.plan3d.model3d

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.zip.Inflater
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.pow

/** Erreur d'import lisible par l'utilisateur. */
class ImportException(msg: String) : Exception(msg)

/**
 * Contexte d'import : dossier du fichier (textures, .mtl, .bin) et calcul de la couleur moyenne
 * d'une image (fourni par Android).
 */
class ImportEnv(val dir: File?, val imageColor: (ByteArray) -> Int?) {
    fun file(rel: String): File? {
        val d = dir ?: return null
        val clean = java.net.URLDecoder.decode(rel.replace('\\', '/').trim('"', ' '), "UTF-8")
        val direct = File(d, clean)
        if (direct.exists()) return direct
        // Nom seul, cherché dans tout le dossier (archives mal rangées)
        val name = clean.substringAfterLast('/')
        return d.walkTopDown().maxDepth(6).firstOrNull { it.isFile && it.name.equals(name, true) }
    }

    fun fileColor(rel: String): Int? = file(rel)?.let { f -> try { imageColor(f.readBytes()) } catch (e: Exception) { null } }
}

/** Résultat brut : triangles et facteur vers les mètres (null = inconnu, à deviner). */
class Parsed(val builder: MeshBuilder, val unit: Float?, val format: String, val notes: List<String> = emptyList())

object Colors {
    fun rgb(r: Float, g: Float, b: Float): Int =
        (0xFF shl 24) or ((r.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 16) or ((g.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 8) or (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()

    fun linToSrgb(v: Float): Float = if (v <= 0.0031308f) v * 12.92f else 1.055f * v.toDouble().pow(1.0 / 2.4).toFloat() - 0.055f

    fun mul(c: Int, r: Float, g: Float, b: Float): Int =
        rgb(((c shr 16) and 0xFF) / 255f * r, ((c shr 8) and 0xFF) / 255f * g, (c and 0xFF) / 255f * b)

    const val DEFAULT = 0xFFBDB6AC.toInt()
}

// ====================================================================== OBJ

object ObjParser {
    fun parse(f: File, env: ImportEnv): Parsed {
        val pos = FloatList(1 shl 16)
        val nor = FloatList(1 shl 14)
        val b = MeshBuilder()
        val mats = HashMap<String, Int>()
        var color = Colors.DEFAULT
        val poly = ArrayList<IntArray>()
        f.bufferedReader().useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line[0] == '#') continue
                val t = line.split(Regex("\\s+"))
                when (t[0]) {
                    "v" -> if (t.size >= 4) { pos.add(t[1].toFloatOrNull() ?: 0f); pos.add(t[2].toFloatOrNull() ?: 0f); pos.add(t[3].toFloatOrNull() ?: 0f) }
                    "vn" -> if (t.size >= 4) { nor.add(t[1].toFloatOrNull() ?: 0f); nor.add(t[2].toFloatOrNull() ?: 0f); nor.add(t[3].toFloatOrNull() ?: 0f) }
                    "mtllib" -> for (name in line.substringAfter("mtllib").trim().split(Regex("\\s+(?=\\S+\\.mtl)"))) {
                        env.file(name)?.let { readMtl(it, env, mats) }
                    }
                    "usemtl" -> color = mats[line.substringAfter("usemtl").trim()] ?: Colors.DEFAULT
                    "f" -> {
                        poly.clear()
                        val nv = pos.size / 3
                        val nn = nor.size / 3
                        for (k in 1 until t.size) {
                            val parts = t[k].split('/')
                            var vi = parts[0].toIntOrNull() ?: continue
                            vi = if (vi < 0) nv + vi else vi - 1
                            var ni = if (parts.size >= 3 && parts[2].isNotEmpty()) parts[2].toIntOrNull() ?: 0 else 0
                            ni = if (ni < 0) nn + ni else ni - 1
                            if (vi in 0 until nv) poly.add(intArrayOf(vi, if (ni in 0 until nn) ni else -1))
                        }
                        for (k in 1 until poly.size - 1) {
                            val a = poly[0]; val c1 = poly[k]; val c2 = poly[k + 1]
                            b.tri(color, p(pos, a[0]), p(pos, c1[0]), p(pos, c2[0]),
                                if (a[1] >= 0) p(nor, a[1]) else null, if (c1[1] >= 0) p(nor, c1[1]) else null, if (c2[1] >= 0) p(nor, c2[1]) else null)
                        }
                    }
                }
            }
        }
        if (b.triangles == 0) throw ImportException("Aucune face trouvée dans ce fichier OBJ")
        return Parsed(b, null, "OBJ")
    }

    private fun p(l: FloatList, i: Int) = floatArrayOf(l.data[i * 3], l.data[i * 3 + 1], l.data[i * 3 + 2])

    private fun readMtl(f: File, env: ImportEnv, out: HashMap<String, Int>) {
        var name: String? = null
        var kd = floatArrayOf(0.8f, 0.8f, 0.8f)
        var tex: Int? = null
        fun flush() {
            val n = name ?: return
            val base = tex
            out[n] = if (base != null) {
                if (kd[0] > 0.95f && kd[1] > 0.95f && kd[2] > 0.95f) base else Colors.mul(base, kd[0].coerceAtLeast(0.2f), kd[1].coerceAtLeast(0.2f), kd[2].coerceAtLeast(0.2f))
            } else Colors.rgb(kd[0], kd[1], kd[2])
        }
        f.bufferedReader().useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line[0] == '#') continue
                val t = line.split(Regex("\\s+"))
                when (t[0]) {
                    "newmtl" -> { flush(); name = line.substringAfter("newmtl").trim(); kd = floatArrayOf(0.8f, 0.8f, 0.8f); tex = null }
                    "Kd" -> if (t.size >= 4) kd = floatArrayOf(t[1].toFloatOrNull() ?: 0.8f, t[2].toFloatOrNull() ?: 0.8f, t[3].toFloatOrNull() ?: 0.8f)
                    "map_Kd" -> tex = env.fileColor(t.last())
                }
            }
        }
        flush()
    }
}

// ====================================================================== glTF / GLB

object GltfParser {
    fun parseGlb(f: File, env: ImportEnv): Parsed {
        val bytes = f.readBytes()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (bytes.size < 20 || bb.getInt(0) != 0x46546C67) throw ImportException("Fichier GLB invalide")
        var off = 12
        var json: JSONObject? = null
        var bin: ByteBuffer? = null
        while (off + 8 <= bytes.size) {
            val len = bb.getInt(off)
            val type = bb.getInt(off + 4)
            if (type == 0x4E4F534A) json = JSONObject(String(bytes, off + 8, len, Charsets.UTF_8))
            else if (type == 0x004E4942) bin = ByteBuffer.wrap(bytes, off + 8, len).slice().order(ByteOrder.LITTLE_ENDIAN)
            off += 8 + len
        }
        return parseJson(json ?: throw ImportException("GLB sans contenu"), bin, env)
    }

    fun parseGltf(f: File, env: ImportEnv): Parsed = parseJson(JSONObject(f.readText()), null, env)

    private fun parseJson(g: JSONObject, glbBin: ByteBuffer?, env: ImportEnv): Parsed {
        val req = g.optJSONArray("extensionsRequired")
        if (req != null) for (i in 0 until req.length()) {
            val e = req.getString(i)
            if (e.contains("draco", true) || e.contains("meshopt", true))
                throw ImportException("Ce modèle est compressé ($e). Télécharge-le en glTF/GLB non compressé, en OBJ ou en FBX.")
        }
        val buffers = g.optJSONArray("buffers") ?: JSONArray()
        val bufData = ArrayList<ByteBuffer>()
        for (i in 0 until buffers.length()) {
            val o = buffers.getJSONObject(i)
            val uri = o.optString("uri", "")
            val data = when {
                uri.isEmpty() -> glbBin ?: ByteBuffer.allocate(0)
                uri.startsWith("data:") -> ByteBuffer.wrap(Base64.getDecoder().decode(uri.substringAfter(",")))
                else -> ByteBuffer.wrap(env.file(uri)?.readBytes() ?: throw ImportException("Fichier manquant : $uri (garde tous les fichiers du modèle dans le même .zip)"))
            }
            bufData.add(data.order(ByteOrder.LITTLE_ENDIAN))
        }
        val views = g.optJSONArray("bufferViews") ?: JSONArray()
        val accessors = g.optJSONArray("accessors") ?: JSONArray()

        fun viewBytes(vi: Int): Triple<ByteBuffer, Int, Int> {
            val v = views.getJSONObject(vi)
            val buf = bufData[v.optInt("buffer", 0)]
            return Triple(buf, v.optInt("byteOffset", 0), v.optInt("byteStride", 0))
        }

        fun readAccessor(ai: Int): FloatArray {
            val a = accessors.getJSONObject(ai)
            val count = a.getInt("count")
            val comps = when (a.getString("type")) { "SCALAR" -> 1; "VEC2" -> 2; "VEC3" -> 3; "VEC4" -> 4; "MAT4" -> 16; else -> 1 }
            val ct = a.getInt("componentType")
            val csize = when (ct) { 5120, 5121 -> 1; 5122, 5123 -> 2; else -> 4 }
            val norm = a.optBoolean("normalized", false)
            val out = FloatArray(count * comps)
            if (!a.has("bufferView")) return out
            val (buf, vOff, vStride) = viewBytes(a.getInt("bufferView"))
            val base = vOff + a.optInt("byteOffset", 0)
            val stride = if (vStride > 0) vStride else comps * csize
            for (i in 0 until count) for (c in 0 until comps) {
                val p = base + i * stride + c * csize
                out[i * comps + c] = when (ct) {
                    5126 -> buf.getFloat(p)
                    5121 -> (buf.get(p).toInt() and 0xFF).toFloat().let { if (norm) it / 255f else it }
                    5120 -> buf.get(p).toFloat().let { if (norm) maxOf(it / 127f, -1f) else it }
                    5123 -> (buf.getShort(p).toInt() and 0xFFFF).toFloat().let { if (norm) it / 65535f else it }
                    5122 -> buf.getShort(p).toFloat().let { if (norm) maxOf(it / 32767f, -1f) else it }
                    5125 -> (buf.getInt(p).toLong() and 0xFFFFFFFFL).toFloat()
                    else -> 0f
                }
            }
            return out
        }

        // Couleurs des matériaux
        val images = g.optJSONArray("images") ?: JSONArray()
        val textures = g.optJSONArray("textures") ?: JSONArray()
        val imgColor = HashMap<Int, Int?>()
        fun imageColor(ti: Int): Int? {
            if (ti < 0 || ti >= textures.length()) return null
            val src = textures.getJSONObject(ti).optInt("source", -1)
            if (src < 0 || src >= images.length()) return null
            return imgColor.getOrPut(src) {
                val im = images.getJSONObject(src)
                try {
                    val uri = im.optString("uri", "")
                    val bytes = when {
                        im.has("bufferView") -> {
                            val v = views.getJSONObject(im.getInt("bufferView"))
                            val buf = bufData[v.optInt("buffer", 0)]
                            val arr = ByteArray(v.getInt("byteLength"))
                            val dup = buf.duplicate(); dup.position(v.optInt("byteOffset", 0)); dup.get(arr); arr
                        }
                        uri.startsWith("data:") -> Base64.getDecoder().decode(uri.substringAfter(","))
                        uri.isNotEmpty() -> env.file(uri)?.readBytes()
                        else -> null
                    }
                    bytes?.let { env.imageColor(it) }
                } catch (e: Exception) {
                    null
                }
            }
        }
        val materials = g.optJSONArray("materials") ?: JSONArray()
        val matColor = IntArray(materials.length()) { i ->
            val m = materials.getJSONObject(i)
            val pbr = m.optJSONObject("pbrMetallicRoughness")
            val sg = m.optJSONObject("extensions")?.optJSONObject("KHR_materials_pbrSpecularGlossiness")
            val fac = (pbr?.optJSONArray("baseColorFactor") ?: sg?.optJSONArray("diffuseFactor"))
            val f = floatArrayOf(1f, 1f, 1f)
            if (fac != null) for (k in 0..2) f[k] = Colors.linToSrgb(fac.optDouble(k, 1.0).toFloat())
            val ti = pbr?.optJSONObject("baseColorTexture")?.optInt("index", -1) ?: sg?.optJSONObject("diffuseTexture")?.optInt("index", -1) ?: -1
            val tc = if (ti >= 0) imageColor(ti) else null
            if (tc != null) Colors.mul(tc, f[0], f[1], f[2]) else if (fac != null) Colors.rgb(f[0], f[1], f[2]) else Colors.DEFAULT
        }

        val meshes = g.optJSONArray("meshes") ?: JSONArray()
        val nodes = g.optJSONArray("nodes") ?: JSONArray()
        val b = MeshBuilder()

        fun localMatrix(n: JSONObject): FloatArray {
            n.optJSONArray("matrix")?.let { a -> return FloatArray(16) { a.optDouble(it, 0.0).toFloat() } }
            var m = M4.identity()
            n.optJSONArray("translation")?.let { t -> m = M4.mul(m, M4.translation(t.optDouble(0).toFloat(), t.optDouble(1).toFloat(), t.optDouble(2).toFloat())) }
            n.optJSONArray("rotation")?.let { q -> m = M4.mul(m, M4.quat(q.optDouble(0).toFloat(), q.optDouble(1).toFloat(), q.optDouble(2).toFloat(), q.optDouble(3, 1.0).toFloat())) }
            n.optJSONArray("scale")?.let { s -> m = M4.mul(m, M4.scale(s.optDouble(0, 1.0).toFloat(), s.optDouble(1, 1.0).toFloat(), s.optDouble(2, 1.0).toFloat())) }
            return m
        }

        fun addMesh(mi: Int, world: FloatArray) {
            val mesh = meshes.getJSONObject(mi)
            val prims = mesh.optJSONArray("primitives") ?: return
            for (pi in 0 until prims.length()) {
                val pr = prims.getJSONObject(pi)
                val mode = pr.optInt("mode", 4)
                if (mode != 4 && mode != 5 && mode != 6) continue
                val attrs = pr.getJSONObject("attributes")
                if (!attrs.has("POSITION")) continue
                val pos = readAccessor(attrs.getInt("POSITION"))
                val nor = if (attrs.has("NORMAL")) readAccessor(attrs.getInt("NORMAL")) else null
                val nv = pos.size / 3
                val idx = if (pr.has("indices")) readAccessor(pr.getInt("indices")).map { it.toInt() } else (0 until nv).toList()
                val mat = pr.optInt("material", -1)
                val color = if (mat in matColor.indices) matColor[mat] else Colors.DEFAULT
                val wp = Array(nv) { M4.point(world, pos[it * 3], pos[it * 3 + 1], pos[it * 3 + 2]) }
                val wn = if (nor != null && nor.size >= nv * 3) Array(nv) { M4.normal(world, nor[it * 3], nor[it * 3 + 1], nor[it * 3 + 2]) } else null
                fun t(a: Int, c: Int, d: Int) {
                    if (a !in 0 until nv || c !in 0 until nv || d !in 0 until nv) return
                    b.tri(color, wp[a], wp[c], wp[d], wn?.get(a), wn?.get(c), wn?.get(d))
                }
                when (mode) {
                    4 -> { var i = 0; while (i + 2 < idx.size) { t(idx[i], idx[i + 1], idx[i + 2]); i += 3 } }
                    5 -> for (i in 0 until idx.size - 2) if (i % 2 == 0) t(idx[i], idx[i + 1], idx[i + 2]) else t(idx[i + 1], idx[i], idx[i + 2])
                    6 -> for (i in 1 until idx.size - 1) t(idx[0], idx[i], idx[i + 1])
                }
            }
        }

        fun visit(ni: Int, parent: FloatArray, depth: Int) {
            if (depth > 64 || ni !in 0 until nodes.length()) return
            val n = nodes.getJSONObject(ni)
            val world = M4.mul(parent, localMatrix(n))
            if (n.has("mesh")) addMesh(n.getInt("mesh"), world)
            n.optJSONArray("children")?.let { ch -> for (i in 0 until ch.length()) visit(ch.getInt(i), world, depth + 1) }
        }

        val scenes = g.optJSONArray("scenes")
        val roots = ArrayList<Int>()
        if (scenes != null && scenes.length() > 0) {
            val sc = scenes.getJSONObject(g.optInt("scene", 0).coerceIn(0, scenes.length() - 1))
            sc.optJSONArray("nodes")?.let { a -> for (i in 0 until a.length()) roots.add(a.getInt(i)) }
        }
        if (roots.isEmpty()) {
            val child = HashSet<Int>()
            for (i in 0 until nodes.length()) nodes.getJSONObject(i).optJSONArray("children")?.let { a -> for (k in 0 until a.length()) child.add(a.getInt(k)) }
            for (i in 0 until nodes.length()) if (i !in child) roots.add(i)
        }
        for (r in roots) visit(r, M4.identity(), 0)
        if (b.triangles == 0 && meshes.length() > 0 && nodes.length() == 0) for (i in 0 until meshes.length()) addMesh(i, M4.identity())
        if (b.triangles == 0) throw ImportException("Aucun triangle dans ce modèle glTF")
        return Parsed(b, 1f, "glTF")
    }
}

// ====================================================================== 3DS

object Max3dsParser {
    fun parse(f: File): Parsed {
        val bytes = f.readBytes()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (bytes.size < 6 || (bb.getShort(0).toInt() and 0xFFFF) != 0x4D4D) throw ImportException("Fichier 3DS invalide")
        val matColors = HashMap<String, Int>()
        class Obj(val verts: FloatArray, val faces: IntArray, val groups: List<Pair<String, IntArray>>)
        val objs = ArrayList<Obj>()

        fun cstr(p: Int): Pair<String, Int> {
            var e = p
            while (e < bytes.size && bytes[e] != 0.toByte()) e++
            return String(bytes, p, e - p, Charsets.ISO_8859_1) to e + 1
        }

        fun color(start: Int, end: Int): Int? {
            var p = start
            while (p + 6 <= end) {
                val id = bb.getShort(p).toInt() and 0xFFFF
                val len = bb.getInt(p + 2)
                if (len < 6) break
                when (id) {
                    0x0011, 0x0012 -> return (0xFF shl 24) or ((bytes[p + 6].toInt() and 0xFF) shl 16) or ((bytes[p + 7].toInt() and 0xFF) shl 8) or (bytes[p + 8].toInt() and 0xFF)
                    0x0010, 0x0013 -> return Colors.rgb(bb.getFloat(p + 6), bb.getFloat(p + 10), bb.getFloat(p + 14))
                }
                p += len
            }
            return null
        }

        fun walk(start: Int, end: Int, depth: Int) {
            var p = start
            while (p + 6 <= end && depth < 12) {
                val id = bb.getShort(p).toInt() and 0xFFFF
                val len = bb.getInt(p + 2)
                if (len < 6 || p + len > end) break
                val body = p + 6
                val cend = p + len
                when (id) {
                    0x4D4D, 0x3D3D -> walk(body, cend, depth + 1)
                    0x4000 -> { val (_, after) = cstr(body); walk(after, cend, depth + 1) }
                    0x4100 -> {
                        var verts = FloatArray(0)
                        var faces = IntArray(0)
                        val groups = ArrayList<Pair<String, IntArray>>()
                        var q = body
                        while (q + 6 <= cend) {
                            val sid = bb.getShort(q).toInt() and 0xFFFF
                            val slen = bb.getInt(q + 2)
                            if (slen < 6) break
                            when (sid) {
                                0x4110 -> {
                                    val n = bb.getShort(q + 6).toInt() and 0xFFFF
                                    verts = FloatArray(n * 3) { bb.getFloat(q + 8 + it * 4) }
                                }
                                0x4120 -> {
                                    val n = bb.getShort(q + 6).toInt() and 0xFFFF
                                    faces = IntArray(n * 3) { k -> bb.getShort(q + 8 + (k / 3) * 8 + (k % 3) * 2).toInt() and 0xFFFF }
                                    var r = q + 8 + n * 8
                                    while (r + 6 <= q + slen) {
                                        val gid = bb.getShort(r).toInt() and 0xFFFF
                                        val glen = bb.getInt(r + 2)
                                        if (glen < 6) break
                                        if (gid == 0x4130) {
                                            val (name, after) = cstr(r + 6)
                                            val cnt = bb.getShort(after).toInt() and 0xFFFF
                                            groups.add(name to IntArray(cnt) { bb.getShort(after + 2 + it * 2).toInt() and 0xFFFF })
                                        }
                                        r += glen
                                    }
                                }
                            }
                            q += slen
                        }
                        objs.add(Obj(verts, faces, groups))
                    }
                    0xAFFF -> {
                        var name = ""
                        var col: Int? = null
                        var q = body
                        while (q + 6 <= cend) {
                            val sid = bb.getShort(q).toInt() and 0xFFFF
                            val slen = bb.getInt(q + 2)
                            if (slen < 6) break
                            if (sid == 0xA000) name = cstr(q + 6).first
                            if (sid == 0xA020) col = color(q + 6, q + slen)
                            q += slen
                        }
                        if (col != null) matColors[name] = col
                    }
                }
                p += len
            }
        }
        walk(0, bytes.size, 0)
        val b = MeshBuilder()
        for (o in objs) {
            val nf = o.faces.size / 3
            val faceColor = IntArray(nf) { Colors.DEFAULT }
            for ((name, list) in o.groups) {
                val c = matColors[name] ?: continue
                for (fi in list) if (fi < nf) faceColor[fi] = c
            }
            val nv = o.verts.size / 3
            fun v(i: Int) = floatArrayOf(o.verts[i * 3], o.verts[i * 3 + 2], -o.verts[i * 3 + 1]) // Z vers le haut → Y vers le haut
            for (fi in 0 until nf) {
                val a = o.faces[fi * 3]; val c = o.faces[fi * 3 + 1]; val d = o.faces[fi * 3 + 2]
                if (a < nv && c < nv && d < nv) b.tri(faceColor[fi], v(a), v(c), v(d))
            }
        }
        if (b.triangles == 0) throw ImportException("Aucune face dans ce fichier 3DS")
        return Parsed(b, null, "3DS")
    }
}

// ====================================================================== Collada (.dae)

object DaeParser {
    fun parse(f: File, env: ImportEnv): Parsed {
        val dbf = DocumentBuilderFactory.newInstance()
        dbf.isNamespaceAware = false
        try { dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) } catch (_: Exception) {}
        val doc = f.inputStream().use { dbf.newDocumentBuilder().parse(it) }
        val root = doc.documentElement
        fun kids(e: org.w3c.dom.Element, name: String? = null): List<org.w3c.dom.Element> {
            val out = ArrayList<org.w3c.dom.Element>()
            val nl = e.childNodes
            for (i in 0 until nl.length) {
                val n = nl.item(i)
                if (n is org.w3c.dom.Element && (name == null || n.tagName == name)) out.add(n)
            }
            return out
        }
        fun kid(e: org.w3c.dom.Element?, name: String) = e?.let { kids(it, name).firstOrNull() }
        fun all(name: String): List<org.w3c.dom.Element> {
            val nl = doc.getElementsByTagName(name)
            return (0 until nl.length).map { nl.item(it) as org.w3c.dom.Element }
        }
        fun floats(s: String): FloatArray = s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.map { it.toFloatOrNull() ?: 0f }.toFloatArray()
        fun ints(s: String): IntArray = s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.map { it.toIntOrNull() ?: 0 }.toIntArray()

        val asset = kid(root, "asset")
        val unit = kid(asset, "unit")?.getAttribute("meter")?.toFloatOrNull()
        val zUp = kid(asset, "up_axis")?.textContent?.trim().equals("Z_UP", true)

        val byId = HashMap<String, org.w3c.dom.Element>()
        for (tag in listOf("source", "vertices", "geometry", "material", "effect", "image", "node", "visual_scene", "newparam")) {
            for (e in all(tag)) { val id = e.getAttribute("id"); if (id.isNotEmpty()) byId[id] = e; val sid = e.getAttribute("sid"); if (sid.isNotEmpty() && tag == "newparam") byId[sid] = e }
        }
        fun ref(url: String) = byId[url.removePrefix("#")]

        // Couleur d'un matériau
        val matColor = HashMap<String, Int>()
        fun colorOfMaterial(mid: String): Int = matColor.getOrPut(mid) {
            val mat = byId[mid] ?: return@getOrPut Colors.DEFAULT
            val eff = kid(mat, "instance_effect")?.getAttribute("url")?.let { ref(it) } ?: return@getOrPut Colors.DEFAULT
            val tech = eff.getElementsByTagName("technique").let { if (it.length > 0) it.item(0) as org.w3c.dom.Element else null }
            val shading = tech?.let { t -> kids(t).firstOrNull { it.tagName in setOf("phong", "lambert", "blinn", "constant") } }
            val diffuse = kid(shading, "diffuse")
            val col = kid(diffuse, "color")?.textContent?.let { floats(it) }
            val texEl = kid(diffuse, "texture")
            var texColor: Int? = null
            if (texEl != null) {
                // texture → sampler2D → surface → image, ou directement une image
                var key = texEl.getAttribute("texture")
                var guard = 0
                while (guard++ < 4) {
                    val p = byId[key] ?: break
                    if (p.tagName == "image") break
                    val src = p.getElementsByTagName("source").let { if (it.length > 0) it.item(0).textContent.trim() else null }
                        ?: p.getElementsByTagName("init_from").let { if (it.length > 0) it.item(0).textContent.trim() else null } ?: break
                    key = src
                }
                val img = byId[key]
                val path = img?.getElementsByTagName("init_from")?.let { if (it.length > 0) it.item(0).textContent.trim() else null }
                if (path != null) texColor = env.fileColor(path.removePrefix("file://"))
            }
            when {
                texColor != null -> texColor
                col != null && col.size >= 3 -> Colors.rgb(col[0], col[1], col[2])
                else -> Colors.DEFAULT
            }
        }

        val b = MeshBuilder()
        fun addGeometry(geo: org.w3c.dom.Element, world: FloatArray, bind: Map<String, String>) {
            val mesh = kid(geo, "mesh") ?: return
            for (prim in kids(mesh)) {
                if (prim.tagName !in setOf("triangles", "polylist", "polygons")) continue
                val inputs = kids(prim, "input")
                var stride = 0
                var vOff = -1; var nOff = -1
                var posSrc: FloatArray? = null
                var norSrc: FloatArray? = null
                for (inp in inputs) {
                    val off = inp.getAttribute("offset").toIntOrNull() ?: 0
                    stride = maxOf(stride, off + 1)
                    val sem = inp.getAttribute("semantic")
                    val src = ref(inp.getAttribute("source"))
                    if (sem == "VERTEX" && src != null) {
                        vOff = off
                        for (vi in kids(src, "input")) {
                            val s = ref(vi.getAttribute("source")) ?: continue
                            val arr = kid(s, "float_array")?.textContent?.let { floats(it) } ?: continue
                            if (vi.getAttribute("semantic") == "POSITION") posSrc = arr
                            if (vi.getAttribute("semantic") == "NORMAL") { norSrc = arr; nOff = -2 }
                        }
                    } else if (sem == "NORMAL" && src != null) {
                        nOff = off
                        norSrc = kid(src, "float_array")?.textContent?.let { floats(it) }
                    }
                }
                val pos = posSrc ?: continue
                if (vOff < 0 || stride == 0) continue
                val sym = prim.getAttribute("material")
                val color = (bind[sym] ?: sym).let { if (it.isEmpty()) Colors.DEFAULT else colorOfMaterial(it.removePrefix("#")) }
                val polys = ArrayList<IntArray>()
                when (prim.tagName) {
                    "triangles" -> kid(prim, "p")?.textContent?.let { polys.add(ints(it)) }
                    "polygons" -> for (pe in kids(prim, "p")) polys.add(ints(pe.textContent))
                    "polylist" -> {
                        val vc = kid(prim, "vcount")?.textContent?.let { ints(it) } ?: IntArray(0)
                        val pAll = kid(prim, "p")?.textContent?.let { ints(it) } ?: IntArray(0)
                        var o = 0
                        for (c in vc) {
                            if (o + c * stride > pAll.size) break
                            polys.add(pAll.copyOfRange(o, o + c * stride))
                            o += c * stride
                        }
                    }
                }
                fun vtx(p: IntArray, k: Int): Pair<FloatArray, FloatArray?> {
                    val vi = p[k * stride + vOff]
                    val pp = M4.point(world, pos.getOrElse(vi * 3) { 0f }, pos.getOrElse(vi * 3 + 1) { 0f }, pos.getOrElse(vi * 3 + 2) { 0f })
                    val ns = norSrc
                    val ni = when { nOff >= 0 -> p[k * stride + nOff]; nOff == -2 -> vi; else -> -1 }
                    val nn = if (ns != null && ni >= 0 && ni * 3 + 2 < ns.size) M4.normal(world, ns[ni * 3], ns[ni * 3 + 1], ns[ni * 3 + 2]) else null
                    return pp to nn
                }
                for (p in polys) {
                    val n = p.size / stride
                    if (prim.tagName == "triangles") {
                        var t = 0
                        while (t + 2 < n) {
                            val a = vtx(p, t); val c = vtx(p, t + 1); val d = vtx(p, t + 2)
                            b.tri(color, a.first, c.first, d.first, a.second, c.second, d.second)
                            t += 3
                        }
                    } else {
                        val a = vtx(p, 0)
                        for (k in 1 until n - 1) {
                            val c = vtx(p, k); val d = vtx(p, k + 1)
                            b.tri(color, a.first, c.first, d.first, a.second, c.second, d.second)
                        }
                    }
                }
            }
        }

        fun nodeMatrix(n: org.w3c.dom.Element): FloatArray {
            var m = M4.identity()
            for (t in kids(n)) {
                val v = floats(t.textContent)
                m = when (t.tagName) {
                    "matrix" -> if (v.size >= 16) M4.mul(m, FloatArray(16) { i -> v[(i % 4) * 4 + i / 4] }) else m
                    "translate" -> if (v.size >= 3) M4.mul(m, M4.translation(v[0], v[1], v[2])) else m
                    "scale" -> if (v.size >= 3) M4.mul(m, M4.scale(v[0], v[1], v[2])) else m
                    "rotate" -> if (v.size >= 4) M4.mul(m, axisAngle(v[0], v[1], v[2], v[3])) else m
                    else -> m
                }
            }
            return m
        }

        fun visit(n: org.w3c.dom.Element, parent: FloatArray, depth: Int) {
            if (depth > 48) return
            val world = M4.mul(parent, nodeMatrix(n))
            for (ig in kids(n, "instance_geometry")) {
                val geo = ref(ig.getAttribute("url")) ?: continue
                val bind = HashMap<String, String>()
                val bm = ig.getElementsByTagName("instance_material")
                for (i in 0 until bm.length) {
                    val im = bm.item(i) as org.w3c.dom.Element
                    bind[im.getAttribute("symbol")] = im.getAttribute("target").removePrefix("#")
                }
                addGeometry(geo, world, bind)
            }
            for (inode in kids(n, "instance_node")) ref(inode.getAttribute("url"))?.let { visit(it, world, depth + 1) }
            for (c in kids(n, "node")) visit(c, world, depth + 1)
        }

        val sceneUrl = kid(kid(root, "scene"), "instance_visual_scene")?.getAttribute("url")
        val vs = sceneUrl?.let { ref(it) } ?: all("visual_scene").firstOrNull()
        if (vs != null) for (n in kids(vs, "node")) visit(n, M4.identity(), 0)
        if (b.triangles == 0) for (g in all("geometry")) addGeometry(g, M4.identity(), emptyMap())
        if (b.triangles == 0) throw ImportException("Aucun triangle dans ce fichier Collada")
        if (zUp) b.rotate(floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, -1f, 0f))
        return Parsed(b, unit, "Collada")
    }

    private fun axisAngle(x: Float, y: Float, z: Float, deg: Float): FloatArray {
        val l = kotlin.math.sqrt(x * x + y * y + z * z).coerceAtLeast(1e-9f)
        val h = Math.toRadians(deg.toDouble() / 2.0)
        val s = Math.sin(h).toFloat()
        return M4.quat(x / l * s, y / l * s, z / l * s, Math.cos(h).toFloat())
    }
}

// ====================================================================== STL

object StlParser {
    fun parse(f: File): Parsed {
        val bytes = f.readBytes()
        val b = MeshBuilder()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val n = if (bytes.size >= 84) bb.getInt(80).toLong() and 0xFFFFFFFFL else -1L
        val binary = n >= 0 && 84 + n * 50 == bytes.size.toLong()
        // STL : Z vers le haut le plus souvent
        fun v(x: Float, y: Float, z: Float) = floatArrayOf(x, z, -y)
        if (binary) {
            for (i in 0 until n.toInt()) {
                val o = 84 + i * 50 + 12
                b.tri(Colors.DEFAULT, v(bb.getFloat(o), bb.getFloat(o + 4), bb.getFloat(o + 8)),
                    v(bb.getFloat(o + 12), bb.getFloat(o + 16), bb.getFloat(o + 20)),
                    v(bb.getFloat(o + 24), bb.getFloat(o + 28), bb.getFloat(o + 32)))
            }
        } else {
            val pts = ArrayList<FloatArray>(3)
            for (line in String(bytes, Charsets.ISO_8859_1).lineSequence()) {
                val t = line.trim()
                if (t.startsWith("vertex")) {
                    val p = t.split(Regex("\\s+"))
                    if (p.size >= 4) pts.add(v(p[1].toFloatOrNull() ?: 0f, p[2].toFloatOrNull() ?: 0f, p[3].toFloatOrNull() ?: 0f))
                    if (pts.size == 3) { b.tri(Colors.DEFAULT, pts[0], pts[1], pts[2]); pts.clear() }
                } else if (t.startsWith("endloop")) pts.clear()
            }
        }
        if (b.triangles == 0) throw ImportException("Aucun triangle dans ce fichier STL")
        return Parsed(b, null, "STL", listOf("Le format STL n'a pas de couleurs : choisis-en une après l'import."))
    }
}

// ====================================================================== FBX (binaire)

object FbxParser {
    class Node(val name: String, val props: List<Any?>, val children: List<Node>) {
        fun child(n: String) = children.firstOrNull { it.name == n }
        fun all(n: String) = children.filter { it.name == n }
    }

    fun parse(f: File): Parsed {
        val bytes = f.readBytes()
        val head = String(bytes, 0, minOf(20, bytes.size), Charsets.ISO_8859_1)
        if (!head.startsWith("Kaydara FBX Binary")) {
            throw ImportException("FBX texte non pris en charge : exporte-le en FBX binaire, en OBJ ou en glTF.")
        }
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val version = bb.getInt(23)
        val big = version >= 7500
        val top = ArrayList<Node>()
        var p = 27
        while (p < bytes.size) {
            val (n, next) = readNode(bb, p, big) ?: break
            if (n == null) break
            top.add(n)
            p = next
        }
        fun find(n: String) = top.firstOrNull { it.name == n }

        // Réglages globaux
        var upAxis = 1
        var upSign = 1
        var unitScale = 1f
        find("GlobalSettings")?.child("Properties70")?.all("P")?.forEach { pr ->
            when (pr.props.getOrNull(0)) {
                "UpAxis" -> upAxis = num(pr.props.getOrNull(4)).toInt()
                "UpAxisSign" -> upSign = num(pr.props.getOrNull(4)).toInt()
                "UnitScaleFactor" -> unitScale = num(pr.props.getOrNull(4)).toFloat()
            }
        }
        val objects = find("Objects") ?: throw ImportException("FBX sans objets")
        val geoms = HashMap<Long, Node>()
        val models = HashMap<Long, Node>()
        val mats = HashMap<Long, Int>()
        for (o in objects.children) {
            val id = (o.props.getOrNull(0) as? Long) ?: continue
            when (o.name) {
                "Geometry" -> if (o.props.getOrNull(2) == "Mesh") geoms[id] = o
                "Model" -> models[id] = o
                "Material" -> {
                    var c = Colors.DEFAULT
                    o.child("Properties70")?.all("P")?.forEach { pr ->
                        val k = pr.props.getOrNull(0)
                        if (k == "DiffuseColor" || k == "Diffuse") c = Colors.rgb(num(pr.props.getOrNull(4)).toFloat(), num(pr.props.getOrNull(5)).toFloat(), num(pr.props.getOrNull(6)).toFloat())
                    }
                    mats[id] = c
                }
            }
        }
        val geoToModel = HashMap<Long, Long>()
        val parentOf = HashMap<Long, Long>()
        val modelMats = HashMap<Long, MutableList<Int>>()
        find("Connections")?.all("C")?.forEach { c ->
            if (c.props.getOrNull(0) != "OO") return@forEach
            val child = c.props.getOrNull(1) as? Long ?: return@forEach
            val parent = c.props.getOrNull(2) as? Long ?: return@forEach
            when {
                child in geoms && parent in models -> geoToModel[child] = parent
                child in models && parent in models -> parentOf[child] = parent
                child in mats && parent in models -> modelMats.getOrPut(parent) { ArrayList() }.add(mats[child]!!)
            }
        }
        fun local(m: Node): FloatArray {
            var t = floatArrayOf(0f, 0f, 0f); var r = floatArrayOf(0f, 0f, 0f); var s = floatArrayOf(1f, 1f, 1f); var pre = floatArrayOf(0f, 0f, 0f)
            m.child("Properties70")?.all("P")?.forEach { pr ->
                val v = floatArrayOf(num(pr.props.getOrNull(4)).toFloat(), num(pr.props.getOrNull(5)).toFloat(), num(pr.props.getOrNull(6)).toFloat())
                when (pr.props.getOrNull(0)) {
                    "Lcl Translation" -> t = v
                    "Lcl Rotation" -> r = v
                    "Lcl Scaling" -> s = v
                    "PreRotation" -> pre = v
                }
            }
            return M4.mul(M4.translation(t[0], t[1], t[2]), M4.mul(M4.eulerXYZ(pre[0], pre[1], pre[2]), M4.mul(M4.eulerXYZ(r[0], r[1], r[2]), M4.scale(s[0], s[1], s[2]))))
        }
        fun world(id: Long, depth: Int = 0): FloatArray {
            val m = models[id] ?: return M4.identity()
            val l = local(m)
            val par = parentOf[id]
            return if (par != null && depth < 64) M4.mul(world(par, depth + 1), l) else l
        }

        val b = MeshBuilder()
        for ((gid, g) in geoms) {
            val verts = dArr(g.child("Vertices")?.props?.getOrNull(0)) ?: continue
            val idx = iArr(g.child("PolygonVertexIndex")?.props?.getOrNull(0)) ?: continue
            val mid = geoToModel[gid]
            val w = if (mid != null) world(mid) else M4.identity()
            val colors = mid?.let { modelMats[it] } ?: emptyList<Int>()
            val ln = g.child("LayerElementNormal")
            val normals = ln?.child("Normals")?.props?.getOrNull(0)?.let { dArr(it) }
            val nMap = (ln?.child("MappingInformationType")?.props?.getOrNull(0) as? String) ?: ""
            val nRef = (ln?.child("ReferenceInformationType")?.props?.getOrNull(0) as? String) ?: "Direct"
            val nIdx = ln?.child("NormalsIndex")?.props?.getOrNull(0)?.let { iArr(it) }
            val lm = g.child("LayerElementMaterial")
            val mList = lm?.child("Materials")?.props?.getOrNull(0)?.let { iArr(it) }
            val mAllSame = ((lm?.child("MappingInformationType")?.props?.getOrNull(0) as? String) ?: "AllSame") == "AllSame"
            val nv = verts.size / 3
            val wp = Array(nv) { M4.point(w, verts[it * 3].toFloat(), verts[it * 3 + 1].toFloat(), verts[it * 3 + 2].toFloat()) }
            fun normalAt(pvIndex: Int, vIndex: Int): FloatArray? {
                val n = normals ?: return null
                var k = if (nMap == "ByPolygonVertex") pvIndex else vIndex
                if (nRef == "IndexToDirect" && nIdx != null) k = nIdx.getOrElse(k) { -1 }
                if (k < 0 || k * 3 + 2 >= n.size) return null
                return M4.normal(w, n[k * 3].toFloat(), n[k * 3 + 1].toFloat(), n[k * 3 + 2].toFloat())
            }
            val poly = ArrayList<Int>()
            val polyPv = ArrayList<Int>()
            var polyIndex = 0
            for (k in idx.indices) {
                var vi = idx[k]
                val end = vi < 0
                if (end) vi = vi.inv()
                poly.add(vi); polyPv.add(k)
                if (end) {
                    val mi = if (mList == null || mList.isEmpty()) 0 else if (mAllSame) mList[0] else mList.getOrElse(polyIndex) { 0 }
                    val color = colors.getOrElse(mi) { colors.firstOrNull() ?: Colors.DEFAULT }
                    for (t in 1 until poly.size - 1) {
                        val a = poly[0]; val c = poly[t]; val d = poly[t + 1]
                        if (a < nv && c < nv && d < nv) b.tri(color, wp[a], wp[c], wp[d], normalAt(polyPv[0], a), normalAt(polyPv[t], c), normalAt(polyPv[t + 1], d))
                    }
                    poly.clear(); polyPv.clear()
                    polyIndex++
                }
            }
        }
        if (b.triangles == 0) throw ImportException("Aucun maillage dans ce fichier FBX")
        // Axe vertical : Y par défaut ; Z vers le haut → on redresse
        if (upAxis == 2) b.rotate(if (upSign >= 0) floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, -1f, 0f) else floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f))
        if (upAxis == 1 && upSign < 0) b.rotate(floatArrayOf(1f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, -1f))
        return Parsed(b, unitScale / 100f, "FBX")
    }

    private fun num(v: Any?): Double = when (v) {
        is Double -> v; is Float -> v.toDouble(); is Int -> v.toDouble(); is Long -> v.toDouble(); is Short -> v.toDouble(); else -> 0.0
    }

    private fun dArr(v: Any?): DoubleArray? = when (v) {
        is DoubleArray -> v
        is FloatArray -> DoubleArray(v.size) { v[it].toDouble() }
        else -> null
    }

    private fun iArr(v: Any?): IntArray? = when (v) {
        is IntArray -> v
        is LongArray -> IntArray(v.size) { v[it].toInt() }
        else -> null
    }

    /** Lit un nœud ; renvoie (null, suite) pour l'enregistrement de fin. */
    private fun readNode(bb: ByteBuffer, start: Int, big: Boolean): Pair<Node?, Int>? {
        if (start + (if (big) 25 else 13) > bb.limit()) return null
        var p = start
        val end: Long
        val numProps: Long
        if (big) { end = bb.getLong(p); numProps = bb.getLong(p + 8); p += 24 } else { end = bb.getInt(p).toLong() and 0xFFFFFFFFL; numProps = bb.getInt(p + 4).toLong() and 0xFFFFFFFFL; p += 12 }
        val nameLen = bb.get(p).toInt() and 0xFF
        p += 1
        if (end == 0L) return Pair(null, p + nameLen)
        val name = String(ByteArray(nameLen).also { a -> for (i in 0 until nameLen) a[i] = bb.get(p + i) }, Charsets.ISO_8859_1)
        p += nameLen
        val props = ArrayList<Any?>()
        for (i in 0 until numProps) {
            val t = bb.get(p).toInt().toChar()
            p += 1
            when (t) {
                'Y' -> { props.add(bb.getShort(p).toInt()); p += 2 }
                'C' -> { props.add(bb.get(p).toInt() != 0); p += 1 }
                'I' -> { props.add(bb.getInt(p)); p += 4 }
                'F' -> { props.add(bb.getFloat(p).toDouble()); p += 4 }
                'D' -> { props.add(bb.getDouble(p)); p += 8 }
                'L' -> { props.add(bb.getLong(p)); p += 8 }
                'S', 'R' -> {
                    val len = bb.getInt(p); p += 4
                    val a = ByteArray(len); for (k in 0 until len) a[k] = bb.get(p + k)
                    props.add(if (t == 'S') String(a, Charsets.UTF_8).let { s -> if (s.contains("\u0000\u0001")) s.substringBefore("\u0000\u0001") else s } else a)
                    p += len
                }
                'f', 'd', 'l', 'i', 'b' -> {
                    val count = bb.getInt(p); val enc = bb.getInt(p + 4); val clen = bb.getInt(p + 8); p += 12
                    val raw = ByteArray(clen); for (k in 0 until clen) raw[k] = bb.get(p + k)
                    p += clen
                    val esize = when (t) { 'f', 'i' -> 4; 'd', 'l' -> 8; else -> 1 }
                    val data = if (enc == 1) {
                        val inf = Inflater(); inf.setInput(raw)
                        val out = ByteArray(count * esize); var o = 0
                        while (o < out.size && !inf.finished()) { val n = inf.inflate(out, o, out.size - o); if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break; o += n }
                        inf.end(); out
                    } else raw
                    val ab = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                    props.add(when (t) {
                        'f' -> FloatArray(count) { ab.getFloat(it * 4) }
                        'd' -> DoubleArray(count) { ab.getDouble(it * 8) }
                        'l' -> LongArray(count) { ab.getLong(it * 8) }
                        'i' -> IntArray(count) { ab.getInt(it * 4) }
                        else -> BooleanArray(count) { data[it].toInt() != 0 }
                    })
                }
                else -> return Pair(Node(name, props, emptyList()), end.toInt())
            }
        }
        val children = ArrayList<Node>()
        while (p < end) {
            val r = readNode(bb, p, big) ?: break
            val (n, next) = r
            p = next
            if (n == null) break
            children.add(n)
        }
        return Pair(Node(name, props, children), end.toInt())
    }
}
