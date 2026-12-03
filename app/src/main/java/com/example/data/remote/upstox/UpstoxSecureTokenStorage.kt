package com.example.data.remote.upstox

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Interface for securely storing, retrieving, and clearing the Upstox Analytics Token.
 * Invariant: Never hardcodes, exposes, or logs the token in source code, APK, UI errors, or logcat.
 */
interface UpstoxTokenStorage {
    fun getAnalyticsToken(): String?
    fun saveAnalyticsToken(token: String): Boolean
    fun clearAnalyticsToken(): Boolean
    fun isTokenConfigured(): Boolean
    val isConfiguredFlow: Flow<Boolean>
}

/**
 * Hardware-backed Android KeyStore implementation with AES-GCM (256-bit) encryption.
 *
 * Security invariants:
 * - Strictly requires AndroidKeyStore; fails closed if KeyStore is unavailable (no static fallback key).
 * - Uses randomized encryption (`setRandomizedEncryptionRequired(true)`) with a unique 12-byte GCM IV per write.
 * - Stores only Base64(IV || AES-GCM ciphertext) inside MODE_PRIVATE SharedPreferences excluded from Auto Backup.
 * - Normalizes accidental "Bearer " prefix or surrounding whitespace cleanly without ever logging the value.
 */
class EncryptedUpstoxTokenStorage(
    context: Context,
    private val keyAlias: String = "upstox_analytics_token_key"
) : UpstoxTokenStorage {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _isConfiguredFlow = MutableStateFlow(isTokenConfigured())
    override val isConfiguredFlow: Flow<Boolean> = _isConfiguredFlow.asStateFlow()

    @Synchronized
    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        if (keyStore.containsAlias(keyAlias)) {
            val entry = keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry
            if (entry != null) return entry.secretKey
        }

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            KEYSTORE_PROVIDER
        )
        val keyGenSpec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()

        keyGenerator.init(keyGenSpec)
        return keyGenerator.generateKey()
    }

    override fun isTokenConfigured(): Boolean {
        val encryptedPayload = prefs.getString(KEY_ENCRYPTED_TOKEN, null)
        return !encryptedPayload.isNullOrBlank()
    }

    override fun getAnalyticsToken(): String? {
        val encryptedPayload = prefs.getString(KEY_ENCRYPTED_TOKEN, null) ?: return null
        if (encryptedPayload.isBlank()) return null

        return try {
            val combined = Base64.decode(encryptedPayload, Base64.NO_WRAP)
            if (combined.size < GCM_IV_LENGTH + 1) return null

            val iv = combined.copyOfRange(0, GCM_IV_LENGTH)
            val ciphertext = combined.copyOfRange(GCM_IV_LENGTH, combined.size)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
            val secretKey = getOrCreateSecretKey()
            cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)

            val decryptedBytes = cipher.doFinal(ciphertext)
            String(decryptedBytes, Charsets.UTF_8).takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decrypt stored credential (${e::class.java.simpleName}).")
            null
        }
    }

    override fun saveAnalyticsToken(token: String): Boolean {
        val cleanToken = sanitizeTokenInput(token)
        if (cleanToken == null) {
            return if (token.isBlank()) clearAnalyticsToken() else false
        }

        return try {
            val secretKey = getOrCreateSecretKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv ?: throw IllegalStateException("Cipher IV unavailable")
            val ciphertext = cipher.doFinal(cleanToken.toByteArray(Charsets.UTF_8))

            val combined = ByteArray(iv.size + ciphertext.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)

            val encoded = Base64.encodeToString(combined, Base64.NO_WRAP)
            val committed = prefs.edit().putString(KEY_ENCRYPTED_TOKEN, encoded).commit()
            _isConfiguredFlow.value = committed && isTokenConfigured()
            if (committed) {
                Log.i(TAG, "Credential encrypted and stored in AndroidKeyStore-backed preferences.")
            }
            committed
        } catch (e: Exception) {
            Log.e(TAG, "Failed to encrypt credential (${e::class.java.simpleName}).")
            false
        }
    }

    override fun clearAnalyticsToken(): Boolean {
        return try {
            val cleared = prefs.edit().remove(KEY_ENCRYPTED_TOKEN).commit()
            try {
                val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
                if (keyStore.containsAlias(keyAlias)) {
                    keyStore.deleteEntry(keyAlias)
                }
            } catch (_: Exception) {}

            _isConfiguredFlow.value = false
            Log.i(TAG, "Stored credential cleared from secure storage.")
            cleared
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear stored credential (${e::class.java.simpleName}).")
            false
        }
    }

    companion object {
        private const val TAG = "UpstoxSecureStorage"
        private const val PREFS_NAME = "upstox_secure_keystore_prefs"
        private const val KEY_ENCRYPTED_TOKEN = "upstox_encrypted_token_payload"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_LENGTH_BITS = 128

        internal fun sanitizeTokenInput(raw: String): String? {
            var cleaned = raw.trim()
            if (cleaned.startsWith("Bearer ", ignoreCase = true)) {
                cleaned = cleaned.substring(7).trim()
            }
            if (cleaned.isBlank()) return null
            if (cleaned.any { it.isWhitespace() || it.isISOControl() }) return null
            return cleaned
        }
    }
}

/**
 * In-memory implementation strictly for local JVM unit tests.
 */
class InMemoryUpstoxTokenStorage(
    initialToken: String? = null
) : UpstoxTokenStorage {
    private var currentToken: String? = initialToken?.let { EncryptedUpstoxTokenStorage.sanitizeTokenInput(it) }
    private val _isConfiguredFlow = MutableStateFlow(currentToken != null)
    override val isConfiguredFlow: Flow<Boolean> = _isConfiguredFlow.asStateFlow()

    override fun getAnalyticsToken(): String? = currentToken

    override fun saveAnalyticsToken(token: String): Boolean {
        if (token.isBlank()) {
            return clearAnalyticsToken()
        }
        val sanitized = EncryptedUpstoxTokenStorage.sanitizeTokenInput(token) ?: return false
        currentToken = sanitized
        _isConfiguredFlow.value = true
        return true
    }

    override fun clearAnalyticsToken(): Boolean {
        currentToken = null
        _isConfiguredFlow.value = false
        return true
    }

    override fun isTokenConfigured(): Boolean = currentToken != null
}
