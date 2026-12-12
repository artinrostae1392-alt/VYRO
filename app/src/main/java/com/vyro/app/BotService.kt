package com.vyro.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal object PythonExecutionLock

open class BotService : Service() {
    protected open val serviceSlot: Int = 0
    private val slotSuffix: String get() = "_${serviceSlot}"
    private val activeKey: String get() = "service_active" + slotSuffix
    private val runningKey: String get() = "service_running" + slotSuffix
    private val detailKey: String get() = "bot_status_detail" + slotSuffix
    private val accountKey: String get() = "slot_account_id" + slotSuffix
    private val nameKey: String get() = "service_account_name" + slotSuffix
    private val tokenKey: String get() = "slot_token" + slotSuffix
    private val platformKey: String get() = "slot_platform" + slotSuffix
    private val notificationId: Int get() = serviceSlot + 1
    private var connectedNow: Boolean = false
    private val running = AtomicBoolean(false)
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(3, TimeUnit.MINUTES)
        .build()
    private val botApiClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .callTimeout(55, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
    private var lastRubikaApiSuccessAt = 0L
    private var token = ""
    private var accountId = ""
    private var platform = "telegram"
    private var offset = 0L
    private var rubikaOffset = ""
    private val processedRubikaMessageIds = LinkedHashSet<String>()
    private val channelId = "vyro_bot_$serviceSlot"

    private fun publishServiceState(event: String) {
        sendBroadcast(Intent(ACTION_VYRO_SERVICE_STATE).setPackage(packageName)
            .putExtra("slot", serviceSlot)
            .putExtra("account_id", accountId)
            .putExtra("event", event))
    }

    override fun onCreate() {
        super.onCreate()
        // Keep service creation fast: Android requires foreground promotion
        // shortly after startForegroundService(). Python starts on the worker thread.
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = getSharedPreferences("instadl", MODE_PRIVATE)
        accountId = intent?.getStringExtra("account_id") ?: prefs.getString(accountKey, "").orEmpty()
        token = (intent?.getStringExtra("token") ?: BotVault.load(this).firstOrNull { it.id == accountId }?.token.orEmpty()).trim()
        platform = intent?.getStringExtra("platform") ?: prefs.getString(platformKey, "telegram").orEmpty()
        rubikaOffset = prefs.getString("rubika_offset_$accountId", "").orEmpty()
        offset = prefs.getLong("telegram_offset_$accountId", 0L)
        val accountName = intent?.getStringExtra("account_name") ?: prefs.getString(nameKey, "").orEmpty()
        startForeground(notificationId, notification("ربات ${accountName.ifBlank { serviceSlot.toString() }} در حال اجراست"))
        if (token.isBlank() || accountId.isBlank()) {
            connectedNow = false
            prefs.edit().putBoolean(activeKey, false).putBoolean(runningKey, false)
                .putString(detailKey, "اطلاعات حساب برای راه‌اندازی پیدا نشد.").apply()
            stopSelf()
            return START_NOT_STICKY
        }
        prefs.edit().putString(accountKey, accountId)
            .putString(platformKey, platform).putString(nameKey, accountName)
            .putBoolean(activeKey, true).putBoolean(runningKey, false)
            .putString(detailKey, "در حال بررسی اتصال…").apply()
        publishServiceState("starting")
        if (running.compareAndSet(false, true)) Thread { pollLoop() }.start()
        return START_STICKY
    }

    private fun log(type: String, message: String) { LogStore.add(this, type, message, accountId) }

    private fun setStatus(detail: String, connected: Boolean = connectedNow) {
        connectedNow = connected
        getSharedPreferences("instadl", MODE_PRIVATE).edit()
            .putBoolean(runningKey, connected).putString(detailKey, detail).apply()
        publishServiceState("updated")
        getSystemService(NotificationManager::class.java).notify(notificationId, notification(detail))
    }

    private fun persistTelegramOffset(nextOffset: Long) {
        offset = nextOffset
        val saved = getSharedPreferences("instadl", MODE_PRIVATE).edit()
            .putLong("telegram_offset_$accountId", nextOffset).commit()
        if (!saved) log("ذخیره موقعیت تلگرام ناموفق بود", "update offset=$nextOffset")
    }

    private fun telegramCall(method: String): JSONObject {
        val req = Request.Builder()
            .url("https://api.telegram.org/bot$token/$method")
            .get().build()
        client.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val data = JSONObject(raw)
            if (!response.isSuccessful || !data.optBoolean("ok")) {
                val description = data.optString("description", "Telegram HTTP ${response.code}")
                throw IllegalStateException(description)
            }
            return data
        }
    }

