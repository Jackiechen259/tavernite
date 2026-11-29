package com.stmobile

import com.stmobile.core.database.previewOf
import com.stmobile.core.database.toDomain
import com.stmobile.core.database.toEntity
import com.stmobile.core.model.Character
import com.stmobile.core.model.Message
import com.stmobile.core.model.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Test

class MappersTest {

    @Test
    fun `message round trip keeps raw and display text separate`() {
        val original = Message(
            id = 7,
            chatId = "chat-1",
            role = MessageRole.ASSISTANT,
            rawText = "*smiles* Hello",
            displayText = "smiles Hello",
            swipeId = 2,
            swipeCount = 4,
            timestamp = 1234L,
            isStreaming = true,
            characterName = "Seraphina"
        )
        val entity = original.toEntity("fallback")
        assertEquals("chat-1", entity.chatId)
        assertEquals(7, entity.messageId)

        val restored = entity.toDomain()
        assertEquals(original.rawText, restored.rawText)
        assertEquals(original.displayText, restored.displayText)
        assertEquals(original.swipeId, restored.swipeId)
        assertEquals(original.swipeCount, restored.swipeCount)
        assertEquals(original.characterName, restored.characterName)
    }

    @Test
    fun `character round trip keeps tags and avatar`() {
        val character = Character(
            id = "sera.png",
            name = "Seraphina",
            avatarUrl = "/characters/sera.png",
            tags = listOf("fantasy", "noble"),
            lastMessageDate = 42L,
            description = "A test character"
        )
        val entity = character.toEntity(now = 99L)
        assertEquals(99L, entity.updatedAt)

        val restored = entity.toDomain()
        assertEquals(character.id, restored.id)
        assertEquals(character.name, restored.name)
        assertEquals(character.tags, restored.tags)
        assertEquals(character.avatarUrl, restored.avatarUrl)
    }

    @Test
    fun `preview collapses whitespace and truncates`() {
        assertEquals("a b c", previewOf(" a\n b\tc "))
        assertEquals(160, previewOf("x".repeat(400)).length)
    }
}
