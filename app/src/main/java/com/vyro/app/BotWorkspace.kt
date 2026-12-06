package com.vyro.app

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Calendar

data class BotUsageStats(
    val uniqueUsers: Long = 0,
    val active24h: Int = 0,
    val totalMessages: Long = 0,
    val lastSeen: Long = 0
)

object BotWorkspace {
    private fun safeId(accountId: String): String =
        accountId.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "unknown_bot" }

    fun directory(context: Context, accountId: String): File =
        File(context.filesDir, "bot_accounts/${safeId(accountId)}")

    fun scriptFile(context: Context, accountId: String): File =
        File(directory(context, accountId), "bot.py")

    fun readScript(context: Context, accountId: String, legacySource: String = ""): String {
        val file = scriptFile(context, accountId)
        if (file.isFile) return runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
        return legacySource
    }

    fun deleteBotWorkspace(context: Context, accountId: String) {
        directory(context, accountId).deleteRecursively()
    }

    fun writeScript(context: Context, accountId: String, source: String) {
        require(accountId.isNotBlank()) { "شناسه ربات خالی است." }
        require(source.length <= 128_000) { "حجم کد بیشتر از ۱۲۸ کیلوبایت است." }
        val dir = directory(context, accountId)
        if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("ساخت فضای اختصاصی ربات ممکن نشد.")
        val target = scriptFile(context, accountId)
        val temp = File(dir, "bot.py.tmp")
        temp.writeText(source, Charsets.UTF_8)
        if (target.exists() && !target.delete()) {
            temp.delete()
            throw IllegalStateException("جایگزینی فایل کد قبلی ممکن نشد.")
        }
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
    }

    fun migrateScripts(context: Context, bots: List<SavedBot>) {
        val prefs = context.getSharedPreferences("instadl", Context.MODE_PRIVATE)
        val legacy = runCatching {
            JSONObject(prefs.getString("account_custom_codes", "{}") ?: "{}")
        }.getOrElse { JSONObject() }
        var migrated = false
        for (bot in bots) {
            val file = scriptFile(context, bot.id)
            if (file.isFile) continue
            val code = legacy.optString(bot.id, "")
            if (code.isNotBlank()) {
                runCatching { writeScript(context, bot.id, code); migrated = true }
            }
        }
        if (migrated || legacy.length() == 0) {
            prefs.edit().remove("account_custom_codes").apply()
        }
    }

    private fun analyticsFile(context: Context, accountId: String): File =
        File(directory(context, accountId), "analytics.json")

    private fun hash(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    @Synchronized
    fun recordInteraction(context: Context, accountId: String, userId: String, chatId: String) {
        if (accountId.isBlank()) return
        val dir = directory(context, accountId)
        if (!dir.exists() && !dir.mkdirs()) return
        val file = analyticsFile(context, accountId)
        val root = runCatching {
            if (file.isFile) JSONObject(file.readText(Charsets.UTF_8)) else JSONObject()
        }.getOrElse { JSONObject() }
        val users = root.optJSONObject("users") ?: JSONObject()
        val identity = userId.ifBlank { chatId }
        if (identity.isBlank()) return
        val key = hash(identity)
        val now = System.currentTimeMillis()
        if (!users.has(key)) root.put("uniqueUsers", root.optLong("uniqueUsers", 0L) + 1L)
        users.put(key, now)
        root.put("users", users)
        root.put("totalMessages", root.optLong("totalMessages", 0L) + 1L)
        root.put("lastSeen", now)
        val temp = File(dir, "analytics.json.tmp")
        runCatching {
            temp.writeText(root.toString(), Charsets.UTF_8)
            if (file.exists() && !file.delete()) throw IllegalStateException("Cannot replace analytics file")
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
        }
    }

    fun readStats(context: Context, accountId: String): BotUsageStats {
        val file = analyticsFile(context, accountId)
        val root = runCatching {
            if (file.isFile) JSONObject(file.readText(Charsets.UTF_8)) else JSONObject()
        }.getOrElse { JSONObject() }
        val users = root.optJSONObject("users") ?: JSONObject()
        val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        var active = 0
        val keys = users.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (users.optLong(key, 0L) >= cutoff) active++
        }
        return BotUsageStats(
            uniqueUsers = root.optLong("uniqueUsers", users.length().toLong()),
            active24h = active,
            totalMessages = root.optLong("totalMessages", 0L),
            lastSeen = root.optLong("lastSeen", 0L)
        )
    }
}
