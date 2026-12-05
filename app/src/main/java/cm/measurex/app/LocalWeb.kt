package cm.measurex.app

import android.annotation.SuppressLint
import android.app.Activity
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream

const val HOST = "measurex.local"

/**
 * WebView fermée sur l'application : toutes les requêtes sont servies depuis l'APK, toute autre adresse
 * reçoit « introuvable ». [photo] donne l'image servie sous « photo.jpg ». Null si le composant manque.
 */
@SuppressLint("SetJavaScriptEnabled")
fun Activity.localWebView(photo: () -> File?, onGone: () -> Unit): WebView? {
    val web = try { WebView(this) } catch (e: Throwable) {
        toast("Le composant « Android System WebView » est indisponible. Activez-le ou mettez-le à jour.")
        return null
    }
    web.setBackgroundColor(C.bg)
    web.settings.javaScriptEnabled = true
    web.settings.allowFileAccess = false
    web.settings.allowContentAccess = false
    web.settings.blockNetworkLoads = true
    web.setWebViewClient(object : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse = serve(request, photo)
        @Suppress("OVERRIDE_DEPRECATION")
        override fun shouldOverrideUrlLoading(view: WebView, url: String) = true

        // Android 8+ : sans cela, l'arrêt du moteur web (manque de mémoire) ferme toute l'application.
        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
            (view.parent as? android.view.ViewGroup)?.removeView(view)
            view.destroy()
            onGone()
            toast("Le moteur d'analyse s'est arrêté (mémoire insuffisante ?). Fermez d'autres applications puis réessayez.")
            finish()
            return true
        }
    })
    return web
}

private fun Activity.serve(request: WebResourceRequest, photo: () -> File?): WebResourceResponse {
    val uri = request.url
    val path = uri.path?.removePrefix("/") ?: ""
    if (uri.scheme == "https" && uri.host == HOST && request.method == "GET" && !path.contains("..")) try {
        val mime = when {
            path.endsWith(".html") -> "text/html"
            path.endsWith(".js") || path.endsWith(".mjs") -> "text/javascript"
            path.endsWith(".wasm") -> "application/wasm"
            path.endsWith(".jpg") -> "image/jpeg"
            else -> "application/octet-stream"
        }
        val file = if (path == "photo.jpg") photo() ?: throw java.io.FileNotFoundException(path) else null
        val stream = if (file != null) FileInputStream(file) else assets.open("web/$path")
        return WebResourceResponse(mime, if (mime.startsWith("text/")) "utf-8" else null, stream)
    } catch (e: java.io.IOException) {
        // Fichier absent : réponse 404 ci-dessous.
    }
    return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
}
