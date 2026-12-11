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

/**
 * Encrypts and stores the user's personal Agnes API key locally using Android Keystore AES-256-GCM.
 *
 * Security model:
 * - Never writes plaintext keys to SharedPreferences, DataStore, Room, Firestore, or logs.
 * - Uses hardware-backed Android Keystore symmetric key when available.
 * - Limitation: Client-side apps that send a user-supplied key directly over HTTPS cannot prevent
 *   memory inspection on compromised/rooted devices; for multi-user enterprise isolation, proxy
 *   requests through Firebase Cloud Functions + Google Cloud KMS / Secret Manager.
 */
class SecureApiKeyManager(context: Context) {

    private val appContext = context.applicationContext

    private fun keyAliasFor(userId: String): String = "agnes_api_aes_key_$userId"
    private fun prefKeyFor(userId: String) = stringPreferencesKey("enc_agnes_key_$userId")
    private fun hintPrefKeyFor(userId: String) = stringPreferencesKey("hint_agnes_key_$userId")

    private fun getOrCreateSecretKey(userId: String): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val alias = keyAliasFor(userId)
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

    suspend fun saveKey(userId: String, rawApiKey: String): String = withContext(Dispatchers.IO) {
        val trimmed = rawApiKey.trim()
        require(trimmed.isNotBlank()) { "API key must not be blank" }

        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey(userId))
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))

        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)

        val encoded = Base64.encodeToString(combined, Base64.NO_WRAP)
        val hint = maskKeyHint(trimmed)

        appContext.secureKeyDataStore.edit { prefs ->
            prefs[prefKeyFor(userId)] = encoded
            prefs[hintPrefKeyFor(userId)] = hint
        }
        hint
    }

    suspend fun getDecryptedKey(userId: String): String? = withContext(Dispatchers.IO) {
        val prefs = appContext.secureKeyDataStore.data.first()
        val encoded = prefs[prefKeyFor(userId)] ?: return@withContext null
        return@withContext try {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size < 13) return@withContext null
            val ivLen = combined[0].toInt() and 0xFF
            if (combined.size <= 1 + ivLen) return@withContext null
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)

            val secretKey = getOrCreateSecretKey(userId)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun getKeyHint(userId: String): String? = withContext(Dispatchers.IO) {
        appContext.secureKeyDataStore.data.first()[hintPrefKeyFor(userId)]
    }

    suspend fun hasKey(userId: String): Boolean = withContext(Dispatchers.IO) {
        !appContext.secureKeyDataStore.data.first()[prefKeyFor(userId)].isNullOrBlank()
    }

    suspend fun deleteKey(userId: String) = withContext(Dispatchers.IO) {
        appContext.secureKeyDataStore.edit { prefs ->
            prefs.remove(prefKeyFor(userId))
            prefs.remove(hintPrefKeyFor(userId))
        }
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val alias = keyAliasFor(userId)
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
