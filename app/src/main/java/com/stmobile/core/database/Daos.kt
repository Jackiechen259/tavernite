package com.stmobile.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ServerDao {
    @Query("SELECT * FROM servers ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<ServerProfileEntity>>

    @Query("SELECT * FROM servers WHERE id = :id")
    suspend fun getById(id: String): ServerProfileEntity?

    @Query("SELECT * FROM servers ORDER BY name COLLATE NOCASE")
    suspend fun getAll(): List<ServerProfileEntity>

    @Upsert
    suspend fun upsert(entity: ServerProfileEntity)

    @Query("DELETE FROM servers WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
abstract class CharacterDao {
    @Query("SELECT * FROM characters ORDER BY lastMessageDate DESC, name COLLATE NOCASE")
    abstract fun observeAll(): Flow<List<CharacterEntity>>

    @Query("SELECT * FROM characters WHERE id = :id")
    abstract suspend fun getById(id: String): CharacterEntity?

    @Insert
    abstract suspend fun insertAll(items: List<CharacterEntity>)

    @Query("DELETE FROM characters")
    abstract suspend fun clear()

    @Transaction
    open suspend fun replaceAll(items: List<CharacterEntity>) {
        clear()
        insertAll(items)
    }
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_sessions WHERE archived = 0 ORDER BY pinned DESC, lastMessageDate DESC")
    fun observeActive(): Flow<List<ChatSessionEntity>>

    @Query("SELECT * FROM chat_sessions ORDER BY pinned DESC, lastMessageDate DESC")
    fun observeAll(): Flow<List<ChatSessionEntity>>

    @Query("SELECT * FROM chat_sessions WHERE id = :id")
    suspend fun getById(id: String): ChatSessionEntity?

    @Query("SELECT * FROM chat_sessions WHERE id = :id")
    fun observeById(id: String): Flow<ChatSessionEntity?>

    @Query("SELECT * FROM chat_sessions WHERE characterId = :characterId ORDER BY lastMessageDate DESC")
    suspend fun getByCharacter(characterId: String): List<ChatSessionEntity>

    @Upsert
    suspend fun upsert(entity: ChatSessionEntity)

    @Query("UPDATE chat_sessions SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: String, pinned: Boolean)

    @Query("UPDATE chat_sessions SET archived = :archived WHERE id = :id")
    suspend fun setArchived(id: String, archived: Boolean)

    @Query("DELETE FROM chat_sessions WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM chat_sessions WHERE id = :characterId AND characterId = :characterId")
    suspend fun deleteProvisional(characterId: String)

    @Query(
        "UPDATE chat_sessions SET lastMessage = :lastMessage, lastMessageDate = :date, " +
            "updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun updatePreview(id: String, lastMessage: String, date: Long, updatedAt: Long)
}

@Dao
abstract class MessageDao {
    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY messageId ASC")
    abstract fun observeForChat(chatId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY messageId ASC")
    abstract suspend fun getAllForChat(chatId: String): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE chatId = :chatId AND messageId = :messageId")
    abstract suspend fun get(chatId: String, messageId: Int): MessageEntity?

    @Upsert
    abstract suspend fun upsert(entity: MessageEntity)

    @Insert
    abstract suspend fun insertAll(items: List<MessageEntity>)

    @Query("DELETE FROM messages WHERE chatId = :chatId")
    abstract suspend fun clearChat(chatId: String)

    @Query("DELETE FROM messages WHERE chatId = :chatId AND messageId = :messageId")
    abstract suspend fun deleteOne(chatId: String, messageId: Int)

    @Query("DELETE FROM messages WHERE chatId = :chatId AND messageId >= :messageId")
    abstract suspend fun deleteFrom(chatId: String, messageId: Int)

    @Query("UPDATE messages SET isStreaming = 0 WHERE chatId = :chatId")
    abstract suspend fun clearStreaming(chatId: String)

    @Query("SELECT MAX(messageId) FROM messages WHERE chatId = :chatId")
    abstract suspend fun maxMessageId(chatId: String): Int?

    @Transaction
    open suspend fun replaceChat(chatId: String, items: List<MessageEntity>) {
        clearChat(chatId)
        insertAll(items)
    }
}
