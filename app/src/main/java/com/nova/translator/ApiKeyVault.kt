package com.nova.translator

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the OpenAI key encrypted with an AES-GCM key held by Android Keystore.
 * The API key itself is never written to plaintext preferences or logs.
 */
object ApiKeyVault {
    private const val PREFS = "nova_secure_settings"
    private const val VALUE = "openai_api_key"
    private const val KEY_ALIAS = "nova_openai_key_aes"

    fun load(context: Context): String? {
        val encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(VALUE, null)
            ?: return null
        return runCatching {
            val packed = Base64.decode(encoded, Base64.NO_WRAP)
            require(packed.size > 12) { "Kayıtlı anahtar verisi bozuk." }
            val iv = packed.copyOfRange(0, 12)
            val ciphertext = packed.copyOfRange(12, packed.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrElse {
            delete(context)
            null
        }
    }

    fun save(context: Context, apiKey: String) {
        require(apiKey.startsWith("sk-") && apiKey.length > 20) {
            "OpenAI API anahtarı biçimi geçerli görünmüyor."
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
        val packed = cipher.iv + encrypted
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(VALUE, Base64.encodeToString(packed, Base64.NO_WRAP)).commit()
        check(saved) { "Şifreli anahtar cihaz depolamasına yazılamadı." }
    }

    fun delete(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(VALUE).commit()
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    /** Calls the authenticated models endpoint; a 2xx response confirms API access. */
    suspend fun validate(apiKey: String) = withContext(Dispatchers.IO) {
        require(apiKey.startsWith("sk-") && apiKey.length > 20) {
            "OpenAI API anahtarı biçimi geçerli görünmüyor."
        }
        val connection = (URL("https://api.openai.com/v1/models").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "NOVA-Android")
        }
        try {
            val code = connection.responseCode
            if (code in 200..299) return@withContext
            val body = (if (code >= 400) connection.errorStream else connection.inputStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            val detail = runCatching {
                org.json.JSONObject(body).getJSONObject("error").optString("message")
            }.getOrNull().orEmpty()
            val safeDetail = detail.ifBlank {
                when (code) {
                    401 -> "Anahtar geçersiz veya iptal edilmiş."
                    403 -> "Bu anahtarın API erişimi yok."
                    429 -> "Kota veya faturalandırma sınırı aşıldı."
                    else -> "Sunucu isteği reddetti."
                }
            }
            throw IllegalStateException("OpenAI API yanıtı $code: $safeDetail")
        } finally {
            connection.disconnect()
        }
    }
}
