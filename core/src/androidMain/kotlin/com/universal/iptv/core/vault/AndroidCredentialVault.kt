package com.universal.iptv.core.vault

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AES/GCM vault backed by the Android Keystore; values stored as ciphertext in private prefs. */
class AndroidCredentialVault(context: Context) : CredentialVault {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val lock = Any()

    override fun put(key: String, value: String) {
        synchronized(lock) {
            val encrypted = encrypt(value) ?: return
            prefs.edit().putString(key, encrypted).apply()
        }
    }

    override fun get(key: String): String? {
        synchronized(lock) {
            val stored = prefs.getString(key, null) ?: return null
            return decrypt(stored)
        }
    }

    override fun remove(key: String) {
        synchronized(lock) {
            prefs.edit().remove(key).apply()
        }
    }

    override fun clear() {
        synchronized(lock) {
            prefs.edit().clear().apply()
        }
    }

    private fun secretKey(): SecretKey? {
        val keyStore = runCatching { KeyStore.getInstance(KEYSTORE).apply { load(null) } }.getOrNull() ?: return null
        val existing = runCatching { keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry }.getOrNull()
        if (existing != null) return existing.secretKey
        return runCatching {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
            generator.init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generator.generateKey()
        }.getOrNull()
    }

    private fun encrypt(value: String): String? {
        val key = secretKey() ?: return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
            val ct = Base64.encodeToString(cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
            "$iv:$ct"
        }.getOrNull()
    }

    private fun decrypt(stored: String): String? {
        val key = secretKey() ?: return null
        val parts = stored.split(':', limit = 2)
        if (parts.size != 2) return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
        }.getOrNull()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "universal_iptv_vault_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val PREFS = "universal_iptv_vault"
    }
}
