package com.stmobile.core.parser

import com.stmobile.core.model.MessageBlock
import java.security.MessageDigest

/**
 * Splits a message's display text into ordered Markdown / Think / HtmlWidget
 * blocks. The parser is streaming-friendly: unclosed think or HTML segments
 * are still surfaced instead of being dropped.
 */
object MessageBlockParser {

    private val BLOCK_TAGS = listOf(
        "div", "style", "script", "iframe", "details", "table", "section", "html", "body"
    )

    private val HTML_HINTS = listOf(
        "<div", "<style", "<script", "<table", "<details", "<iframe", "<section", "<body", "<html"
    )

    fun parse(text: String, streaming: Boolean = false): List<MessageBlock> {
        if (text.isEmpty()) return emptyList()
        val blocks = mutableListOf<MessageBlock>()
        val markdown = StringBuilder()

        fun flushMarkdown() {
            val content = markdown.toString().trim()
            if (content.isNotEmpty()) blocks += MessageBlock.Markdown(content)
            markdown.setLength(0)
        }

        var index = 0
        while (index < text.length) {
            if (isLineStart(text, index) && text.startsWith("```", index)) {
                val lineEnd = text.indexOf('\n', index)
                val info = if (lineEnd < 0) "" else text.substring(index + 3, lineEnd).trim()
                val bodyStart = if (lineEnd < 0) text.length else lineEnd + 1
                val close = findClosingFence(text, bodyStart)
                val bodyEnd = if (close < 0) text.length else close
                val body = text.substring(bodyStart, bodyEnd)
                val after = if (close < 0) text.length else lineEndAfter(text, close)
                val isHtml = info.contains("html", ignoreCase = true) || looksLikeHtml(body)
                if (isHtml) {
                    flushMarkdown()
                    val html = body.trim()
                    if (html.isNotEmpty()) blocks += MessageBlock.HtmlWidget(html, hash(html))
                } else {
                    markdown.append(text, index, after)
                }
                index = after
                continue
            }

            val think = matchThinkOpen(text, index)
            if (think != null) {
                flushMarkdown()
                val (tag, contentStart) = think
                val close = indexOfIgnoreCase(text, "</$tag", contentStart)
                if (close < 0) {
                    val content = text.substring(contentStart).trim()
                    if (content.isNotEmpty()) {
                        blocks += MessageBlock.Think(content, isStreaming = true)
                    }
                    index = text.length
                } else {
                    val content = text.substring(contentStart, close).trim()
                    if (content.isNotEmpty()) {
                        blocks += MessageBlock.Think(content, isStreaming = false)
                    }
                    val gt = text.indexOf('>', close)
                    index = if (gt < 0) text.length else gt + 1
                }
                continue
            }

            val html = matchHtmlStart(text, index)
            if (html != null) {
                val (tag, contentStart) = html
                val end = findMatchingClose(text, tag, contentStart)
                val endIndex = if (end < 0) text.length else end
                val htmlText = text.substring(index, endIndex).trim()
                if (htmlText.isNotEmpty()) {
                    flushMarkdown()
                    blocks += MessageBlock.HtmlWidget(htmlText, hash(htmlText))
                }
                index = endIndex
                continue
            }

            markdown.append(text[index])
            index++
        }
        flushMarkdown()
        return blocks
    }

    private fun isLineStart(text: String, index: Int): Boolean =
        index == 0 || text[index - 1] == '\n'

    private fun matchThinkOpen(text: String, index: Int): Pair<String, Int>? {
        if (text[index] != '<') return null
        for (tag in listOf("thinking", "think")) {
            if (text.regionMatches(index, "<$tag", 0, tag.length + 1, ignoreCase = true)) {
                var cursor = index + tag.length + 1
                while (cursor < text.length && text[cursor].isWhitespace()) cursor++
                if (cursor < text.length && text[cursor] == '>') return tag to cursor + 1
            }
        }
        return null
    }

    private fun matchHtmlStart(text: String, index: Int): Pair<String, Int>? {
        if (text[index] != '<' || !isLineStartIgnoringSpaces(text, index)) return null
        for (tag in BLOCK_TAGS) {
            val prefix = "<$tag"
            if (!text.regionMatches(index, prefix, 0, prefix.length, ignoreCase = true)) continue
            val after = index + prefix.length
            if (after >= text.length) return null
            val delimiter = text[after]
            if (delimiter == '>' || delimiter == '/' || delimiter.isWhitespace()) {
                val gt = text.indexOf('>', after)
                if (gt < 0) return tag to text.length
                return tag to gt + 1
            }
        }
        return null
    }

    private fun isLineStartIgnoringSpaces(text: String, index: Int): Boolean {
        var cursor = index - 1
        while (cursor >= 0 && (text[cursor] == ' ' || text[cursor] == '\t')) cursor--
        return cursor < 0 || text[cursor] == '\n'
    }

    private fun findMatchingClose(text: String, tag: String, from: Int): Int {
        var depth = 1
        var cursor = from
        val open = "<$tag"
        val close = "</$tag"
        while (cursor < text.length) {
            val nextOpen = indexOfIgnoreCase(text, open, cursor)
            val nextClose = indexOfIgnoreCase(text, close, cursor)
            if (nextClose < 0) return -1
            if (nextOpen in 0 until nextClose) {
                depth++
                cursor = nextOpen + open.length
            } else {
                depth--
                if (depth == 0) {
                    val gt = text.indexOf('>', nextClose)
                    return if (gt < 0) text.length else gt + 1
                }
                cursor = nextClose + close.length
            }
        }
        return -1
    }

    private fun findClosingFence(text: String, from: Int): Int {
        var cursor = from
        while (cursor <= text.length) {
            val lineEnd = text.indexOf('\n', cursor).let { if (it < 0) text.length else it }
            var probe = cursor
            while (probe < lineEnd && (text[probe] == ' ' || text[probe] == '\t')) probe++
            if (text.startsWith("```", probe)) return probe
            if (lineEnd >= text.length) break
            cursor = lineEnd + 1
        }
        return -1
    }

    private fun lineEndAfter(text: String, lineStart: Int): Int {
        val end = text.indexOf('\n', lineStart)
        return if (end < 0) text.length else end + 1
    }

    private fun looksLikeHtml(body: String): Boolean {
        val trimmed = body.trimStart()
        if (!trimmed.startsWith("<")) return false
        val lower = trimmed.lowercase()
        return HTML_HINTS.any { lower.contains(it) }
    }

    private fun indexOfIgnoreCase(text: String, needle: String, from: Int): Int {
        if (needle.isEmpty() || from >= text.length) return -1
        var index = maxOf(0, from)
        val last = text.length - needle.length
        while (index <= last) {
            if (text.regionMatches(index, needle, 0, needle.length, ignoreCase = true)) return index
            index++
        }
        return -1
    }

    private fun hash(html: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(html.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }
}
