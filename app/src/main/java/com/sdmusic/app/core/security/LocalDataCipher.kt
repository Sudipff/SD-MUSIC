package com.sdmusic.app.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.sdmusic.app.BuildConfig
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed AES-256-GCM encryption helper using AndroidKeyStore for securing
 * sensitive client-side data at rest (session tokens/rooms, playback state, and library data).
 * Automatically regenerates an invalidated Keystore entry and falls back cleanly to an ephemeral
 * in-memory AES-256 key only when AndroidKeyStore is unavailable or persistently broken
 * (e.g., local JVM/Robolectric unit tests or affected Keymaster implementations).
 */
object LocalDataCipher {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "sd_music_local_aes_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_LENGTH_BYTES = 12
    private const val GCM_TAG_LENGTH_BITS = 128
    private const val ENVELOPE_PREFIX = "ENC_V1:"

    private val keyLock = Any()
    private val secureRandom = SecureRandom()

    @Volatile
    private var jvmFallbackKey: SecretKey? = null

    /**
     * Used only by debug-variant unit tests to verify the release AES-256-GCM encryption path.
     * Release builds always enforce encryption regardless of this flag.
     */
    @Volatile
    internal var forceEncryptionForTesting: Boolean = false

    fun isEncrypted(raw: String?): Boolean =
        raw != null && raw.startsWith(ENVELOPE_PREFIX)

    fun encrypt(plaintext: String): String {
        if (BuildConfig.DEBUG && !forceEncryptionForTesting) {
            return plaintext
        }
        val firstAttempt = runCatching {
            encryptWithKey(plaintext, getOrCreateSecretKey(forceRegenerate = false))
        }
        if (firstAttempt.isSuccess) {
            return firstAttempt.getOrThrow()
        }
        val regenAttempt = runCatching {
            encryptWithKey(plaintext, getOrCreateSecretKey(forceRegenerate = true))
        }
        if (regenAttempt.isSuccess) {
            return regenAttempt.getOrThrow()
        }
        return encryptWithKey(plaintext, getOrCreateFallbackKey())
    }

    /**
     * Decrypts an `ENC_V1:` payload. If [raw] is unencrypted legacy plaintext, returns it directly
     * so callers can transparently migrate existing data on next save. Returns null if an
     * encrypted payload fails authentication/decryption (tampered or invalidated key).
     */
    fun decryptOrLegacyPlaintext(raw: String?): String? {
        if (raw == null) return null
        if (!isEncrypted(raw)) return raw
        val encoded = raw.removePrefix(ENVELOPE_PREFIX)
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size <= GCM_IV_LENGTH_BYTES) return@runCatching null
            val iv = combined.copyOfRange(0, GCM_IV_LENGTH_BYTES)
            val cipherBytes = combined.copyOfRange(GCM_IV_LENGTH_BYTES, combined.size)
            val key = getOrCreateSecretKey(forceRegenerate = false)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun encryptWithKey(plaintext: String, key: SecretKey): String {
        val iv = ByteArray(GCM_IV_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        val cipherBytes = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + cipherBytes.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(cipherBytes, 0, combined, iv.size, cipherBytes.size)
        return ENVELOPE_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun getOrCreateSecretKey(forceRegenerate: Boolean): SecretKey {
        synchronized(keyLock) {
            val keystoreResult = runCatching {
                val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                if (forceRegenerate) {
                    runCatching {
                        if (ks.containsAlias(KEY_ALIAS)) {
                            ks.deleteEntry(KEY_ALIAS)
                        }
                    }
                } else {
                    val existing = runCatching {
                        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
                    }.getOrNull()
                    if (existing != null) return existing
                    // Clear any unreadable/corrupted entry before regenerating.
                    runCatching {
                        if (ks.containsAlias(KEY_ALIAS)) {
                            ks.deleteEntry(KEY_ALIAS)
                        }
                    }
                }
                val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                val spec = KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build()
                keyGen.init(spec)
                keyGen.generateKey()
            }
            if (keystoreResult.isSuccess) {
                return keystoreResult.getOrThrow()
            }
            return getOrCreateFallbackKey()
        }
    }

    private fun getOrCreateFallbackKey(): SecretKey {
        synchronized(keyLock) {
            jvmFallbackKey?.let { return it }
            val fallback = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            jvmFallbackKey = fallback
            return fallback
        }
    }
}
