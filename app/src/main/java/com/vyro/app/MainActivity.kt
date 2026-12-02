package com.vyro.app

import android.Manifest
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import android.net.Uri
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.net.HttpURLConnection
import java.net.URL
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.ReturnCode

class MainActivity : AppCompatActivity() {
    private val prefs by lazy { getSharedPreferences("instadl", MODE_PRIVATE) }
    private lateinit var status: TextView
    private lateinit var statusProgress: ProgressBar
    private lateinit var currentAccount: TextView
    private lateinit var toggleBotButton: TextView
    private lateinit var root: LinearLayout
    private var selectedId: String = ""
    private var pendingScriptAccountId: String = ""
    private var dependencyScanVersion: Int = 0
    private var dependencyScanRunnable: Runnable? = null
    private lateinit var scriptPicker: ActivityResultLauncher<Array<String>>
    private lateinit var backupExportPicker: ActivityResultLauncher<String>
    private lateinit var backupImportPicker: ActivityResultLauncher<Array<String>>

    data class BotAccount(val id: String, val name: String, val token: String, val platform: String = "telegram")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        backupExportPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) {
                try {
                    val backup = JSONObject()
                    val all = JSONObject()
                    val p = getSharedPreferences("instadl", MODE_PRIVATE).all
                    p.forEach { (key, value) ->
                        when (value) {
                            is String -> all.put(key, value)
                            is Boolean -> all.put(key, value)
                            is Int -> all.put(key, value)
                            is Long -> all.put(key, value)
                            is Float -> all.put(key, value.toDouble())
                        }
                    }
                    backup.put("format", "VYRO_BACKUP_V1").put("created_at", System.currentTimeMillis()).put("preferences", all)
                    contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(backup.toString(2)) }
                    Toast.makeText(this, "✅ نسخه پشتیبان ذخیره شد.", Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "خطا در ذخیره پشتیبان: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
        backupImportPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                try {
                    val backup = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val root = JSONObject(backup)
                    require(root.optString("format") == "VYRO_BACKUP_V1") { "فایل پشتیبان VYRO معتبر نیست." }
                    val data = root.getJSONObject("preferences")
                    // Import legacy credentials only into the encrypted Android Keystore vault.
                    val restoredAccounts = mutableListOf<BotAccount>()
                    val accountJson = data.optString("bot_accounts", "")
                    if (accountJson.isNotBlank()) {
                        val array = JSONArray(accountJson)
                        for (i in 0 until array.length()) {
                            val item = array.getJSONObject(i)
                            val id = item.optString("id")
                            val token = item.optString("token")
                            val platform = item.optString("platform", "telegram")
                            require(id.isNotBlank() && token.isNotBlank() && platform in listOf("telegram", "rubika")) {
                                "اطلاعات یکی از ربات‌های پشتیبان ناقص است."
                            }
                            restoredAccounts.add(BotAccount(id, item.optString("name", "ربات من"), token, platform))
                        }
                    } else {
                        val legacyToken = data.optString("token", "")
                        if (legacyToken.isNotBlank()) {
                            restoredAccounts.add(BotAccount(UUID.randomUUID().toString(), "ربات من", legacyToken, "telegram"))
                        }
                    }
                    // Stop any running bot before replacing account credentials/state.
                    stopService(Intent(this, BotService::class.java))
                    stopService(Intent(this, BotServiceSecondary::class.java))
                    val editor = getSharedPreferences("instadl", MODE_PRIVATE).edit()
                    val keys = data.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        // Never copy legacy plaintext tokens into SharedPreferences.
                        if (key in setOf("bot_accounts", "token", "slot_token_0", "slot_token_1")) continue
                        when (val value = data.get(key)) {
                            is String -> editor.putString(key, value)
                            is Boolean -> editor.putBoolean(key, value)
                            is Int -> editor.putInt(key, value)
                            is Long -> editor.putLong(key, value)
                            is Double -> editor.putFloat(key, value.toFloat())
                        }
                    }
                    // Never restore a stale "running" state or old active token from a backup.
                    editor.putBoolean("service_active", false)
                        .putBoolean("service_running", false)
                        .putBoolean("service_active_0", false).putBoolean("service_running_0", false)
                        .putBoolean("service_active_1", false).putBoolean("service_running_1", false)
                        .remove("active_token").remove("active_account_id").remove("active_platform")
                        .remove("service_account_name")
                        .putString("bot_status_detail", "پشتیبان بازیابی شد؛ برای اجرای ربات آن را دوباره روشن کن.")
                    editor.apply()
                    if (restoredAccounts.isNotEmpty()) saveAccounts(restoredAccounts)
                    selectedId = prefs.getString("selected_account", "").orEmpty()
                    refreshAccount()
                    Toast.makeText(this, "✅ پشتیبان بازیابی شد. برای اعمال وضعیت ربات، برنامه را یک‌بار بازبینی کن.", Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "❌ بازیابی ناموفق: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
        scriptPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                try {
                    val code = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    if (code.length > 128_000) {
                        Toast.makeText(this, "حجم فایل بیشتر از ۱۲۸ کیلوبایت است.", Toast.LENGTH_LONG).show()
                    } else {
                        if (pendingScriptAccountId.isBlank()) {
                            Toast.makeText(this, "ابتدا یک حساب را انتخاب کن.", Toast.LENGTH_LONG).show()
                        } else {
                            saveAccountCode(pendingScriptAccountId, code)
                            Toast.makeText(this, "کد برای همین حساب ذخیره شد؛ کتابخانه‌ها در تنظیمات قابل مشاهده‌اند.", Toast.LENGTH_LONG).show()
                        }
                    }
                } catch (_: Exception) {
                    Toast.makeText(this, "خواندن فایل ممکن نشد.", Toast.LENGTH_LONG).show()
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 10)
        }
        selectedId = prefs.getString("selected_account", "").orEmpty()
        buildHome()
    }

    private fun accounts(): MutableList<BotAccount> {
        val secure = BotVault.load(this)
        if (secure.isNotEmpty()) {
            return secure.map { BotAccount(it.id, it.name, it.token, it.platform) }.toMutableList()
        }

        // One-time migration from the earlier VYRO/legacy preferences into Android Keystore encryption.
        val result = mutableListOf<BotAccount>()
        val raw = prefs.getString("bot_accounts", "[]") ?: "[]"
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val token = o.optString("token")
                if (token.isNotBlank()) result.add(BotAccount(
                    o.optString("id"), o.optString("name"), token, o.optString("platform", "telegram")
                ))
            }
        } catch (_: Exception) { }
        if (result.isEmpty()) {
            val oldToken = prefs.getString("token", "").orEmpty()
            if (oldToken.isNotBlank()) result.add(BotAccount(UUID.randomUUID().toString(), "ربات من", oldToken, "telegram"))
        }
        if (result.isNotEmpty()) {
            saveAccounts(result)
            selectedId = result.first().id
            prefs.edit().putString("selected_account", selectedId).remove("bot_accounts").remove("token").apply()
        }
        return result
    }

    private fun saveAccounts(items: List<BotAccount>) {
        BotVault.save(this, items.map { item ->
            SavedBot(
                id = item.id, platform = item.platform, name = item.name, username = "",
                token = item.token, templateId = "", enabled = prefs.getBoolean("service_active_${item.id}", false)
            )
        })
        // Never keep a second plaintext copy of bot credentials in SharedPreferences.
        prefs.edit().remove("bot_accounts").remove("token")
            .remove("slot_token_0").remove("slot_token_1").apply()
    }

    private fun selected(): BotAccount? = accounts().firstOrNull { it.id == selectedId }
        ?: accounts().firstOrNull()?.also { selectedId = it.id; prefs.edit().putString("selected_account", it.id).apply() }

    private fun accountCodeMap(): JSONObject {
        return try { JSONObject(prefs.getString("account_custom_codes", "{}") ?: "{}") }
        catch (_: Exception) { JSONObject() }
    }

    private fun accountCode(id: String): String {
        val map = accountCodeMap()
        if (map.has(id)) return map.optString(id, "")
        val legacy = prefs.getString("custom_bot_code", "").orEmpty()
        val accountPlatform = accounts().firstOrNull { it.id == id }?.platform ?: "telegram"
        val editorDraft = getSharedPreferences("vyro_editor", MODE_PRIVATE)
            .getString("code_$accountPlatform", "").orEmpty()
        val migrated = legacy.ifBlank { editorDraft }
        if (migrated.isNotBlank()) {
            map.put(id, migrated)
            prefs.edit().putString("account_custom_codes", map.toString()).remove("custom_bot_code").apply()
        }
        return migrated
    }

    private fun saveAccountCode(id: String, code: String) {
        val map = accountCodeMap()
        map.put(id, code)
        prefs.edit().putString("account_custom_codes", map.toString()).apply()
    }

    private fun autoDetectDependencies(accountId: String, source: String, label: String) {
        if (source.isBlank()) return
        Thread {
            val report = try {
                if (!Python.isStarted()) Python.start(AndroidPlatform(this))
                val safeId = accountId.replace(Regex("[^A-Za-z0-9_-]"), "_")
                val installDir = java.io.File(filesDir, "bot_accounts/" + safeId + "/python_packages")
                if (!installDir.exists()) installDir.mkdirs()
                synchronized(PythonExecutionLock) {
                    Python.getInstance().getModule("downloader")
                        .callAttr("detect_and_install_dependencies", source, installDir.absolutePath).toString()
                }
            } catch (e: Exception) {
                JSONObject().put("ok", false).put("error", e.message ?: e.javaClass.simpleName).toString()
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                try {
                    val result = JSONObject(report)
                    val installed = result.optJSONArray("installed") ?: JSONArray()
                    val failed = result.optJSONArray("failed") ?: JSONArray()
                    val detected = result.optJSONArray("detected") ?: JSONArray()
                    val details = StringBuilder()
                    if (detected.length() == 0) {
                        details.append("هیچ کتابخانه خارجی در کد پیدا نشد.")
                    } else {
                        details.append("وابستگی‌های شناسایی‌شده: ").append(detected.length())
                        if (installed.length() > 0) details.append("\nنصب‌شده: ").append(installed.length())
                        if (failed.length() > 0) {
                            details.append("\nنیازمند بررسی: ")
                            for (i in 0 until failed.length()) {
                                val item = failed.optJSONObject(i) ?: continue
                                if (i > 0) details.append("، ")
                                details.append(item.optString("package", item.optString("module")))
                            }
                        }
                    }
                    Toast.makeText(this, "$label • " + details.toString().take(500), Toast.LENGTH_LONG).show()
                } catch (_: Exception) {
                    Toast.makeText(this, "بررسی وابستگی‌ها انجام نشد: " + report.take(250), Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun platformLabel(platform: String): String = if (platform == "rubika") "روبیکا" else "تلگرام"

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int = 22, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun gradient(colors: IntArray, radius: Int = 22, stroke: Int? = null): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors).apply {
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun buildHome() {
        val bg = Color.rgb(9, 13, 27)
        val panel = Color.rgb(19, 26, 46)
        val stroke = Color.rgb(39, 51, 79)
        val muted = Color.rgb(148, 162, 190)
        val accent = Color.rgb(113, 102, 255)
        val cyan = Color.rgb(52, 205, 207)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
            clipToPadding = false
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
        }

        // Brand bar
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, dp(24))
        }
        val logo = TextView(this).apply {
            text = "V"
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
            background = gradient(intArrayOf(Color.rgb(164, 74, 255), Color.rgb(40, 190, 224)), 16)
            layoutParams = LinearLayout.LayoutParams(dp(50), dp(50))
        }
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        brand.addView(TextView(this).apply {
            text = "VYRO"
            textSize = 23f
            letterSpacing = .13f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        brand.addView(TextView(this).apply {
            text = "BOT & MEDIA MANAGER"
            textSize = 9f
            letterSpacing = .16f
            setTextColor(muted)
        })
        val menu = TextView(this).apply {
            text = "⋯"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = rounded(panel, 15, stroke)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener { showMenu(this) }
        }
        top.addView(logo); top.addView(brand); top.addView(menu)
        root.addView(top)

        root.addView(TextView(this).apply {
            text = "مرکز کنترل"
            textSize = 12f
            letterSpacing = .04f
            setTextColor(cyan)
        })
        root.addView(TextView(this).apply {
            text = "مدیریت ساده‌تر،\nکنترل کامل‌تر."
            textSize = 27f
            setLineSpacing(dp(2).toFloat(), 1f)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, dp(7), 0, dp(7))
        })
        root.addView(TextView(this).apply {
            text = "ربات‌ها، فایل‌ها و ابزارها؛ همه در یک فضای مرتب."
            textSize = 12f
            setTextColor(muted)
            setPadding(0, 0, 0, dp(20))
        })

        fun sectionTitle(value: String, extra: String = "") {
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(22), 0, dp(10))
            }
            line.addView(TextView(this).apply {
                text = value
                textSize = 15f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            if (extra.isNotBlank()) line.addView(TextView(this).apply {
                text = extra
                textSize = 10f
                setTextColor(cyan)
            })
            root.addView(line)
        }

        // Live status card
        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(panel, 22, stroke)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val statusHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        statusHead.addView(TextView(this).apply {
            text = "وضعیت ربات‌ها"
            textSize = 13f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        statusHead.addView(TextView(this).apply {
            text = "LIVE"
            textSize = 9f
            letterSpacing = .12f
            setTextColor(Color.rgb(93, 231, 190))
            background = rounded(Color.rgb(23, 62, 57), 9)
            setPadding(dp(9), dp(5), dp(9), dp(5))
        })
        statusCard.addView(statusHead)
        status = TextView(this).apply {
            text = "هر دو ربات متوقف هستند"
            textSize = 14f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(Color.rgb(223, 231, 246))
            setPadding(0, dp(15), 0, dp(10))
        }
        statusCard.addView(status)
        statusProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = View.GONE
            indeterminateTintList = android.content.res.ColorStateList.valueOf(cyan)
            progressTintList = android.content.res.ColorStateList.valueOf(cyan)
            layoutParams = LinearLayout.LayoutParams(-1, dp(3))
        }
        statusCard.addView(statusProgress)
        val slotRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14), 0, 0)
        }
        fun slotPill(label: String, number: String): LinearLayout {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(Color.rgb(27, 37, 62), 13)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            item.addView(TextView(this).apply {
                text = number; textSize = 18f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(Color.WHITE)
            })
            item.addView(TextView(this).apply {
                text = label; textSize = 10f
                setTextColor(muted); setPadding(0, dp(2), 0, 0)
            })
            return item
        }
        slotRow.addView(slotPill("جایگاه اول", "01"))
        slotRow.addView(Space(this).apply { layoutParams = LinearLayout.LayoutParams(dp(9), 1) })
        slotRow.addView(slotPill("جایگاه دوم", "02"))
        statusCard.addView(slotRow)
        root.addView(statusCard)

        sectionTitle("حساب انتخاب‌شده", "مدیریت حساب‌ها  ←")
        val accountCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(panel, 19, stroke)
            setPadding(dp(14), dp(13), dp(14), dp(13))
            isClickable = true
            isFocusable = true
            setOnClickListener { showAccounts() }
        }
        accountCard.addView(TextView(this).apply {
            text = "◎"
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(cyan)
            background = rounded(Color.rgb(22, 55, 66), 14)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        })
        currentAccount = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(dp(12), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        accountCard.addView(currentAccount)
        accountCard.addView(TextView(this).apply {
            text = "›"; textSize = 28f
            gravity = Gravity.CENTER
            setTextColor(muted)
            layoutParams = LinearLayout.LayoutParams(dp(24), dp(44))
        })
        root.addView(accountCard)

        sectionTitle("کنترل سریع", "دو ربات هم‌زمان")
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(panel, 21, stroke)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        toggleBotButton = TextView(this).apply {
            text = "▶   اجرای ربات انتخاب‌شده"
            textSize = 14f
            gravity = Gravity.CENTER
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = gradient(intArrayOf(Color.rgb(128, 83, 242), Color.rgb(67, 102, 222)), 14)
            setPadding(dp(12), dp(16), dp(12), dp(16))
            isClickable = true
            isFocusable = true
            setOnClickListener { toggleBot() }
        }
        controls.addView(toggleBotButton)
        fun controlRow(left: String, right: String, leftColor: Int, rightColor: Int,
                       leftAction: () -> Unit, rightAction: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(9), 0, 0)
            }
            fun tile(label: String, color: Int, action: () -> Unit): TextView =
                TextView(this).apply {
                    text = label
                    textSize = 11f
                    gravity = Gravity.CENTER
                    setTextColor(Color.rgb(232, 237, 250))
                    background = rounded(color, 12, stroke)
                    setPadding(dp(6), dp(14), dp(6), dp(14))
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { action() }
                }
            row.addView(tile(left, leftColor, leftAction))
            row.addView(Space(this).apply { layoutParams = LinearLayout.LayoutParams(dp(8), 1) })
            row.addView(tile(right, rightColor, rightAction))
            controls.addView(row)
        }
        controlRow("▶ اجرای هر دو", "■ توقف هر دو",
            Color.rgb(22, 70, 65), Color.rgb(76, 39, 57),
            { startTwoBots() }, { stopBothBots() })
        controlRow("↻ ری‌استارت انتخابی", "↻ ری‌استارت هر دو",
            Color.rgb(39, 48, 79), Color.rgb(48, 40, 79),
            { restartSelectedBot() }, { restartBothBots() })
        root.addView(controls)

        sectionTitle("ابزارهای VYRO")
        val tools = listOf(
            Triple("حساب‌ها", "افزودن و مدیریت ربات‌ها", "◎"),
            Triple("گزارش‌ها", "پیام‌ها، پاسخ‌ها و خطاها", "≋"),
            Triple("فایل‌ها", "مشاهده و مدیریت دانلودها", "▣"),
            Triple("پشتیبان", "ذخیره یا بازیابی اطلاعات", "◫")
        )
        tools.forEachIndexed { index, item ->
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(panel, 15, stroke)
                setPadding(dp(13), dp(12), dp(13), dp(12))
                val lp = LinearLayout.LayoutParams(-1, -2)
                lp.bottomMargin = dp(8)
                layoutParams = lp
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    when (index) {
                        0 -> manageAccounts()
                        1 -> showLogs()
                        2 -> showAllFilesLibrary()
                        3 -> showBackupOptions()
                    }
                }
            }
            tile.addView(TextView(this).apply {
                text = item.third
                textSize = 22f
                gravity = Gravity.CENTER
                setTextColor(cyan)
                background = rounded(Color.rgb(23, 49, 65), 12)
                layoutParams = LinearLayout.LayoutParams(dp(43), dp(43))
            })
            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            labels.addView(TextView(this).apply {
                text = item.first
                textSize = 13f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(Color.WHITE)
            })
            labels.addView(TextView(this).apply {
                text = item.second
                textSize = 10f
                setTextColor(muted)
                setPadding(0, dp(3), 0, 0)
            })
            tile.addView(labels)
            tile.addView(TextView(this).apply {
                text = "›"; textSize = 23f
                setTextColor(muted)
            })
            root.addView(tile)
        }

        root.addView(TextView(this).apply {
            text = "VYRO  •  ساخته‌شده برای مدیریت ساده‌تر"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(103, 119, 150))
            setPadding(0, dp(20), 0, dp(4))
        })

        refreshAccount()
        scroll.addView(root)
        setContentView(scroll)
        window.statusBarColor = bg
        window.navigationBarColor = bg
    }

    override fun onResume() {
        super.onResume()
        if (::status.isInitialized) refreshStatus()
    }

    private fun serviceClassName(slot: Int): String =
        if (slot == 0) BotService::class.java.name else BotServiceSecondary::class.java.name

    private fun isBotServiceRunning(slot: Int): Boolean {
        return try {
            val manager = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
            manager.getRunningServices(Int.MAX_VALUE).any { it.service.className == serviceClassName(slot) }
        } catch (_: Exception) { prefs.getBoolean("service_active_$slot", false) }
    }

    private fun slotAccountId(slot: Int): String = prefs.getString("slot_account_id_$slot", "").orEmpty()

    private fun slotForAccount(item: BotAccount): Int {
        val saved = prefs.getInt("bot_slot_${item.id}", -1)
        return if (saved in 0..1 && slotAccountId(saved) == item.id) saved else -1
    }

    private fun serviceIntent(slot: Int): Intent =
        if (slot == 0) Intent(this, BotService::class.java) else Intent(this, BotServiceSecondary::class.java)

    private fun startAccount(item: BotAccount, slot: Int) {
        prefs.edit().putInt("bot_slot_${item.id}", slot)
            .putString("slot_account_id_$slot", item.id)
            .putString("slot_platform_$slot", item.platform).putString("service_account_name_$slot", item.name)
            .putBoolean("service_active_$slot", true).putBoolean("service_running_$slot", false)
            .putString("bot_status_detail_$slot", "در حال بررسی اتصال…").apply()
        ContextCompat.startForegroundService(this, serviceIntent(slot)
            .putExtra("token", item.token).putExtra("account_name", item.name)
            .putExtra("account_id", item.id).putExtra("platform", item.platform))
    }

    private fun stopSlot(slot: Int) {
        stopService(serviceIntent(slot))
        prefs.edit().putBoolean("service_active_$slot", false).putBoolean("service_running_$slot", false)
            .putString("bot_status_detail_$slot", "سرویس متوقف است.").apply()
    }

    private fun availableSlot(): Int {
        for (slot in 0..1) {
            if (!isBotServiceRunning(slot) || !prefs.getBoolean("service_active_$slot", false)) return slot
        }
        return -1
    }

    private fun activeAccounts(): List<Pair<Int, BotAccount>> {
        val list = accounts()
        return (0..1).mapNotNull { slot ->
            if (!isBotServiceRunning(slot) || !prefs.getBoolean("service_active_$slot", false)) null
            else list.firstOrNull { it.id == slotAccountId(slot) }?.let { slot to it }
        }
    }

    private fun refreshStatus() {
        val states = (0..1).map { slot ->
            val alive = isBotServiceRunning(slot)
            if (!alive && prefs.getBoolean("service_active_$slot", false)) {
                prefs.edit().putBoolean("service_active_$slot", false).putBoolean("service_running_$slot", false)
                    .putString("bot_status_detail_$slot", "سرویس متوقف است.").apply()
            }
            val active = alive && prefs.getBoolean("service_active_$slot", false)
            val name = prefs.getString("service_account_name_$slot", "").orEmpty()
            val detail = prefs.getString("bot_status_detail_$slot", "").orEmpty()
            Triple(active, name, detail.ifBlank { "در حال اتصال…" })
        }
        val item = selected()
        val selectedSlot = if (item == null) -1 else slotForAccount(item)
        val selectedActive = selectedSlot in 0..1 && states[selectedSlot].first
        if (::toggleBotButton.isInitialized) {
            toggleBotButton.text = if (selectedActive) "■  خاموش کردن ربات" else "▶  روشن کردن ربات"
            toggleBotButton.background = if (selectedActive)
                gradient(intArrayOf(Color.rgb(176, 68, 87), Color.rgb(112, 48, 80)), 15)
            else gradient(intArrayOf(Color.rgb(93, 83, 220), Color.rgb(43, 63, 115)), 15)
        }
        statusProgress.visibility = if (states.any { it.first && it.third.contains("متصل") }) android.view.View.VISIBLE else android.view.View.GONE
        val lines = states.mapIndexedNotNull { slot, state ->
            if (!state.first) null else "ربات ${slot + 1}: ${state.second}\n${state.third}"
        }
        status.text = if (lines.isEmpty()) "●  هر دو ربات متوقف هستند" else lines.joinToString("\n\n", prefix = "●  ")
        status.setTextColor(Color.WHITE)
    }

    private fun refreshAccount() {
        val active = selected()
        currentAccount.text = if (active == null) "هنوز حسابی اضافه نشده" else "${active.name}\n${platformLabel(active.platform)}"
        if (::status.isInitialized) refreshStatus()
    }


    private fun darkOptionAdapter(options: Array<String>): android.widget.ArrayAdapter<String> {
        return object : android.widget.ArrayAdapter<String>(this, android.android.R.layout.simple_list_item_1, options) {
            override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup): android.view.View {
                val row = (convertView as? TextView) ?: TextView(this@MainActivity)
                row.text = getItem(position).orEmpty()
                row.textSize = 16f
                row.setTextColor(Color.WHITE)
                row.gravity = Gravity.CENTER_VERTICAL or Gravity.RIGHT
                row.setPadding(dp(22), dp(15), dp(22), dp(15))
                row.setBackgroundColor(Color.rgb(23, 34, 59))
                return row
            }
        }
    }

    private fun showMenu(anchor: android.view.View) {
        val popup = android.widget.PopupMenu(this, anchor)
        popup.menu.add(0, 1, 0, "تغییر حساب")
        popup.menu.add(0, 2, 1, "افزودن حساب / ربات")
        popup.menu.add(0, 3, 2, "تنظیمات ربات")
        popup.menu.add(0, 4, 3, "مدیریت حساب‌ها")
        popup.menu.add(0, 5, 4, "گزارش‌ها")
        popup.menu.add(0, 6, 5, "داشبورد آمار")
        popup.menu.add(0, 7, 6, "پشتیبان‌گیری و بازیابی")
        popup.menu.add(0, 8, 7, "📁 فایل‌های دانلودشده")
        popup.menu.add(0, 9, 8, "🗂 کتابخانه همه فایل‌ها")
        popup.menu.add(0, 10, 9, "🔔 مرکز اعلان‌ها")
        popup.menu.add(0, 11, 10, "📦 کتابخانه‌های نصب‌شده Python")
        popup.menu.add(0, 12, 11, "🛠 ابزارهای FFmpeg و FFprobe")
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> showAccounts()
                2 -> addAccount()
                3 -> showSettings()
                4 -> manageAccounts()
                5 -> showLogs()
                6 -> showDashboard()
                7 -> showBackupOptions()
                8 -> showDownloadedFiles()
                9 -> showAllFilesLibrary()
                10 -> showNotifications()
                11 -> showInstalledPythonLibraries()
                12 -> showSystemMediaTools()
            }
            true
        }
        popup.show()
    }


    private fun showSystemMediaTools() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
            setBackgroundColor(Color.rgb(20, 29, 51))
        }
        val status = TextView(this).apply {
            text = "FFmpeg و FFprobe همراه خود برنامه نصب می‌شوند؛ دانلود جداگانه لازم نیست."
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(12))
        }
        val details = TextView(this).apply {
            text = "وضعیت: هنوز بررسی نشده"
            textSize = 12f
            setTextColor(Color.LTGRAY)
        }
        panel.addView(status)
        panel.addView(details)

        val dialog = AlertDialog.Builder(this)
            .setTitle("ابزارهای سیستمی")
            .setView(panel)
            .setNegativeButton("بستن", null)
            .setPositiveButton("بررسی نصب", null)
            .create()

        dialog.setOnShowListener {
            styleDarkDialog(dialog)
            val checkButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            checkButton.setOnClickListener {
                checkButton.isEnabled = false
                checkButton.text = "در حال بررسی…"
                details.text = "در حال آزمایش FFmpeg و FFprobe…"
                Thread {
                    val result = try {
                        val abi = android.os.Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
                        if (abi != "arm64-v8a" && abi != "x86_64") {
                            throw IllegalStateException("این نسخه ابزارها برای معماری $abi آماده نشده است.")
                        }
                        val ffmpeg = FFmpegKit.execute("-version")
                        val ffprobe = FFprobeKit.execute("-version")
                        val ffmpegOk = ReturnCode.isSuccess(ffmpeg.returnCode)
                        val ffprobeOk = ReturnCode.isSuccess(ffprobe.returnCode)
                        if (!ffmpegOk || !ffprobeOk) {
                            throw IllegalStateException(
                                "FFmpeg: " + if (ffmpegOk) "OK" else "خطا" +
                                " • FFprobe: " + if (ffprobeOk) "OK" else "خطا"
                            )
                        }
                        val ffmpegVersion = ffmpeg.output.orEmpty().lineSequence().firstOrNull().orEmpty()
                        val ffprobeVersion = ffprobe.output.orEmpty().lineSequence().firstOrNull().orEmpty()
                        "✅ هر دو ابزار آماده‌اند.\n\n$ffmpegVersion\n$ffprobeVersion"
                    } catch (e: Throwable) {
                        "❌ بررسی ابزارها ناموفق بود:\n" + (e.message ?: e.javaClass.simpleName)
                    }
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        details.text = result
                        checkButton.isEnabled = true
                        checkButton.text = "بررسی دوباره"
                    }
                }.start()
            }
        }
        dialog.show()
        styleDarkDialog(dialog)
    }

    private fun downloadedFilesForSelectedAccount(): List<File> {
        val safeId = selectedId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        if (safeId.isBlank()) return emptyList()
        val accountDir = File(filesDir, "bot_accounts/$safeId")
        if (!accountDir.exists() || !accountDir.isDirectory) return emptyList()
        return accountDir.walkTopDown()
            .filter { file ->
                file.isFile && file.length() > 0L &&
                    !file.path.contains(File.separator + "python_packages" + File.separator) &&
                    file.extension.lowercase() !in setOf("sqlite", "sqlite3", "db", "tmp", "pyc", "part")
            }
            .sortedByDescending { it.lastModified() }
            .toList()
    }

    private fun formatFileSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        if (bytes < 1024L * 1024L) return String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
        if (bytes < 1024L * 1024L * 1024L) return String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        return String.format(java.util.Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    }

    private fun showDownloadedFiles() {
        val account = selected()
        if (account == null) {
            AlertDialog.Builder(this).setTitle("فایل‌های دانلودشده")
                .setMessage("ابتدا یک حساب ربات اضافه یا انتخاب کن.")
                .setPositiveButton("باشه", null).show().also { styleDarkDialog(it) }
            return
        }
        val files = downloadedFilesForSelectedAccount()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(8))
            setBackgroundColor(Color.rgb(17, 25, 45))
        }
        panel.addView(TextView(this).apply {
            text = "حساب: " + account.name + "  •  " + files.size + " فایل"
            textSize = 13f
            setTextColor(Color.rgb(174, 193, 230))
            setPadding(dp(4), dp(4), dp(4), dp(12))
        })
        if (files.isEmpty()) {
            panel.addView(TextView(this).apply {
                text = "هنوز فایلی برای این حساب ذخیره نشده است.\n\nفایل‌های دانلودی بعد از ارسال هم در این قسمت باقی می‌مانند."
                textSize = 14f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(dp(18), dp(34), dp(18), dp(34))
            })
        } else {
            files.forEach { file ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = rounded(Color.rgb(27, 39, 69), 14, Color.rgb(48, 61, 96))
                    setPadding(dp(13), dp(11), dp(13), dp(11))
                    isClickable = true
                    isFocusable = true
                    val lp = LinearLayout.LayoutParams(-1, -2)
                    lp.bottomMargin = dp(8)
                    layoutParams = lp
                    setOnClickListener { showDownloadedFileActions(file) }
                }
                row.addView(TextView(this).apply {
                    text = file.name
                    textSize = 14f
                    setTextColor(Color.WHITE)
                    setTypeface(null, android.graphics.Typeface.BOLD)
                })
                row.addView(TextView(this).apply {
                    val date = java.text.SimpleDateFormat("yyyy/MM/dd  HH:mm", java.util.Locale.getDefault())
                        .format(java.util.Date(file.lastModified()))
                    text = formatFileSize(file.length()) + "  •  " + date
                    textSize = 11f
                    setTextColor(Color.rgb(174, 193, 230))
                    setPadding(0, dp(5), 0, 0)
                })
                panel.addView(row)
            }
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(17, 25, 45))
            addView(panel)
            layoutParams = android.view.ViewGroup.LayoutParams(-1, dp(460))
        }
        AlertDialog.Builder(this).setTitle("📁 فایل‌های دانلودشده")
            .setView(scroll)
            .setNeutralButton("بروزرسانی") { _, _ -> showDownloadedFiles() }
            .setPositiveButton("بستن", null)
            .show().also { styleDarkDialog(it) }
    }

    private fun showDownloadedFileActions(file: File) {
        if (!file.exists()) {
            Toast.makeText(this, "این فایل دیگر وجود ندارد.", Toast.LENGTH_SHORT).show()
            showDownloadedFiles()
            return
        }
        val options = arrayOf("بازکردن فایل", "اشتراک‌گذاری", "حذف فایل")
        AlertDialog.Builder(this).setTitle(file.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> openDownloadedFile(file)
                    1 -> shareDownloadedFile(file)
                    2 -> AlertDialog.Builder(this).setTitle("حذف فایل")
                        .setMessage("این فایل از حافظه برنامه حذف شود؟")
                        .setNegativeButton("انصراف", null)
                        .setPositiveButton("حذف") { _, _ ->
                            val deleted = runCatching { file.delete() }.getOrDefault(false)
                            Toast.makeText(this, if (deleted) "فایل حذف شد." else "حذف فایل ناموفق بود.", Toast.LENGTH_SHORT).show()
                            showDownloadedFiles()
                        }.show().also { styleDarkDialog(it) }
                }
            }
            .setNegativeButton("بستن", null)
            .show().also { styleDarkDialog(it) }
    }

    private fun contentUri(file: File): Uri =
        FileProvider.getUriForFile(this, packageName + ".fileprovider", file)

    private fun openDownloadedFile(file: File) {
        try {
            val mime = android.webkit.MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
            val intent = Intent(Intent.ACTION_VIEW).setDataAndType(contentUri(file), mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "برنامه‌ای برای بازکردن این نوع فایل پیدا نشد.", Toast.LENGTH_LONG).show()
        }
    }

    private fun shareDownloadedFile(file: File) {
        try {
            val mime = android.webkit.MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, contentUri(file))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "اشتراک‌گذاری فایل"))
        } catch (e: Exception) {
            Toast.makeText(this, "اشتراک‌گذاری فایل انجام نشد.", Toast.LENGTH_LONG).show()
        }
    }

    private fun showDashboard() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
            setBackgroundColor(Color.rgb(17, 25, 45))
        }
        fun render() {
            panel.removeAllViews()
            val list = accounts()
            val received = list.sumOf { LogStore.stats(this, it.id).optInt("received") }
            val replies = list.sumOf { LogStore.stats(this, it.id).optInt("replies") }
            val downloads = list.sumOf { LogStore.stats(this, it.id).optInt("downloads") }
            val errors = list.sumOf { LogStore.stats(this, it.id).optInt("errors") }
            val activeCount = (0..1).count { isBotServiceRunning(it) && prefs.getBoolean("service_active_$it", false) }
            fun stat(label: String, value: Int, color: Int) {
                panel.addView(TextView(this).apply {
                    text = "$label     $value"; textSize = 17f; setTextColor(color)
                    setPadding(dp(8), dp(12), dp(8), dp(12))
                    background = rounded(Color.rgb(27, 39, 69), 12)
                    val lp = LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(8); layoutParams = lp
                })
            }
            panel.addView(TextView(this).apply {
                text = "نمای کلی عملکرد VYRO"; textSize = 18f; setTextColor(Color.WHITE)
                setTypeface(null, android.graphics.Typeface.BOLD); setPadding(dp(4), dp(8), dp(4), dp(14))
            })
            stat("👥 حساب‌های ثبت‌شده", list.size, Color.WHITE)
            stat("📨 پیام‌های دریافتی", received, Color.rgb(120, 190, 255))
            stat("↗ پاسخ‌های ارسال‌شده", replies, Color.rgb(130, 220, 190))
            stat("⬇ دانلودهای موفق", downloads, Color.rgb(190, 170, 255))
            stat("⚠ خطاهای ثبت‌شده", errors, Color.rgb(255, 150, 160))
            panel.addView(TextView(this).apply {
                val activeNames = (0..1).mapNotNull { slot ->
                    if (isBotServiceRunning(slot) && prefs.getBoolean("service_active_$slot", false))
                        prefs.getString("service_account_name_$slot", "").orEmpty().ifBlank { "ربات ${slot + 1}" }
                    else null
                }
                text = if (activeNames.isEmpty()) "وضعیت فعلی: هیچ رباتی فعال نیست"
                    else "ربات‌های فعال: " + activeNames.joinToString("، ")
                textSize = 13f; setTextColor(Color.WHITE); setPadding(dp(5), dp(8), dp(5), dp(4))
            })
        }
        render()
        val scroll = ScrollView(this).apply { addView(panel) }
        val dialog = AlertDialog.Builder(this).setTitle("📊 داشبورد زنده")
            .setView(scroll).setPositiveButton("بستن", null).create()
        val handler = Handler(Looper.getMainLooper())
        val refresh = object : Runnable {
            override fun run() {
                if (dialog.isShowing) { render(); handler.postDelayed(this, 2000) }
            }
        }
        dialog.setOnShowListener { styleDarkDialog(dialog); handler.postDelayed(refresh, 2000) }
        dialog.setOnDismissListener { handler.removeCallbacks(refresh) }
        dialog.show()
    }

    private fun allDownloadedFiles(): List<Pair<BotAccount, File>> {
        return accounts().flatMap { account ->
            val safeId = account.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val dir = File(filesDir, "bot_accounts/$safeId")
            if (!dir.isDirectory) emptyList() else dir.walkTopDown().filter { file ->
                file.isFile && file.length() > 0L &&
                    !file.path.contains(File.separator + "python_packages" + File.separator) &&
                    file.extension.lowercase() !in setOf("sqlite", "sqlite3", "db", "tmp", "pyc", "part")
            }.map { account to it }.toList()
        }.sortedByDescending { it.second.lastModified() }
    }

    private fun showAllFilesLibrary() {
        val files = allDownloadedFiles()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(8))
            setBackgroundColor(Color.rgb(17, 25, 45))
        }
        panel.addView(TextView(this).apply {
            text = "فایل‌های تمام حساب‌ها • ${files.size} فایل"
            textSize = 13f; setTextColor(Color.rgb(174, 193, 230))
            setPadding(dp(4), dp(4), dp(4), dp(12))
        })
        if (files.isEmpty()) {
            panel.addView(TextView(this).apply {
                text = "هنوز فایلی توسط ربات‌ها ذخیره نشده است."
                textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                setPadding(dp(18), dp(34), dp(18), dp(34))
            })
        } else files.forEach { (account, file) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(Color.rgb(27, 39, 69), 14, Color.rgb(48, 61, 96))
                setPadding(dp(13), dp(11), dp(13), dp(11))
                isClickable = true; isFocusable = true
                val lp = LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(8); layoutParams = lp
                setOnClickListener { showDownloadedFileActions(file) }
            }
            row.addView(TextView(this).apply {
                text = file.name; textSize = 14f; setTextColor(Color.WHITE)
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            row.addView(TextView(this).apply {
                text = "${account.name} • ${platformLabel(account.platform)} • ${formatFileSize(file.length())}"
                textSize = 11f; setTextColor(Color.rgb(174, 193, 230)); setPadding(0, dp(5), 0, 0)
            })
            panel.addView(row)
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(17, 25, 45)); addView(panel)
            layoutParams = android.view.ViewGroup.LayoutParams(-1, dp(460))
        }
        AlertDialog.Builder(this).setTitle("🗂 کتابخانه فایل‌ها").setView(scroll)
            .setNeutralButton("بروزرسانی") { _, _ -> showAllFilesLibrary() }
            .setPositiveButton("بستن", null).show().also { styleDarkDialog(it) }
    }


    private fun showInstalledPythonLibraries() {
        val account = selected()
        if (account == null) {
            Toast.makeText(this, "ابتدا یک حساب انتخاب کن.", Toast.LENGTH_SHORT).show()
            return
        }
        val safeId = account.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val installDir = File(filesDir, "bot_accounts/$safeId/python_packages")
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(10))
            setBackgroundColor(Color.rgb(17, 25, 45))
        }
        val summary = TextView(this).apply {
            text = "در حال خواندن فهرست کتابخانه‌ها…"
            textSize = 13f; setTextColor(Color.rgb(174, 193, 230))
            setPadding(dp(4), dp(4), dp(4), dp(12))
        }
        panel.addView(summary)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(list)
        fun load() {
            summary.text = "در حال بررسی محیط Python…"
            list.removeAllViews()
            Thread {
                val result = try {
                    if (!Python.isStarted()) Python.start(AndroidPlatform(this))
                    synchronized(PythonExecutionLock) {
                        Python.getInstance().getModule("downloader")
                            .callAttr("list_installed_packages", installDir.absolutePath).toString()
                    }
                } catch (e: Exception) {
                    "ERROR:" + (e.message ?: e.javaClass.simpleName)
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    list.removeAllViews()
                    if (result.startsWith("ERROR:")) {
                        summary.text = "خواندن فهرست ناموفق بود: " + result.removePrefix("ERROR:")
                        return@runOnUiThread
                    }
                    try {
                        val packages = JSONArray(result)
                        summary.text = "حساب: ${account.name} • ${packages.length()} کتابخانه"
                        if (packages.length() == 0) {
                            list.addView(TextView(this).apply {
                                text = "کتابخانه‌ای پیدا نشد."
                                textSize = 14f; setTextColor(Color.WHITE)
                                setPadding(dp(12), dp(22), dp(12), dp(22))
                            })
                        }
                        for (i in 0 until packages.length()) {
                            val item = packages.getJSONObject(i)
                            val row = LinearLayout(this).apply {
                                orientation = LinearLayout.VERTICAL
                                background = rounded(Color.rgb(27, 39, 69), 13, Color.rgb(48, 61, 96))
                                setPadding(dp(12), dp(10), dp(12), dp(10))
                                val lp = LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(7); layoutParams = lp
                            }
                            row.addView(TextView(this).apply {
                                text = item.optString("name", "نامشخص")
                                textSize = 14f; setTextColor(Color.WHITE)
                                setTypeface(null, android.graphics.Typeface.BOLD)
                            })
                            row.addView(TextView(this).apply {
                                text = "نسخه ${item.optString("version", "نامشخص")} • ${item.optString("scope", "محیط Python")}"
                                textSize = 11f; setTextColor(Color.rgb(174, 193, 230))
                                setPadding(0, dp(4), 0, 0)
                            })
                            list.addView(row)
                        }
                    } catch (e: Exception) {
                        summary.text = "پاسخ فهرست کتابخانه‌ها قابل خواندن نیست."
                    }
                }
            }.start()
        }
        load()
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(17, 25, 45))
            addView(panel)
            layoutParams = android.view.ViewGroup.LayoutParams(-1, dp(480))
        }
        AlertDialog.Builder(this).setTitle("📦 کتابخانه‌های Python")
            .setView(scroll)
            .setNeutralButton("بروزرسانی") { _, _ -> showInstalledPythonLibraries() }
            .setPositiveButton("بستن", null).show().also { styleDarkDialog(it) }
    }

    private fun showNotifications() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(8))
            setBackgroundColor(Color.rgb(17, 25, 45))
        }
        fun render() {
            panel.removeAllViews()
            val events = accounts().flatMap { account ->
                val entries = LogStore.read(this, account.id)
                (0 until entries.length()).mapNotNull { i ->
                    val item = entries.optJSONObject(i) ?: return@mapNotNull null
                    val type = item.optString("type")
                    if (type.startsWith("خطای") || type.contains("ناموفق") ||
                        type.contains("قطع") || type.contains("اتصال")) {
                        Triple(account, item.optString("time"), "$type: ${item.optString("message")}")
                    } else null
                }
            }.takeLast(100).reversed()
            panel.addView(TextView(this).apply {
                text = "اعلان‌های خطا و وضعیت • ${events.size} مورد"
                textSize = 13f; setTextColor(Color.rgb(174, 193, 230))
                setPadding(dp(4), dp(4), dp(4), dp(12))
            })
            if (events.isEmpty()) panel.addView(TextView(this).apply {
                text = "فعلاً اعلان خطا یا قطعی ثبت نشده است."
                textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                setPadding(dp(18), dp(34), dp(18), dp(34))
            })
            events.forEach { (account, time, message) ->
                panel.addView(TextView(this).apply {
                    text = "${account.name} • $time\n$message"
                    textSize = 13f; setTextColor(Color.WHITE)
                    setPadding(dp(12), dp(11), dp(12), dp(11))
                    background = rounded(Color.rgb(45, 35, 54), 12)
                    val lp = LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(8); layoutParams = lp
                })
            }
        }
        render()
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(17, 25, 45)); addView(panel)
            layoutParams = android.view.ViewGroup.LayoutParams(-1, dp(460))
        }
        val dialog = AlertDialog.Builder(this).setTitle("🔔 مرکز اعلان‌ها").setView(scroll)
            .setPositiveButton("بستن", null).create()
        val handler = Handler(Looper.getMainLooper())
        val refresh = object : Runnable {
            override fun run() {
                if (dialog.isShowing) { render(); handler.postDelayed(this, 2500) }
            }
        }
        dialog.setOnShowListener { styleDarkDialog(dialog); handler.postDelayed(refresh, 2500) }
        dialog.setOnDismissListener { handler.removeCallbacks(refresh) }
        dialog.show()
    }

    private fun showBackupOptions() {
        AlertDialog.Builder(this).setTitle("پشتیبان‌گیری و بازیابی")
            .setMessage("از حساب‌ها، توکن‌ها، کدهای اختصاصی و گزارش‌ها نسخه پشتیبان می‌گیرد. فایل پشتیبان محرمانه است؛ آن را در اختیار دیگران قرار نده.")
            .setPositiveButton("ساخت نسخه پشتیبان") { _, _ ->
                backupExportPicker.launch("VYRO-backup.json")
            }
            .setNeutralButton("بازیابی از فایل") { _, _ ->
                backupImportPicker.launch(arrayOf("application/json", "text/json", "*/*"))
            }
            .setNegativeButton("انصراف", null).show().also { styleDarkDialog(it) }
    }

    private fun showLogs() {
        val list = accounts()
        if (list.isEmpty()) {
            AlertDialog.Builder(this).setTitle("گزارش‌ها")
                .setMessage("ابتدا یک حساب اضافه کن تا گزارش‌های آن نمایش داده شود.")
                .setPositiveButton("باشه", null).show()
            return
        }
        val selectedIndex = list.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
        AlertDialog.Builder(this).setTitle("انتخاب حساب برای مشاهده گزارش")
            .setSingleChoiceItems(list.map { "${it.name} • ${platformLabel(it.platform)}" }.toTypedArray(), selectedIndex) { dialog, which ->
                dialog.dismiss()
                showAccountLogs(list[which])
            }
            .setNegativeButton("بستن", null)
            .show()
    }

    private fun showAccountLogs(account: BotAccount) {
        val content = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            typeface = android.graphics.Typeface.MONOSPACE
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(17, 25, 45))
            addView(content)
            layoutParams = android.view.ViewGroup.LayoutParams(-1, dp(420))
        }
        fun render() {
            val entries = LogStore.read(this, account.id)
            val stats = LogStore.stats(this, account.id)
            val lines = mutableListOf<String>()
            for (i in entries.length() - 1 downTo 0) {
                val item = entries.optJSONObject(i) ?: continue
                lines.add("[${item.optString("time")}] ${item.optString("type")}: ${item.optString("message")}")
            }
            val summary = "پیام‌ها: ${stats.optInt("received")}  •  پاسخ‌ها: ${stats.optInt("replies")}  •  دانلود موفق: ${stats.optInt("downloads")}  •  خطاها: ${stats.optInt("errors")}\n\n"
            content.text = summary + if (lines.isEmpty()) "برای این حساب هنوز گزارشی ثبت نشده است." else lines.joinToString("\n\n")
        }
        render()
        val dialog = AlertDialog.Builder(this).setTitle("گزارش زنده • ${account.name}")
            .setView(scroll)
            .setNeutralButton("پاک‌کردن گزارش‌ها") { _, _ ->
                LogStore.clear(this, account.id)
                render()
            }
            .setPositiveButton("بستن", null).create()
        val handler = Handler(Looper.getMainLooper())
        val refresh = object : Runnable {
            override fun run() {
                if (dialog.isShowing) {
                    render()
                    handler.postDelayed(this, 2000)
                }
            }
        }
        dialog.setOnShowListener { styleDarkDialog(dialog); handler.postDelayed(refresh, 2000) }
        dialog.setOnDismissListener { handler.removeCallbacks(refresh) }
        dialog.show()
    }

    private fun showAccounts() {
        val list = accounts()
        if (list.isEmpty()) { addAccount(); return }
        AlertDialog.Builder(this).setTitle("تغییر حساب")
            .setSingleChoiceItems(list.map { "${it.name}  •  ${platformLabel(it.platform)}" }.toTypedArray(), list.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)) { dialog, which ->
                selectedId = list[which].id
                prefs.edit().putString("selected_account", selectedId).apply()
                refreshAccount()
                dialog.dismiss()
            }.setNegativeButton("بستن", null)
            .setPositiveButton("افزودن ربات") { _, _ -> addAccount() }.show()
    }

    private fun addAccount() {
        val options = arrayOf("✈  تلگرام", "◉  روبیکا")
        AlertDialog.Builder(this)
            .setTitle("نوع حساب جدید\nپیام‌رسان را انتخاب کن")
            .setAdapter(darkOptionAdapter(options)) { _, which ->
                if (which == 0) addTelegramAccount() else addRubikaAccount()
            }
            .setNegativeButton("انصراف", null)
            .show().apply {
                listView.setBackgroundColor(Color.rgb(23, 34, 59))
                window?.setBackgroundDrawable(rounded(Color.rgb(23, 34, 59), 18))
            }
    }

    private fun styleDarkDialog(dialog: AlertDialog) {
        dialog.window?.setBackgroundDrawable(rounded(Color.rgb(20, 29, 51), 20, Color.rgb(65, 82, 132)))
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.WHITE)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.WHITE)
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(Color.WHITE)
        val titleId = resources.getIdentifier("alertTitle", "id", "android")
        dialog.findViewById<TextView>(titleId)?.setTextColor(Color.WHITE)
        val messageId = resources.getIdentifier("message", "id", "android")
        dialog.findViewById<TextView>(messageId)?.setTextColor(Color.WHITE)
    }

    private fun addRubikaAccount() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
            setBackgroundColor(Color.rgb(20, 29, 51))
        }
        val name = EditText(this).apply {
            hint = "نام دلخواه حساب (اختیاری)"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(113, 151, 220))
        }
        val token = EditText(this).apply {
            hint = "توکن ربات روبیکا"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(113, 151, 220))
        }
        panel.addView(name)
        panel.addView(token)
        panel.addView(TextView(this).apply {
            text = "🔎 توکن بررسی می‌شود؛ نام کاربری و شناسه ربات از API روبیکا دریافت خواهد شد."
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(0, dp(10), 0, 0)
        })
        val dialog = AlertDialog.Builder(this).setTitle("افزودن ربات روبیکا")
            .setView(panel).setNegativeButton("انصراف", null)
            .setPositiveButton("بررسی و افزودن", null).create()
        dialog.setOnShowListener {
            styleDarkDialog(dialog)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val enteredToken = token.text.toString().trim()
                if (enteredToken.isBlank() || enteredToken.any { it.isWhitespace() }) {
                    Toast.makeText(this, "توکن روبیکا را کامل و بدون فاصله وارد کن.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                positive.isEnabled = false
                positive.text = "در حال بررسی…"
                Thread {
                    var botId = ""
                    var username = ""
                    var botName = ""
                    var error = ""
                    try {
                        // Rubika Bot API expects the token as a literal path segment.
                        // Do not form-encode it (URLEncoder turns spaces into '+' and escapes path chars).
                        val connection = (URL("https://botapi.rubika.ir/v3/" +
                            enteredToken + "/getMe")
                            .openConnection() as HttpURLConnection).apply {
                            requestMethod = "POST"
                            doOutput = true
                            connectTimeout = 15000
                            readTimeout = 15000
                            setRequestProperty("Content-Type", "application/json; charset=utf-8")
                        }
                        try {
                            connection.outputStream.use { it.write("{}".toByteArray(Charsets.UTF_8)) }
                            val code = connection.responseCode
                            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                            val json = JSONObject(stream.bufferedReader().use { it.readText() })
                            val data = json.optJSONObject("data")
                                ?: json.optJSONObject("result")
                                ?: JSONObject()
                            val status = json.optString("status").uppercase()
                            val botObject = data.optJSONObject("bot") ?: data
                            if (code !in 200..299 || (status.isNotBlank() && status != "OK")) {
                                error = json.optString("status_det").ifBlank {
                                    json.optString("message").ifBlank {
                                        "پاسخ روبیکا: HTTP $code، وضعیت: ${status.ifBlank { "نامشخص" }}"
                                    }
                                }
                            } else {
                                botId = botObject.optString("bot_id").ifBlank {
                                    botObject.optString("id")
                                }
                                username = botObject.optString("username")
                                botName = botObject.optString("bot_title").ifBlank {
                                    botObject.optString("first_name").ifBlank {
                                        botObject.optString("name")
                                    }
                                }
                                if (status != "OK" || (botId.isBlank() && username.isBlank() && botName.isBlank())) {
                                    error = "پاسخ API روبیکا قابل شناسایی نبود (HTTP $code، status=$status). پاسخ دریافتی: " +
                                        json.toString().take(350)
                                }
                            }
                        } finally { connection.disconnect() }
                    } catch (e: Exception) {
                        error = "بررسی ربات روبیکا ناموفق بود: " + (e.message ?: "خطای شبکه")
                    }
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (error.isNotBlank()) {
                            AlertDialog.Builder(this).setTitle("❌ ربات تأیید نشد")
                                .setMessage(error + "\n\nتوکن را بررسی کن و دوباره تلاش کن.")
                                .setPositiveButton("باشه", null).show().also { styleDarkDialog(it) }
                            positive.isEnabled = true
                            positive.text = "تلاش دوباره"
                        } else {
                            val accountName = name.text.toString().trim()
                                .ifBlank { botName.ifBlank { username.ifBlank { "ربات روبیکا" } } }
                            val list = accounts()
                            val item = BotAccount(UUID.randomUUID().toString(), accountName, enteredToken, "rubika")
                            list.add(item)
                            saveAccounts(list)
                            selectedId = item.id
                            prefs.edit().putString("selected_account", selectedId).apply()
                            refreshAccount()
                            dialog.dismiss()
                            val identity = buildString {
                                if (botName.isNotBlank()) append("نام: $botName\n")
                                if (username.isNotBlank()) append("نام کاربری: @$username\n")
                                if (botId.isNotBlank()) append("شناسه ربات: $botId\n")
                            }
                            AlertDialog.Builder(this).setTitle("✅ ربات روبیکا شناسایی شد")
                                .setMessage(identity + "\nتوکن معتبر است و حساب ذخیره شد.")
                                .setPositiveButton("عالی", null).show().also { styleDarkDialog(it) }.also { styleDarkDialog(it) }
                        }
                    }
                }.start()
            }
        }
        dialog.show()
        styleDarkDialog(dialog)
    }

    private fun addTelegramAccount() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(22, 8, 22, 0) }
        val name = EditText(this).apply { hint = "نام دلخواه ربات (اختیاری)"; setSingleLine(true); setTextColor(Color.WHITE); setHintTextColor(Color.WHITE) }
        val token = EditText(this).apply { hint = "توکن ربات تلگرام"; setSingleLine(true); setTextColor(Color.WHITE); setHintTextColor(Color.WHITE) }
        panel.addView(name); panel.addView(token)
        val dialog = AlertDialog.Builder(this).setTitle("افزودن حساب ربات").setView(panel)
            .setNegativeButton("انصراف", null).setPositiveButton("بررسی توکن", null).create()
        dialog.setOnShowListener {
            styleDarkDialog(dialog)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val enteredToken = token.text.toString().trim()
                if (!enteredToken.matches(Regex("\\d+:[A-Za-z0-9_-]{20,}"))) {
                    Toast.makeText(this, "قالب توکن صحیح نیست.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).text = "در حال بررسی…"
                Thread {
                    var botId = ""; var username = ""; var firstName = ""; var error = ""
                    try {
                        val connection = (URL("https://api.telegram.org/bot" + enteredToken + "/getMe").openConnection() as HttpURLConnection).apply {
                            requestMethod = "GET"; connectTimeout = 12000; readTimeout = 12000
                        }
                        try {
                            val responseCode = connection.responseCode
                            val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
                            val json = JSONObject(stream.bufferedReader().use { it.readText() })
                            if (responseCode !in 200..299 || !json.optBoolean("ok")) {
                                error = json.optString("description", "توکن پذیرفته نشد.")
                            } else {
                                val result = json.getJSONObject("result")
                                botId = result.optLong("id").toString()
                                username = result.optString("username")
                                firstName = result.optString("first_name")
                            }
                        } finally { connection.disconnect() }
                    } catch (e: Exception) {
                        error = "اتصال به تلگرام ناموفق بود: " + (e.message ?: "خطای شبکه")
                    }
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (error.isNotBlank()) {
                            AlertDialog.Builder(this).setTitle("بررسی ناموفق")
                                .setMessage(error + "\n\nاگر خطای شبکه است، اینترنت یا VPN را بررسی کن.")
                                .setPositiveButton("متوجه شدم", null).show().also { styleDarkDialog(it) }
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).text = "تلاش دوباره"
                        } else {
                            val accountName = name.text.toString().trim().ifBlank { firstName.ifBlank { username } }
                            val list = accounts()
                            val item = BotAccount(UUID.randomUUID().toString(), accountName, enteredToken, "telegram")
                            list.add(item); saveAccounts(list)
                            selectedId = item.id
                            prefs.edit().putString("selected_account", selectedId).apply()
                            refreshAccount(); dialog.dismiss()
                            AlertDialog.Builder(this).setTitle("ربات شناسایی شد")
                                .setMessage("نام: " + firstName + "\nنام کاربری: @" + username + "\nآیدی عددی: " + botId + "\n\nتوکن معتبر است و حساب ذخیره شد.")
                                .setPositiveButton("عالی", null).show()
                        }
                    }
                }.start()
            }
        }
        dialog.show()
    }

    private fun manageAccounts() {
        val list = accounts()
        if (list.isEmpty()) { addAccount(); return }
        val names = list.map { "${it.name}  •  ${platformLabel(it.platform)}" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("مدیریت حساب‌ها")
            .setItems(names) { _, index -> showAccountActions(list[index]) }
            .setNegativeButton("بستن", null)
            .setPositiveButton("افزودن حساب") { _, _ -> addAccount() }
            .show().also { styleDarkDialog(it) }
    }

    private fun showAccountActions(item: BotAccount) {
        val input = EditText(this).apply {
            setText(item.name)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.WHITE)
            setSingleLine(true)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(113, 151, 220))
        }
        AlertDialog.Builder(this).setTitle("مدیریت «${item.name}»")
            .setMessage("نام حساب را تغییر بده یا حساب را همراه با فایل‌ها و تنظیمات اختصاصی حذف کن.")
            .setView(input)
            .setNeutralButton("ذخیره نام") { _, _ ->
                val newName = input.text.toString().trim().ifBlank { item.name }
                val updated = accounts().map { if (it.id == item.id) it.copy(name = newName) else it }
                saveAccounts(updated)
                refreshAccount()
                Toast.makeText(this, "نام حساب ذخیره شد.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("بستن", null)
            .setPositiveButton("حذف حساب") { _, _ -> confirmDeleteAccount(item) }
            .show().also { styleDarkDialog(it) }
    }

    private fun confirmDeleteAccount(item: BotAccount) {
        AlertDialog.Builder(this)
            .setTitle("حذف کامل حساب؟")
            .setMessage("حساب «${item.name}» به‌همراه کد اختصاصی، کتابخانه‌های Python، فایل‌های دانلودشده و گزارش‌های آن حذف می‌شود. این کار قابل بازگشت نیست.")
            .setNegativeButton("انصراف", null)
            .setPositiveButton("حذف کامل") { _, _ -> deleteAccount(item) }
            .show().also { dialog ->
                styleDarkDialog(dialog)
                dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.rgb(255, 125, 145))
            }
    }

    private fun deleteAccount(item: BotAccount) {
        val runningSlot = slotForAccount(item)
        if (runningSlot in 0..1) stopSlot(runningSlot)
        prefs.edit().remove("bot_slot_${item.id}").apply()

        val updated = accounts().filterNot { it.id == item.id }
        saveAccounts(updated)

        val codes = accountCodeMap()
        codes.remove(item.id)
        val safeId = item.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val accountDir = java.io.File(filesDir, "bot_accounts/$safeId")
        runCatching { accountDir.deleteRecursively() }

        LogStore.clear(this, item.id)
        val statPrefix = "stats_${item.id}"
        val editor = prefs.edit().putString("account_custom_codes", codes.toString())
        listOf("_received", "_replies", "_downloads", "_errors").forEach { editor.remove(statPrefix + it) }
        editor.remove("bot_logs_${item.id}")
        // Remove all per-account polling/deduplication state as well as visible logs and stats.
        editor.remove("rubika_offset_${item.id}")
        editor.remove("rubika_seen_${item.id}")
        editor.remove("telegram_offset_${item.id}")
        if (runningSlot in 0..1) {
            editor.remove("slot_account_id_$runningSlot").remove("slot_token_$runningSlot")
                .remove("slot_platform_$runningSlot").remove("service_account_name_$runningSlot")
                .putBoolean("service_active_$runningSlot", false)
                .putBoolean("service_running_$runningSlot", false)
        }

        if (selectedId == item.id) {
            selectedId = updated.firstOrNull()?.id.orEmpty()
            editor.putString("selected_account", selectedId)
        }
        if (runningSlot in 0..1) {
            editor.putString("bot_status_detail_$runningSlot", "حساب حذف شد؛ سرویس متوقف است.")
        }
        editor.apply()
        refreshAccount()
        Toast.makeText(this, "حساب و اطلاعات اختصاصی آن حذف شد.", Toast.LENGTH_LONG).show()
    }

    private fun showSettings() {
        val account = selected()
        if (account == null) {
            Toast.makeText(this, "ابتدا یک حساب اضافه و انتخاب کن.", Toast.LENGTH_LONG).show()
            return
        }
        pendingScriptAccountId = account.id
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(22, 8, 22, 0) }
        panel.addView(TextView(this).apply {
            text = "کد اختصاصی • " + account.name + " (" + platformLabel(account.platform) + ")"
            setTextColor(Color.WHITE)
            setPadding(0, dp(14), 0, dp(5))
        })
        val code = EditText(this).apply {
            hint = "def handle_message(text):\n    if text.strip().startswith('/start'):\n        return 'TEXT:سلام! لینک را بفرست'\n    return ''"
            minLines = 9; gravity = Gravity.TOP
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 12f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(accountCode(account.id))
        }
        panel.addView(code)
        val dependencyTitle = TextView(this).apply {
            text = "📚 کتابخانه‌های موردنیاز کد"
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(0, dp(12), 0, dp(4))
        }
        panel.addView(dependencyTitle)
        val dependencyList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = rounded(Color.rgb(25, 34, 57), 12)
        }
        panel.addView(dependencyList)
        code.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                dependencyScanRunnable?.let { Handler(Looper.getMainLooper()).removeCallbacks(it) }
                val latestSource = s?.toString().orEmpty()
                dependencyScanRunnable = Runnable {
                    if (!isFinishing && !isDestroyed) {
                        renderDependencyList(account.id, latestSource, dependencyList)
                    }
                }
                Handler(Looper.getMainLooper()).postDelayed(dependencyScanRunnable!!, 350)
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        renderDependencyList(account.id, code.text.toString(), dependencyList)
        val templateButton = TextView(this).apply {
            text = "🧩  قالب‌های آماده"
            textSize = 14f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); background = rounded(Color.rgb(91, 65, 165), 12)
            setPadding(dp(10), dp(12), dp(10), dp(12))
            val lp = LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(9); layoutParams = lp
            setOnClickListener {
                val templates = arrayOf(
                    "پاسخ‌گوی منویی • تلگرام و روبیکا",
                    "انتشار زمان‌بندی‌شده • تلگرام و روبیکا",
                    "Minecraft Auto Poster • مودهای Java (تلگرام/روبیکا)"
                )
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("انتخاب قالب برای «${account.name}»")
                    .setItems(templates) { _, which ->
                        val assetName = when (which) {
                            0 -> "custom_reply_keyboard.py"
                            1 -> "scheduled_publisher.py"
                            else -> "minecraft_auto_poster.py"
                        }
                        try {
                            val templateCode = assets.open(assetName).bufferedReader().use { it.readText() }
                            code.setText(templateCode)
                            Toast.makeText(this@MainActivity, "قالب در ویرایشگر قرار گرفت؛ تنظیمات نمونه را بررسی و سپس ذخیره کن.", Toast.LENGTH_LONG).show()
                        } catch (e: Exception) {
                            Toast.makeText(this@MainActivity, "بارگذاری قالب ناموفق بود: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }.show().also { styleDarkDialog(it) }
            }
        }
        panel.addView(templateButton)
        val packageButton = TextView(this).apply {
            text = "📦  نصب کتابخانه Python"; textSize = 14f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); background = rounded(Color.rgb(38, 105, 96), 12)
            setPadding(dp(10), dp(12), dp(10), dp(12))
            val lp = LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(9); layoutParams = lp
            setOnClickListener { showPackageInstaller(account.id) }
        }
        panel.addView(packageButton)
        val importFile = TextView(this).apply {
            text = "＋  انتخاب فایل Python از گوشی"; textSize = 14f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); background = rounded(Color.rgb(49, 68, 115), 12)
            setPadding(dp(10), dp(12), dp(10), dp(12))
            val lp = LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(9); layoutParams = lp
            setOnClickListener { pendingScriptAccountId = account.id; scriptPicker.launch(arrayOf("text/x-python", "text/plain", "application/octet-stream")) }
        }
        panel.addView(importFile)
        panel.addView(TextView(this).apply {
            text = "این کد فقط برای حساب «" + account.name + "» ذخیره می‌شود. تابع handle_message(text) باید برای پیام متنی TEXT:متن پاسخ و برای ارسال فایل FILE:مسیر_فایل را برگرداند. کد دانلودر را جداگانه از فایل Python وارد کن. فقط کدهایی را اجرا کن که به منبعشان اعتماد داری."
            textSize = 11f; setTextColor(Color.WHITE); setPadding(0, dp(8), 0, 0)
        })
        val scroll = ScrollView(this).apply { addView(panel) }
        AlertDialog.Builder(this).setTitle("تنظیمات ربات • " + account.name).setView(scroll)
            .setNegativeButton("انصراف", null)
            .setPositiveButton("ذخیره") { _, _ ->
                val source = code.text.toString()
                saveAccountCode(account.id, source)
                Toast.makeText(this, "کد ذخیره شد؛ کتابخانه‌های موردنیاز زیر کادر کد نمایش داده می‌شوند.", Toast.LENGTH_LONG).show()
            }.show()
    }


    private fun renderDependencyList(accountId: String, source: String, container: LinearLayout) {
        val scanId = ++dependencyScanVersion
        container.removeAllViews()
        if (source.isBlank()) {
            container.addView(TextView(this).apply {
                text = "با واردکردن کد، کتابخانه‌های موردنیاز اینجا نمایش داده می‌شوند."
                setTextColor(Color.LTGRAY); textSize = 11f; setPadding(dp(6), dp(8), dp(6), dp(8))
            })
            return
        }
        container.addView(TextView(this).apply {
            text = "در حال بررسی importها…"
            setTextColor(Color.LTGRAY); textSize = 11f; setPadding(dp(6), dp(8), dp(6), dp(8))
        })
        Thread {
            val result = try {
                if (!Python.isStarted()) Python.start(AndroidPlatform(this))
                val safeId = accountId.replace(Regex("[^A-Za-z0-9_-]"), "_")
                val installDir = java.io.File(filesDir, "bot_accounts/" + safeId + "/python_packages")
                synchronized(PythonExecutionLock) {
                    Python.getInstance().getModule("downloader")
                        .callAttr("scan_dependencies", source, installDir.absolutePath).toString()
                }
            } catch (e: Exception) {
                JSONObject().put("ok", false).put("error", e.message ?: e.javaClass.simpleName).toString()
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || scanId != dependencyScanVersion) return@runOnUiThread
                container.removeAllViews()
                try {
                    val parsed = JSONObject(result)
                    if (!parsed.optBoolean("ok", false)) {
                        container.addView(TextView(this).apply {
                            text = parsed.optString("error", "بررسی کد ناموفق بود.")
                            setTextColor(Color.rgb(255, 170, 140)); textSize = 11f
                        })
                        return@runOnUiThread
                    }
                    val packages = parsed.optJSONArray("packages") ?: JSONArray()
                    if (packages.length() == 0) {
                        container.addView(TextView(this).apply {
                            text = "کتابخانه خارجی شناسایی نشد."
                            setTextColor(Color.LTGRAY); textSize = 11f; setPadding(dp(6), dp(8), dp(6), dp(8))
                        })
                    }
                    for (i in 0 until packages.length()) {
                        val item = packages.optJSONObject(i) ?: continue
                        val packageName = item.optString("name")
                        val installed = item.optBoolean("installed", false)
                        val row = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(dp(6), dp(5), dp(4), dp(5))
                        }
                        val name = TextView(this).apply {
                            text = packageName
                            textSize = 12f
                            setTextColor(Color.WHITE)
                            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        }
                        row.addView(name)
                        val action = TextView(this).apply {
                            text = if (installed) "✓ نصب‌شده" else "⬇ دانلود"
                            textSize = 11f
                            gravity = Gravity.CENTER
                            setTextColor(Color.WHITE)
                            background = rounded(if (installed) Color.rgb(35, 105, 75) else Color.rgb(45, 93, 160), 9)
                            setPadding(dp(10), dp(7), dp(10), dp(7))
                            isEnabled = !installed
                            if (!installed) setOnClickListener {
                                isEnabled = false
                                text = "در حال نصب…"
                                Thread {
                                    val safeId = accountId.replace(Regex("[^A-Za-z0-9_-]"), "_")
                                    val installDir = java.io.File(filesDir, "bot_accounts/" + safeId + "/python_packages")
                                    val installResult = try {
                                        if (!Python.isStarted()) Python.start(AndroidPlatform(this@MainActivity))
                                        synchronized(PythonExecutionLock) {
                                            Python.getInstance().getModule("downloader")
                                                .callAttr("install_package", packageName, installDir.absolutePath).toString()
                                        }
                                    } catch (e: Exception) {
                                        "نصب ناموفق بود: " + (e.message ?: e.javaClass.simpleName)
                                    }
                                    runOnUiThread {
                                        if (isFinishing || isDestroyed) return@runOnUiThread
                                        if (installResult.startsWith("نصب شد:")) {
                                            text = "✓ نصب‌شده"
                                            background = rounded(Color.rgb(35, 105, 75), 9)
                                            Toast.makeText(this@MainActivity, "$packageName نصب شد.", Toast.LENGTH_SHORT).show()
                                        } else {
                                            text = "⬇ تلاش دوباره"
                                            isEnabled = true
                                            Toast.makeText(this@MainActivity, installResult.take(220), Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }.start()
                            }
                        }
                        row.addView(action)
                        container.addView(row)
                        if (i < packages.length() - 1) container.addView(View(this).apply {
                            setBackgroundColor(Color.rgb(54, 65, 88))
                            layoutParams = LinearLayout.LayoutParams(-1, dp(1))
                        })
                    }
                } catch (e: Exception) {
                    container.addView(TextView(this).apply {
                        text = "خطا در بررسی کتابخانه‌ها: " + (e.message ?: "")
                        setTextColor(Color.rgb(255, 170, 140)); textSize = 11f
                    })
                }
            }
        }.start()
    }

    private fun showPackageInstaller(accountId: String) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
            setBackgroundColor(Color.rgb(20, 29, 51))
        }
        val packageName = EditText(this).apply {
            hint = "نام کتابخانه، مثال: requests"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(113, 151, 220))
        }
        val info = TextView(this).apply {
            text = "نصب از PyPI با اینترنت انجام می‌شود. فعلاً فقط wheelهای خالص Python پشتیبانی می‌شوند؛ بسته‌های دارای کد native مثل بعضی نسخه‌های numpy پشتیبانی نمی‌شوند."
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(0, dp(10), 0, 0)
        }
        panel.addView(packageName)
        panel.addView(info)
        val dialog = AlertDialog.Builder(this).setTitle("نصب کتابخانه Python")
            .setView(panel).setNegativeButton("بستن", null)
            .setPositiveButton("نصب", null).create()
        dialog.setOnShowListener {
            styleDarkDialog(dialog)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = packageName.text.toString().trim()
                if (!name.matches(Regex("[A-Za-z0-9_.-]{1,80}"))) {
                    Toast.makeText(this, "نام کتابخانه معتبر نیست.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val button = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                button.isEnabled = false
                button.text = "در حال دانلود…"
                Thread {
                    val result = try {
                        if (!Python.isStarted()) Python.start(AndroidPlatform(this))
                        val safeId = accountId.replace(Regex("[^A-Za-z0-9_-]"), "_")
                        val installDir = java.io.File(filesDir, "bot_accounts/" + safeId + "/python_packages")
                        if (!installDir.exists()) installDir.mkdirs()
                        synchronized(PythonExecutionLock) {
                            Python.getInstance().getModule("downloader")
                                .callAttr("install_package", name, installDir.absolutePath).toString()
                        }
                    } catch (e: Exception) {
                        "خطا: " + (e.message ?: e.javaClass.simpleName)
                    }
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        info.text = result
                        button.isEnabled = true
                        button.text = "نصب"
                    }
                }.start()
            }
        }
        dialog.show()
        styleDarkDialog(dialog)
    }

    private fun toggleBot() {
        val item = selected()
        if (item == null) {
            Toast.makeText(this, "ابتدا یک حساب اضافه کن.", Toast.LENGTH_LONG).show()
            return
        }
        var slot = slotForAccount(item)
        if (slot in 0..1 && isBotServiceRunning(slot) && prefs.getBoolean("service_active_$slot", false)) {
            stopSlot(slot)
            refreshStatus()
            return
        }
        if (slot !in 0..1 || (isBotServiceRunning(slot) && slotAccountId(slot) != item.id)) slot = availableSlot()
        if (slot !in 0..1) {
            Toast.makeText(this, "هر دو جایگاه ربات در حال استفاده‌اند؛ ابتدا یکی را متوقف کن.", Toast.LENGTH_LONG).show()
            return
        }
        startAccount(item, slot)
        refreshStatus()
    }

    private fun startSelected() = toggleBot()

    private fun startTwoBots() {
        val list = accounts().take(2)
        if (list.size < 2) {
            Toast.makeText(this, "برای اجرای هم‌زمان، ابتدا حداقل دو حساب اضافه کن.", Toast.LENGTH_LONG).show()
            return
        }
        list.forEach { item ->
            val existing = slotForAccount(item)
            if (existing in 0..1 && isBotServiceRunning(existing) && prefs.getBoolean("service_active_$existing", false)) return@forEach
            val slot = if (existing in 0..1 && (!isBotServiceRunning(existing) || slotAccountId(existing) == item.id)) existing else availableSlot()
            if (slot in 0..1) startAccount(item, slot)
        }
        refreshStatus()
    }

    private fun stopBothBots() {
        (0..1).forEach { slot -> if (isBotServiceRunning(slot) || prefs.getBoolean("service_active_$slot", false)) stopSlot(slot) }
        refreshStatus()
    }

    private fun restartSelectedBot() {
        val item = selected() ?: return
        val slot = slotForAccount(item)
        if (slot !in 0..1 || !isBotServiceRunning(slot)) {
            toggleBot()
            return
        }
        stopSlot(slot)
        Handler(Looper.getMainLooper()).postDelayed({ startAccount(item, slot); refreshStatus() }, 1000)
    }

    private fun restartBothBots() {
        val current = activeAccounts()
        if (current.isEmpty()) {
            Toast.makeText(this, "هیچ ربات فعالی برای ری‌استارت وجود ندارد.", Toast.LENGTH_SHORT).show()
            return
        }
        current.forEach { (slot, _) -> stopSlot(slot) }
        Handler(Looper.getMainLooper()).postDelayed({
            current.forEach { (slot, item) -> startAccount(item, slot) }
            refreshStatus()
        }, 1200)
    }
}
