package com.vyro.app

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Calendar
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DailyUsagePoint(
    val day: String,
    val messages: Long,
    val uniqueUsers: Int
)

data class BotUsageStats(
    val uniqueUsers: Long = 0,
    val active24h: Int = 0,
    val totalMessages: Long = 0,
    val lastSeen: Long = 0,
    val daily: List<DailyUsagePoint> = emptyList()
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
        try {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (error: Exception) {
            temp.delete()
            throw IllegalStateException("جایگزینی فایل کد قبلی ممکن نشد؛ نسخه قبلی حفظ شد.", error)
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
        val isNewUser = !users.has(key)
        if (isNewUser) root.put("uniqueUsers", root.optLong("uniqueUsers", 0L) + 1L)
        users.put(key, now)
        root.put("users", users)
        root.put("totalMessages", root.optLong("totalMessages", 0L) + 1L)
        root.put("lastSeen", now)
        val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
        val days = root.optJSONObject("days") ?: JSONObject()
        val day = days.optJSONObject(dayKey) ?: JSONObject()
        day.put("messages", day.optLong("messages", 0L) + 1L)
        val dailyUsers = day.optJSONObject("users") ?: JSONObject()
        if (!dailyUsers.has(key)) {
            dailyUsers.put(key, true)
            day.put("uniqueUsers", dailyUsers.length())
        }
        if (isNewUser) day.put("newUsers", day.optInt("newUsers", 0) + 1)
        day.put("users", dailyUsers)
        days.put(dayKey, day)
        root.put("days", days)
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

    fun readCombinedStats(context: Context, accountIds: List<String>): BotUsageStats {
        val allUsers = mutableMapOf<String, Long>()
        val dailyMessages = mutableMapOf<String, Long>()
        val dailyUsers = mutableMapOf<String, MutableSet<String>>()
        var totalMessages = 0L
        var lastSeen = 0L
        for (accountId in accountIds.distinct()) {
            val file = analyticsFile(context, accountId)
            val root = runCatching {
                if (file.isFile) JSONObject(file.readText(Charsets.UTF_8)) else JSONObject()
            }.getOrElse { JSONObject() }
            totalMessages += root.optLong("totalMessages", 0L)
            lastSeen = maxOf(lastSeen, root.optLong("lastSeen", 0L))
            val users = root.optJSONObject("users") ?: JSONObject()
            val userKeys = users.keys()
            while (userKeys.hasNext()) {
                val key = userKeys.next()
                allUsers[key] = maxOf(allUsers[key] ?: 0L, users.optLong(key, 0L))
            }
            val days = root.optJSONObject("days") ?: JSONObject()
            val dayKeys = days.keys()
            while (dayKeys.hasNext()) {
                val dayKey = dayKeys.next()
                val day = days.optJSONObject(dayKey) ?: continue
                dailyMessages[dayKey] = (dailyMessages[dayKey] ?: 0L) + day.optLong("messages", 0L)
                val dayUsers = day.optJSONObject("users") ?: JSONObject()
                val set = dailyUsers.getOrPut(dayKey) { mutableSetOf() }
                val iterator = dayUsers.keys()
                while (iterator.hasNext()) set.add(iterator.next())
            }
        }
        val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        val active = allUsers.values.count { it >= cutoff }
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val labelFormatter = SimpleDateFormat("EEE", Locale.getDefault())
        val calendar = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -13) }
        val daily = mutableListOf<DailyUsagePoint>()
        repeat(14) {
            val date = calendar.time
            val key = formatter.format(date)
            daily.add(DailyUsagePoint(
                day = labelFormatter.format(date),
                messages = dailyMessages[key] ?: 0L,
                uniqueUsers = dailyUsers[key]?.size ?: 0
            ))
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }
        return BotUsageStats(
            uniqueUsers = allUsers.size.toLong(),
            active24h = active,
            totalMessages = totalMessages,
            lastSeen = lastSeen,
            daily = daily
        )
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
        val days = root.optJSONObject("days") ?: JSONObject()
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val labelFormatter = SimpleDateFormat("EEE", Locale.getDefault())
        val calendar = Calendar.getInstance()
        calendar.add(Calendar.DAY_OF_YEAR, -13)
        val daily = mutableListOf<DailyUsagePoint>()
        repeat(14) {
            val date = calendar.time
            val key = formatter.format(date)
            val day = days.optJSONObject(key) ?: JSONObject()
            daily.add(DailyUsagePoint(
                day = labelFormatter.format(date),
                messages = day.optLong("messages", 0L),
                uniqueUsers = (day.optJSONObject("users") ?: JSONObject()).length()
            ))
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }
        return BotUsageStats(
            uniqueUsers = users.length().toLong(),
            active24h = active,
            totalMessages = root.optLong("totalMessages", 0L),
            lastSeen = root.optLong("lastSeen", 0L),
            daily = daily
        )
    }
}
