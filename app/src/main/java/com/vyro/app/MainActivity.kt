package com.vyro.app

import android.Manifest
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import android.widget.Toast

private val Purple = Color(0xFF7867F7)
private val Teal = Color(0xFF35C9C2)
private val DarkBg = Color(0xFF0B1020)
private val DarkCard = Color(0xFF151D32)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 10)
        }
        setContent { VyroApp() }
    }
}

/**
 * Loads encrypted accounts and performs a one-time migration from VYRO 1.x
 * plaintext preferences. Credentials are removed from preferences only after
 * the encrypted vault write succeeds.
 */
private fun loadBotsWithMigration(context: Context): List<SavedBot> {
    val prefs = context.getSharedPreferences("instadl", Context.MODE_PRIVATE)
    val secure = runCatching { BotVault.load(context) }.getOrDefault(emptyList())
    if (secure.isNotEmpty()) {
        migrateLegacyBotCode(context, secure)
        return secure
    }

    val migrated = mutableListOf<SavedBot>()
    val rawAccounts = prefs.getString("bot_accounts", "[]").orEmpty()
    runCatching {
        val array = org.json.JSONArray(rawAccounts)
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val token = item.optString("token").trim()
            val platform = item.optString("platform", "telegram")
            if (token.isBlank() || platform !in setOf("telegram", "rubika")) continue
            migrated.add(
                SavedBot(
                    id = item.optString("id").ifBlank { UUID.randomUUID().toString() },
                    platform = platform,
                    name = item.optString("name").ifBlank { "ربات من" },
                    username = item.optString("username"),
                    token = token,
                    templateId = item.optString("templateId"),
                    enabled = item.optBoolean("enabled", true)
                )
            )
        }
    }

    if (migrated.isEmpty()) {
        val oldToken = prefs.getString("token", "").orEmpty().trim()
        if (oldToken.isNotBlank()) {
            val oldPlatform = prefs.getString("active_platform", "telegram").orEmpty()
            migrated.add(
                SavedBot(
                    id = UUID.randomUUID().toString(),
                    platform = if (oldPlatform in setOf("telegram", "rubika")) oldPlatform else "telegram",
                    name = prefs.getString("service_account_name", "ربات من").orEmpty().ifBlank { "ربات من" },
                    username = "",
                    token = oldToken,
                    templateId = "",
                    enabled = true
                )
            )
        }
    }

    if (migrated.isNotEmpty()) {
        val saved = runCatching { BotVault.save(context, migrated); true }.getOrDefault(false)
        if (saved) {
            val selected = prefs.getString("selected_account", "").orEmpty()
                .takeIf { id -> migrated.any { it.id == id } } ?: migrated.first().id
            prefs.edit()
                .putString("selected_account", selected)
                .remove("bot_accounts")
                .remove("token")
                .remove("slot_token_0")
                .remove("slot_token_1")
                .apply()
        }
    }
    migrateLegacyBotCode(context, migrated)
    return migrated
}

private fun migrateLegacyBotCode(context: Context, bots: List<SavedBot>) {
    if (bots.isEmpty()) return
    val prefs = context.getSharedPreferences("instadl", Context.MODE_PRIVATE)
    val codes = runCatching {
        org.json.JSONObject(prefs.getString("account_custom_codes", "{}") ?: "{}")
    }.getOrElse { org.json.JSONObject() }
    val legacyCode = prefs.getString("custom_bot_code", "").orEmpty()
    val oldEditor = context.getSharedPreferences("vyro_editor", Context.MODE_PRIVATE)
    val migratedPlatforms = mutableSetOf<String>()
    var usedLegacyCode = false
    var changed = false

    for (bot in bots) {
        if (codes.has(bot.id) && codes.optString(bot.id).isNotBlank()) continue
        val platformDraft = if (migratedPlatforms.add(bot.platform)) {
            oldEditor.getString("code_${bot.platform}", "").orEmpty()
        } else ""
        val source = platformDraft.ifBlank {
            if (!usedLegacyCode && legacyCode.isNotBlank()) {
                usedLegacyCode = true
                legacyCode
            } else ""
        }
        if (source.isNotBlank()) {
            codes.put(bot.id, source)
            changed = true
        }
    }

    if (changed || (legacyCode.isNotBlank() && usedLegacyCode)) {
        val editor = prefs.edit()
        if (changed) editor.putString("account_custom_codes", codes.toString())
        if (usedLegacyCode) editor.remove("custom_bot_code")
        editor.apply()
    }
}

