package com.phonecontrol.robot

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.io.ByteArrayInputStream

class RobotBridge(private val h: Handler, private val owner: RobotWebView) {
    @JavascriptInterface fun ended(id: String) { h.post { owner.onEnded?.invoke(id) } }
    @JavascriptInterface fun ready() { h.post { owner.markReady() } }
    @JavascriptInterface fun alpha(ok: Boolean) { h.post { owner.onAlpha?.invoke(ok) } }
}

/**
 * One transparent WebView = one robot stage (character double-buffer, effects, bubble layer).
 * Videos are played by Chromium so VP9+alpha WebM keeps its transparency. Assets are served only through WebViewAssetLoader.
 */
@SuppressLint("SetJavaScriptEnabled")
class RobotWebView(ctx: Context, val mode: String) {
    val view: WebView = WebView(ctx)
    var onEnded: ((String) -> Unit)? = null
    var onAlpha: ((Boolean) -> Unit)? = null
    var onReady: (() -> Unit)? = null
    private var ready = false
    private val pending = ArrayList<String>()
    private val main = Handler(Looper.getMainLooper())

    init {
        val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(ctx)).build()
        view.setBackgroundColor(Color.TRANSPARENT)
        view.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
        view.isVerticalScrollBarEnabled = false
        view.isHorizontalScrollBarEnabled = false
        view.overScrollMode = android.view.View.OVER_SCROLL_NEVER
        with(view.settings) {
            javaScriptEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            cacheMode = WebSettings.LOAD_NO_CACHE
            setSupportZoom(false)
        }
        view.addJavascriptInterface(RobotBridge(main, this), "PCBridge")
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                val u = r.url
                if (u.host == WebViewAssetLoader.DEFAULT_DOMAIN) return loader.shouldInterceptRequest(u)
                // No network access from inside the WebView.
                return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            }
        }
        view.loadUrl("https://${WebViewAssetLoader.DEFAULT_DOMAIN}/assets/player/player.html?mode=$mode")
    }

    internal fun markReady() {
        ready = true
        pending.forEach { view.evaluateJavascript(it, null) }
        pending.clear()
        onReady?.invoke()
    }

    private fun js(code: String) {
        main.post { if (ready) view.evaluateJavascript(code, null) else pending.add(code) }
    }

    private fun q(s: String) = JSONObject.quote(s)

    fun layout(json: JSONObject) = js("PC.layout(${json})")
    fun play(id: String) = js("PC.play(${q(id)})")
    fun fx(id: String, ms: Long, cx: Double = -1.0, cy: Double = -1.0, sizeDp: Double = -1.0) =
        js("PC.fx(${q(id)},$ms,$cx,$cy,$sizeDp)")
    fun bubbleShow(text: String, side: String) = js("PC.bubbleShow(${q(text)},${q(side)})")
    fun bubbleText(text: String, grow: Boolean) = js("PC.bubbleText(${q(text)},$grow)")
    fun bubbleHide() = js("PC.bubbleHide()")
    fun probeAlpha() = js("PC.probeAlpha()")
    fun setPaused(p: Boolean) = js("PC.setPaused($p)")
    fun setFps(f: Int) = js("PC.setFps($f)")

    fun destroy() {
        main.post {
            runCatching { view.stopLoading(); view.loadUrl("about:blank"); view.removeJavascriptInterface("PCBridge"); view.destroy() }
        }
    }
}
