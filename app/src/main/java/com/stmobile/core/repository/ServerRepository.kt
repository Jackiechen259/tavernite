package com.stmobile.core.repository

import com.stmobile.core.database.ServerDao
import com.stmobile.core.database.ServerProfileEntity
import com.stmobile.core.model.ServerProfile
import com.stmobile.core.proxy.ProxyConfig
import com.stmobile.core.security.SecurePrefs
import com.stmobile.core.settings.SettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class ProfileSecrets(
    val customHeaders: Map<String, String> = emptyMap(),
    val basicAuthUser: String? = null,
    val basicAuthPassword: String? = null,
    val caPem: String? = null
)

@Singleton
class ServerRepository @Inject constructor(
    private val dao: ServerDao,
    private val securePrefs: SecurePrefs,
    private val settings: SettingsStore
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun observeProfiles(): Flow<List<ServerProfile>> = dao.observeAll().map { list ->
        list.map { it.toDomain(ProfileSecrets()) }
    }

    suspend fun loadFull(id: String): ServerProfile? {
        val entity = dao.getById(id) ?: return null
        return entity.toDomain(secretsFor(id))
    }

    suspend fun firstProfileId(): String? = dao.getAll().firstOrNull()?.id

    suspend fun save(profile: ServerProfile) {
        dao.upsert(
            ServerProfileEntity(
                id = profile.id,
                name = profile.name.ifBlank { profile.primaryEndpoint ?: "SillyTavern" },
                endpoints = profile.endpoints,
                allowInsecureTls = profile.allowInsecureTls,
                cacheEnabled = profile.cacheEnabled,
                updatedAt = System.currentTimeMillis()
            )
        )
        val secrets = ProfileSecrets(
            customHeaders = profile.customHeaders,
            basicAuthUser = profile.basicAuthUser,
            basicAuthPassword = profile.basicAuthPassword,
            caPem = profile.caPem
        )
        securePrefs.putSecret(secretKey(profile.id), json.encodeToString(secrets))
    }

    suspend fun delete(id: String) {
        dao.delete(id)
        securePrefs.removeSecret(secretKey(id))
        if (settings.activeProfileId.first() == id) {
            settings.setActiveProfileId(null)
        }
    }

    suspend fun setActive(id: String?) = settings.setActiveProfileId(id)

    fun toProxyConfig(profile: ServerProfile): ProxyConfig = ProxyConfig(
        endpoints = profile.endpoints,
        headers = profile.customHeaders,
        basicAuth = if (profile.basicAuthUser != null || profile.basicAuthPassword != null) {
            "${profile.basicAuthUser.orEmpty()}:${profile.basicAuthPassword.orEmpty()}"
        } else {
            null
        },
        caPem = profile.caPem,
        allowInsecureTls = profile.allowInsecureTls,
        cacheEnabled = profile.cacheEnabled
    )

    private fun secretsFor(id: String): ProfileSecrets {
        val raw = securePrefs.getSecret(secretKey(id)) ?: return ProfileSecrets()
        return runCatching { json.decodeFromString<ProfileSecrets>(raw) }.getOrDefault(ProfileSecrets())
    }

    private fun secretKey(id: String) = "profile_secrets_$id"

    private fun ServerProfileEntity.toDomain(secrets: ProfileSecrets): ServerProfile = ServerProfile(
        id = id,
        name = name,
        endpoints = endpoints,
        customHeaders = secrets.customHeaders,
        basicAuthUser = secrets.basicAuthUser,
        basicAuthPassword = secrets.basicAuthPassword,
        caPem = secrets.caPem,
        allowInsecureTls = allowInsecureTls,
        cacheEnabled = cacheEnabled
    )
}
