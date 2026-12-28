package com.nanocam.app

import android.content.Context
import android.content.Intent
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the OpenRouter API key encrypted with an Android Keystore AES/GCM key.
 * The key never lives in the APK, source tree, or logs.
 */
class SecureConfig(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): AppConfig {
        return AppConfig(apiKey = decrypt(prefs.getString(KEY_API_KEY, null).orEmpty()))
    }

    fun save(config: AppConfig) {
        val key = config.apiKey.trim()
        if (key.isBlank()) {
            prefs.edit().remove(KEY_API_KEY).apply()
        } else {
            prefs.edit().putString(KEY_API_KEY, encrypt(key)).apply()
        }
    }

    /**
     * Developer hook used by local tests:
     *   adb shell am start -n com.nanocam.app/.MainActivity --es seed_key_b64 <base64url-key>
     * The extra is consumed and removed right away.
     */
    fun seedFromIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        val plain = intent.getStringExtra("seed_key")
        val encoded = intent.getStringExtra("seed_key_b64")
        val seedKey = when {
            !plain.isNullOrBlank() -> plain
            !encoded.isNullOrBlank() -> decodeSeed(encoded)
            else -> null
        }
        intent.removeExtra("seed_key")
        intent.removeExtra("seed_key_b64")
        if (seedKey.isNullOrBlank()) return false

        save(AppConfig(apiKey = seedKey.trim()))
        return true
    }

    private fun decodeSeed(value: String): String? {
        val clean = value.trim()
        return runCatching {
            String(Base64.decode(clean, Base64.NO_WRAP or Base64.URL_SAFE), Charsets.UTF_8)
        }.recoverCatching {
            String(Base64.decode(clean, Base64.NO_WRAP), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val payload = cipher.iv + encrypted
        return Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        if (value.isBlank()) return ""
        return runCatching {
            val payload = Base64.decode(value, Base64.NO_WRAP)
            if (payload.size <= IV_SIZE) return ""
            val iv = payload.copyOfRange(0, IV_SIZE)
            val encrypted = payload.copyOfRange(IV_SIZE, payload.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        private const val PREFS_NAME = "nanocam_secure"
        private const val KEY_API_KEY = "openrouter_api_key"
        private const val KEY_ALIAS = "nanocam_openrouter_key_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_SIZE = 12
    }
}
