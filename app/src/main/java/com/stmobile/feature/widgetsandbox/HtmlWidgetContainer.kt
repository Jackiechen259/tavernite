package com.stmobile.feature.widgetsandbox

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@Composable
fun HtmlWidgetContainer(
    html: String,
    blockHash: String,
    pool: WebViewPool,
    onSlashCommand: (String) -> Unit,
    modifier: Modifier = Modifier,
    baseUrl: String? = null
) {
    val context = LocalContext.current
    val helper = remember(context) { WidgetSandbox.helper(context) }
    val slashHandler by rememberUpdatedState(onSlashCommand)
    var heightDp by remember { mutableStateOf(0) }
    val resolvedBaseUrl = baseUrl?.takeIf { it.isNotBlank() } ?: WidgetSandbox.BASE_URL
    val renderKey = "$blockHash|$resolvedBaseUrl"

    val widgetHeight = if (heightDp <= 0) 72.dp else heightDp.dp.coerceAtLeast(24.dp)

    AndroidView(
        factory = { ctx ->
            pool.acquire().apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        view?.evaluateJavascript(helper, null)
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: android.webkit.WebResourceRequest?
                    ): Boolean = true
                }
                WidgetSandbox.attach(this) { raw ->
                    val message = WidgetSandbox.decode(raw) ?: return@attach
                    when (message.type) {
                        "WIDGET_HEIGHT" -> message.height()?.let { px ->
                            if (px > 0) heightDp = px
                        }
                        "WIDGET_SLASH" -> message.command()
                            ?.takeIf { it.isNotBlank() }
                            ?.let { slashHandler(it) }
                    }
                }
                tag = renderKey
                loadDataWithBaseURL(
                    resolvedBaseUrl,
                    html,
                    "text/html",
                    "utf-8",
                    null
                )
            }
        },
        update = { view ->
            if (view.tag != renderKey) {
                view.tag = renderKey
                heightDp = 0
                view.loadDataWithBaseURL(
                    resolvedBaseUrl,
                    html,
                    "text/html",
                    "utf-8",
                    null
                )
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .height(widgetHeight)
            .clip(RoundedCornerShape(12.dp)),
        onRelease = { view ->
            WidgetSandbox.detach(view)
            pool.release(view)
        }
    )
}

@Composable
fun CollapsedWidget(
    onExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp)),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onExpand)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Layers,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "点击展开状态栏",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
