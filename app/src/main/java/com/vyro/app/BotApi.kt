package com.vyro.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class BotIdentity(val displayName: String, val username: String)

object BotApi {
    fun verify(platform: String, token: String): BotIdentity {
        require(token.isNotBlank()) { "توکن را وارد کن." }
        val response = request(platform, token, "getMe", JSONObject())
        return if (platform == "telegram") {
            if (!response.optBoolean("ok", false)) {
                throw IllegalStateException(response.optString("description", "توکن تلگرام معتبر نیست."))
            }
            val result = response.optJSONObject("result")
                ?: throw IllegalStateException("پاسخ تلگرام قابل خواندن نیست.")
            BotIdentity(
                result.optString("first_name").ifBlank { result.optString("username", "Telegram bot") },
                result.optString("username")
            )
        } else {
            if (!response.optString("status").equals("OK", true)) {
                throw IllegalStateException(
                    response.optString("status_det").ifBlank { "توکن روبیکا تأیید نشد." }
                )
            }
            val data = response.optJSONObject("data") ?: JSONObject()
            BotIdentity(
                data.optString("name").ifBlank { data.optString("username", "Rubika bot") },
                data.optString("username")
            )
        }
    }

    fun sendText(platform: String, token: String, chatId: String, text: String): String {
        require(chatId.isNotBlank()) { "شناسه مقصد را وارد کن." }
        require(text.isNotBlank()) { "متن پیام خالی است." }
        val body = JSONObject().put("chat_id", chatId).put("text", text)
        val response = request(platform, token, "sendMessage", body)
        val success = if (platform == "telegram") response.optBoolean("ok", false)
                      else response.optString("status").equals("OK", true)
        if (!success) {
            val detail = if (platform == "telegram") response.optString("description")
                         else response.optString("status_det")
            throw IllegalStateException(detail.ifBlank { "ارسال پیام ناموفق بود." })
        }
        return "پیام با موفقیت ارسال شد."
    }

    private fun request(platform: String, token: String, method: String, body: JSONObject): JSONObject {
        val url = if (platform == "telegram") {
            "https://api.telegram.org/bot$token/$method"
        } else {
            "https://botapi.rubika.ir/v3/$token/$method"
        }
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = if (platform == "telegram" && method == "getMe") "GET" else "POST"
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            doInput = true
            if (requestMethod == "POST") {
                doOutput = true
                outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (raw.isBlank()) throw IllegalStateException("پاسخ خالی از سرور دریافت شد (HTTP $code).")
            return JSONObject(raw)
        } finally {
            connection.disconnect()
        }
    }
}
