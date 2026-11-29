package com.stmobile.core.database

import com.stmobile.core.model.Character
import com.stmobile.core.model.ChatSession
import com.stmobile.core.model.Message
import com.stmobile.core.model.MessageRole

fun CharacterEntity.toDomain(): Character = Character(
    id = id,
    name = name,
    avatarUrl = avatarUrl,
    tags = tags,
    lastMessageDate = lastMessageDate,
    description = description
)

fun Character.toEntity(now: Long = System.currentTimeMillis()): CharacterEntity = CharacterEntity(
    id = id,
    name = name,
    avatarUrl = avatarUrl,
    tags = tags,
    lastMessageDate = lastMessageDate,
    description = description,
    updatedAt = now
)

fun ChatSessionEntity.toDomain(): ChatSession = ChatSession(
    id = id,
    characterId = characterId,
    characterName = characterName,
    characterAvatarUrl = characterAvatarUrl,
    title = title,
    lastMessage = lastMessage,
    lastMessageDate = lastMessageDate,
    pinned = pinned,
    archived = archived
)

fun MessageEntity.toDomain(): Message = Message(
    id = messageId,
    chatId = chatId,
    role = role,
    rawText = rawText,
    displayText = displayText,
    swipeId = swipeId,
    swipeCount = swipeCount,
    timestamp = timestamp,
    isStreaming = isStreaming,
    characterName = characterName
)

fun Message.toEntity(fallbackChatId: String): MessageEntity = MessageEntity(
    chatId = chatId.ifEmpty { fallbackChatId },
    messageId = id,
    role = role,
    rawText = rawText,
    displayText = displayText,
    swipeId = swipeId,
    swipeCount = swipeCount,
    timestamp = timestamp,
    isStreaming = isStreaming,
    characterName = characterName
)

fun previewOf(text: String): String =
    text.replace(Regex("\\s+"), " ").trim().take(160)

fun roleOrAssistant(value: MessageRole?): MessageRole = value ?: MessageRole.ASSISTANT
