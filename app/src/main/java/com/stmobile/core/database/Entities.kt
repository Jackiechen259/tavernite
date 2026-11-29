package com.stmobile.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.stmobile.core.model.MessageRole

@Entity(tableName = "servers")
data class ServerProfileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val endpoints: List<String>,
    val allowInsecureTls: Boolean,
    val cacheEnabled: Boolean,
    val updatedAt: Long
)

@Entity(tableName = "characters")
data class CharacterEntity(
    @PrimaryKey val id: String,
    val name: String,
    val avatarUrl: String?,
    val tags: List<String>,
    val lastMessageDate: Long?,
    val description: String?,
    val updatedAt: Long
)

@Entity(
    tableName = "chat_sessions",
    indices = [Index("characterId")]
)
data class ChatSessionEntity(
    @PrimaryKey val id: String,
    val characterId: String,
    val characterName: String,
    val characterAvatarUrl: String?,
    val title: String,
    val lastMessage: String,
    val lastMessageDate: Long,
    val pinned: Boolean,
    val archived: Boolean,
    val updatedAt: Long
)

@Entity(
    tableName = "messages",
    primaryKeys = ["chatId", "messageId"],
    indices = [Index("chatId")]
)
data class MessageEntity(
    val chatId: String,
    val messageId: Int,
    val role: MessageRole,
    val rawText: String,
    val displayText: String,
    val swipeId: Int,
    val swipeCount: Int,
    val timestamp: Long,
    val isStreaming: Boolean,
    val characterName: String?
)
