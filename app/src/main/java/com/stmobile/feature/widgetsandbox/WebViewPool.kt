package com.stmobile.feature.widgetsandbox

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import kotlin.math.abs

/**
 * Recycles a small number of sandbox WebViews. Widgets are reset to
 * about:blank on release and at most [maxIdle] instances are kept alive.
 */
class WebViewPool(
    private val context: Context,
    private val maxIdle: Int = 4
) {
    private val idle = ArrayDeque<WebView>()
    private val active = mutableSetOf<WebView>()

    fun acquire(): WebView {
        val view = idle.removeLastOrNull() ?: create()
        active.add(view)
        return view
    }

    fun release(view: WebView) {
        active.remove(view)
        runCatching { view.stopLoading() }
        (view.parent as? ViewGroup)?.removeView(view)
        runCatching { view.loadUrl("about:blank") }
        idle.addLast(view)
        while (idle.size > maxIdle) {
            val oldest = idle.removeFirst()
            runCatching { oldest.destroy() }
        }
    }

    fun destroy() {
        active.forEach { runCatching { it.destroy() } }
        idle.forEach { runCatching { it.destroy() } }
        active.clear()
        idle.clear()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(): WebView = WidgetWebView(context).apply {
        setBackgroundColor(Color.TRANSPARENT)
        overScrollMode = WebView.OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            useWideViewPort = true
            loadWithOverviewMode = false
            builtInZoomControls = false
            displayZoomControls = false
        }
    }
}

/**
 * Lets horizontal gestures inside a widget scroll the widget instead of
 * triggering the chat bubble's swipe-to-branch gesture, while vertical
 * gestures still scroll the message list.
 */
private class WidgetWebView(context: Context) : WebView(context) {
    private var downX = 0f
    private var downY = 0f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(event.x - downX)
                val dy = abs(event.y - downY)
                if (dx > dy && dx > 12f) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                parent?.requestDisallowInterceptTouchEvent(false)
        }
        return super.onTouchEvent(event)
    }
}
