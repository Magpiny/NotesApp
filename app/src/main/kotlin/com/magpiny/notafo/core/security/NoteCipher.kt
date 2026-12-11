package com.magpiny.notafo.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Encrypts vault (locked) note fields at rest.
 */
interface NoteCipher {
    /** Encrypts [plainText]. Encrypted values are prefixed with [PREFIX]. */
    fun encrypt(plainText: String): String

    /** Decrypts [value]; returns `null` if the value can't be decrypted (e.g. key lost after a restore). */
    fun decrypt(value: String): String?

    fun isEncrypted(value: String): Boolean = value.startsWith(PREFIX)

    companion object {
        const val PREFIX = "enc:v1:"
    }
}

/**
 * [NoteCipher] backed by a non-exportable AES-256-GCM key in the Android Keystore
 * (hardware-backed / TEE where available). The key never leaves secure hardware, so a copied
 * database file or a cloud backup only contains ciphertext for vault notes.
 *
 * Format: `enc:v1:` + Base64(IV[12] || ciphertext+tag).
 */
@Singleton
class KeystoreNoteCipher @Inject constructor() : NoteCipher {

    private val keyStore: KeyStore by lazy {
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    }

    override fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val payload = cipher.iv + cipherText
        return NoteCipher.PREFIX + Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    override fun decrypt(value: String): String? {
        if (!isEncrypted(value)) return value
        return try {
            val payload = Base64.decode(value.removePrefix(NoteCipher.PREFIX), Base64.NO_WRAP)
            val iv = payload.copyOfRange(0, IV_SIZE_BYTES)
            val cipherText = payload.copyOfRange(IV_SIZE_BYTES, payload.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_SIZE_BITS, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to decrypt vault note", e)
            null
        }
    }

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val TAG = "KeystoreNoteCipher"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "notafo_vault_key_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_SIZE_BITS = 256
        const val IV_SIZE_BYTES = 12
        const val TAG_SIZE_BITS = 128
    }
}
