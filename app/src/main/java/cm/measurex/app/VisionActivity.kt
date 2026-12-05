package cm.measurex.app

import android.graphics.Bitmap
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.io.File
import java.io.FileOutputStream

/**
 * Analyse d'une photo par un modèle embarqué. Le moteur MediaPipe tourne dans une WebView dont
 * toutes les requêtes sont servies depuis l'APK ; toute autre adresse est refusée.
 */
abstract class VisionActivity : PhotoSource() {
    /** Nom de base des fichiers temporaires de cet écran. */
    protected abstract val fileName: String
    protected abstract val page: String
    override val photoFile get() = File(cacheDir, "$fileName.jpg")
    protected val viewFile get() = File(cacheDir, "$fileName-vue.jpg")
    protected lateinit var web: WebView
    protected lateinit var info: android.widget.TextView
    @Volatile private var run = 0
    private var finished = false
    private var webGone = false

    /** Remplit le panneau sous la photo. [info] est déjà créé. */
    protected abstract fun buildPanel(panel: LinearLayout)
    /** Efface les résultats affichés. */
    protected abstract fun reset()
    /** Reçoit le résultat de la page (fil principal). Renvoie false s'il est illisible. */
    protected abstract fun onJson(json: String): Boolean
    protected open fun pageQuery() = ""
    protected open fun onPrepared() {}

    protected fun setUp(title: String, intro: String, savedInstanceState: Bundle?) {
        web = localWebView({ viewFile }, { webGone = true }) ?: return finish()
        web.addJavascriptInterface(Bridge(), "Android")
        info = note(intro)

        val panel = column()
        panel.setPadding(dp(12), 0, dp(12), dp(16))
        panel.put(row(button("Prendre une photo") { takePhoto() }, button("Galerie", C.card) { pick() }), 6)
        buildPanel(panel)

        val root = column()
        root.addView(web, LinearLayout.LayoutParams(MATCH, 0, 1.2f))
        root.addView(ScrollView(this).apply { addView(panel) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        screen(title, root, false)
        if (savedInstanceState == null) { photoFile.delete(); viewFile.delete() }
        reset()
        if (savedInstanceState != null && photoFile.exists()) prepare()
        // Photo transmise par un autre écran (reconnaissance en direct).
        val handed = File(cacheDir, "transfert.jpg")
        if (savedInstanceState == null && intent.getBooleanExtra("load", false) && handed.exists()) {
            try { handed.copyTo(photoFile, true); prepare() } catch (e: java.io.IOException) { alert("Photo indisponible", "La capture n'a pas pu être reprise.") }
            finally { handed.delete() }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("alive", true)
    }

    override fun onDestroy() {
        if (::web.isInitialized && !webGone) web.destroy()
        super.onDestroy()
        // Les photos analysées (souvent de personnes) ne sont gardées que si l'utilisateur les enregistre.
        if (isFinishing) discard()
    }

    private fun discard() { photoFile.delete(); viewFile.delete() }

    override fun onPhoto() = prepare()

    /** Prépare une copie redressée et réduite, puis lance la page d'analyse. */
    private fun prepare() {
        val id = ++run
        finished = false
        viewFile.delete()
        reset()
        web.loadUrl("about:blank")
        info.text = "Préparation de la photo…"
        Thread {
            val tmp = File(cacheDir, "$fileName-vue-$id.tmp")
            val ok = try {
                val bmp = decodeUpright(photoFile, 1600)
                if (bmp == null) false else {
                    FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                    id == run && !isFinishing && tmp.renameTo(viewFile)
                }
            } catch (e: Throwable) { false } finally { tmp.delete() }
            runOnUiThread {
                if (isFinishing) { discard(); return@runOnUiThread }
                if (isDestroyed || id != run) return@runOnUiThread
                if (!ok) { info.text = ""; alert("Image illisible", "Ce fichier ne peut pas être analysé."); return@runOnUiThread }
                onPrepared()
                info.text = "Analyse en cours… La première fois peut prendre plusieurs secondes."
                web.loadUrl("https://$HOST/$page?v=$id${pageQuery()}")
                web.postDelayed({
                    if (!isDestroyed && id == run && !finished) info.text =
                        "L'analyse ne répond pas. Vérifiez que « Android System WebView » est à jour, puis rouvrez cet écran."
                }, 60000)
            }
        }.start()
    }

    private inner class Bridge {
        @JavascriptInterface
        fun onResult(json: String) {
            runOnUiThread { if (!isDestroyed && onJson(json)) finished = true }
        }

        @JavascriptInterface
        fun onError(message: String) {
            runOnUiThread { if (!isDestroyed) { finished = true; reset(); info.text = message } }
        }
    }
}
