package com.stmobile.feature.chatroom

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.stmobile.core.model.Message
import com.stmobile.core.model.MessageBlock
import com.stmobile.core.model.MessageRole
import com.stmobile.core.model.ReadingMode
import com.stmobile.core.parser.MessageBlockParser
import com.stmobile.feature.widgetsandbox.CollapsedWidget
import com.stmobile.feature.widgetsandbox.HtmlWidgetContainer
import com.stmobile.feature.widgetsandbox.WebViewPool

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageBubble(
    message: Message,
    characterName: String,
    characterAvatarUrl: String?,
    localOrigin: String?,
    readingMode: ReadingMode,
    pool: WebViewPool,
    collapseWidgets: Boolean,
    onSwipe: (Int, String) -> Unit,
    onLongPress: (Message) -> Unit,
    onSlashCommand: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isUser = message.role == MessageRole.USER
    val content = message.displayText.ifBlank { message.rawText }
    val blocks = remember(content, message.isStreaming) {
        MessageBlockParser.parse(content, message.isStreaming)
    }
    val avatarUrl = remember(localOrigin, characterAvatarUrl) {
        absoluteAvatar(localOrigin, characterAvatarUrl)
    }
    var dragX by remember(message.id) { mutableStateOf(0f) }
    val swipeThreshold = with(LocalDensity.current) { 72.dp.toPx() }
    val swipeModifier = if (isUser) {
        Modifier
    } else {
        Modifier.pointerInput(message.id, message.swipeCount, swipeThreshold) {
            detectHorizontalDragGestures(
                onDragStart = { dragX = 0f },
                onDragCancel = { dragX = 0f },
                onDragEnd = {
                    if (dragX <= -swipeThreshold) onSwipe(message.id, "right")
                    else if (dragX >= swipeThreshold) onSwipe(message.id, "left")
                    dragX = 0f
                },
                onHorizontalDrag = { change, amount ->
                    change.consume()
                    dragX += amount
                }
            )
        }
    }

    if (readingMode == ReadingMode.NOVEL && !isUser) {
        NovelMessage(
            message = message,
            blocks = blocks,
            pool = pool,
            localOrigin = localOrigin,
            collapseWidgets = collapseWidgets,
            onLongPress = onLongPress,
            onSwipe = onSwipe,
            onSlashCommand = onSlashCommand,
            modifier = modifier.then(swipeModifier)
        )
        return
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(swipeModifier)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        if (!isUser) {
            CharacterAvatar(
                url = avatarUrl,
                name = characterName,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .size(32.dp)
            )
        }
        Column(
            modifier = Modifier
                .align(if (isUser) Alignment.TopEnd else Alignment.TopStart)
                .padding(start = if (isUser) 40.dp else 42.dp)
                .fillMaxWidth(if (isUser) 0.82f else 1f),
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
        ) {
            Surface(
                shape = RoundedCornerShape(
                    topStart = if (isUser) 18.dp else 6.dp,
                    topEnd = if (isUser) 6.dp else 18.dp,
                    bottomStart = 18.dp,
                    bottomEnd = 18.dp
                ),
                color = if (isUser) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                }
            ) {
                Column(
                    modifier = Modifier
                        .combinedClickable(
                            onClick = {},
                            onLongClick = { onLongPress(message) }
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!isUser && characterName.isNotBlank()) {
                        Text(
                            text = characterName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    MessageBlocks(
                        blocks = blocks,
                        pool = pool,
                        localOrigin = localOrigin,
                        collapseWidgets = collapseWidgets,
                        onSlashCommand = onSlashCommand
                    )
                    if (message.isStreaming) {
                        Text(
                            text = "▍",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
            if (!isUser) {
                BranchIndicator(
                    message = message,
                    onSwipe = onSwipe
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NovelMessage(
    message: Message,
    blocks: List<MessageBlock>,
    pool: WebViewPool,
    localOrigin: String?,
    collapseWidgets: Boolean,
    onLongPress: (Message) -> Unit,
    onSwipe: (Int, String) -> Unit,
    onSlashCommand: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = {}, onLongClick = { onLongPress(message) }),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MessageBlocks(
                blocks = blocks,
                pool = pool,
                localOrigin = localOrigin,
                collapseWidgets = collapseWidgets,
                onSlashCommand = onSlashCommand,
                novel = true
            )
            if (message.isStreaming) {
                Text(
                    text = "▍",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodyLarge
                )
            }
        }
        BranchIndicator(message = message, onSwipe = onSwipe)
    }
}

@Composable
private fun MessageBlocks(
    blocks: List<MessageBlock>,
    pool: WebViewPool,
    localOrigin: String?,
    collapseWidgets: Boolean,
    onSlashCommand: (String) -> Unit,
    novel: Boolean = false
) {
    if (blocks.isEmpty()) {
        Text(
            text = "…",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    blocks.forEach { block ->
        when (block) {
            is MessageBlock.Markdown -> MarkdownText(
                text = block.content,
                modifier = Modifier.fillMaxWidth(),
                lineHeight = if (novel) 26.sp else androidx.compose.ui.unit.TextUnit.Unspecified
            )
            is MessageBlock.Think -> ThinkCard(
                content = block.content,
                isStreaming = block.isStreaming,
                modifier = Modifier.fillMaxWidth()
            )
            is MessageBlock.HtmlWidget -> {
                var expanded by rememberSaveable(block.blockHash) { mutableStateOf(false) }
                if (collapseWidgets && !expanded) {
                    CollapsedWidget(onExpand = { expanded = true })
                } else {
                    HtmlWidgetContainer(
                        html = block.html,
                        blockHash = block.blockHash,
                        pool = pool,
                        onSlashCommand = onSlashCommand,
                        baseUrl = localOrigin
                    )
                }
            }
        }
    }
}

@Composable
private fun BranchIndicator(
    message: Message,
    onSwipe: (Int, String) -> Unit
) {
    if (message.role == MessageRole.USER) return
    val current = (message.swipeId + 1).coerceAtMost(message.swipeCount)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 4.dp, top = 2.dp)
    ) {
        Text(
            text = "‹",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clickable { onSwipe(message.id, "left") }
                .padding(horizontal = 8.dp, vertical = 2.dp)
        )
        Text(
            text = "$current / ${message.swipeCount}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "›",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clickable { onSwipe(message.id, "right") }
                .padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun CharacterAvatar(
    url: String?,
    name: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.clip(CircleShape),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = name.take(2).ifBlank { "?" }.uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center,
                    color = Color.White
                )
            }
        }
    }
}

internal fun absoluteAvatar(localOrigin: String?, path: String?): String? {
    if (path.isNullOrBlank()) return null
    if (path.startsWith("http://") || path.startsWith("https://")) return path
    val base = localOrigin?.trimEnd('/') ?: return null
    return base + if (path.startsWith("/")) path else "/$path"
}
