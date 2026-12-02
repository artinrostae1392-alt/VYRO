package com.vyro.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SavedBot(
    val id: String,
    val platform: String,
    val name: String,
    val username: String,
    val token: String,
    val templateId: String,
    val enabled: Boolean = true
)

object BotVault {
    private const val PREFS = "vyro_secure_store"
    private const val DATA_KEY = "encrypted_bots"
    private const val KEY_ALIAS = "vyro_bot_vault_v1"

    fun load(context: Context): List<SavedBot> {
        val encrypted = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(DATA_KEY, null) ?: return emptyList()
        return try {
            val plain = decrypt(encrypted)
            val array = JSONArray(plain)
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                SavedBot(
                    id = item.optString("id"),
                    platform = item.optString("platform"),
                    name = item.optString("name"),
                    username = item.optString("username"),
                    token = item.optString("token"),
                    templateId = item.optString("templateId"),
                    enabled = item.optBoolean("enabled", true)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun save(context: Context, bots: List<SavedBot>) {
        val array = JSONArray()
        bots.forEach { bot ->
            array.put(JSONObject().apply {
                put("id", bot.id)
                put("platform", bot.platform)
                put("name", bot.name)
                put("username", bot.username)
                put("token", bot.token)
                put("templateId", bot.templateId)
                put("enabled", bot.enabled)
            })
        }
        val encrypted = encrypt(array.toString())
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(DATA_KEY, encrypted).apply()
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val combined = ByteBuffer.allocate(cipher.iv.size + encrypted.size)
            .put(cipher.iv).put(encrypted).array()
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val combined = Base64.decode(value, Base64.NO_WRAP)
        require(combined.size > 12)
        val buffer = ByteBuffer.wrap(combined)
        val iv = ByteArray(12).also { buffer.get(it) }
        val encrypted = ByteArray(buffer.remaining()).also { buffer.get(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }
}
