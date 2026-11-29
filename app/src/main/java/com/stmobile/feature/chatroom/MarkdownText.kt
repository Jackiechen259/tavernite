package com.stmobile.feature.chatroom

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    lineHeight: TextUnit = TextUnit.Unspecified
) {
    val rendered = remember(text) { renderMarkdown(text) }
    Text(
        text = rendered,
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        lineHeight = lineHeight
    )
}

/**
 * Lightweight, self-contained Markdown renderer tuned for streaming chat
 * text. Supports headings, emphasis, inline code, fenced code, lists,
 * quotes, links and horizontal rules.
 */
fun renderMarkdown(source: String): AnnotatedString = buildAnnotatedString {
    val lines = source.replace("\r\n", "\n").split('\n')
    var inCodeFence = false
    for (raw in lines) {
        val line = raw.trimEnd()
        if (line.trimStart().startsWith("```")) {
            inCodeFence = !inCodeFence
            if (inCodeFence) append('\n')
            continue
        }
        if (inCodeFence) {
            withStyle(
                SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.sp,
                    background = Color(0x1AFFFFFF)
                )
            ) {
                append(line)
            }
            append('\n')
            continue
        }

        when {
            line.isBlank() -> append('\n')
            line.trim() == "---" || line.trim() == "***" -> append("────────\n")
            line.startsWith("> ") -> {
                withStyle(SpanStyle(color = Color(0xFF8E7CC3), fontStyle = FontStyle.Italic)) {
                    append("▎ ")
                    appendInline(line.removePrefix("> "))
                }
                append('\n')
            }
            HEADING.matches(line) -> {
                val match = HEADING.matchEntire(line)!!
                val level = match.groupValues[1].length
                val sizes = listOf(22.sp, 20.sp, 18.sp, 17.sp, 16.sp, 16.sp)
                withStyle(
                    SpanStyle(
                        fontWeight = FontWeight.Bold,
                        fontSize = sizes[(level - 1).coerceIn(0, 5)]
                    )
                ) {
                    appendInline(match.groupValues[2])
                }
                append('\n')
            }
            ORDERED.matches(line) -> {
                val match = ORDERED.matchEntire(line)!!
                append(match.groupValues[1] + ". ")
                appendInline(match.groupValues[2])
                append('\n')
            }
            UNORDERED.matches(line) -> {
                val match = UNORDERED.matchEntire(line)!!
                append("• ")
                appendInline(match.groupValues[1])
                append('\n')
            }
            else -> {
                appendInline(line)
                append('\n')
            }
        }
    }
}

private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
private val ORDERED = Regex("^\\s*(\\d+)\\.\\s+(.*)$")
private val UNORDERED = Regex("^\\s*[-+]\\s+(.*)$")

private val INLINE_TAGS = setOf(
    "b", "i", "em", "strong", "span", "font", "small", "mark", "u", "s", "a", "br", "br/"
)

private fun AnnotatedString.Builder.appendInline(text: String) {
    var index = 0
    while (index < text.length) {
        val char = text[index]

        if (char == '<') {
            val end = text.indexOf('>', index)
            if (end > index) {
                val tag = text.substring(index + 1, end).trim().lowercase()
                val name = tag.substringBefore(' ')
                if (name == "br" || name == "br/") append('\n')
                if (name in INLINE_TAGS) {
                    index = end + 1
                    continue
                }
            }
        }

        if (text.startsWith("**", index)) {
            val end = text.indexOf("**", index + 2)
            if (end > index + 2) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(text.substring(index + 2, end))
                }
                index = end + 2
                continue
            }
        }

        if (text.startsWith("~~", index)) {
            val end = text.indexOf("~~", index + 2)
            if (end > index + 2) {
                withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                    append(text.substring(index + 2, end))
                }
                index = end + 2
                continue
            }
        }

        if (char == '`') {
            val end = text.indexOf('`', index + 1)
            if (end > index + 1) {
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = Color(0x1AFFFFFF)
                    )
                ) {
                    append(text.substring(index + 1, end))
                }
                index = end + 1
                continue
            }
        }

        if (char == '*' && !text.startsWith("**", index)) {
            val end = text.indexOf('*', index + 1)
            if (end > index + 1) {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(text.substring(index + 1, end))
                }
                index = end + 1
                continue
            }
        }

        if (char == '[') {
            val closeLabel = text.indexOf("](", index)
            val closeUrl = if (closeLabel > 0) text.indexOf(')', closeLabel + 2) else -1
            if (closeUrl > closeLabel) {
                withStyle(
                    SpanStyle(
                        color = Color(0xFF7EA6E0),
                        textDecoration = TextDecoration.Underline
                    )
                ) {
                    append(text.substring(index + 1, closeLabel))
                }
                index = closeUrl + 1
                continue
            }
        }

        append(char)
        index++
    }
}
