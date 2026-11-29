package com.stmobile.core.security

import android.content.Context
import android.util.Log
import com.google.crypto.tink.Aead
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.AesGcmKeyManager
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tink-backed secret storage. Ciphertext lives in SharedPreferences; the
 * AES-256-GCM keyset is wrapped by an Android Keystore master key, so the
 * values are unreadable without the device.
 */
@Singleton
class SecurePrefs @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "SecurePrefs"
        private const val PREF_FILE = "tavernite_secure"
        private const val KEYSET_NAME = "tavernite_keyset"
        private const val MASTER_KEY_URI = "android-keystore://tavernite_master_key"
    }

    private val prefs by lazy {
        context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
    }

    private val aead: Aead by lazy {
        runCatching { AeadConfig.register() }
            .onFailure { Log.w(TAG, "AeadConfig.register failed", it) }
        val handle = AndroidKeysetManager.Builder()
            .withSharedPref(context, KEYSET_NAME, PREF_FILE)
            .withKeyTemplate(AesGcmKeyManager.aes256GcmTemplate())
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
            .keysetHandle
        handle.getPrimitive(Aead::class.java)
    }

    @Synchronized
    fun putSecret(key: String, value: String) {
        val cipher = aead.encrypt(
            value.toByteArray(Charsets.UTF_8),
            key.toByteArray(Charsets.UTF_8)
        )
        prefs.edit()
            .putString(key, Base64.getEncoder().encodeToString(cipher))
            .apply()
    }

    @Synchronized
    fun getSecret(key: String): String? {
        val stored = prefs.getString(key, null) ?: return null
        return runCatching {
            val plain = aead.decrypt(
                Base64.getDecoder().decode(stored),
                key.toByteArray(Charsets.UTF_8)
            )
            String(plain, Charsets.UTF_8)
        }.onFailure {
            Log.w(TAG, "Unable to decrypt $key", it)
        }.getOrNull()
    }

    @Synchronized
    fun removeSecret(key: String) {
        prefs.edit().remove(key).apply()
    }
}
