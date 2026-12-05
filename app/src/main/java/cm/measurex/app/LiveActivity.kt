package cm.measurex.app

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import cm.measurex.domain.*
import org.json.JSONArray
import java.io.File

/** Reconnaissance d'objets sur la caméra en direct, entièrement sur le téléphone. */
class LiveActivity : Activity() {
    private var web: WebView? = null
    private var found: List<Detection> = emptyList()
    private var paused = false
    private var front = false
    private var loaded = false
    private var asked = false
    private var wanted = ""
    private lateinit var name: TextView
    private lateinit var info: TextView
    private lateinit var pauseButton: Button
    private lateinit var more: Button
    private lateinit var capture: Button
    private lateinit var analyse: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        front = Prefs(this).liveFrontCamera
        val view = localWebView({ null }, { web = null }) ?: return finish()
        web = view
        view.settings.mediaPlaybackRequiresUserGesture = false
        view.addJavascriptInterface(Bridge(), "Android")
        view.setWebChromeClient(object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    // Seule la page embarquée peut recevoir la caméra, et jamais le micro.
                    val ours = request.origin.host == HOST && PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources
                    if (ours && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
                        request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                    else request.deny()
                }
            }
        })
        name = text("…", 24f, C.cyan, true)
        info = note("Visez un objet.")
        pauseButton = button("Pause", C.card) { paused = !paused; pauseButton.text = if (paused) "Reprendre" else "Pause"; js("window.setPause && window.setPause($paused)") }
        more = button("Voir plus", C.card) { alert("Détections en ce moment", Detections.details(found) + "\n\nUn score élevé n'est pas une certitude. Le modèle connaît 80 catégories courantes.") }
        capture = button("Capturer", C.green) { wanted = "save"; js("window.capturer && window.capturer()") }
        analyse = button("Analyser", C.blue) { wanted = "analyse"; js("window.capturer && window.capturer()") }
        val flip = button("Changer de caméra", C.card) { front = !front; Prefs(this).liveFrontCamera = front; load() }
        val panel = column()
        panel.setPadding(dp(12), dp(6), dp(12), dp(10))
        panel.put(card(note("Résultat de la détection"), name, info), 0)
        panel.put(row(more, capture, analyse), 8)
        panel.put(row(pauseButton, flip), 8)
        panel.put(row(button("Sur une photo", C.card) { open<RecognizeActivity>() }), 8)
        val root = column()
        root.addView(view, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(panel)
        screen("Reconnaître", root, false)
        show()
    }

    override fun onResume() {
        super.onResume()
        if (web == null) return
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) { if (!loaded) load() }
        else if (!asked) { asked = true; requestPermissions(arrayOf(Manifest.permission.CAMERA), 1) }
        else info.text = "Caméra non autorisée : autorisez-la dans les réglages, ou utilisez « Sur une photo »."
    }

    override fun onPause() {
        super.onPause()
        // Libère la caméra dès que l'écran n'est plus au premier plan.
        if (loaded) { loaded = false; js("window.arreter && window.arreter()"); web?.loadUrl("about:blank") }
    }

    override fun onDestroy() {
        web?.destroy()
        web = null
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        // onResume suit et charge la page, ou explique le refus.
    }

    private fun js(code: String) { web?.evaluateJavascript(code, null) }

    private fun load() {
        loaded = true
        paused = false
        pauseButton.text = "Pause"
        found = emptyList()
        show()
        info.text = "Démarrage de la caméra…"
        web?.loadUrl("https://$HOST/live.html?face=${if (front) "user" else "environment"}&min=${Prefs(this).minScore / 100.0}")
    }

    private fun show() {
        val best = found.maxByOrNull { it.score }
        name.text = best?.name?.replaceFirstChar { it.uppercase() } ?: "Aucun objet reconnu"
        info.text = if (best == null) "Visez un objet, bien éclairé." else "Confiance : ${Math.round(best.score * 100)} % · ${Detections.summary(found)}"
        more.enable(best != null)
        analyse.enable(Detections.persons(found) > 0)
    }

    private fun jpeg(dataUrl: String, file: File) =
        file.writeBytes(Base64.decode(dataUrl.substringAfter(','), Base64.DEFAULT))

    private inner class Bridge {
        @JavascriptInterface
        fun onResult(json: String) {
            val list = try {
                val a = JSONArray(json)
                (0 until a.length()).map { a.getJSONObject(it).let { o -> Detection(o.getString("nom"), o.getDouble("score")) } }
            } catch (e: org.json.JSONException) { return }
            runOnUiThread { if (!isDestroyed && loaded) { found = list; show() } }
        }

        @JavascriptInterface
        fun onCapture(annotated: String, raw: String) {
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val action = wanted
                wanted = ""
                try {
                    if (action == "analyse") {
                        jpeg(raw, File(cacheDir, "transfert.jpg"))
                        open<AnalyseActivity> { putExtra("load", true) }
                    } else if (action == "save") {
                        val shot = File(cacheDir, "direct.jpg")
                        jpeg(annotated, shot)
                        val list = found
                        saveDialog("Reconnaissance", 0.0, Dimension.NONE, Prefs(this@LiveActivity).unit,
                            "Détection en direct par modèle (SSD MobileNet V2 COCO)", Nature.ESTIMATION, Detections.details(list), shot, Detections.summary(list))
                    }
                } catch (e: Exception) {
                    alert("Capture impossible", e.javaClass.simpleName)
                }
            }
        }

        @JavascriptInterface
        fun onError(message: String) {
            runOnUiThread { if (!isDestroyed) { found = emptyList(); show(); info.text = message } }
        }
    }
}
