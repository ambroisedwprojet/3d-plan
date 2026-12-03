package com.ambroise.plan3d.inspi

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.ambroise.plan3d.model.Inspiration
import com.ambroise.plan3d.model.Project
import com.ambroise.plan3d.model.ProjectStore
import com.ambroise.plan3d.ui.Palette
import com.ambroise.plan3d.ui.Ui

/**
 * Reçoit ce qu'on partage depuis Pinterest, Instagram, le navigateur, la galerie…
 * (images ou liens), l'ajoute aux inspirations d'un projet puis ouvre l'écran Inspirations.
 */
class ShareReceiverActivity : Activity() {

    private lateinit var status: TextView
    private val uris = ArrayList<Uri>()
    private var link: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Palette.BG)
            setPadding(Ui.dp(this@ShareReceiverActivity, 40), Ui.dp(this@ShareReceiverActivity, 40), Ui.dp(this@ShareReceiverActivity, 40), Ui.dp(this@ShareReceiverActivity, 40))
        }
        box.addView(Ui.text(this, "✨  Nouvelle inspiration", 24f, Palette.TEXT, true).apply { gravity = Gravity.CENTER })
        box.addView(ProgressBar(this), Ui.lp(Ui.dp(this, 56), Ui.dp(this, 56)).apply { topMargin = Ui.dp(this@ShareReceiverActivity, 20) })
        status = Ui.text(this, "Préparation…", 16f, Palette.TEXT_SOFT).apply { gravity = Gravity.CENTER }
        box.addView(status, Ui.lp(-1, -2).apply { topMargin = Ui.dp(this@ShareReceiverActivity, 14) })
        setContentView(box)

        readIntent(intent)
        if (uris.isEmpty() && link == null) {
            Toast.makeText(this, "Rien à importer : partage une image ou un lien", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        chooseProject()
    }

    @Suppress("DEPRECATION")
    private fun readIntent(i: Intent) {
        when (i.action) {
            Intent.ACTION_SEND -> {
                val stream: Uri? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else i.getParcelableExtra(Intent.EXTRA_STREAM)
                if (stream != null) uris.add(stream)
                val text = i.getStringExtra(Intent.EXTRA_TEXT)
                if (stream == null && text != null) link = InspirationImporter.extractUrl(text)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list: ArrayList<Uri>? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                if (list != null) uris.addAll(list)
            }
        }
        val clip = i.clipData
        if (uris.isEmpty() && clip != null) for (k in 0 until clip.itemCount) clip.getItemAt(k).uri?.let { uris.add(it) }
    }

    private fun chooseProject() {
        val store = ProjectStore(this)
        val projects = store.list()
        val labels = (listOf("✨  Pour générer une maison", "＋  Nouveau projet") + projects.map { it.name }).toTypedArray()
        Ui.dialog(this)
            .setTitle("Ajouter l'inspiration à quel projet ?")
            .setItems(labels) { _, which ->
                if (which == 0) { importForGenerator(); return@setItems }
                val p = if (which == 1) store.create("Inspirations ${projects.size + 1}") else projects[which - 2]
                importInto(store, p)
            }
            .setOnCancelListener { finish() }
            .show()
    }

    /** Pour le générateur : l'image (ou tout le tableau Pinterest) rejoint ses inspirations, puis on l'ouvre. */
    private fun importForGenerator() {
        status.text = "Récupération des images…"
        Thread {
            val added = ArrayList<Inspiration>()
            var error: String? = null
            try {
                for (u in uris) InspirationImporter.fromUri(this, u)?.let { added.add(it) }
                link?.let { l -> added.addAll(InspirationImporter.fromLink(this, l)) }
            } catch (e: Exception) {
                error = "Impossible de récupérer l'image (${e.message ?: "connexion"})."
            }
            for ((k, a) in added.withIndex()) {
                runOnUiThread { status.text = "Analyse ${k + 1} / ${added.size} : couleurs, matières, meubles…" }
                InspirationAnalyzer.analyze(this, a)
            }
            GeneratorInbox.add(this, added)
            runOnUiThread {
                if (added.isEmpty()) {
                    status.setTextColor(Color.rgb(180, 71, 58))
                    status.text = (error ?: "Aucune image trouvée.") + "\n\nAstuce : dans Pinterest, enregistre l'image puis partage-la depuis la galerie."
                    status.postDelayed({ finish() }, 4500)
                } else {
                    Toast.makeText(this, "${added.size} inspiration${if (added.size > 1) "s" else ""} ajoutée${if (added.size > 1) "s" else ""} au générateur", Toast.LENGTH_LONG).show()
                    startActivity(Intent(this, com.ambroise.plan3d.ui.GeneratorActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
                    finish()
                }
            }
        }.start()
    }

    private fun importInto(store: ProjectStore, p: Project) {
        status.text = "Récupération de l'image…"
        Thread {
            val added = ArrayList<Inspiration>()
            var error: String? = null
            try {
                for (u in uris) InspirationImporter.fromUri(this, u)?.let { added.add(it) }
                val l = link
                if (l != null) {
                    val insp = InspirationImporter.fromUrl(this, l)
                    if (insp != null) added.add(insp) else error = "Je n'ai pas trouvé d'image sur cette page."
                }
            } catch (e: Exception) {
                error = "Impossible de récupérer l'image (${e.message ?: "connexion"})."
            }
            runOnUiThread { status.text = "Analyse des couleurs et des meubles…" }
            for (a in added) InspirationAnalyzer.analyze(this, a)
            val fresh = store.load(p.id) ?: p
            fresh.inspirations.addAll(added)
            store.save(fresh)
            runOnUiThread {
                if (added.isEmpty()) {
                    status.setTextColor(Color.rgb(180, 71, 58))
                    status.text = (error ?: "Aucune image trouvée.") + "\n\nAstuce : dans Pinterest, enregistre l'image puis partage-la depuis la galerie."
                    status.postDelayed({ finish() }, 4500)
                } else {
                    if (error != null) Toast.makeText(this, error, Toast.LENGTH_LONG).show()
                    startActivity(Intent(this, InspirationActivity::class.java).putExtra(InspirationActivity.EXTRA_ID, fresh.id))
                    finish()
                }
            }
        }.start()
    }
}
