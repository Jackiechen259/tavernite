package com.stmobile.core.repository

import com.stmobile.core.database.CharacterDao
import com.stmobile.core.database.toDomain
import com.stmobile.core.database.toEntity
import com.stmobile.core.model.Character
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CharacterRepository @Inject constructor(
    private val dao: CharacterDao
) {
    fun observeCharacters(): Flow<List<Character>> = dao.observeAll().map { list ->
        list.map { it.toDomain() }
    }

    suspend fun getById(id: String): Character? = dao.getById(id)?.toDomain()

    suspend fun replaceAll(characters: List<Character>) {
        val now = System.currentTimeMillis()
        dao.replaceAll(characters.map { it.toEntity(now) })
    }
}