@Composable
private fun VyroApp() {
    var dark by remember { mutableStateOf(false) }
    var english by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    val bg = if (dark) DarkBg else Color(0xFFF4F6FC)
    val fg = if (dark) Color(0xFFF7F8FF) else Color(0xFF172033)
    val muted = if (dark) Color(0xFF9AA6C1) else Color(0xFF758099)
    val card = if (dark) DarkCard else Color.White

    MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = Purple, secondary = Teal,
        background = DarkBg, surface = DarkCard) else lightColorScheme(primary = Purple,
        secondary = Color(0xFF159E9A), background = Color(0xFFF4F6FC), surface = Color.White)) {
        Scaffold(containerColor = bg, bottomBar = {
            NavigationBar(containerColor = card, tonalElevation = 0.dp) {
                val labels = if (english) listOf("Home", "Code", "Files", "Logs", "Settings")
                    else listOf("خانه", "کدنویسی", "فایل‌ها", "گزارش", "تنظیمات")
                val icons = listOf(Icons.Filled.Home, Icons.Filled.Code, Icons.Filled.Folder, Icons.Filled.PowerSettingsNew, Icons.Filled.Settings)
                labels.forEachIndexed { index, label ->
                    NavigationBarItem(selected = tab == index, onClick = { tab = index },
                        icon = { Icon(icons[index], contentDescription = label) },
                        label = { Text(label, fontSize = 10.sp) })
                }
            }
        }) { padding ->
            when (tab) {
                0 -> HomeScreen(padding, english, fg, muted, card)
                1 -> CodeScreen(padding, english, fg, muted, card)
                2 -> FilesScreen(padding, english, fg, muted, card)
                3 -> LogsScreen(padding, english, fg, muted, card)
                else -> SettingsScreen(padding, dark, english, fg, muted, card,
                    onDark = { dark = it }, onLanguage = { english = !english })
            }
        }
    }
}

