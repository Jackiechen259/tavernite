package com.stmobile.feature.widgetsandbox

import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.WeakHashMap

@Serializable
data class WidgetMessage(
    val type: String,
    val payload: JsonObject = JsonObject(emptyMap())
) {
    fun height(): Int? = payload["height"]?.jsonPrimitive?.intOrNull

    fun command(): String? = payload["command"]?.jsonPrimitive?.contentOrNull
}

/** Shared configuration for sandboxed message HTML widgets. */
object WidgetSandbox {
    const val CHANNEL = "STWidgetBridge"
    const val JS_INTERFACE = "STWidgetNative"
    const val BASE_URL = "https://widgets.local/"
    private const val HELPER_ASSET = "js/widget_sandbox_helper.js"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // Callbacks are replaced on every acquire; listeners/JS bridges are only
    // installed once per pooled WebView. All access happens on the main thread.
    private val callbacks = WeakHashMap<WebView, (String) -> Unit>()
    private val listenerAttached = WeakHashMap<WebView, Boolean>()
    private val bridgeAttached = WeakHashMap<WebView, Boolean>()

    @Volatile
    private var helperCache: String? = null

    fun helper(context: Context): String {
        helperCache?.let { return it }
        val loaded = runCatching {
            context.assets.open(HELPER_ASSET).bufferedReader().use { it.readText() }
        }.getOrDefault("")
        helperCache = loaded
        return loaded
    }

    fun attach(webView: WebView, onMessage: (String) -> Unit) {
        callbacks[webView] = onMessage
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            if (listenerAttached[webView] == true) return
            listenerAttached[webView] = true
            WebViewCompat.addWebMessageListener(
                webView,
                CHANNEL,
                setOf("*"),
                object : WebViewCompat.WebMessageListener {
                    override fun onPostMessage(
                        view: WebView,
                        message: androidx.webkit.WebMessageCompat,
                        sourceOrigin: android.net.Uri,
                        isMainFrame: Boolean,
                        replyProxy: androidx.webkit.JavaScriptReplyProxy
                    ) {
                        val raw = message.data ?: return
                        callbacks[view]?.invoke(raw)
                    }
                }
            )
        } else {
            if (bridgeAttached[webView] == true) return
            bridgeAttached[webView] = true
            webView.addJavascriptInterface(
                NativeBridge { raw -> webView.post { callbacks[webView]?.invoke(raw) } },
                JS_INTERFACE
            )
        }
    }

    fun detach(webView: WebView) {
        callbacks.remove(webView)
    }

    fun decode(raw: String): WidgetMessage? =
        runCatching { json.decodeFromString<WidgetMessage>(raw) }.getOrNull()

    private class NativeBridge(private val callback: (String) -> Unit) {
        @JavascriptInterface
        fun postMessage(raw: String) {
            callback(raw)
        }
    }
}
