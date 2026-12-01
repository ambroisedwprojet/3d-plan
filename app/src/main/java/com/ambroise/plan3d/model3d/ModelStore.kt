package com.ambroise.plan3d.model3d

import java.io.DataInputStream
import java.io.File

/** Modèles 3D importés, rangés dans files/models/<id>.p3m. */
object ModelStore {
    @Volatile private var dir: File? = null
    private val hulls = HashMap<String, FloatArray?>()
    private val meshes = object : LinkedHashMap<String, MeshData>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MeshData>?) = size > 6
    }

    fun init(filesDir: File) {
        dir = File(filesDir, "models").apply { mkdirs() }
    }

    fun file(id: String): File? = dir?.let { File(it, "$id.p3m") }

    fun exists(id: String?): Boolean = id != null && hull(id) != null

    fun save(id: String, m: MeshData) {
        val f = file(id) ?: return
        m.save(f)
        synchronized(this) { hulls[id] = m.hull; meshes[id] = m }
    }

    fun delete(id: String) {
        file(id)?.delete()
        synchronized(this) { hulls.remove(id); meshes.remove(id) }
    }

    /** Maillage complet (lu sur le fil du rendu). */
    fun load(id: String): MeshData? {
        synchronized(this) { meshes[id]?.let { return it } }
        val f = file(id) ?: return null
        if (!f.exists()) return null
        val m = MeshData.load(f) ?: return null
        synchronized(this) { meshes[id] = m; hulls[id] = m.hull }
        return m
    }

    /** Contour vu de dessus (lecture de l'en-tête seulement). */
    fun hull(id: String): FloatArray? {
        synchronized(this) { if (hulls.containsKey(id)) return hulls[id] }
        val f = file(id)
        val h = if (f == null || !f.exists()) null else try {
            DataInputStream(f.inputStream().buffered()).use { i ->
                i.readInt(); i.readInt()
                repeat(3) { i.readFloat() }
                val n = i.readInt()
                FloatArray(n) { i.readFloat() }
            }
        } catch (e: Exception) {
            null
        }
        synchronized(this) { hulls[id] = h }
        return h
    }
}