@Composable
private fun HomeScreen(padding: PaddingValues, en: Boolean, fg: Color, muted: Color, card: Color) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bots by remember { mutableStateOf(emptyList<SavedBot>()) }
    var platform by remember { mutableStateOf("telegram") }
    var name by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var serviceRevision by remember { mutableIntStateOf(0) }
    val servicePrefs = remember { context.getSharedPreferences("instadl", Context.MODE_PRIVATE) }
    LaunchedEffect(Unit) {
        bots = withContext(Dispatchers.IO) { loadBotsWithMigration(context) }
        while (true) { delay(1200); serviceRevision++ }
    }

    fun persist(updated: List<SavedBot>) {
        bots = updated
        scope.launch { withContext(Dispatchers.IO) { BotVault.save(context, updated) } }
    }

    LazyColumn(Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                VyroLogo()
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text("VYRO", color = fg, fontSize = 23.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                    Text(if (en) "BOT WORKSPACE" else "مدیریت و ساخت ربات", color = muted, fontSize = 10.sp)
                }
                Surface(shape = CircleShape, color = card) {
                    Icon(Icons.Filled.SmartToy, null, tint = Teal, modifier = Modifier.padding(12.dp).size(21.dp))
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(23.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF6555E8), Color(0xFF258EAA))))
                .padding(19.dp)) {
                Text(if (en) "BUILD A BOT" else "رباتت را بساز",
                    color = Color.White.copy(alpha = .8f), fontSize = 10.sp, letterSpacing = 1.4.sp)
                Spacer(Modifier.height(6.dp))
                Text(if (en) "Everything starts here." else "همه‌چیز از همین‌جا شروع می‌شود.",
                    color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(if (en) "Connect a Telegram or Rubika bot below." else "ربات تلگرام یا روبیکا را از همین بخش متصل کن.",
                    color = Color.White.copy(alpha = .9f), fontSize = 12.sp)
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Add, tint = Purple, contentDescription = null)
                        Spacer(Modifier.width(7.dp))
                        Text(if (en) "Create / connect bot" else "ساخت و اتصال ربات",
                            color = fg, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(if (en) Color(0xFF252D43) else Color(0xFF252D43)).padding(4.dp)) {
                        listOf("telegram" to "Telegram", "rubika" to "Rubika").forEach { (id, label) ->
                            val active = platform == id
                            Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                .background(if (active) Purple else Color.Transparent)
                                .clickable { platform = id }.padding(vertical = 11.dp),
                                contentAlignment = Alignment.Center) {
                                Text(if (en) label else if (id == "telegram") "تلگرام" else "روبیکا",
                                    color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            }
                        }
                    }
                    OutlinedTextField(value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text(if (en) "Bot name (optional)" else "نام ربات (اختیاری)") })
                    OutlinedTextField(value = token, onValueChange = { token = it.trim() },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text(if (en) "Bot token" else "توکن ربات") })
                    Button(onClick = {
                        if (token.isBlank()) status = if (en) "Enter the bot token." else "توکن ربات را وارد کن."
                        else {
                            busy = true
                            status = if (en) "Verifying token…" else "در حال بررسی توکن…"
                            val currentToken = token
                            val currentName = name
                            val currentPlatform = platform
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching { BotApi.verify(currentPlatform, currentToken) }
                                }
                                result.onSuccess { identity ->
                                    val saved = SavedBot(UUID.randomUUID().toString(), currentPlatform,
                                        currentName.ifBlank { identity.displayName }, identity.username,
                                        currentToken, "", false)
                                    val updated = bots.filterNot { it.platform == currentPlatform && it.token == currentToken } + saved
                                    persist(updated)
                                    token = ""; name = ""
                                    status = if (en) "Bot verified and saved." else "ربات تأیید و ذخیره شد."
                                }.onFailure { status = it.message ?: (if (en) "Connection failed." else "اتصال ناموفق بود.") }
                                busy = false
                            }
                        }
                    }, enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(13.dp)) {
                        Text(if (busy) (if (en) "Please wait…" else "لطفاً صبر کن…")
                            else if (en) "Verify & add bot" else "بررسی و افزودن ربات")
                    }
                    if (status.isNotBlank()) Text(status, color = muted, fontSize = 12.sp)
                }
            }
        }
        item {
            Text(if (en) "YOUR BOTS · ${bots.size}" else "ربات‌های تو · ${bots.size}",
                color = fg, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        }
        if (bots.isEmpty()) item {
            Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(17.dp)) {
                Text(if (en) "No bots added yet." else "هنوز رباتی اضافه نکرده‌ای.",
                    color = muted, modifier = Modifier.padding(16.dp), fontSize = 12.sp)
            }
        }
        items(bots, key = { it.id }) { bot ->
            val activeSlot = (0..1).firstOrNull {
                servicePrefs.getString("slot_account_id_$it", "") == bot.id &&
                    servicePrefs.getBoolean("service_active_$it", false)
            }
            val isRunning = activeSlot != null && servicePrefs.getBoolean("service_running_$activeSlot", false)
            val revisionForRecomposition = serviceRevision
            Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(39.dp).clip(RoundedCornerShape(12.dp)).background(Purple.copy(alpha = .14f)),
                            contentAlignment = Alignment.Center) { Icon(Icons.Filled.SmartToy, null, tint = Purple) }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(bot.name, color = fg, fontWeight = FontWeight.Bold)
                            Text("${if (bot.platform == "telegram") "Telegram" else "Rubika"} · ${if (bot.username.isNotBlank()) "@${bot.username}" else "Bot"}",
                                color = muted, fontSize = 11.sp)
                        }
                        Button(onClick = {
                            if (activeSlot != null) {
                                val serviceIntent = if (activeSlot == 0) Intent(context, BotService::class.java)
                                    else Intent(context, BotServiceSecondary::class.java)
                                context.stopService(serviceIntent)
                                servicePrefs.edit().putBoolean("service_active_$activeSlot", false)
                                    .putBoolean("service_running_$activeSlot", false).apply()
                            } else {
                                val freeSlot = (0..1).firstOrNull { !servicePrefs.getBoolean("service_active_$it", false) }
                                if (freeSlot == null) {
                                    status = if (en) "Both service slots are busy." else "هر دو جایگاه اجرای ربات اشغال است."
                                } else {
                                    val serviceIntent = if (freeSlot == 0) Intent(context, BotService::class.java)
                                        else Intent(context, BotServiceSecondary::class.java)
                                    servicePrefs.edit().putString("slot_account_id_$freeSlot", bot.id)
                                        .putString("slot_platform_$freeSlot", bot.platform)
                                        .putString("service_account_name_$freeSlot", bot.name)
                                        .putBoolean("service_active_$freeSlot", true)
                                        .putBoolean("service_running_$freeSlot", false).apply()
                                    serviceIntent.putExtra("account_id", bot.id).putExtra("token", bot.token)
                                        .putExtra("platform", bot.platform).putExtra("account_name", bot.name)
                                    runCatching { ContextCompat.startForegroundService(context, serviceIntent) }
                                        .onFailure {
                                            servicePrefs.edit().putBoolean("service_active_$freeSlot", false).apply()
                                            status = it.message ?: "راه‌اندازی سرویس ناموفق بود."
                                        }
                                }
                            }
                            serviceRevision++
                        }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(11.dp)) {
                            Text(if (isRunning) (if (en) "Stop" else "خاموش")
                                else if (en) "Start" else "روشن", fontSize = 11.sp)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.PowerSettingsNew, null, tint = if (activeSlot != null) Teal else muted,
                            modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(if (revisionForRecomposition >= 0) {
                            if (en) when { isRunning -> "Connected and polling"; activeSlot != null -> "Starting…"; else -> "Stopped" }
                            else when { isRunning -> "متصل و در حال دریافت پیام"; activeSlot != null -> "در حال اتصال…"; else -> "خاموش" }
                        } else "",
                            color = muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            if (activeSlot != null) {
                                val serviceIntent = if (activeSlot == 0) Intent(context, BotService::class.java)
                                    else Intent(context, BotServiceSecondary::class.java)
                                context.stopService(serviceIntent)
                                servicePrefs.edit().putBoolean("service_active_$activeSlot", false)
                                    .putBoolean("service_running_$activeSlot", false).apply()
                            }
                            val codeMap = runCatching {
                                org.json.JSONObject(servicePrefs.getString("account_custom_codes", "{}") ?: "{}")
                            }.getOrElse { org.json.JSONObject() }
                            codeMap.remove(bot.id)
                            servicePrefs.edit().putString("account_custom_codes", codeMap.toString()).apply()
                            persist(bots.filterNot { it.id == bot.id })
                        }) {
                            Icon(Icons.Filled.Delete, null, tint = Color(0xFFE36B78), modifier = Modifier.size(16.dp))
                            Text(if (en) "Remove" else "حذف", color = Color(0xFFE36B78))
                        }
                    }
                }
            }
        }
        item {
            Text(if (en)
                "VYRO runs up to two bots in foreground services. Android battery controls and network availability can still interrupt background work."
                else "VYRO می‌تواند هم‌زمان دو ربات را با سرویس پس‌زمینه اجرا کند. محدودیت باتری اندروید و قطع اینترنت ممکن است اجرای طولانی‌مدت را متوقف کند.",
                color = muted, fontSize = 11.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun CodeScreen(padding: PaddingValues, en: Boolean, fg: Color, muted: Color, card: Color) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("instadl", Context.MODE_PRIVATE) }
    var bots by remember { mutableStateOf(emptyList<SavedBot>()) }
    var selectedId by remember { mutableStateOf("") }
    var source by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var packageName by remember { mutableStateOf("") }
    var packageStatus by remember { mutableStateOf("") }
    var packageBusy by remember { mutableStateOf(false) }
    var dependencyReport by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        bots = withContext(Dispatchers.IO) { loadBotsWithMigration(context) }
        if (selectedId.isBlank()) selectedId = bots.firstOrNull()?.id.orEmpty()
    }
    LaunchedEffect(selectedId, bots) {
        if (selectedId.isNotBlank()) {
            val map = runCatching { org.json.JSONObject(prefs.getString("account_custom_codes", "{}") ?: "{}") }
                .getOrElse { org.json.JSONObject() }
            source = map.optString(selectedId, "")
            saved = false
        } else source = ""
    }
    Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (en) "Bot code" else "کدنویسی ربات", color = fg, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Text(if (en) "Each bot has its own Python script. Saved code is executed by its bot service."
            else "هر ربات کد Python مستقل خودش را دارد. کد ذخیره‌شده هنگام دریافت پیام توسط سرویس همان ربات اجرا می‌شود.",
            color = muted, fontSize = 12.sp)
        if (bots.isEmpty()) {
            Text(if (en) "Add a bot on Home first." else "ابتدا از صفحه خانه یک ربات اضافه کن.", color = muted)
        } else {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(card).padding(5.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                bots.forEach { bot ->
                    val active = selectedId == bot.id
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                        .background(if (active) Purple else Color.Transparent)
                        .clickable { selectedId = bot.id }.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center) {
                        Text(bot.name.take(12), color = if (active) Color.White else fg, fontSize = 11.sp)
                    }
                }
            }
            Text(if (en) "Load a working starter template" else "بارگذاری قالب آماده", color = fg, fontWeight = FontWeight.SemiBold)
            Card(
                colors = CardDefaults.cardColors(containerColor = card),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (en) "BOT TEMPLATES" else "قالب‌های آماده ربات",
                        color = fg, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(if (en) "Templates are loaded only into the selected bot."
                        else "قالب فقط برای ربات انتخاب‌شده بارگذاری می‌شود؛ ربات‌های دیگر تغییر نمی‌کنند.",
                        color = muted, fontSize = 10.sp)
                    val templateRows = listOf(
                        listOf(
                            "custom_reply_keyboard.py" to (if (en) "Auto reply" else "پاسخ خودکار"),
                            "scheduled_publisher.py" to (if (en) "Scheduler" else "زمان‌بندی"),
                            "minecraft_auto_poster.py" to (if (en) "Minecraft" else "ماینکرفت")
                        ),
                        listOf(
                            "instagram_downloader.py" to (if (en) "Instagram downloader" else "دانلودر اینستاگرام"),
                            "voice_maker.py" to (if (en) "Voice maker" else "ویس‌ساز")
                        )
                    )
                    templateRows.forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { (file, label) ->
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            source = context.assets.open(file).bufferedReader().use { it.readText() }
                                            saved = false
                                            status = if (en) "Loaded for ${bots.firstOrNull { it.id == selectedId }?.name ?: "selected bot"}. Save to activate."
                                                else "قالب برای ربات انتخاب‌شده بارگذاری شد؛ برای فعال‌شدن ذخیره‌اش کن."
                                        }.onFailure { status = it.message ?: "قالب پیدا نشد." }
                                    },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 5.dp, vertical = 7.dp),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(label, fontSize = 10.sp, maxLines = 2, lineHeight = 12.sp)
                                }
                            }
                            if (row.size == 2) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            OutlinedTextField(value = source, onValueChange = { source = it; saved = false },
                modifier = Modifier.fillMaxWidth().height(280.dp), placeholder = {
                    Text(if (en) "# Python bot handler" else "# کد Python ربات")
                }, textStyle = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                shape = RoundedCornerShape(15.dp))
            Button(onClick = {
                if (selectedId.isBlank()) status = if (en) "Select a bot." else "یک ربات انتخاب کن."
                else if (source.length > 128_000) status = if (en) "Script is too large (128 KB max)." else "حجم کد بیشتر از ۱۲۸ کیلوبایت است."
                else {
                    val map = runCatching { org.json.JSONObject(prefs.getString("account_custom_codes", "{}") ?: "{}") }
                        .getOrElse { org.json.JSONObject() }
                    map.put(selectedId, source)
                    prefs.edit().putString("account_custom_codes", map.toString()).apply()
                    saved = true
                    status = if (en) "Saved for this bot." else "کد برای همین ربات ذخیره شد."
                }
            }, modifier = Modifier.fillMaxWidth()) {
                Text(if (saved) (if (en) "Saved" else "ذخیره شد") else if (en) "Save bot code" else "ذخیره کد ربات")
            }
            if (status.isNotBlank()) Text(status, color = muted, fontSize = 11.sp)
            Text(if (en) "Python libraries" else "مدیریت کتابخانه‌های Python",
                color = fg, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(value = packageName, onValueChange = { packageName = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(if (en) "Package name (e.g. requests)" else "نام کتابخانه (مثلاً requests)") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    if (selectedId.isBlank() || !packageName.matches(Regex("[A-Za-z0-9_.-]{1,80}"))) {
                        packageStatus = if (en) "Enter a valid package name." else "نام کتابخانه معتبر نیست."
                    } else {
                        packageBusy = true
                        packageStatus = if (en) "Installing from PyPI…" else "در حال دریافت از PyPI…"
                        val chosenPackage = packageName.trim()
                        val safeId = selectedId.replace(Regex("[^A-Za-z0-9_-]"), "_")
                        val installDir = File(context.filesDir, "bot_accounts/$safeId/python_packages")
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching {
                                    synchronized(PythonExecutionLock) {
                                        if (!Python.isStarted()) Python.start(AndroidPlatform(context))
                                        Python.getInstance().getModule("downloader")
                                            .callAttr("install_package", chosenPackage, installDir.absolutePath).toString()
                                    }
                                }.getOrElse { "نصب ناموفق بود: " + (it.message ?: it.javaClass.simpleName) }
                            }
                            packageStatus = result
                            packageBusy = false
                        }
                    }
                }, enabled = !packageBusy, modifier = Modifier.weight(1f)) {
                    Text(if (packageBusy) (if (en) "Installing…" else "در حال نصب…")
                        else if (en) "Install" else "نصب")
                }
                OutlinedButton(onClick = {
                    if (selectedId.isBlank()) return@OutlinedButton
                    val safeId = selectedId.replace(Regex("[^A-Za-z0-9_-]"), "_")
                    val installDir = File(context.filesDir, "bot_accounts/$safeId/python_packages")
                    packageBusy = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                synchronized(PythonExecutionLock) {
                                    if (!Python.isStarted()) Python.start(AndroidPlatform(context))
                                    Python.getInstance().getModule("downloader")
                                        .callAttr("detect_and_install_dependencies", source, installDir.absolutePath).toString()
                                }
                            }.getOrElse { "بررسی وابستگی‌ها ناموفق بود: " + (it.message ?: it.javaClass.simpleName) }
                        }
                        val parsed = runCatching { org.json.JSONObject(result) }.getOrNull()
                        val detected = parsed?.optJSONArray("detected")
                        val installed = parsed?.optJSONArray("installed")
                        val alreadyInstalled = parsed?.optJSONArray("already_installed")
                        val failed = parsed?.optJSONArray("failed")
                        dependencyReport = if (parsed != null && detected != null) {
                            buildString {
                                append("کتابخانه‌های شناسایی‌شده: ")
                                append((0 until detected.length()).joinToString(", ") { detected.optString(it) }.ifBlank { "ندارد" })
                                append("\n\nنصب‌شده در این مرحله: ")
                                append((0 until (installed?.length() ?: 0)).joinToString(", ") { installed!!.optString(it) }.ifBlank { "هیچ‌کدام" })
                                append("\n\nاز قبل نصب‌شده: ")
                                append((0 until (alreadyInstalled?.length() ?: 0)).joinToString(", ") { alreadyInstalled!!.optString(it) }.ifBlank { "هیچ‌کدام" })
                                if (failed != null && failed.length() > 0) {
                                    append("\n\nموارد ناموفق:")
                                    for (i in 0 until failed.length()) {
                                        val item = failed.optJSONObject(i) ?: continue
                                        append("\n• ").append(item.optString("package"))
                                            .append(": ").append(item.optString("reason"))
                                    }
                                } else {
                                    append("\n\nهمه وابستگی‌های قابل نصب بررسی شدند.")
                                }
                            }
                        } else parsed?.optString("error", result) ?: result
                        packageBusy = false
                    }
                }, enabled = !packageBusy, modifier = Modifier.weight(1f)) {
                    Text(if (en) "Check & install" else "بررسی و نصب خودکار")
                }
            }
            if (packageStatus.isNotBlank()) Text(packageStatus, color = muted, fontSize = 11.sp)
            if (dependencyReport.isNotBlank()) Card(
                colors = CardDefaults.cardColors(containerColor = card),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(13.dp)) {
                    Text(if (en) "Dependency report · selected bot only" else "گزارش کتابخانه‌های همین ربات",
                        color = fg, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(dependencyReport, color = muted, fontSize = 11.sp, lineHeight = 16.sp)
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(if (en) "Python runtime" else "محیط Python", color = fg, fontWeight = FontWeight.SemiBold)
                    Text(if (en) "Python 3.11 is bundled with yt-dlp and aiohttp. Only install or run scripts from sources you trust."
                        else "Python 3.11 همراه کتابخانه‌های yt-dlp و aiohttp در برنامه قرار دارد. فقط کدها و کتابخانه‌های منابع قابل اعتماد را اجرا کن.",
                        color = muted, fontSize = 11.sp, lineHeight = 16.sp)
                }
            }
        }
    }
}
@Composable
private fun FilesScreen(padding: PaddingValues, en: Boolean, fg: Color, muted: Color, card: Color) {
    val context = LocalContext.current
    var url by remember { mutableStateOf("") }
    var fileName by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("") }
    var bots by remember { mutableStateOf(emptyList<SavedBot>()) }
    var selectedId by remember { mutableStateOf("") }
    val directory = remember { context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        ?: File(context.filesDir, "downloads") }
    LaunchedEffect(Unit) {
        bots = withContext(Dispatchers.IO) { loadBotsWithMigration(context) }
        if (selectedId.isBlank()) selectedId = bots.firstOrNull()?.id.orEmpty()
    }
    val accountDirectory = remember(selectedId) {
        val safeId = selectedId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        File(context.filesDir, "bot_accounts/$safeId")
    }
    val files = remember(refresh, selectedId) {
        val downloads = directory.listFiles()?.filter { it.isFile }.orEmpty()
        val packageRoot = File(accountDirectory, "python_packages").absolutePath + File.separator
        val accountFiles = if (selectedId.isBlank()) emptyList() else accountDirectory.walkTopDown()
            .filter { file ->
                file.isFile &&
                    !file.absolutePath.startsWith(packageRoot) &&
                    !file.absolutePath.contains(File.separator + "__pycache__" + File.separator) &&
                    !file.name.endsWith(".pyc", ignoreCase = true) &&
                    !file.name.endsWith(".tmp.whl", ignoreCase = true)
            }.toList()
        (downloads + accountFiles).distinctBy { it.absolutePath }.sortedByDescending { it.lastModified() }
    }

    Column(Modifier.fillMaxSize().padding(padding).padding(18.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Text(if (en) "Downloaded files" else "فایل‌های دانلودشده", color = fg, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Text(if (en) "Downloaded files and files created by each bot are listed here."
            else "فایل‌های دانلودشده و فایل‌هایی که هر ربات ساخته است، اینجا نمایش داده می‌شوند.",
            color = muted, fontSize = 12.sp)
        if (bots.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                bots.forEach { bot ->
                    OutlinedButton(onClick = { selectedId = bot.id; refresh++ },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)) {
                        Text(bot.name.take(12), fontSize = 10.sp,
                            color = if (selectedId == bot.id) Purple else fg)
                    }
                }
            }
        }
        OutlinedTextField(value = url, onValueChange = { url = it.trim() }, modifier = Modifier.fillMaxWidth(),
            singleLine = true, label = { Text(if (en) "Direct file URL" else "لینک مستقیم فایل") })
        OutlinedTextField(value = fileName, onValueChange = { fileName = it }, modifier = Modifier.fillMaxWidth(),
            singleLine = true, label = { Text(if (en) "File name (optional)" else "نام فایل (اختیاری)") })
        Button(onClick = {
            val parsed = runCatching { Uri.parse(url) }.getOrNull()
            if (parsed == null || parsed.scheme !in listOf("https", "http") || parsed.host.isNullOrBlank()) {
                status = if (en) "Enter a valid http/https link." else "یک لینک معتبر http یا https وارد کن."
            } else {
                runCatching {
                    directory.mkdirs()
                    val chosenName = fileName.ifBlank { parsed.lastPathSegment?.takeIf { it.isNotBlank() } ?: "downloaded_file" }
                    val request = DownloadManager.Request(parsed)
                        .setTitle(chosenName)
                        .setDescription("VYRO download")
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, chosenName)
                    (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                    status = if (en) "Download started." else "دانلود شروع شد."
                    url = ""; fileName = ""
                }.onFailure { status = it.message ?: (if (en) "Could not start download." else "شروع دانلود ناموفق بود.") }
            }
        }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Download, null, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(7.dp))
            Text(if (en) "Download file" else "دانلود فایل")
        }
        if (status.isNotBlank()) Text(status, color = muted, fontSize = 11.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (en) "Saved files · ${files.size}" else "فایل‌های ذخیره‌شده · ${files.size}",
                color = fg, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { refresh++ }) { Text(if (en) "Refresh" else "به‌روزرسانی") }
        }
        if (files.isEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(15.dp)) {
                Text(if (en) "No downloaded files yet." else "هنوز فایلی دانلود نشده است.",
                    color = muted, modifier = Modifier.padding(15.dp), fontSize = 12.sp)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(files, key = { it.absolutePath }) { file ->
                    Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(15.dp)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Folder, null, tint = Teal)
                            Spacer(Modifier.width(9.dp))
                            Column(Modifier.weight(1f)) {
                                Text(file.name, color = fg, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                Text(formatSize(file.length()), color = muted, fontSize = 10.sp)
                            }
                            TextButton(onClick = {
                                runCatching {
                                    val uri = FileProvider.getUriForFile(
                                        context, "${context.packageName}.fileprovider", file
                                    )
                                    val mime = MimeTypeMap.getSingleton()
                                        .getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
                                    val viewIntent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    context.startActivity(Intent.createChooser(
                                        viewIntent, if (en) "Open file" else "باز کردن فایل"
                                    ))
                                }.onFailure {
                                    status = if (en) "No app can open this file." else "برنامه‌ای برای باز کردن این فایل پیدا نشد."
                                }
                            }) { Text(if (en) "Open" else "بازکردن", color = Teal) }
                            TextButton(onClick = { if (file.delete()) refresh++ }) {
                                Text(if (en) "Delete" else "حذف", color = Color(0xFFE36B78))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LogsScreen(padding: PaddingValues, en: Boolean, fg: Color, muted: Color, card: Color) {
    val context = LocalContext.current
    var bots by remember { mutableStateOf(emptyList<SavedBot>()) }
    var selectedId by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        bots = withContext(Dispatchers.IO) { loadBotsWithMigration(context) }
        if (selectedId.isBlank()) selectedId = bots.firstOrNull()?.id.orEmpty()
    }
    val logs = remember(selectedId, refresh) { LogStore.read(context, selectedId) }
    val stats = remember(selectedId, refresh) { LogStore.stats(context, selectedId) }
    Column(Modifier.fillMaxSize().padding(padding).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (en) "Activity & logs" else "گزارش فعالیت ربات", color = fg,
                fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { refresh++ }) { Text(if (en) "Refresh" else "تازه‌سازی") }
        }
        if (bots.isEmpty()) {
            Text(if (en) "No bot logs yet." else "هنوز گزارشی وجود ندارد.", color = muted)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                bots.forEach { bot ->
                    val active = selectedId == bot.id
                    OutlinedButton(onClick = { selectedId = bot.id; refresh++ },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)) {
                        Text(bot.name.take(12), fontSize = 10.sp, color = if (active) Purple else fg)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf((if (en) "Received" else "دریافتی") to stats.optInt("received"),
                    (if (en) "Replies" else "پاسخ") to stats.optInt("replies"),
                    (if (en) "Downloads" else "دانلود") to stats.optInt("downloads"),
                    (if (en) "Errors" else "خطا") to stats.optInt("errors")).forEach { (label, value) ->
                    Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = card),
                        shape = RoundedCornerShape(13.dp)) {
                        Column(Modifier.padding(9.dp)) {
                            Text(value.toString(), color = fg, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(label, color = muted, fontSize = 9.sp)
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (en) "Latest events" else "آخرین رویدادها", color = fg,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = { LogStore.clear(context, selectedId); refresh++ }) {
                    Text(if (en) "Clear" else "پاک‌کردن", color = Color(0xFFE36B78))
                }
            }
            if (logs.length() == 0) {
                Text(if (en) "No activity recorded." else "هنوز فعالیتی ثبت نشده است.", color = muted, fontSize = 12.sp)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    items((0 until logs.length()).reversed().toList()) { index ->
                        val entry = logs.optJSONObject(index)
                        if (entry != null) Card(colors = CardDefaults.cardColors(containerColor = card),
                            shape = RoundedCornerShape(13.dp)) {
                            Column(Modifier.fillMaxWidth().padding(11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(entry.optString("type"), color = fg, fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp, modifier = Modifier.weight(1f))
                                    Text(entry.optString("time"), color = muted, fontSize = 9.sp)
                                }
                                Text(entry.optString("message"), color = muted, fontSize = 11.sp, lineHeight = 15.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
}

@Composable
private fun SettingsScreen(padding: PaddingValues, dark: Boolean, en: Boolean,
    fg: Color, muted: Color, card: Color, onDark: (Boolean) -> Unit, onLanguage: () -> Unit) {
    val context = LocalContext.current
    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching {
            val all = org.json.JSONObject()
            context.getSharedPreferences("instadl", Context.MODE_PRIVATE).all.forEach { (key, value) ->
                if (key !in setOf("bot_accounts", "token", "active_token", "slot_token_0", "slot_token_1")) {
                    when (value) {
                        is String -> all.put(key, value)
                        is Boolean -> all.put(key, value)
                        is Int -> all.put(key, value)
                        is Long -> all.put(key, value)
                        is Float -> all.put(key, value.toDouble())
                    }
                }
            }
            val backup = org.json.JSONObject().put("format", "VYRO_BACKUP_V1")
                .put("created_at", System.currentTimeMillis()).put("preferences", all)
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(backup.toString(2)) }
            Toast.makeText(context, "نسخه پشتیبان ذخیره شد.", Toast.LENGTH_LONG).show()
        }.onFailure { Toast.makeText(context, "ذخیره پشتیبان ناموفق بود: " + it.message, Toast.LENGTH_LONG).show() }
    }
    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            val root = org.json.JSONObject(raw)
            require(root.optString("format") == "VYRO_BACKUP_V1") { "فایل پشتیبان VYRO معتبر نیست." }
            val data = root.getJSONObject("preferences")
            context.stopService(Intent(context, BotService::class.java))
            context.stopService(Intent(context, BotServiceSecondary::class.java))
            val editor = context.getSharedPreferences("instadl", Context.MODE_PRIVATE).edit().clear()
            val keys = data.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key in setOf("bot_accounts", "token", "active_token", "slot_token_0", "slot_token_1")) continue
                when (val value = data.get(key)) {
                    is String -> editor.putString(key, value)
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Double -> editor.putFloat(key, value.toFloat())
                }
            }
            editor.putBoolean("service_active_0", false).putBoolean("service_running_0", false)
                .putBoolean("service_active_1", false).putBoolean("service_running_1", false)
                .remove("slot_account_id_0").remove("slot_account_id_1")
            editor.apply()
            Toast.makeText(context, "پشتیبان بازیابی شد؛ توکن ربات‌ها روی گوشی باقی می‌ماند.", Toast.LENGTH_LONG).show()
        }.onFailure { Toast.makeText(context, "بازیابی ناموفق بود: " + it.message, Toast.LENGTH_LONG).show() }
    }
    Column(Modifier.fillMaxSize().padding(padding).padding(20.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        Text(if (en) "Settings" else "تنظیمات", color = fg, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(card).padding(15.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (en) "Dark mode" else "حالت شب", color = fg, fontWeight = FontWeight.SemiBold)
                Text(if (en) "Change app appearance" else "تغییر پوسته برنامه", color = muted, fontSize = 11.sp)
            }
            Switch(checked = dark, onCheckedChange = onDark)
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(card).padding(15.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Language, null, tint = Teal)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(if (en) "Language" else "زبان", color = fg, fontWeight = FontWeight.SemiBold)
                Text(if (en) "English" else "فارسی", color = muted, fontSize = 11.sp)
            }
            TextButton(onClick = onLanguage) { Text(if (en) "فارسی" else "English") }
        }
        Text(if (en) "Backup & restore" else "پشتیبان‌گیری و بازیابی", color = fg, fontWeight = FontWeight.Bold)
        Button(onClick = { exportBackup.launch("VYRO-backup.json") }, modifier = Modifier.fillMaxWidth()) {
            Text(if (en) "Export settings and scripts" else "خروجی تنظیمات و کدهای ربات")
        }
        OutlinedButton(onClick = { importBackup.launch(arrayOf("application/json", "text/*")) },
            modifier = Modifier.fillMaxWidth()) {
            Text(if (en) "Restore backup" else "بازیابی نسخه پشتیبان")
        }
        Text(if (en) "Bot tokens stay encrypted on this device and are not included in backups."
            else "توکن ربات‌ها به‌صورت رمزگذاری‌شده روی همین گوشی می‌مانند و داخل فایل پشتیبان قرار نمی‌گیرند.",
            color = muted, fontSize = 11.sp, lineHeight = 16.sp)
        Text("VYRO · 2.2.0", color = muted, fontSize = 11.sp)
    }
}

@Composable
private fun VyroLogo() {
    Box(Modifier.size(46.dp).clip(RoundedCornerShape(15.dp))
        .background(Brush.linearGradient(listOf(Purple, Teal))), contentAlignment = Alignment.Center) {
        Text("V", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Black)
    }
}
