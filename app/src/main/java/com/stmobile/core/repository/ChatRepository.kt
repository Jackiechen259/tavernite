package com.stmobile.core.repository

import com.stmobile.core.database.CharacterDao
import com.stmobile.core.database.ChatDao
import com.stmobile.core.database.ChatSessionEntity
import com.stmobile.core.database.MessageDao
import com.stmobile.core.database.MessageEntity
import com.stmobile.core.database.previewOf
import com.stmobile.core.database.toDomain
import com.stmobile.core.database.toEntity
import com.stmobile.core.model.Character
import com.stmobile.core.model.ChatSession
import com.stmobile.core.model.Message
import com.stmobile.core.model.MessageRole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ChatRepository @Inject constructor(
    private val chatDao: ChatDao,
    private val messageDao: MessageDao,
    private val characterDao: CharacterDao
) {
    fun observeChats(): Flow<List<ChatSession>> = chatDao.observeActive().map { list ->
        list.map { it.toDomain() }
    }

    fun observeChat(chatId: String): Flow<ChatSession?> = chatDao.observeById(chatId).map { it?.toDomain() }

    fun observeMessages(chatId: String): Flow<List<Message>> =
        messageDao.observeForChat(chatId).map { list -> list.map { it.toDomain() } }

    /** Creates a provisional session for every character so the Chats tab is never empty. */
    suspend fun ensureSessionsForCharacters(characters: List<Character>) {
        val now = System.currentTimeMillis()
        for (character in characters) {
            val existing = chatDao.getByCharacter(character.id)
            val provisional = existing.firstOrNull { it.id == character.id }
            if (provisional != null) {
                chatDao.upsert(
                    provisional.copy(
                        characterName = character.name,
                        characterAvatarUrl = character.avatarUrl,
                        title = character.name.ifBlank { provisional.title },
                        updatedAt = now
                    )
                )
            } else if (existing.isEmpty()) {
                chatDao.upsert(
                    ChatSessionEntity(
                        id = character.id,
                        characterId = character.id,
                        characterName = character.name,
                        characterAvatarUrl = character.avatarUrl,
                        title = character.name,
                        lastMessage = "",
                        lastMessageDate = character.lastMessageDate ?: 0L,
                        pinned = false,
                        archived = false,
                        updatedAt = now
                    )
                )
            }
        }
    }

    suspend fun applyChatLoaded(chatId: String, characterId: String, messages: List<Message>) {
        if (chatId.isBlank()) return
        val now = System.currentTimeMillis()
        val character = characterId.takeIf { it.isNotBlank() }?.let { characterDao.getById(it) }
        val existing = chatDao.getById(chatId)
        val provisional = characterId.takeIf { it.isNotBlank() }?.let { chatDao.getById(it) }
        val flags = existing ?: provisional
        val last = messages.lastOrNull()
        val name = character?.name ?: flags?.characterName ?: ""
        if (characterId.isNotBlank()) chatDao.deleteProvisional(characterId)
        chatDao.upsert(
            ChatSessionEntity(
                id = chatId,
                characterId = characterId.ifBlank { flags?.characterId ?: "" },
                characterName = name,
                characterAvatarUrl = character?.avatarUrl ?: flags?.characterAvatarUrl,
                title = flags?.title?.takeIf { it.isNotBlank() } ?: name.ifBlank { chatId },
                lastMessage = last?.let { previewOf(it.displayText.ifBlank { it.rawText }) }
                    ?: flags?.lastMessage ?: "",
                lastMessageDate = last?.timestamp?.takeIf { it > 0 }
                    ?: flags?.lastMessageDate ?: now,
                pinned = flags?.pinned ?: false,
                archived = flags?.archived ?: false,
                updatedAt = now
            )
        )
        messageDao.replaceChat(chatId, messages.map { it.toEntity(chatId) })
    }

    suspend fun applyStreamToken(
        chatId: String,
        messageId: Int,
        swipeId: Int,
        rawText: String,
        displayText: String
    ) {
        if (chatId.isBlank() || messageId < 0) return
        val now = System.currentTimeMillis()
        val display = displayText.ifBlank { rawText }
        val existing = messageDao.get(chatId, messageId)
        val entity = existing?.copy(
            rawText = rawText,
            displayText = display,
            swipeId = swipeId,
            isStreaming = true
        ) ?: MessageEntity(
            chatId = chatId,
            messageId = messageId,
            role = MessageRole.ASSISTANT,
            rawText = rawText,
            displayText = display,
            swipeId = swipeId,
            swipeCount = 1,
            timestamp = now,
            isStreaming = true,
            characterName = null
        )
        messageDao.upsert(entity)
        chatDao.updatePreview(chatId, previewOf(display), now, now)
    }

    suspend fun applyMessageUpdated(chatId: String, message: Message) {
        if (chatId.isBlank()) return
        messageDao.upsert(message.toEntity(chatId))
        val maxId = messageDao.maxMessageId(chatId)
        if (maxId == null || message.id >= maxId) {
            chatDao.updatePreview(
                chatId,
                previewOf(message.displayText.ifBlank { message.rawText }),
                message.timestamp.takeIf { it > 0 } ?: System.currentTimeMillis(),
                System.currentTimeMillis()
            )
        }
    }

    suspend fun insertOptimisticUserMessage(chatId: String, text: String): Message {
        val nextId = (messageDao.maxMessageId(chatId) ?: -1) + 1
        val message = Message(
            id = nextId,
            chatId = chatId,
            role = MessageRole.USER,
            rawText = text,
            displayText = text,
            timestamp = System.currentTimeMillis()
        )
        messageDao.upsert(message.toEntity(chatId))
        chatDao.updatePreview(chatId, previewOf(text), message.timestamp, message.timestamp)
        return message
    }

    suspend fun removeMessage(chatId: String, messageId: Int, deleteFollowing: Boolean) {
        if (deleteFollowing) messageDao.deleteFrom(chatId, messageId)
        else messageDao.deleteOne(chatId, messageId)
    }

    suspend fun markGenerationEnded(chatId: String?) {
        if (!chatId.isNullOrBlank()) messageDao.clearStreaming(chatId)
    }

    suspend fun setPinned(id: String, pinned: Boolean) = chatDao.setPinned(id, pinned)

    suspend fun setArchived(id: String, archived: Boolean) = chatDao.setArchived(id, archived)

    suspend fun deleteChat(id: String) {
        chatDao.delete(id)
        messageDao.clearChat(id)
    }
}
