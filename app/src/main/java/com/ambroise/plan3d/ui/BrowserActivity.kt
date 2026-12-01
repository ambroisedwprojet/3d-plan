package com.ambroise.plan3d.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.ambroise.plan3d.model3d.ModelImporter
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Navigateur intégré vers les sites de modèles 3D gratuits.
 * Un modèle téléchargé (GLB, OBJ, FBX, DAE, 3DS, STL, ZIP) part directement à l'import,
 * avec le lien de la page et la licence devinée.
 */
class BrowserActivity : Activity() {

    companion object {
        const val RES_IDS = "ids"
        private const val REQ_IMPORT = 1
        private const val DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
    }

    class Site(val name: String, val url: String, val tip: String)

    private val sites = listOf(
        Site("Sketchfab", "https://sketchfab.com/search?features=downloadable&type=models&q=furniture",
            "Compte gratuit nécessaire pour télécharger. « Download 3D Model » puis glTF ou GLB. La licence est affichée sous le modèle."),
        Site("Poly Pizza", "https://poly.pizza/search/furniture", "Meubles low poly en GLB, sous licence CC0 ou CC BY. Bouton « Download » puis GLB."),
        Site("Kenney", "https://kenney.nl/assets/category:3D", "Packs entiers en CC0 (zip). L'appli te laisse choisir le meuble dans le pack."),
        Site("Quaternius", "https://quaternius.com/", "Packs CC0 (glTF, FBX, OBJ) : télécharge le zip, puis choisis le modèle."),
        Site("Poly Haven", "https://polyhaven.com/models", "Modèles réalistes CC0. Choisis glTF en 1k pour rester léger."),
        Site("3D Warehouse", "https://3dwarehouse.sketchup.com/search/models?q=furniture",
            "Choisis « Collada File » (.dae ou .kmz). Les fichiers SketchUp (.skp) ne s'ouvrent pas ici."),
        Site("BlenderKit", "https://www.blenderkit.com/asset-gallery?query=category_subtree:furniture",
            "Beaucoup de modèles ne s'ouvrent que dans Blender : prends ceux proposés en FBX, OBJ ou glTF."),
        Site("Free3D", "https://free3d.com/3d-models/furniture", "Vérifie la licence (souvent usage personnel). Formats OBJ, FBX, 3DS."),
        Site("CGTrader", "https://www.cgtrader.com/free-3d-models/furniture", "Garde le filtre « Free ». Licence Royalty Free ; formats OBJ, FBX ou glTF.")
    )

    private lateinit var web: WebView
    private lateinit var urlField: EditText
    private lateinit var tipView: TextView
    private lateinit var progress: ProgressBar
    private lateinit var status: TextView
    private lateinit var statusBar: LinearLayout
    private val main = Handler(Looper.getMainLooper())
    private val imported = ArrayList<String>()
    private var desktop = false
    private var busy = false

