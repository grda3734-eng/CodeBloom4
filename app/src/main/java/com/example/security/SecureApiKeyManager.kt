package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.secureKeyDataStore by preferencesDataStore(name = "agnes_secure_keystore_prefs")

enum class AiServiceKeySlot(val idSuffix: String) {
    AGNES("agnes"),
    GEMINI("gemini")
}

/**
 * Encrypts and stores the user's personal AI API keys locally using Android Keystore AES-256-GCM.
 *
 * Security model:
 * - Never writes plaintext keys to SharedPreferences, DataStore, Room, or logs.
 * - Isolates Agnes Video/Image keys and Gemini Image/TTS/Director keys under distinct Keystore aliases.
 */
class SecureApiKeyManager(context: Context) {

    private val appContext = context.applicationContext

    private fun slotKey(workspaceId: String, slot: AiServiceKeySlot): String =
        when (slot) {
            AiServiceKeySlot.AGNES -> workspaceId
            AiServiceKeySlot.GEMINI -> "${workspaceId}_gemini"
        }

    private fun keyAliasFor(workspaceId: String, slot: AiServiceKeySlot): String =
        "agnes_api_aes_key_${slotKey(workspaceId, slot)}"

    private fun prefKeyFor(workspaceId: String, slot: AiServiceKeySlot) =
        stringPreferencesKey("enc_agnes_key_${slotKey(workspaceId, slot)}")

    private fun hintPrefKeyFor(workspaceId: String, slot: AiServiceKeySlot) =
        stringPreferencesKey("hint_agnes_key_${slotKey(workspaceId, slot)}")

    private fun getOrCreateSecretKey(workspaceId: String, slot: AiServiceKeySlot): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val alias = keyAliasFor(workspaceId, slot)
        val existing = keyStore.getKey(alias, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    suspend fun saveKey(
        workspaceId: String,
        rawApiKey: String,
        slot: AiServiceKeySlot = AiServiceKeySlot.AGNES
    ): String = withContext(Dispatchers.IO) {
        val trimmed = rawApiKey.trim()
        require(trimmed.isNotBlank()) { "API key must not be blank" }

        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey(workspaceId, slot))
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))

        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)

        val encoded = Base64.encodeToString(combined, Base64.NO_WRAP)
        val hint = maskKeyHint(trimmed)

        appContext.secureKeyDataStore.edit { prefs ->
            prefs[prefKeyFor(workspaceId, slot)] = encoded
            prefs[hintPrefKeyFor(workspaceId, slot)] = hint
        }
        hint
    }

    suspend fun getDecryptedKey(
        workspaceId: String,
        slot: AiServiceKeySlot = AiServiceKeySlot.AGNES
    ): String? = withContext(Dispatchers.IO) {
        val prefs = appContext.secureKeyDataStore.data.first()
        val encoded = prefs[prefKeyFor(workspaceId, slot)] ?: return@withContext null
        return@withContext try {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size < 13) return@withContext null
            val ivLen = combined[0].toInt() and 0xFF
            if (combined.size <= 1 + ivLen) return@withContext null
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)

            val secretKey = getOrCreateSecretKey(workspaceId, slot)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun getKeyHint(
        workspaceId: String,
        slot: AiServiceKeySlot = AiServiceKeySlot.AGNES
    ): String? = withContext(Dispatchers.IO) {
        appContext.secureKeyDataStore.data.first()[hintPrefKeyFor(workspaceId, slot)]
    }

    suspend fun hasKey(
        workspaceId: String,
        slot: AiServiceKeySlot = AiServiceKeySlot.AGNES
    ): Boolean = withContext(Dispatchers.IO) {
        !appContext.secureKeyDataStore.data.first()[prefKeyFor(workspaceId, slot)].isNullOrBlank()
    }

    suspend fun deleteKey(
        workspaceId: String,
        slot: AiServiceKeySlot = AiServiceKeySlot.AGNES
    ) = withContext(Dispatchers.IO) {
        appContext.secureKeyDataStore.edit { prefs ->
            prefs.remove(prefKeyFor(workspaceId, slot))
            prefs.remove(hintPrefKeyFor(workspaceId, slot))
        }
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val alias = keyAliasFor(workspaceId, slot)
            if (keyStore.containsAlias(alias)) {
                keyStore.deleteEntry(alias)
            }
        } catch (_: Exception) {
            // Best-effort keystore cleanup
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"

        fun maskKeyHint(key: String): String {
            val clean = key.trim()
            return if (clean.length <= 6) {
                "••••"
            } else {
                "${clean.take(3)}••••${clean.takeLast(4)}"
            }
        }
    }
}
