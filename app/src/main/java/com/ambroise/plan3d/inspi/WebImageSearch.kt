package com.ambroise.plan3d.inspi

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Photo trouvée sur internet : image en grand, vignette, page d'origine (fiche produit). */
class WebImage(val full: String, val thumb: String, val page: String?, val title: String) {
    /** Site d'origine (ex. « ikea.com »). */
    val site: String get() = host(page ?: full)

    companion object {
        fun host(url: String): String = try { URL(url).host.removePrefix("www.") } catch (e: Exception) { "" }
    }
}

/**
 * Recherche d'images sur le web (Bing Images, puis DuckDuckGo en secours), sans clé ni compte.
 * Les photos servent à fabriquer des modèles 3D sur la tablette, pour un usage personnel.
 * Fonctions bloquantes : à appeler hors du fil principal.
 */
object WebImageSearch {
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; SM-X826B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    fun search(query: String, max: Int = 30): List<WebImage> {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        var last: Exception? = null
        val sources: List<() -> List<WebImage>> = listOf(
            { parseBing(get("https://www.bing.com/images/async?q=$q&first=0&count=$max&mmasync=1&setlang=fr&cc=FR&adlt=moderate")) },
            { parseBing(get("https://www.bing.com/images/search?q=$q&form=HDRSC2&first=1&setlang=fr&cc=FR")) },
            { duck(q) }
        )
        for (s in sources) {
            try {
                val r = s()
                if (r.isNotEmpty()) return r.take(max)
            } catch (e: Exception) {
                last = e
            }
        }
        if (last != null) throw IllegalStateException("Recherche d'images impossible (${last.message ?: "pas de connexion ?"})")
        return emptyList()
    }

    private fun duck(q: String): List<WebImage> {
        val page = get("https://duckduckgo.com/?q=$q&iax=images&ia=images")
        val vqd = Regex("vqd=['\"]?([0-9-]+)").find(page)?.groupValues?.get(1) ?: return emptyList()
        val json = get("https://duckduckgo.com/i.js?l=fr-fr&o=json&q=$q&vqd=$vqd&f=,,,,,&p=1", "https://duckduckgo.com/")
        return parseDuck(json)
    }

    private fun unescape(s: String): String = s
        .replace("&quot;", "\"").replace("&#34;", "\"").replace("&#39;", "'").replace("&#x27;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

    /** Résultats de Bing : attribut m="{…murl…turl…purl…}" de chaque vignette. */
    fun parseBing(html: String): List<WebImage> {
        val out = LinkedHashMap<String, WebImage>()
        for (m in Regex("\\sm=\"(\\{[^\"]*\\})\"").findAll(html)) {
            val o = try { JSONObject(unescape(m.groupValues[1])) } catch (e: Exception) { null } ?: continue
            val murl = o.optString("murl", "")
            val turl = o.optString("turl", "")
            if (!murl.startsWith("http") && !turl.startsWith("http")) continue
            val full = if (murl.startsWith("http")) murl else turl
            val page = if (o.has("purl")) o.optString("purl", "").takeIf { it.startsWith("http") } else null
            if (!out.containsKey(full)) out[full] = WebImage(full, if (turl.startsWith("http")) turl else full, page, o.optString("t", ""))
        }
        if (out.isEmpty()) {
            // secours : liens bruts dans la page
            val murls = Regex("murl&quot;:&quot;(.*?)&quot;").findAll(html).map { unescape(it.groupValues[1]) }.toList()
            val turls = Regex("turl&quot;:&quot;(.*?)&quot;").findAll(html).map { unescape(it.groupValues[1]) }.toList()
            for ((i, u) in murls.withIndex()) if (u.startsWith("http") && !out.containsKey(u)) out[u] = WebImage(u, turls.getOrNull(i)?.takeIf { it.startsWith("http") } ?: u, null, "")
        }
        return out.values.toList()
    }

    /** Résultats de DuckDuckGo (i.js) : {"results":[{"image","thumbnail","url","title"}]}. */
    fun parseDuck(json: String): List<WebImage> {
        val o = try { JSONObject(json) } catch (e: Exception) { return emptyList() }
        val arr = o.optJSONArray("results") ?: return emptyList()
        val out = ArrayList<WebImage>()
        for (i in 0 until arr.length()) {
            val r = arr.optJSONObject(i) ?: continue
            val img = r.optString("image", "")
            if (!img.startsWith("http")) continue
            val th = r.optString("thumbnail", "").takeIf { it.startsWith("http") } ?: img
            out.add(WebImage(img, th, r.optString("url", "").takeIf { it.startsWith("http") }, r.optString("title", "")))
        }
        return out
    }

    private fun get(url: String, referer: String? = null): String = String(download(url, 6_000_000, referer), Charsets.UTF_8)

    /** Télécharge une page ou une image (taille limitée). */
    fun download(url: String, maxBytes: Int = 8_000_000, referer: String? = null): ByteArray {
        var target = url
        repeat(5) {
            val conn = URL(target).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept-Language", "fr-FR,fr;q=0.9,en;q=0.7")
            conn.setRequestProperty("Accept", "text/html,application/json,image/avif,image/webp,image/*,*/*;q=0.8")
            if (referer != null) conn.setRequestProperty("Referer", referer)
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: throw IllegalStateException("redirection sans adresse")
                    target = URL(URL(target), loc).toString()
                    return@repeat
                }
                if (code >= 400) throw IllegalStateException("le site a répondu $code")
                conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) throw IllegalStateException("fichier trop lourd")
                        out.write(buf, 0, n)
                    }
                    return out.toByteArray()
                }
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("trop de redirections")
    }
}
