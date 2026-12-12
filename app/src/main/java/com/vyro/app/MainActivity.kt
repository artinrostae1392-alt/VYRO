package com.vyro.app

import android.Manifest
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID
import android.widget.Toast

private val Purple = Color(0xFF7867F7)
private val Teal = Color(0xFF35C9C2)
private val DarkBg = Color(0xFF0B1020)
private val DarkCard = Color(0xFF151D32)

internal const val ACTION_VYRO_SERVICE_STATE = "com.vyro.app.SERVICE_STATE"

private fun serviceIntentFor(context: Context, slot: Int): Intent =
    if (slot == 0) Intent(context, BotService::class.java)
    else Intent(context, BotServiceSecondary::class.java)

/** Stop a service and wait for its onDestroy() confirmation before allowing a restart. */
private suspend fun stopBotAndAwait(context: Context, slot: Int): Boolean {
    val prefs = context.getSharedPreferences("instadl", Context.MODE_PRIVATE)
    val stopped = CompletableDeferred<Boolean>()
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.getIntExtra("slot", -1) == slot &&
                intent.getStringExtra("event") == "stopped") stopped.complete(true)
        }
    }
    val filter = IntentFilter(ACTION_VYRO_SERVICE_STATE)
    ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    val exists = runCatching { context.stopService(serviceIntentFor(context, slot)) }.getOrDefault(false)
    if (!exists) {
        runCatching { context.unregisterReceiver(receiver) }
        prefs.edit().putBoolean("service_active_$slot", false)
            .putBoolean("service_running_$slot", false)
            .putString("bot_status_detail_$slot", "سرویس متوقف است.").apply()
        return true
    }
    val confirmed = try { withTimeoutOrNull(8000) { stopped.await() } == true }
        finally { runCatching { context.unregisterReceiver(receiver) } }
    if (!confirmed) {
        prefs.edit().putString("bot_status_detail_$slot", "تأیید توقف سرویس دریافت نشد؛ دوباره تلاش کن.").apply()
    }
    return confirmed
}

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
        BotWorkspace.migrateScripts(context, secure)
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
    BotWorkspace.migrateScripts(context, migrated)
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
    val context = LocalContext.current
    val uiPrefs = remember { context.getSharedPreferences("instadl", Context.MODE_PRIVATE) }
    var dark by remember { mutableStateOf(uiPrefs.getBoolean("ui_dark_mode", false)) }
    var english by remember { mutableStateOf(uiPrefs.getBoolean("ui_english", false)) }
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
                    onDark = { dark = it; uiPrefs.edit().putBoolean("ui_dark_mode", it).apply() },
                    onLanguage = { english = !english; uiPrefs.edit().putBoolean("ui_english", english).apply() })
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
    var busyBotIds by remember { mutableStateOf(setOf<String>()) }
    var startBotSelection by remember { mutableStateOf("") }
    var startBotMenuOpen by remember { mutableStateOf(false) }
    val servicePrefs = remember { context.getSharedPreferences("instadl", Context.MODE_PRIVATE) }
    var statsByBot by remember { mutableStateOf<Map<String, BotUsageStats>>(emptyMap()) }
    var combinedUsage by remember { mutableStateOf(BotUsageStats()) }

    LaunchedEffect(Unit) {
        bots = withContext(Dispatchers.IO) { loadBotsWithMigration(context) }
        if (startBotSelection.isBlank()) startBotSelection = bots.firstOrNull()?.id.orEmpty()
    }
    LaunchedEffect(bots) {
        while (true) {
            val snapshot = withContext(Dispatchers.IO) {
                val ids = bots.map { it.id }
                val perBot = ids.associateWith { BotWorkspace.readStats(context, it) }
                perBot to BotWorkspace.readCombinedStats(context, ids)
            }
            statsByBot = snapshot.first
            combinedUsage = snapshot.second
            delay(10_000)
        }
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == ACTION_VYRO_SERVICE_STATE) serviceRevision++
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION_VYRO_SERVICE_STATE), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    fun persist(updated: List<SavedBot>) {
        bots = updated
        if (startBotSelection.isBlank() || updated.none { it.id == startBotSelection }) {
            startBotSelection = updated.firstOrNull()?.id.orEmpty()
        }
        scope.launch { withContext(Dispatchers.IO) { BotVault.save(context, updated) } }
    }

    fun startBotInSlot(bot: SavedBot, slot: Int) {
        servicePrefs.edit()
            .putString("slot_account_id_$slot", bot.id)
            .putString("slot_platform_$slot", bot.platform)
            .putString("service_account_name_$slot", bot.name)
            .putBoolean("service_active_$slot", true)
            .putBoolean("service_running_$slot", false)
            .putString("bot_status_detail_$slot", "در حال راه‌اندازی…")
            .apply()
        val intent = serviceIntentFor(context, slot).apply {
            putExtra("account_id", bot.id)
            putExtra("token", bot.token)
            putExtra("platform", bot.platform)
            putExtra("account_name", bot.name)
        }
        runCatching { ContextCompat.startForegroundService(context, intent) }
            .onFailure {
                servicePrefs.edit().putBoolean("service_active_$slot", false)
                    .putBoolean("service_running_$slot", false)
                    .putString("bot_status_detail_$slot", it.message ?: "راه‌اندازی سرویس ناموفق بود.")
                    .apply()
                status = it.message ?: "راه‌اندازی سرویس ناموفق بود."
            }
    }

    suspend fun stopBotInSlot(slot: Int): Boolean = stopBotAndAwait(context, slot)

    fun toggleBot(bot: SavedBot, activeSlot: Int?) {
        if (bot.id in busyBotIds) return
        busyBotIds = busyBotIds + bot.id
        scope.launch {
            try {
                if (activeSlot != null) {
                    if (!stopBotInSlot(activeSlot)) {
                        status = if (en) "Could not confirm that the service stopped." else "توقف سرویس تأیید نشد؛ ریستارت یا شروع دوباره انجام نشد."
                    }
                } else {
                    val freeSlot = (0..1).firstOrNull {
                        !servicePrefs.getBoolean("service_active_$it", false)
                    }
                    if (freeSlot == null) {
                        status = if (en) "Both bot slots are in use." else "هر دو جایگاه اجرای ربات اشغال است."
                    } else startBotInSlot(bot, freeSlot)
                }
                delay(500)
            } finally {
                busyBotIds = busyBotIds - bot.id
                serviceRevision++
            }
        }
    }

    fun restartBot(bot: SavedBot, activeSlot: Int?) {
        if (bot.id in busyBotIds) return
        if (activeSlot == null) {
            status = if (en) "Start this bot before restarting it." else "برای ریستارت، ابتدا ربات را روشن کن."
            return
        }
        busyBotIds = busyBotIds + bot.id
        scope.launch {
            try {
                val stopped = stopBotInSlot(activeSlot)
                if (!stopped) {
                    status = if (en) "Restart cancelled: service stop was not confirmed." else "ریستارت لغو شد؛ توقف سرویس قبلی تأیید نشد."
                } else {
                    startBotInSlot(bot, activeSlot)
                    delay(500)
                }
            } finally {
                busyBotIds = busyBotIds - bot.id
                serviceRevision++
            }
        }
    }

    fun removeBot(bot: SavedBot, activeSlot: Int?) {
        if (bot.id in busyBotIds) return
        busyBotIds = busyBotIds + bot.id
        scope.launch {
            try {
                if (activeSlot != null && !stopBotInSlot(activeSlot)) {
                    status = if (en) "Bot was not removed because its service did not confirm shutdown."
                        else "ربات حذف نشد؛ خاموش شدن سرویس آن تأیید نشد."
                    return@launch
                }
                val updated = bots.filterNot { it.id == bot.id }
                val saved = withContext(Dispatchers.IO) {
                    runCatching { BotVault.save(context, updated); true }.getOrDefault(false)
                }
                if (!saved) {
                    status = if (en) "Could not save the updated bot list."
                        else "ذخیره فهرست جدید ربات‌ها ناموفق بود؛ فایل‌های ربات حفظ شدند."
                    return@launch
                }
                withContext(Dispatchers.IO) { BotWorkspace.deleteBotWorkspace(context, bot.id) }
                bots = updated
                if (startBotSelection == bot.id) startBotSelection = updated.firstOrNull()?.id.orEmpty()
                status = if (en) "Bot removed." else "ربات و فایل‌های اختصاصی آن حذف شدند."
            } finally {
                busyBotIds = busyBotIds - bot.id
                serviceRevision++
            }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                VyroLogo()
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("VYRO", color = fg, fontSize = 25.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                    Text(if (en) "BOT CONTROL CENTER" else "مرکز کنترل ربات‌ها", color = muted, fontSize = 11.sp)
                }
                Surface(shape = RoundedCornerShape(14.dp), color = card) {
                    Text("2.5.2", modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        color = Purple, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(25.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF5546D8), Color(0xFF177F91), Color(0xFF243E72))))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Text(if (en) "YOUR AUTOMATION SPACE" else "فضای مدیریت و اتوماسیون تو",
                    color = Color.White.copy(alpha = .78f), fontSize = 10.sp, letterSpacing = 1.5.sp)
                Text(if (en) "All bots. One control panel." else "تمام ربات‌ها، یک پنل کنترل.",
                    color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(if (en) "Manage scripts, templates and live status separately for every bot."
                    else "کدها، قالب‌ها و وضعیت اجرای هر ربات را جداگانه مدیریت کن.",
                    color = Color.White.copy(alpha = .9f), fontSize = 12.sp, lineHeight = 18.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val runningCount = (0..1).count { slot ->
                        servicePrefs.getBoolean("service_active_$slot", false) &&
                            servicePrefs.getBoolean("service_running_$slot", false)
                    }
                    Surface(color = Color.White.copy(alpha = .16f), shape = RoundedCornerShape(12.dp)) {
                        Text(if (en) "$runningCount running" else "$runningCount در حال اجرا",
                            color = Color.White, modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                            fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Surface(color = Color.White.copy(alpha = .16f), shape = RoundedCornerShape(12.dp)) {
                        Text(if (en) "${bots.size} connected" else "${bots.size} ربات متصل",
                            color = Color.White, modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                            fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        item {
            val aggregateUsage = combinedUsage
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(card).padding(10.dp)) {
                        Text(if (en) "UNIQUE USERS" else "کاربران یکتای کل", color = muted, fontSize = 9.sp)
                        Text(aggregateUsage.uniqueUsers.toString(), color = fg, fontSize = 19.sp, fontWeight = FontWeight.Black)
                    }
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(card).padding(10.dp)) {
                        Text(if (en) "ACTIVE 24H" else "فعال ۲۴ ساعت", color = muted, fontSize = 9.sp)
                        Text(aggregateUsage.active24h.toString(), color = fg, fontSize = 19.sp, fontWeight = FontWeight.Black)
                    }
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(card).padding(10.dp)) {
                        Text(if (en) "MESSAGES" else "کل پیام‌ها", color = muted, fontSize = 9.sp)
                        Text(aggregateUsage.totalMessages.toString(), color = fg, fontSize = 19.sp, fontWeight = FontWeight.Black)
                    }
                }
                TrendPanel(
                    title = if (en) "ALL BOTS • USAGE TREND" else "روند استفاده • مجموع همه ربات‌ها",
                    points = aggregateUsage.daily, fg = fg, muted = muted, card = card, en = en
                )
            }
        }
        item {
            val chosen = bots.firstOrNull { it.id == startBotSelection }
            val chosenSlot = (0..1).firstOrNull { slot ->
                servicePrefs.getString("slot_account_id_$slot", "") == chosen?.id &&
                    servicePrefs.getBoolean("service_active_$slot", false)
            }
            Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (en) "QUICK BOT CONTROL" else "روشن کردن ربات انتخابی",
                        color = fg, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(if (en) "Choose exactly which connected bot to start or stop."
                        else "مشخص کن کدام ربات از فهرستت روشن یا خاموش شود.",
                        color = muted, fontSize = 11.sp)
                    Box {
                        OutlinedButton(onClick = { startBotMenuOpen = true },
                            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(13.dp)) {
                            Text(chosen?.let { it.name + " • " + if (it.platform == "telegram") "Telegram" else "Rubika" }
                                ?: if (en) "Select a bot" else "انتخاب ربات", modifier = Modifier.weight(1f))
                            Text("⌄", color = Purple)
                        }
                        DropdownMenu(expanded = startBotMenuOpen, onDismissRequest = { startBotMenuOpen = false }) {
                            bots.forEach { bot ->
                                DropdownMenuItem(
                                    text = { Text(bot.name + " • " + if (bot.platform == "telegram") "Telegram" else "Rubika") },
                                    onClick = { startBotSelection = bot.id; startBotMenuOpen = false }
                                )
                            }
                        }
                    }
                    Button(
                        onClick = { if (chosen != null) toggleBot(chosen, chosenSlot) },
                        enabled = chosen != null && chosen.id !in busyBotIds,
                        modifier = Modifier.fillMaxWidth().height(64.dp),
                        shape = RoundedCornerShape(15.dp),
                        colors = ButtonDefaults.buttonColors(containerColor =
                            if (chosenSlot != null) Color(0xFFD94D62) else Color(0xFF168D72))
                    ) {
                        Icon(Icons.Filled.PowerSettingsNew, null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (chosenSlot != null) (if (en) "STOP SELECTED BOT" else "خاموش کردن ربات انتخاب‌شده")
                            else (if (en) "START SELECTED BOT" else "روشن کردن ربات انتخاب‌شده"),
                            fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (en) "CONNECTED BOTS" else "ربات‌های متصل", color = fg,
                    fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                Text(if (en) "UP TO 2 ACTIVE" else "حداکثر ۲ ربات هم‌زمان",
                    color = muted, fontSize = 9.sp)
            }
        }
        if (bots.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(if (en) "No bot connected" else "هنوز رباتی متصل نشده است",
                            color = fg, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(if (en) "Connect your first Telegram or Rubika bot using the form below."
                            else "از فرم پایین اولین ربات تلگرام یا روبیکایت را متصل کن.",
                            color = muted, fontSize = 12.sp)
                    }
                }
            }
        }
        items(bots, key = { it.id }) { bot ->
            val activeSlot = serviceRevision.let {
                (0..1).firstOrNull { slot ->
                    servicePrefs.getString("slot_account_id_$slot", "") == bot.id &&
                        servicePrefs.getBoolean("service_active_$slot", false)
                }
            }
            val isRunning = activeSlot != null && servicePrefs.getBoolean("service_running_$activeSlot", false)
            val detail = if (activeSlot != null) servicePrefs.getString("bot_status_detail_$activeSlot", "").orEmpty() else ""
            val isActive = activeSlot != null
            Card(
                colors = CardDefaults.cardColors(containerColor = card),
                shape = RoundedCornerShape(22.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(15.dp)).background(Purple.copy(alpha = .13f)),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.SmartToy, null, tint = Purple, modifier = Modifier.size(25.dp))
                        }
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Text(bot.name, color = fg, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text("${if (bot.platform == "telegram") "TELEGRAM" else "RUBIKA"}  •  ${if (bot.username.isNotBlank()) "@${bot.username}" else "BOT"}",
                                color = muted, fontSize = 10.sp)
                        }
                        Surface(color = if (isRunning) Color(0xFFDCF7EA) else if (isActive) Color(0xFFFFF0D8) else Color(0xFFE9ECF4),
                            shape = RoundedCornerShape(20.dp)) {
                            Text(
                                if (isRunning) (if (en) "ONLINE" else "آنلاین")
                                else if (isActive) (if (en) "CONNECTING" else "در حال اتصال")
                                else (if (en) "OFFLINE" else "خاموش"),
                                color = if (isRunning) Color(0xFF16764B) else if (isActive) Color(0xFF986313) else Color(0xFF657087),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                fontSize = 9.sp, fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
                            .background(if (isRunning) Color(0xFFE5F7EF) else Color(0xFFF0F1F7))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.PowerSettingsNew, null,
                            tint = if (isRunning) Color(0xFF15945D) else muted, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (detail.isNotBlank()) detail.take(100)
                            else if (isRunning) (if (en) "Connected and listening for messages" else "متصل و آماده دریافت پیام")
                            else if (isActive) (if (en) "Starting service…" else "سرویس در حال راه‌اندازی است…")
                            else (if (en) "Bot is stopped" else "ربات در حال حاضر اجرا نمی‌شود"),
                            color = if (isRunning) Color(0xFF16764B) else muted,
                            fontSize = 11.sp, modifier = Modifier.weight(1f)
                        )
                    }
                    val usage = statsByBot[bot.id] ?: BotUsageStats()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(Color(0xFFEFF1FF)).padding(10.dp)) {
                            Text(if (en) "UNIQUE USERS" else "کاربران یکتا", color = Color(0xFF68739A), fontSize = 9.sp)
                            Text(usage.uniqueUsers.toString(), color = Color(0xFF343B75), fontSize = 19.sp, fontWeight = FontWeight.Black)
                        }
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(Color(0xFFE8F8F4)).padding(10.dp)) {
                            Text(if (en) "ACTIVE 24H" else "فعال در ۲۴ ساعت", color = Color(0xFF4E887B), fontSize = 9.sp)
                            Text(usage.active24h.toString(), color = Color(0xFF14785F), fontSize = 19.sp, fontWeight = FontWeight.Black)
                        }
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(Color(0xFFFFF3E7)).padding(10.dp)) {
                            Text(if (en) "MESSAGES" else "کل پیام‌ها", color = Color(0xFF9A754F), fontSize = 9.sp)
                            Text(usage.totalMessages.toString(), color = Color(0xFF9A5D1B), fontSize = 19.sp, fontWeight = FontWeight.Black)
                        }
                    }
                    Text(if (en) "Counts are collected from messages received while this bot is running."
                        else "آمار از پیام‌هایی محاسبه می‌شود که هنگام روشن بودن همین ربات دریافت شده‌اند.",
                        color = muted, fontSize = 9.sp, lineHeight = 13.sp)
                    TrendPanel(
                        title = if (en) "THIS BOT • DAILY TREND" else "روند روزانه همین ربات",
                        points = usage.daily, fg = fg, muted = muted, card = card, en = en
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { toggleBot(bot, activeSlot) },
                            enabled = bot.id !in busyBotIds,
                            modifier = Modifier.weight(1.35f).height(64.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isActive) Color(0xFFD94D62) else Color(0xFF168D72),
                                disabledContainerColor = muted.copy(alpha = .35f)
                            )
                        ) {
                            if (bot.id in busyBotIds) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(19.dp), strokeWidth = 2.dp,
                                    color = Color.White
                                )
                            } else {
                                Icon(Icons.Filled.PowerSettingsNew, null, modifier = Modifier.size(21.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (isActive) (if (en) "STOP" else "خاموش")
                                else (if (en) "START" else "روشن"),
                                fontSize = 14.sp, fontWeight = FontWeight.Bold
                            )
                        }
                        OutlinedButton(
                            onClick = { restartBot(bot, activeSlot) },
                            enabled = activeSlot != null && bot.id !in busyBotIds,
                            modifier = Modifier.weight(1f).height(64.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(if (en) "↻ RESTART" else "↻ ریستارت",
                                fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Purple)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { removeBot(bot, activeSlot) },
                            enabled = bot.id !in busyBotIds,
                            modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)
                        ) { Text(if (en) "Remove bot" else "حذف ربات", color = Color(0xFFD94D62)) }
                        OutlinedButton(
                            onClick = { status = if (en) "Open the Code tab to edit this bot's script." else "برای ویرایش کد این ربات، وارد بخش کدنویسی شو." },
                            modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)
                        ) { Text(if (en) "Manage code" else "مدیریت کد", color = Purple) }
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (en) "CONNECT A NEW BOT" else "اتصال ربات جدید",
                        color = fg, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Color(0xFF252D43)).padding(4.dp)) {
                        listOf("telegram" to "Telegram", "rubika" to "Rubika").forEach { (id, label) ->
                            val active = platform == id
                            Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                .background(if (active) Purple else Color.Transparent)
                                .clickable { platform = id }.padding(vertical = 11.dp),
                                contentAlignment = Alignment.Center) {
                                Text(if (en) label else if (id == "telegram") "تلگرام" else "روبیکا",
                                    color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            }
                        }
                    }
                    OutlinedTextField(value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text(if (en) "Bot name (optional)" else "نام دلخواه ربات (اختیاری)") })
                    OutlinedTextField(value = token, onValueChange = { token = it.trim() },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text(if (en) "Bot token" else "توکن ربات") })
                    Button(
                        onClick = {
                            if (token.isBlank()) status = if (en) "Enter a bot token." else "توکن ربات را وارد کن."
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
                                        val alreadyAdded = bots.any { it.platform == currentPlatform && it.token == currentToken }
                                        if (alreadyAdded) {
                                            token = ""
                                            status = if (en) "This bot is already in your list."
                                                else "این ربات قبلاً به فهرستت اضافه شده است."
                                        } else {
                                            val savedBot = SavedBot(UUID.randomUUID().toString(), currentPlatform,
                                                currentName.ifBlank { identity.displayName }, identity.username,
                                                currentToken, "", false)
                                            persist(bots + savedBot)
                                            token = ""; name = ""
                                            status = if (en) "Bot verified and saved." else "ربات تأیید و ذخیره شد."
                                        }
                                    }.onFailure { status = it.message ?: (if (en) "Connection failed." else "اتصال ناموفق بود.") }
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(if (busy) (if (en) "VERIFYING…" else "در حال بررسی…")
                            else if (en) "VERIFY & ADD BOT" else "بررسی و افزودن ربات",
                            fontWeight = FontWeight.Bold)
                    }
                    if (status.isNotBlank()) Text(status, color = muted, fontSize = 11.sp)
                }
            }
        }
        item {
            Text(if (en)
                "VYRO can run up to two bots simultaneously. Background execution still depends on Android battery settings and network availability."
                else "VYRO می‌تواند حداکثر دو ربات را هم‌زمان اجرا کند. اجرای پس‌زمینه همچنان به محدودیت باتری اندروید و اتصال اینترنت وابسته است.",
                color = muted, fontSize = 10.sp, lineHeight = 16.sp)
        }
    }
}


