package com.vyro.app

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private val Purple = Color(0xFF7867F7)
private val Teal = Color(0xFF35C9C2)
private val DarkBg = Color(0xFF0B1020)
private val DarkCard = Color(0xFF151D32)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { VyroApp() }
    }
}

@Composable
private fun VyroApp() {
    var dark by remember { mutableStateOf(true) }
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
                val labels = if (english) listOf("Home", "Code", "Files", "Settings")
                    else listOf("خانه", "کدنویسی", "فایل‌ها", "تنظیمات")
                val icons = listOf(Icons.Filled.Home, Icons.Filled.Code, Icons.Filled.Folder, Icons.Filled.Settings)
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

    LaunchedEffect(Unit) { bots = withContext(Dispatchers.IO) { BotVault.load(context) } }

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
                        Switch(checked = bot.enabled, onCheckedChange = { enabled ->
                            persist(bots.map { if (it.id == bot.id) it.copy(enabled = enabled) else it })
                        })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.PowerSettingsNew, null, tint = if (bot.enabled) Teal else muted,
                            modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(if (en) if (bot.enabled) "Marked active" else "Stopped" else if (bot.enabled) "فعال در فهرست" else "خاموش",
                            color = muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { persist(bots.filterNot { it.id == bot.id }) }) {
                            Icon(Icons.Filled.Delete, null, tint = Color(0xFFE36B78), modifier = Modifier.size(16.dp))
                            Text(if (en) "Remove" else "حذف", color = Color(0xFFE36B78))
                        }
                    }
                }
            }
        }
        item {
            Text(if (en)
                "Important: the switch currently saves the bot's enabled/disabled state in VYRO. Incoming-message automation and 24/7 execution are not implemented yet."
                else "نکته مهم: کلید روشن/خاموش فعلاً وضعیت فعال یا غیرفعال را در برنامه ذخیره می‌کند؛ دریافت و پاسخ خودکار به پیام‌ها و اجرای ۲۴ساعته هنوز پیاده‌سازی نشده است.",
                color = muted, fontSize = 11.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun CodeScreen(padding: PaddingValues, en: Boolean, fg: Color, muted: Color, card: Color) {
    val context = LocalContext.current
    var platform by remember { mutableStateOf("telegram") }
    var source by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }
    LaunchedEffect(platform) {
        source = context.getSharedPreferences("vyro_editor", Context.MODE_PRIVATE)
            .getString("code_$platform", "") ?: ""
        saved = false
    }
    Column(Modifier.fillMaxSize().padding(padding).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (en) "Code editor" else "ویرایشگر کد", color = fg, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Text(if (en) "Write and save your bot source." else "کد اختصاصی رباتت را بنویس و ذخیره کن.",
            color = muted, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(card).padding(4.dp)) {
            listOf("telegram" to "Telegram", "rubika" to "Rubika").forEach { (id, label) ->
                val active = platform == id
                Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .background(if (active) Purple else Color.Transparent).clickable { platform = id }
                    .padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                    Text(if (en) label else if (id == "telegram") "تلگرام" else "روبیکا",
                        color = if (active) Color.White else fg, fontSize = 13.sp)
                }
            }
        }
        OutlinedTextField(value = source, onValueChange = { source = it; saved = false },
            modifier = Modifier.fillMaxWidth().weight(1f), placeholder = {
                Text(if (en) "// Write your bot code here…" else "// کد رباتت را اینجا بنویس…")
            }, textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
            shape = RoundedCornerShape(15.dp))
        Button(onClick = {
            context.getSharedPreferences("vyro_editor", Context.MODE_PRIVATE).edit()
                .putString("code_$platform", source).apply()
            saved = true
        }, modifier = Modifier.fillMaxWidth()) { Text(if (saved) (if (en) "Saved" else "ذخیره شد")
            else if (en) "Save code" else "ذخیره کد") }
        Text(if (en)
            "The editor stores source text locally. It does not compile or execute this code yet."
            else "این ویرایشگر متن کد را روی گوشی ذخیره می‌کند؛ اجرای مستقیم یا کامپایل کد هنوز در این نسخه وجود ندارد.",
            color = muted, fontSize = 11.sp, lineHeight = 16.sp)
    }
}

@Composable
private fun FilesScreen(padding: PaddingValues, en: Boolean, fg: Color, muted: Color, card: Color) {
    val context = LocalContext.current
    var url by remember { mutableStateOf("") }
    var fileName by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("") }
    val directory = remember { context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        ?: File(context.filesDir, "downloads") }
    val files = remember(refresh) { directory.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty() }

    Column(Modifier.fillMaxSize().padding(padding).padding(18.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Text(if (en) "Downloaded files" else "فایل‌های دانلودشده", color = fg, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Text(if (en) "Files saved by VYRO appear here." else "فایل‌هایی که VYRO در پوشه دانلودهای خودش ذخیره کند، اینجا نمایش داده می‌شوند.",
            color = muted, fontSize = 12.sp)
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

private fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
}

@Composable
private fun SettingsScreen(padding: PaddingValues, dark: Boolean, en: Boolean,
    fg: Color, muted: Color, card: Color, onDark: (Boolean) -> Unit, onLanguage: () -> Unit) {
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
        Text("VYRO · 1.3.0", color = muted, fontSize = 11.sp)
    }
}

@Composable
private fun VyroLogo() {
    Box(Modifier.size(46.dp).clip(RoundedCornerShape(15.dp))
        .background(Brush.linearGradient(listOf(Purple, Teal))), contentAlignment = Alignment.Center) {
        Text("V", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Black)
    }
}
