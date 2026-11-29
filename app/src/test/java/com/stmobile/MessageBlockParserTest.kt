package com.stmobile

import com.stmobile.core.model.MessageBlock
import com.stmobile.core.parser.MessageBlockParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageBlockParserTest {

    @Test
    fun `splits think and markdown in order`() {
        val blocks = MessageBlockParser.parse("Before\n<think>hmm</think>\nAfter")
        assertEquals(3, blocks.size)
        assertTrue(blocks[0] is MessageBlock.Markdown)
        val think = blocks[1] as MessageBlock.Think
        assertEquals("hmm", think.content)
        assertFalse(think.isStreaming)
        assertTrue(blocks[2] is MessageBlock.Markdown)
    }

    @Test
    fun `unclosed think streams`() {
        val blocks = MessageBlockParser.parse("<thinking>step one", streaming = true)
        assertEquals(1, blocks.size)
        val think = blocks[0] as MessageBlock.Think
        assertTrue(think.isStreaming)
        assertEquals("step one", think.content)
    }

    @Test
    fun `html fence becomes widget`() {
        val text = "Status:\n```html\n<div class=\"bar\"><style>.bar{color:red}</style></div>\n```"
        val blocks = MessageBlockParser.parse(text)
        assertEquals(2, blocks.size)
        assertTrue(blocks[0] is MessageBlock.Markdown)
        val widget = blocks[1] as MessageBlock.HtmlWidget
        assertTrue(widget.html.contains("class=\"bar\""))
        assertEquals(16, widget.blockHash.length)
    }

    @Test
    fun `raw html container becomes widget`() {
        val text = "Intro\n<div class=\"status\">\n  <style>.status{color:gold}</style>\n</div>\nOutro"
        val blocks = MessageBlockParser.parse(text)
        assertEquals(3, blocks.size)
        assertTrue(blocks[0] is MessageBlock.Markdown)
        assertTrue(blocks[1] is MessageBlock.HtmlWidget)
        assertTrue(blocks[2] is MessageBlock.Markdown)
    }

    @Test
    fun `plain code fence stays markdown`() {
        val text = "```kotlin\nval x = 1\n```"
        val blocks = MessageBlockParser.parse(text)
        assertEquals(1, blocks.size)
        assertTrue(blocks[0] is MessageBlock.Markdown)
        assertTrue((blocks[0] as MessageBlock.Markdown).content.contains("val x = 1"))
    }

    @Test
    fun `hash is stable for identical widgets`() {
        val text = "<div class=\"a\">x</div>"
        val first = MessageBlockParser.parse(text).filterIsInstance<MessageBlock.HtmlWidget>().first()
        val second = MessageBlockParser.parse(text).filterIsInstance<MessageBlock.HtmlWidget>().first()
        assertEquals(first.blockHash, second.blockHash)
    }

    @Test
    fun `empty text yields no blocks`() {
        assertTrue(MessageBlockParser.parse("").isEmpty())
        assertTrue(MessageBlockParser.parse("   \n  ").isEmpty())
    }
}
