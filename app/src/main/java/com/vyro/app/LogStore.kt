package com.vyro.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object LogStore {
    private const val PREFS = "instadl"
    private const val MAX_LOGS = 500
    private fun key(accountId: String) = "bot_logs_" + accountId.ifBlank { "legacy" }

    @Synchronized
    fun add(context: Context, type: String, message: String, accountId: String? = null) {
        try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val id = accountId ?: prefs.getString("active_account_id", "").orEmpty()
            val storageKey = key(id)
            val old = try { JSONArray(prefs.getString(storageKey, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
            val next = JSONArray()
            val start = (old.length() - MAX_LOGS + 1).coerceAtLeast(0)
            for (i in start until old.length()) next.put(old.getJSONObject(i))
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
            next.put(JSONObject().put("time", stamp).put("type", type).put("message", message.take(1200)).put("account_id", id))
            val statKey = "stats_" + id
            val stats = prefs.edit()
            when {
                type == "پیام دریافتی" -> stats.putInt(statKey + "_received", prefs.getInt(statKey + "_received", 0) + 1)
                type == "پاسخ ارسال‌شده" -> stats.putInt(statKey + "_replies", prefs.getInt(statKey + "_replies", 0) + 1)
                type == "دانلود موفق" -> stats.putInt(statKey + "_downloads", prefs.getInt(statKey + "_downloads", 0) + 1)
                type.startsWith("خطای") || type.contains("ناموفق") -> stats.putInt(statKey + "_errors", prefs.getInt(statKey + "_errors", 0) + 1)
            }
            stats.apply()
            prefs.edit().putString(storageKey, next.toString()).apply()
        } catch (_: Exception) { }
    }

    fun read(context: Context, accountId: String): JSONArray {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key(accountId), "[]")
        return try { JSONArray(raw ?: "[]") } catch (_: Exception) { JSONArray() }
    }

    fun stats(context: Context, accountId: String): JSONObject {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "stats_" + accountId
        return JSONObject()
            .put("received", prefs.getInt(key + "_received", 0))
            .put("replies", prefs.getInt(key + "_replies", 0))
            .put("downloads", prefs.getInt(key + "_downloads", 0))
            .put("errors", prefs.getInt(key + "_errors", 0))
    }

    @Synchronized
    fun clear(context: Context, accountId: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(key(accountId), "[]")
            .remove("stats_" + accountId + "_received")
            .remove("stats_" + accountId + "_replies")
            .remove("stats_" + accountId + "_downloads")
            .remove("stats_" + accountId + "_errors")
            .apply()
    }
}