@Composable
private fun TrendPanel(
    title: String,
    points: List<DailyUsagePoint>,
    fg: Color,
    muted: Color,
    card: Color,
    en: Boolean
) {
    val previous = points.take(7).sumOf { it.messages }
    val current = points.drop(7).take(7).sumOf { it.messages }
    val change = when {
        previous == 0L && current > 0L -> if (en) "New activity" else "شروع فعالیت"
        previous == 0L -> if (en) "No comparison yet" else "داده کافی نیست"
        current > previous -> "↑ ${(current - previous) * 100L / previous}%"
        current < previous -> "↓ ${(previous - current) * 100L / previous}%"
        else -> if (en) "→ 0% stable" else "→ بدون تغییر"
    }
    val trendColor = when {
        previous == 0L && current > previous -> Color(0xFF168D72)
        current > previous -> Color(0xFF168D72)
        current < previous -> Color(0xFFD05A63)
        else -> muted
    }
    val maxValue = (points.maxOfOrNull { it.messages } ?: 0L).coerceAtLeast(1L)
    Card(
        colors = CardDefaults.cardColors(containerColor = card),
        shape = RoundedCornerShape(17.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = fg, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Surface(color = trendColor.copy(alpha = .12f), shape = RoundedCornerShape(9.dp)) {
                    Text(change, color = trendColor, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                }
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.fillMaxWidth().height(78.dp)) {
                points.forEachIndexed { index, point ->
                    Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom) {
                        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.BottomCenter) {
                            val fraction = (point.messages.toFloat() / maxValue.toFloat()).coerceIn(0.035f, 1f)
                            Box(
                                Modifier.fillMaxWidth().fillMaxHeight(fraction)
                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                    .background(if (index < 7) Color(0xFF35C9C2) else Purple)
                            )
                        }
                        if (index % 2 == 0 || index == points.lastIndex) {
                            Text(point.day.take(2), color = muted, fontSize = 8.sp)
                        } else Spacer(Modifier.height(10.dp))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Column {
                    Text(if (en) "PREVIOUS 7 DAYS" else "۷ روز قبل", color = muted, fontSize = 8.sp)
                    Text(previous.toString(), color = fg, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(if (en) "LATEST 7 DAYS" else "۷ روز اخیر", color = muted, fontSize = 8.sp)
                    Text(current.toString(), color = fg, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text(
                if (en) "Based on incoming messages; historical days before analytics was enabled are not available."
                else "مبنای نمودار پیام‌های دریافتی است؛ روزهای قبل از فعال شدن آمار، سابقه‌ای ندارند.",
                color = muted, fontSize = 8.sp, lineHeight = 12.sp
            )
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
    var dependencyPackages by remember { mutableStateOf(emptyList<Triple<String, String, Boolean>>()) }
    var installingPackages by remember { mutableStateOf(setOf<String>()) }
    var customTemplates by remember { mutableStateOf(emptyList<Triple<String, String, String>>()) }
    var showSaveTemplateDialog by remember { mutableStateOf(false) }
    var selectedStartBotId by remember { mutableStateOf("") }
    var startBotMenuExpanded by remember { mutableStateOf(false) }
    var newTemplateName by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun persistTemplates(items: List<Triple<String, String, String>>) {
        val array = org.json.JSONArray()
        items.forEach { (id, name, code) ->
            array.put(org.json.JSONObject().put("id", id).put("name", name).put("code", code))
        }
        prefs.edit().putString("custom_bot_templates", array.toString()).apply()
        customTemplates = items
    }
    val importCode = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val imported = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("خواندن فایل انتخاب‌شده ممکن نشد.")
                require(imported.length <= 128_000) { "حجم کد بیشتر از ۱۲۸ کیلوبایت است." }
                source = imported
                saved = false
                val target = bots.firstOrNull { it.id == selectedId }
                status = "کد فایل برای «${target?.name ?: "ربات انتخاب‌شده"}» وارد شد؛ برای اعمال، ذخیره کد را بزن."
            }.onFailure { status = "وارد کردن کد ناموفق بود: " + (it.message ?: "خطای نامشخص") }
        }
    }

    LaunchedEffect(Unit) {
        bots = withContext(Dispatchers.IO) { loadBotsWithMigration(context) }
        val storedTemplates = runCatching {
            org.json.JSONArray(prefs.getString("custom_bot_templates", "[]") ?: "[]")
        }.getOrElse { org.json.JSONArray() }
        customTemplates = (0 until storedTemplates.length()).mapNotNull { index ->
            val item = storedTemplates.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("id")
            val name = item.optString("name")
            val code = item.optString("code")
            if (id.isBlank() || name.isBlank() || code.isBlank()) null else Triple(id, name, code)
        }
        if (selectedId.isBlank()) selectedId = bots.firstOrNull()?.id.orEmpty()
        if (selectedStartBotId.isBlank()) selectedStartBotId = bots.firstOrNull()?.id.orEmpty()
    }
    LaunchedEffect(selectedId, bots) {
        if (selectedId.isNotBlank()) {
            val map = runCatching { org.json.JSONObject(prefs.getString("account_custom_codes", "{}") ?: "{}") }
                .getOrElse { org.json.JSONObject() }
            source = BotWorkspace.readScript(context, selectedId, map.optString(selectedId, ""))
            saved = false
            status = ""
            dependencyReport = ""
        } else source = ""
    }
    val selectedBot = bots.firstOrNull { it.id == selectedId }

    // Live import scan; installed wheels remain in this bot's private files directory.
    LaunchedEffect(source, selectedId) {
        dependencyPackages = emptyList()
        if (selectedId.isNotBlank() && source.isNotBlank()) {
            delay(650)
            val safeId = selectedId.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val installDir = File(context.filesDir, "bot_accounts/$safeId/python_packages")
            val report = withContext(Dispatchers.IO) {
                runCatching {
                    synchronized(PythonExecutionLock) {
                        if (!Python.isStarted()) Python.start(AndroidPlatform(context))
                        Python.getInstance().getModule("downloader")
                            .callAttr("scan_dependencies", source, installDir.absolutePath).toString()
                    }
                }.getOrNull()
            }
            val rows = report?.let { runCatching { org.json.JSONObject(it).optJSONArray("packages") }.getOrNull() }
            if (rows != null) dependencyPackages = (0 until rows.length()).mapNotNull { index ->
                val item = rows.optJSONObject(index) ?: return@mapNotNull null
                Triple(item.optString("name"), item.optString("module"), item.optBoolean("installed"))
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (en) "BOT WORKSHOP" else "کارگاه کدنویسی ربات",
            color = fg, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Text(if (en) "Choose a bot first. Every script and installed package belongs only to that bot."
            else "اول ربات مقصد را انتخاب کن. هر کد و کتابخانه فقط متعلق به همان ربات خواهد بود.",
            color = muted, fontSize = 12.sp, lineHeight = 17.sp)

        if (bots.isEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(18.dp)) {
                Text(if (en) "Connect a bot on Home first." else "ابتدا از صفحه خانه یک ربات متصل کن.",
                    color = muted, modifier = Modifier.padding(18.dp))
            }
        } else {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF202B48)),
                shape = RoundedCornerShape(22.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (en) "1 · SELECT TARGET BOT" else "۱ · انتخاب ربات مقصد",
                        color = Color(0xFFB8C5FF), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    bots.forEach { bot ->
                        val active = selectedId == bot.id
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp))
                                .background(if (active) Color(0xFF5146B8) else Color.White.copy(alpha = .07f))
                                .clickable { selectedId = bot.id }.padding(11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.SmartToy, null, tint = Color.White, modifier = Modifier.size(21.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(bot.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text("${if (bot.platform == "telegram") "Telegram" else "Rubika"} • ${if (bot.username.isNotBlank()) "@${bot.username}" else "ربات"}",
                                    color = Color.White.copy(alpha = .7f), fontSize = 10.sp)
                            }
                            if (active) Text(if (en) "SELECTED" else "انتخاب شده",
                                color = Color(0xFFD8D4FF), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F1FF)),
                shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (en) "CURRENT SCRIPT TARGET" else "مقصد فعلی کد",
                        color = Color(0xFF4D6593), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Text(selectedBot?.name ?: "—", color = Color(0xFF172D54),
                        fontSize = 18.sp, fontWeight = FontWeight.Black)
                    Text("${if (selectedBot?.platform == "telegram") "TELEGRAM" else "RUBIKA"}  •  ${if (selectedBot?.username?.isNotBlank() == true) "@${selectedBot.username}" else "BOT"}",
                        color = Color(0xFF4D6593), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (en) "Imported code, templates and the Save button below all target this bot only."
                        else "فایل واردشده، قالب انتخابی و دکمه ذخیره پایین، همگی فقط برای همین ربات هستند.",
                        color = Color(0xFF4D6593), fontSize = 10.sp, lineHeight = 15.sp)
                }
            }

            Text(if (en) "2 · IMPORT OR CHOOSE A TEMPLATE" else "۲ · وارد کردن کد یا انتخاب قالب",
                color = fg, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { importCode.launch(arrayOf("text/*", "application/octet-stream", "application/x-python")) },
                    modifier = Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(13.dp)) {
                    Icon(Icons.Filled.Folder, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (en) "Import .py file" else "ورود فایل کد")
                }
                OutlinedButton(onClick = {
                    source = ""; saved = false
                    status = if (en) "Blank editor ready for ${selectedBot?.name}." else "ویرایشگر خالی برای «${selectedBot?.name}» آماده شد."
                }, modifier = Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(13.dp)) {
                    Text(if (en) "New script" else "کد جدید")
                }
            }

            Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(if (en) "READY-MADE TEMPLATES" else "قالب‌های آماده",
                        color = fg, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(if (en) "Loading a template replaces the editor contents for the selected bot."
                        else "با انتخاب قالب، محتوای ویرایشگر برای ربات انتخاب‌شده جایگزین می‌شود.",
                        color = muted, fontSize = 10.sp)
                    val templateRows = listOf(
                        listOf("custom_reply_keyboard.py" to "پاسخ خودکار", "scheduled_publisher.py" to "زمان‌بندی"),
                        listOf("minecraft_auto_poster.py" to "ماینکرفت", "instagram_downloader.py" to "دانلودر اینستاگرام"),
                        listOf("voice_maker.py" to "VoiceMaker")
                    )
                    templateRows.forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            row.forEach { (file, label) ->
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            source = context.assets.open(file).bufferedReader().use { it.readText() }
                                            saved = false
                                            status = "قالب «$label» برای «${selectedBot?.name}» بارگذاری شد؛ هنوز ذخیره نشده است."
                                        }.onFailure { status = it.message ?: "قالب پیدا نشد." }
                                    },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 5.dp, vertical = 8.dp),
                                    shape = RoundedCornerShape(12.dp)
                                ) { Text(label, fontSize = 10.sp, maxLines = 2, lineHeight = 13.sp) }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (source.isBlank()) status = "اول کد را وارد یا در ویرایشگر بنویس، بعد آن را قالب کن."
                                else if (source.length > 128_000) status = "حجم کد بیشتر از ۱۲۸ کیلوبایت است."
                                else {
                                    newTemplateName = ""
                                    showSaveTemplateDialog = true
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Filled.Add, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("ذخیره کد به‌عنوان قالب", fontSize = 11.sp)
                        }
                    }
                    if (customTemplates.isNotEmpty()) {
                        Text(if (en) "MY TEMPLATES" else "قالب‌های من",
                            color = fg, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        customTemplates.forEach { template ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        source = template.third
                                        saved = false
                                        status = "قالب «${template.second}» برای «${selectedBot?.name}» بارگذاری شد؛ هنوز ذخیره نشده است."
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(11.dp)
                                ) {
                                    Text(template.second, maxLines = 1, fontSize = 11.sp)
                                }
                                IconButton(onClick = {
                                    persistTemplates(customTemplates.filterNot { it.first == template.first })
                                    status = "قالب «${template.second}» حذف شد."
                                }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "حذف قالب", tint = Color(0xFFE36A76))
                                }
                            }
                        }
                    }
                }
            }

            Text(if (en) "3 · EDIT SCRIPT — ${selectedBot?.name}" else "۳ · ویرایش کد برای «${selectedBot?.name}»",
                color = fg, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = source, onValueChange = { source = it; saved = false },
                modifier = Modifier.fillMaxWidth().height(300.dp),
                placeholder = { Text(if (en) "# Python bot handler" else "# کد Python ربات") },
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                shape = RoundedCornerShape(15.dp)
            )
            Button(
                onClick = {
                    if (selectedId.isBlank()) status = "یک ربات مقصد انتخاب کن."
                    else if (source.length > 128_000) status = "حجم کد بیشتر از ۱۲۸ کیلوبایت است."
                    else {
                        BotWorkspace.writeScript(context, selectedId, source)
                        saved = true
                        status = "کد با موفقیت برای «${selectedBot?.name}» ذخیره شد."
                    }
                },
                modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(14.dp)
            ) {
                Text(if (saved) "ذخیره شد برای ${selectedBot?.name}" else "ذخیره کد برای ${selectedBot?.name}",
                    fontWeight = FontWeight.Bold)
            }
            if (status.isNotBlank()) Text(status, color = if (saved) Color(0xFF16865C) else muted, fontSize = 11.sp)

            Text(if (en) "4 · PYTHON LIBRARIES" else "۴ · کتابخانه‌های Python",
                color = fg, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(if (en) "Detected from your code automatically. Each package is stored for this bot."
                else "کتابخانه‌ها از روی importهای کد شناسایی می‌شوند و نصب هرکدام مخصوص همین ربات است.",
                color = muted, fontSize = 10.sp, lineHeight = 15.sp)
            Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(15.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (en) "LIVE DEPENDENCY SCAN" else "بررسی زنده کتابخانه‌ها",
                            color = fg, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                            modifier = Modifier.weight(1f))
                        Text(if (dependencyPackages.isEmpty()) (if (source.isBlank()) "کدی نیست" else "در حال بررسی…")
                            else "${dependencyPackages.size} مورد", color = muted, fontSize = 10.sp)
                    }
                    if (dependencyPackages.isEmpty()) {
                        Text(if (en) "Add an import statement to see required packages."
                            else "با اضافه‌کردن import به کد، کتابخانه‌های لازم اینجا نمایش داده می‌شوند.",
                            color = muted, fontSize = 10.sp)
                    } else {
                        dependencyPackages.forEach { (name, module, installed) ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(name, color = fg, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                    Text("import $module", color = muted, fontSize = 9.sp)
                                }
                                if (installed) {
                                    Text(if (en) "Installed" else "نصب‌شده",
                                        color = Color(0xFF16865C), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                } else {
                                    Button(
                                        onClick = {
                                            if (name !in installingPackages) {
                                                installingPackages = installingPackages + name
                                                val safeId = selectedId.replace(Regex("[^A-Za-z0-9_-]"), "_")
                                                val installDir = File(context.filesDir, "bot_accounts/$safeId/python_packages")
                                                scope.launch {
                                                    val result = withContext(Dispatchers.IO) {
                                                        runCatching {
                                                            synchronized(PythonExecutionLock) {
                                                                if (!Python.isStarted()) Python.start(AndroidPlatform(context))
                                                                Python.getInstance().getModule("downloader")
                                                                    .callAttr("install_package", name, installDir.absolutePath).toString()
                                                            }
                                                        }.getOrElse { "نصب ناموفق بود: " + (it.message ?: it.javaClass.simpleName) }
                                                    }
                                                    packageStatus = result
                                                    installingPackages = installingPackages - name
                                                    val refreshed = withContext(Dispatchers.IO) {
                                                        runCatching {
                                                            synchronized(PythonExecutionLock) {
                                                                Python.getInstance().getModule("downloader")
                                                                    .callAttr("scan_dependencies", source, installDir.absolutePath).toString()
                                                            }
                                                        }.getOrNull()
                                                    }
                                                    val arr = refreshed?.let { runCatching { org.json.JSONObject(it).optJSONArray("packages") }.getOrNull() }
                                                    if (arr != null) dependencyPackages = (0 until arr.length()).mapNotNull { idx ->
                                                        val item = arr.optJSONObject(idx) ?: return@mapNotNull null
                                                        Triple(item.optString("name"), item.optString("module"), item.optBoolean("installed"))
                                                    }
                                                }
                                            }
                                        },
                                        enabled = name !in installingPackages && !packageBusy,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
                                        shape = RoundedCornerShape(10.dp)
                                    ) { Text(if (name in installingPackages) "…" else if (en) "Download" else "دانلود", fontSize = 10.sp) }
                                }
                            }
                            if (name != dependencyPackages.lastOrNull()?.first) Divider(color = muted.copy(alpha = .15f))
                        }
                    }
                    TextButton(onClick = {
                        dependencyPackages = emptyList()
                        scope.launch {
                            val safeId = selectedId.replace(Regex("[^A-Za-z0-9_-]"), "_")
                            val installDir = File(context.filesDir, "bot_accounts/$safeId/python_packages")
                            val refreshed = withContext(Dispatchers.IO) {
                                runCatching {
                                    synchronized(PythonExecutionLock) {
                                        if (!Python.isStarted()) Python.start(AndroidPlatform(context))
                                        Python.getInstance().getModule("downloader")
                                            .callAttr("scan_dependencies", source, installDir.absolutePath).toString()
                                    }
                                }.getOrNull()
                            }
                            val arr = refreshed?.let { runCatching { org.json.JSONObject(it).optJSONArray("packages") }.getOrNull() }
                            dependencyPackages = if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { idx ->
                                val item = arr.optJSONObject(idx) ?: return@mapNotNull null
                                Triple(item.optString("name"), item.optString("module"), item.optBoolean("installed"))
                            }
                        }
                    }, enabled = !packageBusy && installingPackages.isEmpty()) {
                        Text(if (en) "Re-scan code" else "بررسی مجدد کد", fontSize = 10.sp)
                    }
                }
            }
            OutlinedTextField(value = packageName, onValueChange = { packageName = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(if (en) "Package name (e.g. requests)" else "نام کتابخانه (مثلاً requests)") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    if (!packageName.matches(Regex("[A-Za-z0-9_.-]{1,80}"))) {
                        packageStatus = "نام کتابخانه معتبر نیست."
                    } else {
                        packageBusy = true
                        val chosenPackage = packageName.trim()
                        val safeId = selectedId.replace(Regex("[^A-Za-z0-9_-]"), "_")
                        val installDir = File(context.filesDir, "bot_accounts/$safeId/python_packages")
                        scope.launch {
                            packageStatus = withContext(Dispatchers.IO) {
                                runCatching {
                                    synchronized(PythonExecutionLock) {
                                        if (!Python.isStarted()) Python.start(AndroidPlatform(context))
                                        Python.getInstance().getModule("downloader")
                                            .callAttr("install_package", chosenPackage, installDir.absolutePath).toString()
                                    }
                                }.getOrElse { "نصب ناموفق بود: " + (it.message ?: it.javaClass.simpleName) }
                            }
                            packageBusy = false
                        }
                    }
                }, enabled = !packageBusy, modifier = Modifier.weight(1f).height(46.dp)) {
                    Text(if (packageBusy) "در حال نصب…" else "نصب کتابخانه")
                }
                OutlinedButton(onClick = {
                    packageBusy = true
                    val safeId = selectedId.replace(Regex("[^A-Za-z0-9_-]"), "_")
                    val installDir = File(context.filesDir, "bot_accounts/$safeId/python_packages")
                    scope.launch {
                        packageStatus = withContext(Dispatchers.IO) {
                            runCatching {
                                synchronized(PythonExecutionLock) {
                                    if (!Python.isStarted()) Python.start(AndroidPlatform(context))
                                    Python.getInstance().getModule("downloader")
                                        .callAttr("detect_and_install_dependencies", source, installDir.absolutePath).toString()
                                }
                            }.getOrElse { "بررسی وابستگی‌ها ناموفق بود: " + (it.message ?: it.javaClass.simpleName) }
                        }
                        val parsed = runCatching { org.json.JSONObject(packageStatus) }.getOrNull()
                        val detected = parsed?.optJSONArray("detected")
                        val installed = parsed?.optJSONArray("installed")
                        val existing = parsed?.optJSONArray("already_installed")
                        val failed = parsed?.optJSONArray("failed")
                        dependencyReport = if (detected != null) buildString {
                            append("شناسایی‌شده: ")
                            append((0 until detected.length()).joinToString(", ") { detected.optString(it) }.ifBlank { "ندارد" })
                            append("\nنصب‌شده: ")
                            append((0 until (installed?.length() ?: 0)).joinToString(", ") { installed!!.optString(it) }.ifBlank { "هیچ‌کدام" })
                            append("\nاز قبل نصب: ")
                            append((0 until (existing?.length() ?: 0)).joinToString(", ") { existing!!.optString(it) }.ifBlank { "هیچ‌کدام" })
                            if (failed != null && failed.length() > 0) {
                                append("\nناموفق:")
                                for (i in 0 until failed.length()) {
                                    val item = failed.optJSONObject(i) ?: continue
                                    append("\n• ").append(item.optString("package")).append(": ").append(item.optString("reason"))
                                }
                            }
                        } else parsed?.optString("error", packageStatus) ?: packageStatus
                        packageBusy = false
                    }
                }, enabled = !packageBusy, modifier = Modifier.weight(1f).height(46.dp)) {
                    Text(if (packageBusy) "در حال بررسی…" else "بررسی و نصب خودکار")
                }
            }
            if (packageStatus.isNotBlank() && dependencyReport.isBlank()) Text(packageStatus, color = muted, fontSize = 10.sp)
            if (dependencyReport.isNotBlank()) Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(15.dp)) {
                Column(Modifier.fillMaxWidth().padding(13.dp)) {
                    Text("گزارش وابستگی‌های «${selectedBot?.name}»", color = fg, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Text(dependencyReport, color = muted, fontSize = 11.sp, lineHeight = 16.sp)
                }
            }
        }
    }
    if (showSaveTemplateDialog) {
        AlertDialog(
            onDismissRequest = { showSaveTemplateDialog = false },
            title = { Text("ذخیره قالب جدید") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("برای کدی که در ویرایشگر است یک نام انتخاب کن. این قالب در گوشی ذخیره می‌شود و بعداً برای هر ربات قابل استفاده است.")
                    OutlinedTextField(
                        value = newTemplateName,
                        onValueChange = { newTemplateName = it },
                        singleLine = true,
                        label = { Text("نام قالب") },
                        placeholder = { Text("مثلاً ربات خوش‌آمدگویی") }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = newTemplateName.trim()
                    if (name.isBlank()) {
                        status = "نام قالب را وارد کن."
                    } else if (name.length > 32) {
                        status = "نام قالب حداکثر ۳۲ نویسه باشد."
                    } else if (customTemplates.any { it.second.equals(name, ignoreCase = true) }) {
                        status = "قالبی با این نام از قبل وجود دارد."
                    } else {
                        persistTemplates(customTemplates + Triple(UUID.randomUUID().toString(), name, source))
                        status = "قالب «$name» ذخیره شد و از بخش قالب‌های من در دسترس است."
                        showSaveTemplateDialog = false
                    }
                }) { Text("ذخیره قالب") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveTemplateDialog = false }) { Text("انصراف") }
            }
        )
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
    var files by remember { mutableStateOf(emptyList<File>()) }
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
    LaunchedEffect(refresh, selectedId) {
        files = withContext(Dispatchers.IO) {
            val downloads = directory.listFiles()?.filter { it.isFile }.orEmpty()
            val packageRoot = File(accountDirectory, "python_packages").absolutePath + File.separator
            val accountFiles = if (selectedId.isBlank()) emptyList() else accountDirectory.walkTopDown()
                .filter { file ->
                    file.isFile &&
                        !file.absolutePath.startsWith(packageRoot) &&
                        !file.absolutePath.contains(File.separator + "__pycache__" + File.separator) &&
                        !file.name.equals("bot.py", ignoreCase = true) &&
                        !file.name.equals("analytics.json", ignoreCase = true) &&
                        !file.name.startsWith("voice_maker_", ignoreCase = true) &&
                        !file.name.equals("instagram_studio_state.json", ignoreCase = true) &&
                        !file.name.endsWith(".pyc", ignoreCase = true) &&
                        !file.name.endsWith(".tmp", ignoreCase = true) &&
                        !file.name.endsWith(".tmp.whl", ignoreCase = true)
                }.toList()
            (downloads + accountFiles).distinctBy { it.absolutePath }.sortedByDescending { it.lastModified() }
        }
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
                    val rawName = fileName.ifBlank { parsed.lastPathSegment?.takeIf { it.isNotBlank() } ?: "downloaded_file" }
                    val chosenName = rawName.substringAfterLast('/').substringAfterLast('\\')
                        .filter { it.code >= 32 && it != '/' && it != '\\' }.take(120)
                        .ifBlank { "downloaded_file" }
                    require(chosenName !in setOf(".", "..")) { "نام فایل معتبر نیست." }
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
                        is Set<*> -> all.put(key, org.json.JSONArray(value.filterIsInstance<String>()))
                    }
                }
            }
            val scripts = org.json.JSONObject()
            BotVault.load(context).forEach { bot ->
                val source = BotWorkspace.readScript(context, bot.id)
                if (source.isNotBlank()) scripts.put(bot.id, source)
            }
            val backup = org.json.JSONObject().put("format", "VYRO_BACKUP_V1")
                .put("created_at", System.currentTimeMillis()).put("preferences", all).put("scripts", scripts)
            val output = context.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("فایل مقصد برای نوشتن باز نشد.")
            output.bufferedWriter().use { it.write(backup.toString(2)) }
            Toast.makeText(context, "نسخه پشتیبان تنظیمات و کدها ذخیره شد.", Toast.LENGTH_LONG).show()
        }.onFailure { Toast.makeText(context, "ذخیره پشتیبان ناموفق بود: " + it.message, Toast.LENGTH_LONG).show() }
    }
    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            val root = org.json.JSONObject(raw)
            require(root.optString("format") == "VYRO_BACKUP_V1") { "فایل پشتیبان VYRO معتبر نیست." }
            val data = root.getJSONObject("preferences")
            val scripts = root.optJSONObject("scripts") ?: org.json.JSONObject()
            val knownBotIds = BotVault.load(context).map { it.id }.toSet()
            val scriptsToRestore = mutableListOf<Pair<String, String>>()
            val scriptKeys = scripts.keys()
            while (scriptKeys.hasNext()) {
                val id = scriptKeys.next()
                val code = scripts.optString(id, "")
                require(code.length <= 128_000) { "کد پشتیبان برای یک ربات بیش از ۱۲۸ کیلوبایت است." }
                if (id in knownBotIds && code.isNotBlank()) scriptsToRestore.add(id to code)
            }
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
                    is org.json.JSONArray -> editor.putStringSet(key,
                        (0 until value.length()).map { value.optString(it) }.toSet())
                }
            }
            editor.putBoolean("service_active_0", false).putBoolean("service_running_0", false)
                .putBoolean("service_active_1", false).putBoolean("service_running_1", false)
                .remove("slot_account_id_0").remove("slot_account_id_1")
            editor.apply()
            scriptsToRestore.forEach { (id, code) -> BotWorkspace.writeScript(context, id, code) }
            Toast.makeText(context, "پشتیبان بازیابی شد؛ کدها بر اساس شناسه ربات‌ها برگردانده شدند و توکن‌ها روی گوشی باقی ماندند.", Toast.LENGTH_LONG).show()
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
        Text("VYRO · 2.3.8", color = muted, fontSize = 11.sp)
    }
}

@Composable
private fun VyroLogo() {
    Box(Modifier.size(46.dp).clip(RoundedCornerShape(15.dp))
        .background(Brush.linearGradient(listOf(Purple, Teal))), contentAlignment = Alignment.Center) {
        Text("V", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Black)
    }
}