    private fun pollLoop() {
        try {
            synchronized(PythonExecutionLock) {
                if (!Python.isStarted()) Python.start(AndroidPlatform(this))
            }
        } catch (e: Exception) {
            log("خطای راه‌اندازی Python", e.message ?: e.javaClass.simpleName)
            setStatus("راه‌اندازی Python ناموفق بود؛ برنامه را دوباره اجرا کن.", false)
            getSharedPreferences("instadl", MODE_PRIVATE).edit()
                .putBoolean(activeKey, false).putBoolean(runningKey, false).apply()
            running.set(false)
            stopSelf()
            return
        }
        if (platform == "rubika") { pollRubikaLoop(); return }
        var firstConnection = true
        var lastScheduleCheck = 0L
        while (running.get()) {
            try {
                if (firstConnection) {
                    // Long polling cannot work while a webhook is configured.
                    telegramCall("deleteWebhook")
                    val me = telegramCall("getMe").getJSONObject("result")
                    val botName = me.optString("username", "bot")
                    setStatus("اتصال برقرار • @$botName", true)
                    firstConnection = false
                }
                val req = Request.Builder()
                    .url("https://api.telegram.org/bot$token/getUpdates?timeout=20&offset=$offset")
                    .get().build()
                client.newCall(req).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    val root = JSONObject(body)
                    if (!response.isSuccessful || !root.optBoolean("ok")) {
                        val description = root.optString("description", "HTTP ${response.code}")
                        throw IllegalStateException(description)
                    }
                    val results = root.getJSONArray("result")
                    for (i in 0 until results.length()) {
                        if (!running.get()) break
                        val update = results.getJSONObject(i)
                        val nextOffset = update.getLong("update_id") + 1
                        val message = update.optJSONObject("message")
                        if (message == null) {
                            persistTelegramOffset(nextOffset)
                            continue
                        }
                        val chat = message.optJSONObject("chat")
                        if (chat == null) {
                            persistTelegramOffset(nextOffset)
                            continue
                        }
                        val chatId = chat.optLong("id", 0L)
                        if (chatId == 0L) {
                            persistTelegramOffset(nextOffset)
                            continue
                        }
                        val text = message.optString("text", message.optString("caption", ""))
                        val from = message.optJSONObject("from")
                        val sender = from?.optString("username", "").orEmpty()
                        val personId = from?.opt("id")?.toString()
                            ?.takeIf { it.isNotBlank() && it != "null" } ?: chatId.toString()
                        val mediaFileId = message.optJSONObject("voice")?.optString("file_id")
                            ?.takeIf { it.isNotBlank() }
                            ?: message.optJSONObject("audio")?.optString("file_id")?.takeIf { it.isNotBlank() }
                            ?: message.optJSONObject("document")?.optString("file_id")?.takeIf { it.isNotBlank() }
                            ?: message.optJSONObject("video")?.optString("file_id")?.takeIf { it.isNotBlank() }
                            ?: message.optJSONArray("photo")?.let { photos ->
                                if (photos.length() > 0) photos.optJSONObject(photos.length() - 1)?.optString("file_id") else null
                            }?.takeIf { it.isNotBlank() }

                        var handled = true
                        if (mediaFileId != null) {
                            val incoming = downloadTelegramFile(mediaFileId)
                            val progressId = runCatching {
                                sendTextWithId(chatId, "📎 فایل دریافت شد؛ در حال پردازش…")
                            }.getOrDefault(0L)
                            val result = runCustomFile(incoming.absolutePath, chatId.toString())
                            handled = dispatchCustomResult(chatId.toString(), text, result, false, progressId.toString())
                        } else if (text.isNotBlank()) {
                            val progressId = if (isInstagramUrl(text)) {
                                try {
                                    sendTextWithId(chatId, "🔗 لینک دریافت شد؛ دانلود در حال آماده‌سازی است: ۱٪")
                                } catch (progressError: Exception) {
                                    log("خطای پیام تأیید لینک", progressError.message ?: "ارسال پیام وضعیت ناموفق بود")
                                    0L
                                }
                            } else 0L
                            val result = runCustomHandler(text, chatId.toString(), false, progressId.toString())
                            handled = dispatchCustomResult(chatId.toString(), text, result, false, progressId.toString())
                        }
                        if (!handled) throw IllegalStateException("پردازش یا ارسال پاسخ تلگرام برای update=$nextOffset ناموفق بود؛ پیام دوباره بررسی می‌شود.")
                        BotWorkspace.recordInteraction(this, accountId, personId, chatId.toString())
                        log("پیام دریافتی", "chat=$chatId${if (sender.isNotBlank()) " @$sender" else ""}: ${text.ifBlank { "[پیام غیرمتنی]" }}")
                        // Advance only after successful processing, so failed messages are retried.
                        persistTelegramOffset(nextOffset)
                    }
                }
                // Scheduled publishing is driven by the active account's Python code.
                val now = SystemClock.elapsedRealtime()
                if (now - lastScheduleCheck >= 30_000L) {
                    lastScheduleCheck = now
                    val scheduled = runCustomHandler("__VYRO_SCHEDULE_TICK__", "", false)
                    if (scheduled.startsWith("POST_FILE:") || scheduled.startsWith("POST_TEXT:")) {
                        val target = getCustomTargetChannel(false)
                        if (target.isBlank()) {
                            log("خطای زمان‌بندی", "کد ربات باید برای انتشار زمان‌بندی‌شده مقدار CHANNEL: برگرداند.")
                            runCustomHandler("__VYRO_PUBLISH_FAIL__", "", false)
                        } else {
                            val sent = dispatchCustomResult(target, "__VYRO_SCHEDULE_TICK__", scheduled, false)
                            runCustomHandler(if (sent) "__VYRO_PUBLISH_OK__" else "__VYRO_PUBLISH_FAIL__", target, false)
                        }
                    } else if (scheduled.startsWith("TEXT:")) {
                        log("خطای زمان‌بندی", scheduled.substringAfter("TEXT:").take(300))
                    }
                }
            } catch (e: Exception) {
                val message = e.message.orEmpty()
                log("خطای اتصال/تلگرام", message.ifBlank { e.javaClass.simpleName })
                if (message.contains("401") || message.contains("Unauthorized", ignoreCase = true)) {
                    setStatus("توکن نامعتبر است؛ توکن ربات را بررسی کن.", false)
                    getSharedPreferences("instadl", MODE_PRIVATE).edit()
                        .putBoolean(activeKey, false).putBoolean(runningKey, false).apply()
                    running.set(false)
                    stopSelf()
                    return
                }
                // Telegram 409 means another client is polling getUpdates with this token.
                // Retrying in a loop cannot fix it and only creates repeated conflicts.
                if (message.contains("Conflict", ignoreCase = true) ||
                    message.contains("terminated by other getUpdates request", ignoreCase = true)) {
                    val detail = "این ربات با همین توکن در جای دیگری روشن است. آن نمونه را خاموش کن و دوباره تلاش کن."
                    log("تداخل دریافت پیام تلگرام", detail)
                    setStatus(detail, false)
                    getSharedPreferences("instadl", MODE_PRIVATE).edit()
                        .putBoolean(activeKey, false).putBoolean(runningKey, false)
                        .putString(detailKey, detail).apply()
                    running.set(false)
                    stopSelf()
                    return
                }
                setStatus("اتصال برقرار نشد؛ در حال تلاش مجدد. ${message.take(100)}", false)
                try { Thread.sleep(6000) } catch (_: InterruptedException) { }
            }
        }
    }

    private fun isInstagramUrl(value: String): Boolean {
        val url = value.trim()
        return url.startsWith("https://instagram.com/") ||
            url.startsWith("http://instagram.com/") ||
            url.startsWith("https://www.instagram.com/") ||
            url.startsWith("http://www.instagram.com/") ||
            url.startsWith("https://m.instagram.com/") ||
            url.startsWith("http://m.instagram.com/") ||
            url.startsWith("https://instagr.am/") ||
            url.startsWith("http://instagr.am/")
    }

    private fun runCustomHandler(
        message: String, chatId: String, rubika: Boolean,
        progressMessageId: String = "", senderId: String = "", senderName: String = ""
    ): String {
        val prefs = getSharedPreferences("instadl", MODE_PRIVATE)
        val map = try { JSONObject(prefs.getString("account_custom_codes", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        val legacySource = map.optString(accountId, "")
        val source = BotWorkspace.readScript(this, accountId, legacySource)
        if (source.isBlank()) return "TEXT:برای این حساب هنوز کد اختصاصی وارد نشده است. از تنظیمات ربات، فایل Python را وارد کن."
        if (!BotWorkspace.scriptFile(this, accountId).isFile) runCatching { BotWorkspace.writeScript(this, accountId, source) }
        return try {
            // Every bot account gets its own private working directory.
            // A script cannot accidentally pick up another account's temporary files.
            val safeAccountFolder = accountId.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val accountWorkDir = File(filesDir, "bot_accounts/$safeAccountFolder")
            if (!accountWorkDir.exists() && !accountWorkDir.mkdirs()) {
                throw IllegalStateException("ساخت پوشه اختصاصی این حساب ممکن نشد.")
            }
            // Chaquopy shares one interpreter between both services. Serialize script execution
            // so per-account sys.path changes and Python imports cannot race across bot slots.
            synchronized(PythonExecutionLock) {
                Python.getInstance().getModule("downloader")
                    .callAttr("run_custom_script", source, message, accountWorkDir.absolutePath, token,
                        if (rubika) "rubika" else "telegram", chatId, progressMessageId, senderId, senderName).toString()
            }
        } catch (e: Exception) {
            log("خطای Python", e.message ?: e.javaClass.simpleName)
            "TEXT:خطا در اجرای کد اختصاصی."
        }
    }

    private fun runCustomFile(filePath: String, chatId: String): String {
        val prefs = getSharedPreferences("instadl", MODE_PRIVATE)
        val map = try { JSONObject(prefs.getString("account_custom_codes", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        val legacySource = map.optString(accountId, "")
        val source = BotWorkspace.readScript(this, accountId, legacySource)
        if (source.isBlank()) return "TEXT:برای این حساب هنوز کد اختصاصی وارد نشده است."
        if (!BotWorkspace.scriptFile(this, accountId).isFile) runCatching { BotWorkspace.writeScript(this, accountId, source) }
        return try {
            val safeAccountFolder = accountId.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val accountWorkDir = File(filesDir, "bot_accounts/$safeAccountFolder")
            if (!accountWorkDir.exists() && !accountWorkDir.mkdirs()) throw IllegalStateException("ساخت پوشه اختصاصی ممکن نشد.")
            synchronized(PythonExecutionLock) {
                Python.getInstance().getModule("downloader")
                    .callAttr("run_custom_file", source, filePath, accountWorkDir.absolutePath, token, platform, chatId).toString()
            }
        } catch (e: Exception) {
            log("خطای پردازش فایل ورودی", e.message ?: e.javaClass.simpleName)
            "TEXT:پردازش فایل ورودی ناموفق بود."
        }
    }

    private fun downloadTelegramFile(fileId: String): File {
        val request = Request.Builder()
            .url("https://api.telegram.org/bot$token/getFile?file_id=" + java.net.URLEncoder.encode(fileId, "UTF-8"))
            .get().build()
        val remotePath = client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val root = JSONObject(raw)
            if (!response.isSuccessful || !root.optBoolean("ok")) {
                throw IllegalStateException(root.optString("description", "دریافت اطلاعات فایل از تلگرام ناموفق بود."))
            }
            root.getJSONObject("result").optString("file_path")
        }
        if (remotePath.isBlank()) throw IllegalStateException("مسیر فایل در تلگرام خالی است.")
        val downloadRequest = Request.Builder().url("https://api.telegram.org/file/bot$token/$remotePath").get().build()
        val bytes = client.newCall(downloadRequest).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("دریافت فایل تلگرام ناموفق بود (HTTP ${response.code}).")
            val body = response.body ?: throw IllegalStateException("فایل تلگرام خالی است.")
            if (body.contentLength() > 20L * 1024 * 1024) throw IllegalStateException("حجم فایل ورودی بیشتر از ۲۰ مگابایت است.")
            body.bytes().also { if (it.size > 20 * 1024 * 1024) throw IllegalStateException("حجم فایل ورودی بیشتر از ۲۰ مگابایت است.") }
        }
        val safeAccountFolder = accountId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val dir = File(filesDir, "bot_accounts/$safeAccountFolder/incoming")
        if (!dir.exists()) dir.mkdirs()
        val ext = remotePath.substringAfterLast('.', "bin").substringBefore('?').take(8).ifBlank { "bin" }
        val output = File(dir, "incoming_${System.currentTimeMillis()}.$ext")
        output.writeBytes(bytes)
        return output
    }

    private fun findRubikaUserId(value: Any?): String? {
        val wanted = setOf("user_id", "userid", "sender_id", "senderid", "from_id", "fromid", "author_id", "authorid")
        return when (value) {
            is JSONObject -> {
                val keys = value.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val child = value.opt(key)
                    if (key.lowercase() in wanted) {
                        val id = child?.toString().orEmpty()
                        if (id.isNotBlank() && id != "null") return id
                    }
                }
                val nestedKeys = value.keys()
                while (nestedKeys.hasNext()) {
                    val nested = findRubikaUserId(value.opt(nestedKeys.next()))
                    if (nested != null) return nested
                }
                null
            }
            is org.json.JSONArray -> {
                for (i in 0 until value.length()) {
                    val nested = findRubikaUserId(value.opt(i))
                    if (nested != null) return nested
                }
                null
            }
            else -> null
        }
    }

    private fun findRubikaDisplayName(value: Any?): String? {
        return when (value) {
            is JSONObject -> {
                val sender = value.optJSONObject("sender")
                    ?: value.optJSONObject("user")
                    ?: value.optJSONObject("author")
                    ?: value.optJSONObject("from")
                if (sender != null) {
                    val nestedName = findRubikaDisplayName(sender)
                    if (!nestedName.isNullOrBlank()) return nestedName
                }
                val first = value.optString("first_name", "").trim()
                val last = value.optString("last_name", "").trim()
                val full = listOf(first, last).filter { it.isNotBlank() }.joinToString(" ")
                if (full.isNotBlank()) return full.take(40)
                val preferred = listOf("sender_name", "author_name", "display_name", "name", "username", "user_name")
                for (key in preferred) {
                    val candidate = value.optString(key, "").trim()
                    if (candidate.isNotBlank() && candidate != "null") {
                        val clean = candidate.removePrefix("@")
                        return (if (key.contains("username")) "@$clean" else clean).take(40)
                    }
                }
                val keys = value.keys()
                while (keys.hasNext()) {
                    val nested = findRubikaDisplayName(value.opt(keys.next()))
                    if (!nested.isNullOrBlank()) return nested
                }
                null
            }
            is org.json.JSONArray -> {
                for (i in 0 until value.length()) {
                    val nested = findRubikaDisplayName(value.opt(i))
                    if (!nested.isNullOrBlank()) return nested
                }
                null
            }
            else -> null
        }
    }

    private fun findRubikaFileId(value: Any?): String? {
        return when (value) {
            is JSONObject -> {
                val keys = value.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val child = value.opt(key)
                    if (key.equals("file_id", true) || key.equals("fileId", true)) {
                        val id = child?.toString().orEmpty()
                        if (id.isNotBlank() && id != "null") return id
                    }
                    val nested = findRubikaFileId(child)
                    if (nested != null) return nested
                }
                null
            }
            is org.json.JSONArray -> {
                for (i in 0 until value.length()) {
                    val nested = findRubikaFileId(value.opt(i))
                    if (nested != null) return nested
                }
                null
            }
            else -> null
        }
    }

    private fun downloadRubikaFile(fileId: String): File {
        val root = rubikaCall("getFile", JSONObject().put("file_id", fileId))
        val data = root.optJSONObject("data") ?: root
        val downloadUrl = data.optString("download_url", data.optString("url", ""))
        if (downloadUrl.isBlank()) throw IllegalStateException("آدرس دانلود فایل از روبیکا دریافت نشد.")
        val bytes = client.newCall(Request.Builder().url(downloadUrl).get().build()).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("دریافت فایل روبیکا ناموفق بود؛ HTTP " + response.code)
            val body = response.body ?: throw IllegalStateException("فایل روبیکا خالی است.")
            if (body.contentLength() > 20L * 1024 * 1024) throw IllegalStateException("حجم فایل ورودی بیشتر از ۲۰ مگابایت است.")
            body.bytes().also { if (it.size > 20 * 1024 * 1024) throw IllegalStateException("حجم فایل ورودی بیشتر از ۲۰ مگابایت است.") }
        }
        val safeAccountFolder = accountId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val dir = File(filesDir, "bot_accounts/$safeAccountFolder/incoming")
        if (!dir.exists()) dir.mkdirs()
        val fileName = data.optString("file_name", "rubika_" + System.currentTimeMillis() + ".bin")
        val ext = fileName.substringAfterLast('.', "bin").take(8).ifBlank { "bin" }
        val output = File(dir, "incoming_" + System.currentTimeMillis() + "." + ext)
        output.writeBytes(bytes)
        return output
    }
    private fun getCustomTargetChannel(rubika: Boolean): String {
        val fallback = if (rubika) "@BL_MINECRAFT" else ""
        val configured = runCustomHandler("__VYRO_GET_CHANNEL__", fallback, rubika)
        return if (configured.startsWith("CHANNEL:")) configured.substringAfter("CHANNEL:").trim() else fallback
    }

    private fun dispatchCustomResult(chatId: String, originalText: String, result: String, rubika: Boolean, progressMessageId: String = ""): Boolean {
        val telegramProgressId = progressMessageId.toLongOrNull() ?: 0L
        try {
            when {
                result == "SILENT:" -> return true
                result.startsWith("POST_TEXT:") -> {
                    val target = getCustomTargetChannel(rubika)
                    if (target.isBlank()) throw IllegalStateException("کد ربات باید مقصد انتشار را با CHANNEL: مشخص کند.")
                    val message = result.substringAfter("POST_TEXT:").trim()
                    if (rubika) rubikaSendText(target, message) else sendTelegramText(target, message)
                }
                result.startsWith("POST_FILE:") -> {
                    val target = getCustomTargetChannel(rubika)
                    if (target.isBlank()) throw IllegalStateException("کد ربات باید مقصد انتشار را با CHANNEL: مشخص کند.")
                    val payload = result.substringAfter("POST_FILE:")
                    val path = payload.substringBefore("\nCAPTION:").trim()
                    val caption = if (payload.contains("\nCAPTION:")) payload.substringAfter("\nCAPTION:").trim() else ""
                    val file = File(path)
                    if (!file.exists() || !file.isFile || file.length() > 48L * 1024 * 1024)
                        throw IllegalStateException("فایل انتشار پیدا نشد یا بیشتر از ۴۸ مگابایت است.")
                    if (rubika) rubikaSendMedia(target, file, caption) else sendTelegramMedia(target, file, caption)
                }
                result.startsWith("VOICE_EFFECT:") -> {
                    val payload = result.substringAfter("VOICE_EFFECT:")
                    val sourcePath = payload.substringBefore("|").trim()
                    val effect = payload.substringAfter("|", "").trim()
                    val input = File(sourcePath)
                    if (!input.exists()) throw IllegalStateException("فایل صوتی ورودی پیدا نشد.")
                    val filters = mapOf(
                        "deep" to "asetrate=44100*0.8,aresample=44100,atempo=1.25",
                        "high" to "asetrate=44100*1.25,aresample=44100,atempo=0.8",
                        "robot" to "aecho=0.8:0.88:60:0.4,chorus=0.5:0.9:50:0.4:0.25:2",
                        "slow" to "atempo=0.75",
                        "fast" to "atempo=1.25",
                        "chipmunk" to "asetrate=44100*1.5,aresample=44100,atempo=0.6667",
                        "echo" to "aecho=0.8:0.9:1000|1800:0.3|0.25",
                        "radio" to "highpass=f=300,lowpass=f=3000,acrusher=bits=8:mix=0.4"
                    )
                    val filter = filters[effect] ?: throw IllegalStateException("افکت انتخاب‌شده معتبر نیست.")
                    val output = File(input.parentFile, input.nameWithoutExtension + "_" + effect + ".mp3")
                    val session = FFmpegKit.executeWithArguments(arrayOf(
                        "-y", "-i", input.absolutePath, "-vn", "-filter:a", filter,
                        "-codec:a", "libmp3lame", "-q:a", "2", output.absolutePath
                    ))
                    if (!ReturnCode.isSuccess(session.returnCode) || !output.exists() || output.length() < 1000L) {
                        throw IllegalStateException("اعمال افکت صوتی ناموفق بود.")
                    }
                    if (rubika) rubikaSendMedia(chatId, output, "🎚 خروجی تغییر صدا • $effect")
                    else {
                        sendTelegramMedia(chatId, output, "🎚 خروجی تغییر صدا • $effect")
                        if (telegramProgressId > 0L) editTelegramMessage(chatId.toLong(), telegramProgressId, "✅ افکت صوتی اعمال شد.")
                    }
                    log("تغییر صدا", "افکت $effect برای chat=$chatId اعمال شد.")
                }
                result.startsWith("AUDIO_TRANSLATE:") -> {
                    val payload = result.substringAfter("AUDIO_TRANSLATE:")
                    val parts = payload.split("|")
                    val sourcePath = parts.getOrNull(0).orEmpty().trim()
                    val targetLanguage = parts.getOrNull(1)?.trim().orEmpty().ifBlank { "fa" }
                    val sourceLanguage = parts.getOrNull(2)?.trim().orEmpty().ifBlank { "fa" }
                    val input = File(sourcePath)
                    if (!input.exists()) throw IllegalStateException("فایل صوتی برای ترجمه پیدا نشد.")
                    val wav = File(input.parentFile, input.nameWithoutExtension + "_speech.wav")
                    val conversion = FFmpegKit.executeWithArguments(arrayOf(
                        "-y", "-i", input.absolutePath, "-vn", "-ac", "1", "-ar", "16000", "-f", "wav", wav.absolutePath
                    ))
                    if (!ReturnCode.isSuccess(conversion.returnCode) || !wav.exists() || wav.length() < 1000L) {
                        throw IllegalStateException("آماده‌سازی فایل صوتی برای تشخیص گفتار ناموفق بود.")
                    }
                    val safeAccountFolder = accountId.replace(Regex("[^A-Za-z0-9_-]"), "_")
                    val workDir = File(filesDir, "bot_accounts/$safeAccountFolder")
                    val response = synchronized(PythonExecutionLock) {
                        Python.getInstance().getModule("downloader")
                            .callAttr("transcribe_translate_audio", wav.absolutePath, targetLanguage, workDir.absolutePath, sourceLanguage).toString()
                    }
                    val translated = JSONObject(response)
                    if (!translated.optBoolean("ok")) throw IllegalStateException(translated.optString("error", "ترجمه صوتی ناموفق بود."))
                    val audio = File(translated.optString("file"))
                    if (!audio.exists()) throw IllegalStateException("فایل صوتی ترجمه‌شده پیدا نشد.")
                    val transcript = translated.optString("transcript")
                    val translation = translated.optString("translation")
                    val summary = "📝 متن تشخیص‌داده‌شده:\n$transcript\n\n🌐 ترجمه:\n$translation"
                    if (rubika) {
                        rubikaSendText(chatId, summary)
                        rubikaSendMedia(chatId, audio, "🔊 فایل صوتی ترجمه‌شده")
                    } else {
                        sendText(chatId.toLong(), summary)
                        sendTelegramMedia(chatId, audio, "🔊 فایل صوتی ترجمه‌شده")
                        if (telegramProgressId > 0L) editTelegramMessage(chatId.toLong(), telegramProgressId, "✅ ترجمه صوتی کامل شد.")
                    }
                }
                result.startsWith("AUDIO_FROM:") -> {
                    val video = File(result.substringAfter("AUDIO_FROM:").trim())
                    if (!video.exists() || !video.isFile) throw IllegalStateException("ویدئوی اصلی برای استخراج صدا پیدا نشد.")
                    val audio = File(video.parentFile, video.nameWithoutExtension + "_audio.mp3")
                    val session = FFmpegKit.executeWithArguments(arrayOf(
                        "-y", "-i", video.absolutePath, "-vn", "-codec:a", "libmp3lame", "-q:a", "2", audio.absolutePath
                    ))
                    if (!ReturnCode.isSuccess(session.returnCode) || !audio.exists() || audio.length() < 1000L) {
                        throw IllegalStateException("تبدیل صدای ویدئو به MP3 ناموفق بود.")
                    }
                    if (audio.length() > 48L * 1024 * 1024) throw IllegalStateException("فایل MP3 از سقف ارسال بزرگ‌تر است.")
                    if (rubika) {
                        rubikaSendMedia(chatId, audio, "🎵 صدای استخراج‌شده")
                        rubikaSendMedia(chatId, video, "🎬 ویدئوی اصلی")
                        if (progressMessageId.isNotBlank()) editRubikaMessage(chatId, progressMessageId, "✅ استخراج صدا و ارسال ویدئوی اصلی کامل شد؛ ۱۰۰٪")
                        else rubikaSendText(chatId, "✅ استخراج صدا و ارسال ویدئوی اصلی کامل شد؛ ۱۰۰٪")
                    } else {
                        sendTelegramMedia(chatId, audio, "🎵 صدای استخراج‌شده")
                        sendTelegramMedia(chatId, video, "🎬 ویدئوی اصلی")
                        if (telegramProgressId > 0L) editTelegramMessage(chatId.toLong(), telegramProgressId, "✅ استخراج MP3 و ارسال ویدئوی اصلی کامل شد • ۱۰۰٪")
                    }
                    log("استخراج صدای اینستاگرام", "MP3 و ویدئوی اصلی برای chat=$chatId ارسال شدند.")
                }
                result.startsWith("FILE:") -> {
                    val file = File(result.substringAfter("FILE:").trim())
                    if (!file.exists() || !file.isFile || file.length() > 48L * 1024 * 1024)
                        throw IllegalStateException("فایل خروجی پیدا نشد یا حجم آن بیش از حد مجاز است.")
                    if (rubika) {
                        rubikaSendMedia(chatId, file)
                        if (progressMessageId.isNotBlank()) editRubikaMessage(chatId, progressMessageId, "✅ دانلود و ارسال کامل شد • ۱۰۰٪")
                        else rubikaSendText(chatId, "✅ دانلود و ارسال کامل شد • ۱۰۰٪")
                    } else {
                        sendTelegramMedia(chatId, file)
                        if (telegramProgressId > 0L) editTelegramMessage(chatId.toLong(), telegramProgressId, "✅ دانلود و ارسال کامل شد • ۱۰۰٪")
                    }
                }
                result.startsWith("KEYBOARD:") -> {
                    val spec = JSONObject(result.substringAfter("KEYBOARD:"))
                    val message = spec.optString("text", "لطفاً یکی از گزینه‌ها را انتخاب کن.")
                    val rows = spec.optJSONArray("buttons") ?: throw IllegalArgumentException("ساختار دکمه‌ها نامعتبر است.")
                    if (rows.length() == 0 || rows.length() > 10) throw IllegalArgumentException("تعداد ردیف‌ها باید بین ۱ تا ۱۰ باشد.")
                    if (rubika) {
                        val keypadRows = org.json.JSONArray()
                        var buttonCount = 0
                        for (i in 0 until rows.length()) {
                            val row = rows.optJSONArray(i) ?: throw IllegalArgumentException("هر ردیف باید آرایه‌ای از متن دکمه‌ها باشد.")
                            if (row.length() == 0 || row.length() > 8) throw IllegalArgumentException("هر ردیف باید ۱ تا ۸ دکمه داشته باشد.")
                            val buttons = org.json.JSONArray()
                            for (j in 0 until row.length()) {
                                val label = row.optString(j).trim()
                                if (label.isBlank() || label.length > 64) throw IllegalArgumentException("متن دکمه نامعتبر است.")
                                buttonCount++
                                buttons.put(JSONObject().put("id", "vyro_${i}_${j}").put("type", "Simple").put("button_text", label))
                            }
                            keypadRows.put(JSONObject().put("buttons", buttons))
                        }
                        if (buttonCount > 40) throw IllegalArgumentException("حداکثر ۴۰ دکمه مجاز است.")
                        val keypad = JSONObject().put("rows", keypadRows).put("resize_keyboard", true).put("one_time_keyboard", false)
                        rubikaCall("sendMessage", JSONObject().put("chat_id", chatId).put("text", message)
                            .put("chat_keypad_type", "New").put("chat_keypad", keypad))
                    } else {
                        val keyboardRows = org.json.JSONArray()
                        for (i in 0 until rows.length()) {
                            val row = rows.optJSONArray(i) ?: throw IllegalArgumentException("هر ردیف باید آرایه‌ای از متن دکمه‌ها باشد.")
                            if (row.length() == 0 || row.length() > 8) throw IllegalArgumentException("هر ردیف باید ۱ تا ۸ دکمه داشته باشد.")
                            val buttons = org.json.JSONArray()
                            for (j in 0 until row.length()) {
                                val label = row.optString(j).trim()
                                if (label.isBlank() || label.length > 64) throw IllegalArgumentException("متن دکمه نامعتبر است.")
                                buttons.put(label)
                            }
                            keyboardRows.put(buttons)
                        }
                        val markup = JSONObject().put("keyboard", keyboardRows).put("resize_keyboard", true).put("is_persistent", true)
                        val payload = JSONObject().put("chat_id", chatId.toLong()).put("text", message).put("reply_markup", markup)
                        val req = Request.Builder().url("https://api.telegram.org/bot$token/sendMessage")
                            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
                        client.newCall(req).execute().use { response ->
                            val raw = response.body?.string().orEmpty()
                            val json = JSONObject(raw)
                            if (!response.isSuccessful || !json.optBoolean("ok")) throw IllegalStateException(json.optString("description", "ارسال کیبورد تلگرام ناموفق بود"))
                        }
                    }
                    log("کیبورد ارسال شد", "platform=" + (if (rubika) "rubika" else "telegram") + " chat=" + chatId)
                }
                result == "KEYBOARD_REMOVE:" -> {
                    if (rubika) {
                        rubikaCall("sendMessage", JSONObject().put("chat_id", chatId).put("text", "کیبورد بسته شد.")
                            .put("chat_keypad_type", "Remove"))
                    } else {
                        val payload = JSONObject().put("chat_id", chatId.toLong()).put("text", "کیبورد بسته شد.")
                            .put("reply_markup", JSONObject().put("remove_keyboard", true))
                        val req = Request.Builder().url("https://api.telegram.org/bot$token/sendMessage")
                            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
                        client.newCall(req).execute().use { response ->
                            val raw = response.body?.string().orEmpty()
                            val json = JSONObject(raw)
                            if (!response.isSuccessful || !json.optBoolean("ok")) throw IllegalStateException(json.optString("description", "حذف کیبورد ناموفق بود"))
                        }
                    }
                }
                result.startsWith("TEXT:") -> {
                    val message = result.substringAfter("TEXT:")
                    if (rubika) {
                        if (progressMessageId.isNotBlank() && originalText.trim() !in setOf("/start", "/help"))
                            editRubikaMessage(chatId, progressMessageId, message)
                        else rubikaSendText(chatId, message, originalText.trim() in setOf("/start", "/help"))
                    } else {
                        if (telegramProgressId > 0L) editTelegramMessage(chatId.toLong(), telegramProgressId, message)
                        else sendText(chatId.toLong(), message)
                    }
                }
                result.isNotBlank() -> {
                    if (rubika) {
                        if (progressMessageId.isNotBlank()) editRubikaMessage(chatId, progressMessageId, result)
                        else rubikaSendText(chatId, result)
                    } else {
                        if (telegramProgressId > 0L) editTelegramMessage(chatId.toLong(), telegramProgressId, result)
                        else sendText(chatId.toLong(), result)
                    }
                }
                else -> {
                    val fallback = if (originalText.trim().startsWith("/start")) "سلام! پیام یا لینک را بفرست."
                        else "برای دریافت راهنما /start را بفرست."
                    if (rubika) rubikaSendText(chatId, fallback) else sendText(chatId.toLong(), fallback)
                }
            }
            return true
        } catch (e: Exception) {
            log("خطای اجرای پاسخ", e.message ?: e.javaClass.simpleName)
            if (rubika) {
                val errorText = "❌ دانلود یا ارسال ناموفق بود: " + (e.message ?: "خطا").take(220)
                if (progressMessageId.isNotBlank()) runCatching { editRubikaMessage(chatId, progressMessageId, errorText) }
                    .onFailure { rubikaSendText(chatId, errorText) }
                else rubikaSendText(chatId, errorText)
            }
            else if (telegramProgressId > 0L) editTelegramMessage(chatId.toLong(), telegramProgressId, "❌ دانلود یا ارسال ناموفق بود: " + (e.message ?: "خطای نامشخص").take(250))
            else sendText(chatId.toLong(), "ارسال پاسخ یا فایل ناموفق بود.")
            return false
        }
    }

    private fun sendTelegramMedia(chatId: String, file: File, caption: String = "") {
        val ext = file.extension.lowercase()
        val kind = when (ext) {
            "jpg", "jpeg", "png", "webp" -> "photo"
            "mp4", "m4v", "mov" -> "video"
            "mp3", "m4a", "aac", "wav", "ogg" -> "audio"
            else -> "document"
        }
        val endpoint = when (kind) { "photo" -> "sendPhoto"; "video" -> "sendVideo"; "audio" -> "sendAudio"; else -> "sendDocument" }
        val mime = when (kind) {
            "photo" -> "image/*".toMediaType()
            "video" -> "video/*".toMediaType()
            "audio" -> if (ext == "mp3") "audio/mpeg".toMediaType() else "audio/*".toMediaType()
            else -> "application/octet-stream".toMediaType()
        }
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("chat_id", chatId)
            .addFormDataPart("caption", caption.take(1024))
            .addFormDataPart(kind, file.name, file.asRequestBody(mime)).build()
        val req = Request.Builder().url("https://api.telegram.org/bot$token/$endpoint").post(body).build()
        client.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val json = JSONObject(raw)
            if (!response.isSuccessful || !json.optBoolean("ok"))
                throw IllegalStateException(json.optString("description", "ارسال رسانه ناموفق بود"))
        }
        log("رسانه ارسال‌شده", "فایل برای chat=$chatId ارسال شد: " + file.name)
    }

    private fun sendTelegramText(chatId: String, text: String) {
        val payload = JSONObject().put("chat_id", chatId).put("text", text)
        val req = Request.Builder().url("https://api.telegram.org/bot$token/sendMessage")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        client.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val json = JSONObject(raw)
            if (!response.isSuccessful || !json.optBoolean("ok"))
                throw IllegalStateException(json.optString("description", "انتشار پیام در تلگرام ناموفق بود"))
        }
        log("پاسخ ارسال‌شده", "تلگرام channel=$chatId: ${text.take(180)}")
    }

    private fun sendTelegramVideo(chatId: Long, file: File) {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("chat_id", chatId.toString())
            .addFormDataPart("supports_streaming", "true")
            .addFormDataPart("video", file.name, file.asRequestBody("video/mp4".toMediaType()))
            .build()
        val req = Request.Builder().url("https://api.telegram.org/bot$token/sendVideo").post(body).build()
        client.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val json = JSONObject(raw)
            if (!response.isSuccessful || !json.optBoolean("ok")) {
                throw IllegalStateException(json.optString("description", "ارسال ویدئو به تلگرام ناموفق بود"))
            }
        }
        log("دانلود موفق", "فایل خروجی برای chat=$chatId ارسال شد: " + file.name)
    }

    private fun rubikaCall(method: String, payload: JSONObject = JSONObject()): JSONObject {
        val cleanToken = token.trim()
        if (cleanToken.isBlank()) throw IllegalStateException("توکن روبیکا خالی است.")
        if (cleanToken.any { it.isWhitespace() }) throw IllegalStateException("توکن روبیکا دارای فاصله یا خط جدید است؛ مقدار توکن را دوباره بررسی کن.")
        val request = Request.Builder()
            .url("https://botapi.rubika.ir/v3/" + cleanToken + "/" + method)
            .header("Accept", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        botApiClient.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("روبیکا HTTP ${response.code}: " + raw.take(500))
            }
            val root = try {
                JSONObject(raw)
            } catch (e: Exception) {
                throw IllegalStateException("پاسخ روبیکا JSON معتبر نیست (HTTP ${response.code}): " + raw.take(500), e)
            }
            val status = root.optString("status", "")
            if (!status.equals("OK", ignoreCase = true)) {
                val detail = root.optString("status_det").ifBlank { root.optString("message") }
                throw IllegalStateException("روبیکا status=${status.ifBlank { "نامشخص" }}؛ ${detail.ifBlank { raw.take(500) }}")
            }
            lastRubikaApiSuccessAt = SystemClock.elapsedRealtime()
            return root
        }
    }

    private fun rubikaSendTextWithId(chatId: String, text: String): String {
        val response = rubikaCall("sendMessage", JSONObject().put("chat_id", chatId).put("text", text))
        val data = response.optJSONObject("data") ?: JSONObject()
        return data.optString("message_id", response.optString("message_id", ""))
    }

    private fun editRubikaMessage(chatId: String, messageId: String, text: String) {
        if (messageId.isBlank()) return
        rubikaCall("editMessageText", JSONObject()
            .put("chat_id", chatId)
            .put("message_id", messageId)
            .put("text", text))
    }

    private fun rubikaSendText(chatId: String, text: String, pin: Boolean = false) {
        val response = rubikaCall("sendMessage", JSONObject().put("chat_id", chatId).put("text", text))
        log("پاسخ ارسال‌شده", "روبیکا chat=" + chatId + ": " + text.take(180))
        if (pin) {
            val data = response.optJSONObject("data") ?: JSONObject()
            val messageId = data.optString("message_id", response.optString("message_id", ""))
            if (messageId.isNotBlank()) {
                try {
                    rubikaCall("pinChatMessage", JSONObject()
                        .put("chat_id", chatId)
                        .put("message_id", messageId)
                        .put("disable_notification", true))
                    log("راهنما سنجاق شد", "روبیکا chat=$chatId")
                } catch (e: Exception) {
                    log("سنجاق راهنما ناموفق بود", e.message ?: e.javaClass.simpleName)
                }
            } else {
                log("سنجاق راهنما ناموفق بود", "شناسه پیام از پاسخ روبیکا دریافت نشد")
            }
        }
    }

    private fun rubikaSendMedia(chatId: String, file: File, caption: String = "") {
        val ext = file.extension.lowercase()
        val type = when (ext) {
            "jpg", "jpeg", "png", "webp" -> "Image"
            "mp4", "m4v", "mov" -> "Video"
            "mp3", "m4a", "aac", "wav", "ogg", "flac", "opus" -> "Music"
            else -> "File"
        }
        val mime = when (type) {
            "Image" -> when (ext) {
                "jpg", "jpeg" -> "image/jpeg".toMediaType()
                "png" -> "image/png".toMediaType()
                "webp" -> "image/webp".toMediaType()
                else -> "image/*".toMediaType()
            }
            "Video" -> when (ext) {
                "mov" -> "video/quicktime".toMediaType()
                "m4v" -> "video/x-m4v".toMediaType()
                else -> "video/mp4".toMediaType()
            }
            "Music" -> when (ext) {
                "mp3" -> "audio/mpeg".toMediaType()
                "m4a" -> "audio/mp4".toMediaType()
                "ogg", "opus" -> "audio/ogg".toMediaType()
                "wav" -> "audio/wav".toMediaType()
                "aac" -> "audio/aac".toMediaType()
                else -> "audio/*".toMediaType()
            }
            else -> "application/octet-stream".toMediaType()
        }
        // Rubika Bot API accepts File/Image/Voice/Music/Gif here; videos are uploaded as File.
        val requestType = if (type == "Video") "File" else type
        val data = rubikaCall("requestSendFile", JSONObject().put("type", requestType)).optJSONObject("data")
            ?: throw IllegalStateException("پاسخ بارگذاری روبیکا ناقص است")
        val uploadUrl = data.optString("upload_url")
        if (uploadUrl.isBlank()) throw IllegalStateException("آدرس بارگذاری رسانه دریافت نشد")
        val uploadBody = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", file.name, file.asRequestBody(mime)).build()
        val uploadRequest = Request.Builder().url(uploadUrl).post(uploadBody).build()
        val fileId = client.newCall(uploadRequest).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException("بارگذاری رسانه در روبیکا ناموفق بود (HTTP ${response.code}): " + raw.take(300))
            val uploadJson = try { JSONObject(raw) } catch (e: Exception) {
                throw IllegalStateException("پاسخ بارگذاری روبیکا معتبر نیست: " + raw.take(300), e)
            }
            if (!uploadJson.optString("status", "OK").equals("OK", ignoreCase = true)) {
                throw IllegalStateException("خطای بارگذاری روبیکا: " +
                    uploadJson.optString("status_det", uploadJson.optString("message", raw.take(300))))
            }
            uploadJson.optJSONObject("data")?.optString("file_id").orEmpty()
        }
        if (fileId.isBlank()) throw IllegalStateException("شناسه فایل از روبیکا دریافت نشد")
        rubikaCall("sendFile", JSONObject().put("chat_id", chatId)
            .put("file_id", fileId).put("text", caption))
        log("رسانه روبیکا ارسال شد", "chat=$chatId • $type • " + file.name)
    }

    private fun rubikaSendVideo(chatId: String, file: File) {
        val data = rubikaCall("requestSendFile", JSONObject().put("type", "File")).optJSONObject("data")
            ?: throw IllegalStateException("پاسخ بارگذاری روبیکا ناقص است")
        val uploadUrl = data.optString("upload_url")
        if (uploadUrl.isBlank()) throw IllegalStateException("آدرس بارگذاری ویدئو دریافت نشد")
        val uploadBody = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", file.name, file.asRequestBody("video/mp4".toMediaType()))
            .build()
        val uploadRequest = Request.Builder().url(uploadUrl).post(uploadBody).build()
        val fileId = client.newCall(uploadRequest).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException("بارگذاری ویدئو در روبیکا ناموفق بود (HTTP ${response.code}): " + raw.take(300))
            val uploadJson = try { JSONObject(raw) } catch (e: Exception) {
                throw IllegalStateException("پاسخ بارگذاری ویدئو معتبر نیست: " + raw.take(300), e)
            }
            if (!uploadJson.optString("status", "OK").equals("OK", ignoreCase = true)) {
                throw IllegalStateException("خطای بارگذاری ویدئو: " +
                    uploadJson.optString("status_det", uploadJson.optString("message", raw.take(300))))
            }
            uploadJson.optJSONObject("data")?.optString("file_id").orEmpty()
        }
        if (fileId.isBlank()) throw IllegalStateException("شناسه فایل از روبیکا دریافت نشد")
        rubikaCall("sendFile", JSONObject().put("chat_id", chatId).put("file_id", fileId)
            .put("text", "ویدئوی اینستاگرام • حداکثر کیفیت 720p"))
        log("دانلود موفق", "ویدئوی 720p روبیکا chat=" + chatId + ": " + file.name)
    }


    private fun pollRubikaLoop() {
        var firstConnection = true
        var lastScheduleCheck = 0L
        var tooRequestsBackoffMs = 0L
        var consecutiveFailures = 0
        var lastTooRequestsLogAt = 0L
        while (running.get()) {
            try {
                if (firstConnection) {
                    val me = rubikaCall("getMe").optJSONObject("data") ?: JSONObject()
                    val botName = me.optString("username", me.optString("bot_id", "ربات روبیکا"))
                    setStatus("اتصال روبیکا برقرار • " + botName, true)

                    // On startup, advance past messages that arrived while the bot was off.
                    // Drain full pages so an older backlog is not handled after the bot starts.
                    var skippedPages = 0
                    var startupNext = rubikaOffset
                    while (running.get() && skippedPages < 3) {
                        val startupPayload = JSONObject().put("limit", 100)
                        if (startupNext.isNotBlank()) startupPayload.put("offset_id", startupNext)
                        val startupRoot = rubikaCall("getUpdates", startupPayload)
                        val startupData = startupRoot.optJSONObject("data") ?: JSONObject()
                        val startupUpdates = startupData.optJSONArray("updates")
                            ?: startupRoot.optJSONArray("updates") ?: org.json.JSONArray()
                        val nextStartup = startupData.optString(
                            "next_offset_id", startupRoot.optString("next_offset_id", "")
                        )
                        if (nextStartup.isBlank() || nextStartup == startupNext) break
                        startupNext = nextStartup
                        skippedPages++
                        if (startupUpdates.length() < 100) break
                    }
                    if (startupNext.isNotBlank()) {
                        rubikaOffset = startupNext
                        getSharedPreferences("instadl", MODE_PRIVATE).edit()
                            .putString("rubika_offset_$accountId", rubikaOffset).apply()
                    }
                    if (skippedPages > 0) {
                        log("پیام‌های قدیمی نادیده گرفته شدند", "تعداد صفحه‌های بررسی‌شده: $skippedPages")
                    }
                    firstConnection = false
                }
                val payload = JSONObject().put("limit", 50)
                if (rubikaOffset.isNotBlank()) payload.put("offset_id", rubikaOffset)
                val root = rubikaCall("getUpdates", payload)
                consecutiveFailures = 0
                if (!connectedNow) setStatus("اتصال روبیکا برقرار • آماده دریافت پیام", true)
                val data = root.optJSONObject("data") ?: JSONObject()
                val updates = data.optJSONArray("updates") ?: root.optJSONArray("updates") ?: org.json.JSONArray()
                val next = data.optString("next_offset_id", root.optString("next_offset_id", ""))
                val prefs = getSharedPreferences("instadl", MODE_PRIVATE)
                val persisted = LinkedHashSet(prefs.getStringSet("rubika_seen_$accountId", emptySet()) ?: emptySet())
                for (i in 0 until updates.length()) {
                    if (!running.get()) break
                    val update = updates.optJSONObject(i) ?: continue
                    val message = update.optJSONObject("new_message") ?: continue
                    val chatId = message.optString("chat_id", update.optString("chat_id", ""))
                    if (chatId.isBlank()) continue
                    val text = message.optString("text", message.optString("caption", "")).trim()
                    val rawId = message.optString("message_id",
                        update.optString("update_id", update.toString()))
                    val messageId = chatId + ":" + rawId
                    if (messageId in persisted || messageId in processedRubikaMessageIds) continue
                    val incomingFileId = findRubikaFileId(message)
                    val personId = findRubikaUserId(message) ?: findRubikaUserId(update) ?: chatId
                    val senderName = findRubikaDisplayName(message) ?: findRubikaDisplayName(update) ?: ""
                    try {
                        val progressId = if (incomingFileId == null && isInstagramUrl(text)) {
                            runCatching { rubikaSendTextWithId(chatId, "🔗 لینک دریافت شد.\\n⏳ آماده‌سازی دانلود: ۱٪") }
                                .getOrDefault("")
                        } else ""
                        val result = if (incomingFileId != null) {
                            val incoming = downloadRubikaFile(incomingFileId)
                            runCustomFile(incoming.absolutePath, chatId)
                        } else if (text.isNotBlank()) {
                            runCustomHandler(text, chatId, true, progressId, personId, senderName)
                        } else {
                            "TEXT:پیام خالی یا نوع رسانه پشتیبانی‌نشده است."
                        }
                        val sent = dispatchCustomResult(chatId, text, result, true, progressId)
                        if (!sent) throw IllegalStateException("ارسال پاسخ پیام ناموفق بود؛ پیام برای تلاش دوباره نگه داشته شد.")
                        BotWorkspace.recordInteraction(this, accountId, personId, chatId)
                        log("پیام دریافتی", "روبیکا chat=" + chatId + ": " + text.ifBlank { "[فایل دریافتی]" })
                        if (result.startsWith("POST_FILE:") || result.startsWith("POST_TEXT:")) {
                            runCustomHandler("__VYRO_PUBLISH_OK__", chatId, true)
                        }
                        // Mark a message as processed only after its handler and reply complete.
                        persisted.add(messageId)
                        while (persisted.size > 500) persisted.remove(persisted.first())
                        prefs.edit().putStringSet("rubika_seen_$accountId", LinkedHashSet(persisted)).apply()
                        processedRubikaMessageIds.add(messageId)
                        if (processedRubikaMessageIds.size > 500) {
                            val oldest = processedRubikaMessageIds.firstOrNull()
                            if (oldest != null) processedRubikaMessageIds.remove(oldest)
                        }
                    } catch (handlerError: Exception) {
                        log("خطای پردازش پیام روبیکا", handlerError.message ?: handlerError.javaClass.simpleName)
                        throw IllegalStateException("پردازش پیام روبیکا کامل نشد: " +
                            (handlerError.message ?: handlerError.javaClass.simpleName), handlerError)
                    }
                }
                // Advance the polling cursor only after every supported message in this batch
                // has been handled. Failed messages remain eligible for retry.
                if (next.isNotBlank() && next != rubikaOffset) {
                    rubikaOffset = next
                    prefs.edit().putString("rubika_offset_$accountId", rubikaOffset).apply()
                }
                // Immediately poll again after handling; pause briefly only when idle.
                tooRequestsBackoffMs = 0L
                if (updates.length() == 0) Thread.sleep(1500)

                // Scheduler runs less often; incoming messages always get priority.
                val now = SystemClock.elapsedRealtime()
                if (now - lastScheduleCheck >= 30_000L) {
                    lastScheduleCheck = now
                    val scheduled = runCustomHandler("__VYRO_SCHEDULE_TICK__", "", true)
                    if (scheduled.isNotBlank() && scheduled != "SILENT:") {
                        val targetChannel = getCustomTargetChannel(true)
                        val sent = if (targetChannel.isBlank()) {
                            log("خطای زمان‌بندی", "کد ربات مقصد انتشار را مشخص نکرده است.")
                            false
                        } else dispatchCustomResult(targetChannel, "__VYRO_SCHEDULE_TICK__", scheduled, true)
                        runCustomHandler(if (sent) "__VYRO_PUBLISH_OK__" else "__VYRO_PUBLISH_FAIL__", targetChannel, true)
                    }
                }
            } catch (e: Exception) {
                val detail = e.message ?: e.javaClass.simpleName
                val normalizedError = detail.uppercase().replace("_", "").replace(" ", "")
                val isRateLimited = normalizedError.contains("TOOREQUESTS") ||
                    normalizedError.contains("TOOMANYREQUESTS") ||
                    normalizedError.contains("RATELIMIT") || detail.contains("429")
                val isInvalidToken = detail.contains("401") || detail.contains("403") ||
                    normalizedError.contains("UNAUTHORIZED") ||
                    normalizedError.contains("INVALIDTOKEN") ||
                    detail.contains("توکن نامعتبر")
                if (isInvalidToken) {
                    val message = "توکن روبیکا معتبر نیست یا دسترسی آن رد شده است؛ توکن را بررسی کن."
                    log("توکن روبیکا نامعتبر است", detail.take(250))
                    setStatus(message, false)
                    getSharedPreferences("instadl", MODE_PRIVATE).edit()
                        .putBoolean(activeKey, false).putBoolean(runningKey, false)
                        .putString(detailKey, message).apply()
                    running.set(false)
                    stopSelf()
                    return
                } else if (isRateLimited) {
                    // Exponential backoff: 15s, 30s, 60s, then at most 120s.
                    tooRequestsBackoffMs = if (tooRequestsBackoffMs == 0L) 15_000L
                        else (tooRequestsBackoffMs * 2).coerceAtMost(120_000L)
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastTooRequestsLogAt >= 60_000L) {
                        log("محدودیت درخواست روبیکا", "روبیکا درخواست‌های زیاد را محدود کرده است؛ تلاش بعدی پس از ${tooRequestsBackoffMs / 1000} ثانیه.")
                        lastTooRequestsLogAt = now
                    }
                    setStatus("محدودیت درخواست روبیکا؛ مکث ${tooRequestsBackoffMs / 1000} ثانیه‌ای", connectedNow)
                    try { Thread.sleep(tooRequestsBackoffMs) } catch (_: InterruptedException) { }
                } else if (detail.contains("پردازش پیام روبیکا کامل نشد")) {
                    // A script/handler failure is not a network disconnection.
                    consecutiveFailures = 0
                    log("خطای پردازش روبیکا", detail)
                    setStatus("اتصال روبیکا برقرار است؛ پردازش یک پیام نیاز به تلاش دوباره دارد.", true)
                    try { Thread.sleep(1000) } catch (_: InterruptedException) { }
                } else {
                    consecutiveFailures++
                    log("خطای اتصال/روبیکا", detail)
                    val recentlyHealthy = SystemClock.elapsedRealtime() - lastRubikaApiSuccessAt < 25_000L
                    val keepOnline = recentlyHealthy && consecutiveFailures < 3
                    if (keepOnline) {
                        setStatus("ربات متصل است؛ دریافت پیام دوباره تلاش می‌شود. " + detail.take(55), true)
                        try { Thread.sleep(1500) } catch (_: InterruptedException) { }
                    } else {
                        setStatus("اتصال روبیکا برقرار نشد؛ تلاش مجدد. " + detail.take(80), false)
                        try { Thread.sleep(3000) } catch (_: InterruptedException) { }
                    }
                }
            }
        }
    }

    private fun customMessage(key: String, fallback: String): String {
        return try {
            val prefs = getSharedPreferences("instadl", MODE_PRIVATE)
            val scripts = try {
                JSONObject(prefs.getString("account_custom_codes", "{}") ?: "{}")
            } catch (_: Exception) {
                JSONObject()
            }
            val source = scripts.optString(accountId, "")
            Python.getInstance().getModule("downloader")
                .callAttr("get_custom_message", source, key, fallback).toString()
        } catch (e: Exception) {
            log("خطای پیام پیش‌فرض", e.message ?: e.javaClass.simpleName)
            fallback
        }
    }


    private fun sendTextWithId(chatId: Long, text: String): Long {
        val json = JSONObject().put("chat_id", chatId).put("text", text)
        val req = Request.Builder().url("https://api.telegram.org/bot$token/sendMessage")
            .post(json.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        client.newCall(req).execute().use { response ->
            val body = response.body?.string().orEmpty()
            val data = JSONObject(body)
            if (!response.isSuccessful || !data.optBoolean("ok")) {
                throw IllegalStateException(data.optString("description", "ارسال پیام وضعیت ناموفق بود"))
            }
            log("وضعیت دانلود", "chat=$chatId: $text")
            return data.getJSONObject("result").getLong("message_id")
        }
    }

    private fun editTelegramMessage(chatId: Long, messageId: Long, text: String) {
        try {
            val json = JSONObject().put("chat_id", chatId).put("message_id", messageId).put("text", text.take(3900))
            val req = Request.Builder().url("https://api.telegram.org/bot$token/editMessageText")
                .post(json.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
            client.newCall(req).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful || !JSONObject(body).optBoolean("ok")) {
                    log("خطای بروزرسانی وضعیت", JSONObject(body).optString("description", "ویرایش پیام ناموفق بود"))
                }
            }
        } catch (e: Exception) {
            log("خطای بروزرسانی وضعیت", e.message ?: e.javaClass.simpleName)
        }
    }

    private fun sendText(chatId: Long, text: String, html: Boolean = false) {
        val json = JSONObject().put("chat_id", chatId).put("text", text)
        if (html) json.put("parse_mode", "HTML")
        val req = Request.Builder().url("https://api.telegram.org/bot$token/sendMessage")
            .post(json.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        client.newCall(req).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful || !JSONObject(body).optBoolean("ok")) {
                val errorText = JSONObject(body).optString("description", "ارسال پیام به تلگرام ناموفق بود.")
                log("خطای ارسال", errorText)
                throw IllegalStateException(errorText)
            }
            log("پاسخ ارسال‌شده", "chat=$chatId: ${text.take(180)}")
        }
    }

    private fun notification(message: String): Notification =
        NotificationCompat.Builder(this, channelId).setContentTitle("VYRO • ربات ${serviceSlot + 1}")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setOngoing(true).build()

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(channelId, "وضعیت ربات", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        // Cancel any outstanding long-poll request before Android recreates this service.
        running.set(false)
        client.dispatcher.cancelAll()
        botApiClient.dispatcher.cancelAll()
        connectedNow = false
        getSharedPreferences("instadl", MODE_PRIVATE).edit()
            .putBoolean(activeKey, false).putBoolean(runningKey, false)
            .putString(detailKey, "سرویس متوقف است.").apply()
        publishServiceState("stopped")
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