    private fun dp(v: Int) = Ui.dp(this, v)

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Palette.BG) }

        val bar = Ui.row(this).apply { setBackgroundColor(Palette.BAR); setPadding(dp(8), 0, dp(10), 0) }
        bar.addView(Ui.button(this, "✕  Fermer", Ui.Style.DARK) { close() }, Ui.lp(-2, dp(44)).apply { leftMargin = dp(4) })
        bar.addView(Ui.button(this, "‹", Ui.Style.DARK) { if (web.canGoBack()) web.goBack() }.apply { textSize = 20f }, Ui.lp(dp(50), dp(44)).apply { leftMargin = dp(6) })
        bar.addView(Ui.button(this, "›", Ui.Style.DARK) { if (web.canGoForward()) web.goForward() }.apply { textSize = 20f }, Ui.lp(dp(50), dp(44)).apply { leftMargin = dp(4) })
        bar.addView(Ui.button(this, "⟳", Ui.Style.DARK) { web.reload() }.apply { textSize = 18f }, Ui.lp(dp(50), dp(44)).apply { leftMargin = dp(4) })
        urlField = EditText(this).apply {
            setSingleLine(true)
            textSize = 14f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.argb(150, 255, 255, 255))
            hint = "Adresse ou recherche"
            imeOptions = EditorInfo.IME_ACTION_GO
            background = Ui.rounded(Color.argb(46, 255, 255, 255), dp(10).toFloat())
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setSelectAllOnFocus(true)
            setOnEditorActionListener { _, id, ev ->
                if (id == EditorInfo.IME_ACTION_GO || (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER)) {
                    go(text.toString())
                    Ui.hideKeyboard(this)
                    true
                } else false
            }
        }
        bar.addView(urlField, Ui.lp(0, dp(44), 1f).apply { leftMargin = dp(10) })
        lateinit var deskBtn: android.widget.Button
        deskBtn = Ui.button(this, "🖥  Ordinateur", Ui.Style.DARK) {
            desktop = !desktop
            web.settings.userAgentString = if (desktop) DESKTOP_UA else null
            deskBtn.text = if (desktop) "📱  Tablette" else "🖥  Ordinateur"
            web.reload()
        }
        bar.addView(deskBtn, Ui.lp(-2, dp(44)).apply { leftMargin = dp(8) })
        root.addView(bar, Ui.lp(-1, dp(60)))

        val chips = Ui.row(this).apply { setPadding(dp(10), dp(8), dp(10), dp(8)) }
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips); setBackgroundColor(Palette.PANEL) }
        for (s in sites) {
            chips.addView(Ui.button(this, s.name, Ui.Style.CHIP) { open(s) }.apply { textSize = 13.5f }, Ui.lp(-2, dp(40)).apply { rightMargin = dp(8) })
        }
        root.addView(hs, Ui.lp(-1, -2))
        tipView = Ui.tip(this, "Choisis un site. Quand tu télécharges un modèle (GLB, glTF, OBJ, FBX, DAE, 3DS, STL ou ZIP), il est importé directement dans Mes meubles avec sa source et sa licence.")
        root.addView(tipView, Ui.lp(-1, -2).apply { setMargins(dp(10), dp(6), dp(10), dp(6)) })

        statusBar = Ui.row(this).apply { setPadding(dp(14), dp(8), dp(14), dp(8)); setBackgroundColor(Palette.ACCENT_SOFT); visibility = View.GONE }
        status = Ui.text(this, "", 13.5f, Palette.TEXT)
        statusBar.addView(status, Ui.lp(0, -2, 1f))
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        statusBar.addView(progress, Ui.lp(dp(200), -2))
        root.addView(statusBar, Ui.lp(-1, -2))

        web = WebView(this)
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url.toString()
                return !(u.startsWith("http://") || u.startsWith("https://"))
            }
            override fun onPageFinished(view: WebView, url: String) {
                if (!urlField.hasFocus()) urlField.setText(url)
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) {
                if (!busy) {
                    statusBar.visibility = if (p < 100) View.VISIBLE else View.GONE
                    status.text = "Chargement…"
                    progress.progress = p
                }
            }
        }
        web.addJavascriptInterface(Bridge(), "Plan3DBridge")
        web.setDownloadListener { url, ua, cd, mime, _ ->
            val name = URLUtil.guessFileName(url, cd, mime)
            when {
                url.startsWith("blob:") -> fetchBlob(url, name, mime ?: "")
                url.startsWith("data:") -> saveData(url, name)
                else -> download(url, ua, name)
            }
        }
        root.addView(web, Ui.lp(-1, 0, 1f))
        setContentView(root)
        open(sites[0])
    }

    private fun open(s: Site) {
        tipView.text = "${s.name} · ${s.tip}"
        web.loadUrl(s.url)
    }

    private fun go(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        val url = if (t.contains(' ') || !t.contains('.')) "https://duckduckgo.com/?q=" + java.net.URLEncoder.encode("$t modèle 3D gratuit glb", "UTF-8")
        else if (t.startsWith("http")) t else "https://$t"
        web.loadUrl(url)
    }

    private fun showStatus(s: String, p: Int) = main.post {
        statusBar.visibility = View.VISIBLE
        status.text = s
        progress.isIndeterminate = p < 0
        if (p >= 0) progress.progress = p
    }

    private fun hideStatus() = main.post { statusBar.visibility = View.GONE; busy = false }

    private fun dlDir() = File(cacheDir, "downloads").apply { mkdirs() }

    private fun safe(name: String) = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifEmpty { "modele" }

    private fun download(url: String, ua: String?, name: String) {
        if (busy) { Ui.toast(this, "Un téléchargement est déjà en cours"); return }
        busy = true
        val page = web.url
        showStatus("Téléchargement de $name…", -1)
        Thread {
            try {
                val c = URL(url).openConnection() as HttpURLConnection
                c.instanceFollowRedirects = true
                c.connectTimeout = 20000
                c.readTimeout = 60000
                CookieManager.getInstance().getCookie(url)?.let { c.setRequestProperty("Cookie", it) }
                c.setRequestProperty("User-Agent", ua ?: web.settings.userAgentString)
                if (page != null) c.setRequestProperty("Referer", page)
                val total = c.contentLengthLong
                val realName = c.getHeaderField("Content-Disposition")?.let { URLUtil.guessFileName(url, it, c.contentType) } ?: name
                val f = File(dlDir(), safe(realName))
                c.inputStream.use { i ->
                    FileOutputStream(f).use { o ->
                        val buf = ByteArray(1 shl 16)
                        var done = 0L
                        var last = 0L
                        while (true) {
                            val n = i.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            done += n
                            if (done - last > 300_000) {
                                last = done
                                showStatus("Téléchargement de $realName… ${done / 1_000_000} Mo", if (total > 0) (done * 100 / total).toInt() else -1)
                            }
                        }
                    }
                }
                hideStatus()
                main.post { downloaded(f, realName) }
            } catch (e: Exception) {
                hideStatus()
                main.post { Ui.toast(this, "Échec du téléchargement : ${e.message ?: e.javaClass.simpleName}") }
            }
        }.start()
    }

    private fun saveData(url: String, name: String) {
        try {
            val bytes = Base64.decode(url.substringAfter(","), Base64.DEFAULT)
            val f = File(dlDir(), safe(name))
            f.writeBytes(bytes)
            downloaded(f, name)
        } catch (e: Exception) {
            Ui.toast(this, "Fichier illisible")
        }
    }

    private fun fetchBlob(url: String, name: String, mime: String) {
        showStatus("Récupération de $name…", -1)
        val js = """
            (function(){var x=new XMLHttpRequest();x.open('GET','$url',true);x.responseType='blob';
            x.onload=function(){var r=new FileReader();r.onloadend=function(){Plan3DBridge.onBlob(r.result,'${name.replace("'", "")}')};r.readAsDataURL(x.response)};
            x.onerror=function(){Plan3DBridge.onBlob('','')};x.send();})()
        """.trimIndent()
        web.evaluateJavascript(js, null)
    }

    inner class Bridge {
        @JavascriptInterface
        fun onBlob(dataUrl: String, name: String) {
            main.post {
                hideStatus()
                if (dataUrl.isEmpty()) Ui.toast(this@BrowserActivity, "Téléchargement impossible depuis cette page")
                else saveData(dataUrl, name.ifEmpty { "modele.glb" })
            }
        }
    }

    /** Fichier reçu : s'il s'agit d'un modèle 3D, on lit le titre et la licence de la page puis on importe. */
    private fun downloaded(f: File, name: String) {
        val ok = ModelImporter.isSupported(name) || ModelImporter.sniff(f) != null
        if (!ok) {
            val ext = name.substringAfterLast('.', "?")
            Ui.dialog(this).setTitle("Format .$ext non pris en charge")
                .setMessage("L'appli lit les modèles GLB, glTF, OBJ, FBX (binaire), DAE, 3DS, STL et les archives ZIP qui en contiennent.\n\nSur le site, choisis un de ces formats.")
                .setPositiveButton("OK", null).show()
            return
        }
        val pageUrl = web.url
        web.evaluateJavascript("(function(){return document.title+'\\n'+(document.body?document.body.innerText.substring(0,30000):'');})()") { res ->
            val text = try { org.json.JSONTokener(res).nextValue() as? String } catch (e: Exception) { null } ?: ""
            val title = text.substringBefore('\n')
            val (modelName, author) = parseTitle(title)
            val lic = ModelImportActivity.guessLicense(pageUrl, text)
            val i = Intent(this, ModelImportActivity::class.java)
                .putExtra(ModelImportActivity.EXTRA_PATH, f.absolutePath)
                .putExtra(ModelImportActivity.EXTRA_NAME, name)
                .putExtra(ModelImportActivity.EXTRA_SOURCE, pageUrl)
            if (lic != null) i.putExtra(ModelImportActivity.EXTRA_LICENSE, lic)
            if (author != null) i.putExtra(ModelImportActivity.EXTRA_AUTHOR, author)
            if (modelName != null) i.putExtra(ModelImportActivity.EXTRA_TITLE, modelName)
            startActivityForResult(i, REQ_IMPORT)
        }
    }

    /** Titre de page → (nom du modèle, auteur), selon les formats courants des sites. */
    private fun parseTitle(t: String): Pair<String?, String?> {
        if (t.isBlank()) return null to null
        Regex("^(.+?) - Download Free 3D model by (.+?)(?: \\(@[^)]*\\))?(?: \\[[^]]*])? - Sketchfab").find(t)?.let { return it.groupValues[1] to it.groupValues[2] }
        Regex("^(.+?) - 3D model by (.+?)(?: \\(@[^)]*\\))?(?: \\[[^]]*])? - Sketchfab").find(t)?.let { return it.groupValues[1] to it.groupValues[2] }
        Regex("^(.+?) by (.+?) [-|–] ").find(t)?.let { return it.groupValues[1] to it.groupValues[2] }
        val name = t.split(" - ", " | ", " – ").firstOrNull()?.trim()?.takeIf { it.length in 2..60 }
        return name to null
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_IMPORT && resultCode == RESULT_OK) {
            data?.getStringExtra(ModelImportActivity.RES_LIB_ID)?.let { imported.add(it) }
            Ui.dialog(this).setTitle("Modèle ajouté à Mes meubles")
                .setMessage("Tu peux continuer à chercher d'autres modèles, ou revenir au plan pour le placer.")
                .setPositiveButton("Revenir au plan") { _, _ -> close() }
                .setNegativeButton("Continuer", null).show()
        }
    }

    private fun close() {
        setResult(RESULT_OK, Intent().putExtra(RES_IDS, imported.toTypedArray()))
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else close()
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    @Suppress("unused")
    private fun center(v: TextView) { v.gravity = Gravity.CENTER }
}
