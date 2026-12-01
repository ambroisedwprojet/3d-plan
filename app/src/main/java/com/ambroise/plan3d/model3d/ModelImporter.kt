package com.ambroise.plan3d.model3d

import java.io.File
import java.util.zip.ZipInputStream

/** Ouvre un fichier 3D (.glb, .gltf, .obj, .fbx, .dae, .3ds, ou une archive .zip/.kmz qui en contient un). */
object ModelImporter {
    val EXTENSIONS = listOf("glb", "gltf", "obj", "fbx", "dae", "3ds", "stl", "zip", "kmz")
    private val PRIORITY = listOf("glb", "gltf", "obj", "fbx", "dae", "3ds", "stl")
    private const val MAX_UNZIP = 400L * 1024 * 1024

    fun isSupported(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in EXTENSIONS

    /** Devine l'extension d'après les premiers octets si le nom n'en a pas. */
    fun sniff(f: File): String? {
        val head = ByteArray(32)
        val n = f.inputStream().use { it.read(head) }
        if (n < 4) return null
        val s = String(head, 0, n, Charsets.ISO_8859_1)
        return when {
            s.startsWith("glTF") -> "glb"
            s.startsWith("PK") -> "zip"
            s.startsWith("Kaydara FBX") -> "fbx"
            head[0] == 0x4D.toByte() && head[1] == 0x4D.toByte() -> "3ds"
            s.trimStart().startsWith("{") -> "gltf"
            s.contains("<?xml") || s.contains("<COLLADA") -> "dae"
            s.startsWith("solid") -> "stl"
            s.startsWith("v ") || s.startsWith("# ") || s.startsWith("o ") || s.startsWith("mtllib") || s.startsWith("g ") -> "obj"
            else -> null
        }
    }

    /**
     * Prépare le fichier : décompresse une archive et liste les modèles trouvés (du meilleur format disponible).
     * Renvoie des paires (fichier, nom affiché).
     */
    fun candidates(file: File, displayName: String, work: File): List<Pair<File, String>> {
        val ext = displayName.substringAfterLast('.', "").lowercase().takeIf { it in EXTENSIONS } ?: sniff(file)
            ?: throw ImportException("Format non reconnu. Formats acceptés : GLB, glTF, OBJ, FBX, DAE, 3DS, STL ou ZIP.")
        if (ext == "skp") throw ImportException("Les fichiers SketchUp (.skp) ne sont pas pris en charge : choisis Collada (.dae) ou OBJ.")
        if (ext != "zip" && ext != "kmz") {
            val name = if (displayName.substringAfterLast('.', "").lowercase() == ext) displayName else "$displayName.$ext"
            return listOf(file to name)
        }
        work.deleteRecursively()
        work.mkdirs()
        unzip(file, work)
        val all = work.walkTopDown().filter { it.isFile }.toList()
        for (e in PRIORITY) {
            val found = all.filter { it.name.endsWith(".$e", true) }.sortedBy { it.name.lowercase() }
            if (found.isNotEmpty()) return found.map { it to it.name }
        }
        val skp = all.any { it.name.endsWith(".skp", true) }
        throw ImportException(if (skp) "Cette archive contient un fichier SketchUp (.skp), non pris en charge : choisis le format Collada (.dae) ou OBJ sur le site." else "Aucun modèle 3D (GLB, glTF, OBJ, FBX, DAE, 3DS, STL) dans cette archive.")
    }

    /** Lit un fichier modèle (déjà décompressé). */
    fun readOne(target: File, name: String, imageColor: (ByteArray) -> Int?): Parsed {
        val ext = name.substringAfterLast('.', "").lowercase().takeIf { it in EXTENSIONS } ?: sniff(target) ?: ""
        val env = ImportEnv(target.parentFile, imageColor)
        return when (ext) {
            "glb" -> GltfParser.parseGlb(target, env)
            "gltf" -> GltfParser.parseGltf(target, env)
            "obj" -> ObjParser.parse(target, env)
            "fbx" -> FbxParser.parse(target)
            "dae" -> DaeParser.parse(target, env)
            "3ds" -> Max3dsParser.parse(target)
            "stl" -> StlParser.parse(target)
            else -> throw ImportException("Format .$ext non pris en charge")
        }
    }

    /** Lit le premier modèle trouvé (archive comprise). */
    fun read(file: File, displayName: String, work: File, imageColor: (ByteArray) -> Int?): Pair<Parsed, String> {
        val c = candidates(file, displayName, work)
        val (f, n) = c.maxByOrNull { it.first.length() } ?: c.first()
        return readOne(f, n, imageColor) to n
    }

    /** Unité vers les mètres : celle du fichier si connue, sinon devinée d'après la taille. */
    fun unitFor(p: Parsed): Float {
        p.unit?.let { if (it > 0f) return it }
        val b = p.builder.bounds()
        val m = maxOf(b[3] - b[0], b[4] - b[1], b[5] - b[2])
        return when {
            m > 400f -> 0.001f
            m > 9f -> 0.01f
            else -> 1f
        }
    }

    fun unitLabel(u: Float): String = when {
        u <= 0.0011f -> "mm"
        u <= 0.011f -> "cm"
        u <= 0.03f -> "pouces"
        else -> "m"
    }

    private fun unzip(zip: File, dest: File) {
        var total = 0L
        val root = dest.canonicalPath + File.separator
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val out = File(dest, e.name)
                if (!out.canonicalPath.startsWith(root)) continue
                if (e.isDirectory) { out.mkdirs(); continue }
                out.parentFile?.mkdirs()
                out.outputStream().use { o ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val n = z.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_UNZIP) throw ImportException("Archive trop volumineuse")
                        o.write(buf, 0, n)
                    }
                }
                // archive dans l'archive (ex. Sketchfab : source.zip)
                if (out.name.endsWith(".zip", true) && total < MAX_UNZIP / 2) {
                    val sub = File(out.parentFile, out.nameWithoutExtension + "_zip")
                    try { unzip(out, sub) } catch (_: Exception) {}
                }
            }
        }
    }
}
