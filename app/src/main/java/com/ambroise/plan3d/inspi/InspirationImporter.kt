package com.ambroise.plan3d.inspi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.ambroise.plan3d.model.Inspiration
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** Récupère une image (fichier partagé, galerie, lien Pinterest ou autre site) et l'enregistre dans l'appli. */
object InspirationImporter {
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; SM-X826B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    private const val MAX_BYTES = 25 * 1024 * 1024

    fun dir(ctx: Context): File = File(ctx.filesDir, "inspirations").apply { mkdirs() }

    fun file(ctx: Context, insp: Inspiration): File = File(dir(ctx), insp.file)

    /** Premier lien http(s) trouvé dans un texte partagé (ex. « Regarde cette épingle : https://pin.it/… »). */
    fun extractUrl(text: String): String? =
        Regex("https?://[^\\s\"'<>]+").find(text)?.value?.trimEnd(')', '.', ',', ';', '!', '?')

    fun fromUri(ctx: Context, uri: Uri, source: String? = null): Inspiration? {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { readLimited(it) } ?: return null
        val bmp = decode(bytes) ?: return null
        return save(ctx, bmp, source)
    }

    /** Image déjà téléchargée (recherche d'images). */
    fun fromBytes(ctx: Context, bytes: ByteArray, source: String?): Inspiration? {
        val bmp = decode(bytes) ?: return null
        return save(ctx, bmp, source)
    }

    /** Lien vers une image ou vers une page (épingle Pinterest, Instagram, Houzz, boutique…). */
    fun fromUrl(ctx: Context, url: String): Inspiration? {
        val first = download(url)
        val bytes: ByteArray
        if (first.contentType.startsWith("image/")) {
            bytes = first.bytes
        } else {
            val html = String(first.bytes, Charsets.UTF_8)
            val img = findImage(html, first.finalUrl) ?: return null
            val second = download(img)
            if (!second.contentType.startsWith("image/") && decode(second.bytes) == null) return null
            bytes = second.bytes
        }
        val bmp = decode(bytes) ?: return null
        return save(ctx, bmp, url)
    }

    /**
     * Lien partagé : une image, une épingle (son image), ou un tableau Pinterest (jusqu'à [max] images du tableau).
     * Les images trouvées sont enregistrées (pas encore analysées).
     */
    fun fromLink(ctx: Context, url: String, max: Int = 12): List<Inspiration> {
        val first = download(url)
        if (first.contentType.startsWith("image/")) return listOfNotNull(decode(first.bytes)?.let { save(ctx, it, url) })
        val html = String(first.bytes, Charsets.UTF_8)
        val fin = first.finalUrl
        val board = Regex("https?://([a-z]+\\.)?pinterest\\.[a-z.]+/(?!pin/)([^/?#]+)/([^/?#]+)/?", RegexOption.IGNORE_CASE).find(fin) != null &&
            !fin.contains("/pin/") && !fin.contains("/search/") && !fin.contains("/ideas/")
        if (board) {
            val seen = LinkedHashMap<String, String>()
            for (m in Regex("https://i\\.pinimg\\.com/(?:originals|736x|564x|474x|236x)/([0-9a-f]{2}/[0-9a-f]{2}/[0-9a-f]{2}/[0-9a-f]+)\\.(jpg|jpeg|png|webp)", RegexOption.IGNORE_CASE).findAll(html)) {
                val key = m.groupValues[1]
                if (key !in seen) seen[key] = "https://i.pinimg.com/736x/$key.${m.groupValues[2]}"
                if (seen.size >= max) break
            }
            if (seen.size >= 2) {
                val out = ArrayList<Inspiration>()
                for (img in seen.values) {
                    try {
                        val d = download(img)
                        decode(d.bytes)?.let { out.add(save(ctx, it, url)) }
                    } catch (e: Exception) { }
                }
                if (out.isNotEmpty()) return out
            }
        }
        val img = findImage(html, fin) ?: return emptyList()
        val second = download(img)
        val bmp = decode(second.bytes) ?: return emptyList()
        return listOf(save(ctx, bmp, url))
    }

    /** Image principale d'une page : balises og:image / twitter:image, sinon une image Pinterest. */
    fun findImage(html: String, base: String): String? {
        val patterns = listOf(
            "<meta[^>]+property=[\"']og:image(?::secure_url)?[\"'][^>]+content=[\"']([^\"']+)[\"']",
            "<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+property=[\"']og:image(?::secure_url)?[\"']",
            "<meta[^>]+name=[\"']twitter:image(?::src)?[\"'][^>]+content=[\"']([^\"']+)[\"']",
            "<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+name=[\"']twitter:image(?::src)?[\"']",
            "<link[^>]+rel=[\"']image_src[\"'][^>]+href=[\"']([^\"']+)[\"']",
            "(https://i\\.pinimg\\.com/(?:originals|736x|564x)/[^\"'\\s\\\\]+\\.(?:jpg|jpeg|png|webp))"
        )
        for (p in patterns) {
            val m = Regex(p, RegexOption.IGNORE_CASE).find(html) ?: continue
            val raw = m.groupValues[1].replace("&amp;", "&")
            return try { URL(URL(base), raw).toString() } catch (e: Exception) { raw }
        }
        return null
    }

    private class Downloaded(val bytes: ByteArray, val contentType: String, val finalUrl: String)

    private fun download(url: String, depth: Int = 0): Downloaded {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Accept-Language", "fr-FR,fr;q=0.9,en;q=0.8")
        conn.setRequestProperty("Accept", "text/html,image/avif,image/webp,image/*,*/*;q=0.8")
        try {
            val code = conn.responseCode
            if (code in 300..399 && depth < 5) {
                val loc = conn.getHeaderField("Location")
                if (loc != null) return download(URL(URL(url), loc).toString(), depth + 1)
            }
            if (code >= 400) throw IllegalStateException("Le site a répondu $code")
            val bytes = conn.inputStream.use { readLimited(it) }
            return Downloaded(bytes, conn.contentType ?: "", conn.url.toString())
        } finally {
            conn.disconnect()
        }
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > MAX_BYTES) throw IllegalStateException("Image trop lourde")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun decode(bytes: ByteArray, maxSide: Int = 2400): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    fun loadBitmap(ctx: Context, insp: Inspiration, maxSide: Int): Bitmap? {
        val f = file(ctx, insp)
        if (!f.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
        return BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun save(ctx: Context, src: Bitmap, source: String?): Inspiration {
        val maxSide = 1600
        val scale = minOf(1f, maxSide.toFloat() / maxOf(src.width, src.height))
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true) else src
        val id = UUID.randomUUID().toString()
        val name = "$id.jpg"
        File(dir(ctx), name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        return Inspiration(id, name, source)
    }

    fun delete(ctx: Context, insp: Inspiration) {
        file(ctx, insp).delete()
    }
}
