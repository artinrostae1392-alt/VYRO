package com.vyro.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private val Violet = Color(0xFF7867F7)
private val Cyan = Color(0xFF42D8D0)
private val Night = Color(0xFF0B1020)
private val NightCard = Color(0xFF151D32)

private data class BotTemplate(
    val id: String, val titleFa: String, val titleEn: String,
    val descFa: String, val descEn: String, val icon: ImageVector,
    val tint: Color, val featuresFa: List<String>, val featuresEn: List<String>
)

private data class LibraryItem(
    val name: String, val version: String, val description: String,
    val descriptionEn: String, val category: String, val url: String
)

private val templates = listOf(
    BotTemplate("multi", "ربات چندکاره", "All-in-one bot",
        "دانلود رسانه، ابزارهای صوتی و مدیریت پیام‌ها در یک ربات.",
        "Media downloads, audio tools and message utilities in one bot.",
        Icons.Filled.SmartToy, Violet,
        listOf("منوی چندبخشی", "دانلود رسانه", "ابزارهای صوتی", "قابل گسترش"),
        listOf("Multi-section menu", "Media downloads", "Audio tools", "Extensible setup")),
    BotTemplate("instagram", "دانلودر اینستاگرام", "Instagram downloader",
        "قالبی برای دریافت لینک پست و ریلز عمومی و ارسال رسانه.",
        "A starter flow for public post and reel links.",
        Icons.Filled.VideoLibrary, Color(0xFFE879A7),
        listOf("دریافت لینک", "نمایش وضعیت پردازش", "ارسال فایل خروجی"),
        listOf("Link input", "Processing status", "Send output media")),
    BotTemplate("voice", "سازنده ویس", "Voice maker",
        "تبدیل متن به گفتار و ارسال خروجی صوتی در تلگرام.",
        "Convert text to speech and send an audio reply.",
        Icons.Filled.Mic, Cyan,
        listOf("دریافت متن", "انتخاب زبان", "ساخت فایل صوتی"),
        listOf("Text input", "Language selection", "Generate audio")),
    BotTemplate("music", "تشخیص آهنگ", "Music recognition",
        "دریافت فایل صوتی یا ویدئو و تلاش برای شناسایی موسیقی.",
        "Accept audio or video and attempt music recognition.",
        Icons.Filled.MusicNote, Color(0xFFFFB454),
        listOf("استخراج صدا", "شناسایی با سرویس بیرونی", "نمایش نتیجه"),
        listOf("Audio extraction", "External recognition API", "Show match")),
    BotTemplate("poster", "ارسال خودکار محتوا", "Auto poster",
        "قالب زمان‌بندی و ارسال محتوا به کانال یا گروه.",
        "A starter template for scheduled channel or group posts.",
        Icons.Filled.AutoAwesome, Color(0xFF65A7FF),
        listOf("متن و رسانه", "زمان‌بندی ارسال", "مدیریت مقصد"),
        listOf("Text and media", "Post scheduling", "Destination management"))
)

private val libraries = listOf(
    LibraryItem("OkHttp", "4.12.0", "ارتباط شبکه‌ای و درخواست‌های HTTP", "HTTP networking and requests",
        "شبکه", "https://central.sonatype.com/artifact/com.squareup.okhttp3/okhttp"),
    LibraryItem("Retrofit", "2.11.0", "ساخت ارتباط API به شکل ساخت‌یافته", "Type-safe API client",
        "شبکه", "https://central.sonatype.com/artifact/com.squareup.retrofit2/retrofit"),
    LibraryItem("Gson", "2.11.0", "خواندن و نوشتن داده‌های JSON", "JSON serialization and parsing",
        "داده", "https://central.sonatype.com/artifact/com.google.code.gson/gson"),
    LibraryItem("Room", "2.6.1", "ذخیره‌سازی محلی اطلاعات برنامه", "Local database storage",
        "داده", "https://developer.android.com/jetpack/androidx/releases/room"),
    LibraryItem("DataStore", "1.1.1", "ذخیره امن‌تر تنظیمات برنامه", "Modern preferences storage",
        "داده", "https://developer.android.com/jetpack/androidx/releases/datastore"),
    LibraryItem("WorkManager", "2.10.0", "اجرای کارهای پس‌زمینه زمان‌بندی‌شده", "Reliable background work",
        "ابزار", "https://developer.android.com/jetpack/androidx/releases/work")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { VyroApp() }
    }
}

@Composable
private fun VyroApp() {
    var darkMode by remember { mutableStateOf(true) }
    var english by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedTemplate by remember { mutableStateOf("") }
    var selectedPlatform by remember { mutableStateOf("telegram") }

    val background = if (darkMode) Night else Color(0xFFF4F6FC)
    val foreground = if (darkMode) Color(0xFFF7F8FF) else Color(0xFF172033)
    val muted = if (darkMode) Color(0xFF9AA6C1) else Color(0xFF758099)
    val card = if (darkMode) NightCard else Color.White

    MaterialTheme(
        colorScheme = if (darkMode) darkColorScheme(primary = Violet, secondary = Cyan,
            background = Night, surface = NightCard)
        else lightColorScheme(primary = Violet, secondary = Color(0xFF159E9A),
            background = Color(0xFFF4F6FC), surface = Color.White)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = background) {
            Scaffold(
                containerColor = background,
                bottomBar = {
                    NavigationBar(containerColor = card, tonalElevation = 0.dp) {
                        val labels = if (english) listOf("Home", "Templates", "Libraries", "Bots", "Settings")
                                     else listOf("خانه", "قالب‌ها", "کتابخانه‌ها", "ربات‌ها", "تنظیمات")
                        val icons = listOf(Icons.Filled.Dashboard, Icons.Filled.Extension,
                            Icons.Filled.LibraryBooks, Icons.Filled.SmartToy, Icons.Filled.Settings)
                        labels.forEachIndexed { index, label ->
                            NavigationBarItem(selected = selectedTab == index,
                                onClick = { selectedTab = index },
                                icon = { Icon(icons[index], contentDescription = label) },
                                label = { Text(label, fontSize = 10.sp, maxLines = 1) })
                        }
                    }
                }
            ) { padding ->
                when (selectedTab) {
                    0 -> HomeScreen(padding, english, foreground, muted, card,
                        selectedTemplate, onTemplates = { selectedTab = 1 },
                        onLibraries = { selectedTab = 2 })
                    1 -> TemplatesScreen(padding, english, foreground, muted, card,
                        selectedTemplate, selectedPlatform,
                        onPlatform = { selectedPlatform = it }, onSelect = { selectedTemplate = it })
                    2 -> LibrariesScreen(padding, english, foreground, muted, card)
                    3 -> BotsScreen(padding, english, foreground, muted, card, selectedPlatform, selectedTemplate,
                        onPlatform = { selectedPlatform = it })
                    else -> SettingsScreen(padding, darkMode, english, foreground, muted, card,
                        onDark = { darkMode = it }, onLanguage = { english = !english })
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(
    padding: PaddingValues, english: Boolean, foreground: Color, muted: Color, card: Color,
    selectedTemplate: String, onTemplates: () -> Unit, onLibraries: () -> Unit
) {
    LazyColumn(Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(17.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                VyroMark()
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text("VYRO", color = foreground, fontSize = 21.sp, fontWeight = FontWeight.Black,
                        letterSpacing = 2.sp)
                    Text(if (english) "BOT STUDIO" else "استودیوی ساخت ربات",
                        color = muted, fontSize = 10.sp, letterSpacing = 1.sp)
                }
                Surface(shape = CircleShape, color = card) {
                    Icon(Icons.Filled.NotificationsNone, null, tint = foreground,
                        modifier = Modifier.padding(11.dp).size(21.dp))
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF6354E8), Color(0xFF258EAA))))
                .padding(21.dp)) {
                Text(if (english) "CREATE WITHOUT THE COMPLEXITY" else "ساخت ربات، بدون پیچیدگی",
                    color = Color.White.copy(alpha = .8f), fontSize = 10.sp, letterSpacing = 1.sp)
                Spacer(Modifier.height(9.dp))
                Text(if (english) "Your bots. Your rules." else "ربات‌های تو، با سلیقه تو.",
                    color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(7.dp))
                Text(if (english) "Start with a ready-made template, then customize it."
                    else "با یک قالب آماده شروع کن و بعد آن را مطابق نیازت تغییر بده.",
                    color = Color.White.copy(alpha = .9f), fontSize = 12.sp)
                Spacer(Modifier.height(16.dp))
                Button(onClick = onTemplates, colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White, contentColor = Color(0xFF5144C9))) {
                    Text(if (english) "Explore templates" else "دیدن قالب‌های آماده",
                        fontWeight = FontWeight.Bold)
                }
            }
        }
        item {
            Text(if (english) "WORKSPACE" else "فضای کاری", color = muted,
                fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            Spacer(Modifier.height(9.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                OverviewCard(if (english) "Templates" else "قالب‌ها", "05",
                    Icons.Filled.Extension, Violet, card, foreground, muted, Modifier.weight(1f))
                OverviewCard(if (english) "Libraries" else "کتابخانه‌ها", "06",
                    Icons.Filled.LibraryBooks, Cyan, card, foreground, muted, Modifier.weight(1f))
            }
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(card).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CheckCircle, null, tint = Cyan)
                    Spacer(Modifier.width(8.dp))
                    Text(if (english) "Selected template" else "قالب انتخاب‌شده",
                        color = foreground, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
                Text(if (selectedTemplate.isBlank())
                    if (english) "No template selected yet" else "هنوز قالبی انتخاب نکرده‌ای"
                    else templates.firstOrNull { it.id == selectedTemplate }?.let {
                        if (english) it.titleEn else it.titleFa
                    } ?: selectedTemplate, color = muted, fontSize = 13.sp)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onTemplates, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Extension, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (english) "Templates" else "قالب‌ها")
                }
                OutlinedButton(onClick = onLibraries, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Download, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (english) "Libraries" else "کتابخانه‌ها")
                }
            }
        }
    }
}

@Composable
private fun TemplatesScreen(
    padding: PaddingValues, english: Boolean, foreground: Color, muted: Color, card: Color,
    selectedTemplate: String, selectedPlatform: String,
    onPlatform: (String) -> Unit, onSelect: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = templates.filter {
        query.isBlank() || it.titleFa.contains(query, true) || it.titleEn.contains(query, true)
    }
    LazyColumn(Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ScreenHeading(if (english) "Ready-made templates" else "قالب‌های آماده",
                if (english) "Choose a starting point for your bot."
                else "برای تلگرام یا روبیکا یک قالب انتخاب کن.", foreground, muted)
        }
        item { PlatformPicker(selectedPlatform, english, foreground, card, onPlatform) }
        item {
            OutlinedTextField(value = query, onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                placeholder = { Text(if (english) "Search templates" else "جست‌وجوی قالب") },
                shape = RoundedCornerShape(16.dp))
        }
        items(filtered, key = { it.id }) { template ->
            TemplateCard(template, english, foreground, muted, card,
                selectedTemplate == template.id, selectedPlatform = selectedPlatform,
                onSelect = { onSelect(template.id) })
        }
        item {
            Text(if (english)
                "Selecting a template saves your choice in this screen. Bot execution and API connections are added in the next development stage."
                else "انتخاب قالب فعلاً انتخابت را در برنامه ثبت می‌کند. اجرای واقعی ربات و اتصال API در مرحله بعد توسعه اضافه می‌شود.",
                color = muted, fontSize = 11.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun TemplateCard(
    template: BotTemplate, english: Boolean, foreground: Color, muted: Color, card: Color,
    selected: Boolean, selectedPlatform: String, onSelect: () -> Unit
) {
    Card(shape = RoundedCornerShape(21.dp), colors = CardDefaults.cardColors(containerColor = card)) {
        Column(Modifier.padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(47.dp).clip(RoundedCornerShape(15.dp))
                    .background(template.tint.copy(alpha = .15f)), contentAlignment = Alignment.Center) {
                    Icon(template.icon, null, tint = template.tint, modifier = Modifier.size(25.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (english) template.titleEn else template.titleFa,
                        color = foreground, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(if (english) "${platformLabel(selectedPlatform)} bot template" else "قالب ربات ${platformLabel(selectedPlatform)}",
                        color = muted, fontSize = 10.sp)
                }
                if (selected) Icon(Icons.Filled.CheckCircle, null, tint = Cyan)
            }
            Spacer(Modifier.height(10.dp))
            Text(if (english) template.descEn else template.descFa,
                color = muted, fontSize = 12.sp, lineHeight = 18.sp)
            Spacer(Modifier.height(10.dp))
            template.featuresFa.take(3).forEachIndexed { index, feature ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(5.dp).background(template.tint, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Text(if (english) template.featuresEn[index] else feature,
                        color = foreground, fontSize = 11.sp)
                }
                Spacer(Modifier.height(4.dp))
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = onSelect, modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(containerColor = if (selected) Color(0xFF168D83) else Violet)) {
                Text(if (selected) if (english) "Selected" else "انتخاب شده"
                    else if (english) "Use this template" else "انتخاب این قالب")
            }
        }
    }
}

@Composable
private fun LibrariesScreen(
    padding: PaddingValues, english: Boolean, foreground: Color, muted: Color, card: Color
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val filtered = libraries.filter { query.isBlank() ||
        it.name.contains(query, true) || it.category.contains(query, true) }
    LazyColumn(Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        item {
            ScreenHeading(if (english) "Libraries & extensions" else "کتابخانه‌ها و افزونه‌ها",
                if (english) "Useful Android libraries from their official sources."
                else "کتابخانه‌های کاربردی اندروید با لینک منبع رسمی.", foreground, muted)
        }
        item {
            OutlinedTextField(value = query, onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                placeholder = { Text(if (english) "Search libraries" else "جست‌وجوی کتابخانه") },
                shape = RoundedCornerShape(16.dp))
        }
        items(filtered, key = { it.name }) { lib ->
            Card(shape = RoundedCornerShape(19.dp), colors = CardDefaults.cardColors(containerColor = card)) {
                Column(Modifier.padding(15.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp))
                            .background(Cyan.copy(alpha = .13f)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Code, null, tint = Cyan)
                        }
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Text(lib.name, color = foreground, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text("v${lib.version}  •  ${if (english) lib.category else when(lib.category) {
                                "شبکه" -> "شبکه"; "داده" -> "داده"; else -> "ابزار"
                            }}", color = muted, fontSize = 10.sp)
                        }
                        Surface(color = Violet.copy(alpha = .12f), shape = RoundedCornerShape(9.dp)) {
                            Text(if (english) "Open source" else "متن‌باز",
                                color = Violet, fontSize = 9.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                        }
                    }
                    Spacer(Modifier.height(9.dp))
                    Text(if (english) lib.descriptionEn else lib.description,
                        color = muted, fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(lib.url)))
                    }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                        Icon(Icons.Filled.Download, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(if (english) "Get from official source" else "دریافت از منبع رسمی")
                    }
                }
            }
        }
        item {
            Text(if (english)
                "These are developer dependencies, not plug-ins installed into a running bot. The button opens the official artifact or documentation page; adding a library to the app requires a code/build update."
                else "این‌ها کتابخانه‌های توسعه اندروید هستند، نه افزونه‌هایی که مستقیماً روی ربات فعال شوند. دکمه دریافت صفحه رسمی کتابخانه را باز می‌کند؛ اضافه‌کردن آن به خود برنامه نیازمند تغییر کد و ساخت نسخه جدید است.",
                color = muted, fontSize = 11.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun PlatformPicker(
    selected: String, english: Boolean, foreground: Color, card: Color,
    onSelect: (String) -> Unit
) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(card).padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("telegram" to "Telegram", "rubika" to "Rubika").forEach { (id, label) ->
            val active = selected == id
            Surface(
                modifier = Modifier.weight(1f).clickable { onSelect(id) },
                shape = RoundedCornerShape(12.dp),
                color = if (active) Violet else Color.Transparent
            ) {
                Text(
                    text = if (english) label else if (id == "telegram") "تلگرام" else "روبیکا",
                    color = if (active) Color.White else foreground,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 12.dp),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

private fun platformLabel(id: String): String =
    if (id == "rubika") "Rubika" else "Telegram"

@Composable
private fun BotsScreen(
    padding: PaddingValues, english: Boolean, foreground: Color, muted: Color, card: Color,
    selectedPlatform: String, selectedTemplate: String, onPlatform: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bots by remember { mutableStateOf(emptyList<SavedBot>()) }
    var botName by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var chatId by remember { mutableStateOf("") }
    var testMessage by remember { mutableStateOf(if (english) "VYRO test message" else "پیام آزمایشی VYRO") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        bots = withContext(Dispatchers.IO) { BotVault.load(context) }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ScreenHeading(
                if (english) "Bot manager" else "مدیریت ربات‌ها",
                if (english) "Connect and manage Telegram and Rubika bots."
                else "ربات‌های تلگرام و روبیکا را متصل و مدیریت کن.",
                foreground, muted
            )
        }
        item { PlatformPicker(selectedPlatform, english, foreground, card, onPlatform) }
        item {
            Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = card)) {
                Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(if (english) "Connect a bot" else "اتصال ربات جدید",
                        color = foreground, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = botName, onValueChange = { botName = it },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(if (english) "Display name" else "نام دلخواه ربات") }
                    )
                    OutlinedTextField(
                        value = token, onValueChange = { token = it.trim() },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text(if (english) "Bot token" else "توکن ربات") },
                        supportingText = { Text(if (english) "Token is encrypted on this device." else "توکن روی همین دستگاه رمزگذاری می‌شود.") }
                    )
                    Button(
                        onClick = {
                            if (token.isBlank()) {
                                status = if (english) "Enter a bot token first." else "ابتدا توکن ربات را وارد کن."
                            } else {
                                busy = true
                                status = if (english) "Checking token…" else "در حال بررسی توکن…"
                                val candidate = token
                                val platform = selectedPlatform
                                val customName = botName
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        runCatching { BotApi.verify(platform, candidate) }
                                    }
                                    result.onSuccess { identity ->
                                        val saved = SavedBot(
                                            id = UUID.randomUUID().toString(),
                                            platform = platform,
                                            name = customName.ifBlank { identity.displayName },
                                            username = identity.username,
                                            token = candidate,
                                            templateId = selectedTemplate
                                        )
                                        val updated = bots.filterNot {
                                            it.platform == platform && it.token == candidate
                                        } + saved
                                        withContext(Dispatchers.IO) { BotVault.save(context, updated) }
                                        bots = updated
                                        token = ""
                                        botName = ""
                                        status = if (english) "Bot connected and saved securely."
                                            else "ربات تأیید شد و به‌صورت رمزگذاری‌شده ذخیره شد."
                                    }.onFailure { error ->
                                        status = error.message ?: if (english) "Connection failed." else "اتصال ناموفق بود."
                                    }
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(13.dp)
                    ) {
                        Text(if (busy) if (english) "Please wait…" else "کمی صبر کن…"
                            else if (english) "Verify & connect" else "بررسی و اتصال")
                    }
                    if (status.isNotBlank()) {
                        Text(status, color = if (status.contains("ذخیره شد") || status.contains("saved securely") || status.contains("sent")) Cyan else muted,
                            fontSize = 12.sp, lineHeight = 18.sp)
                    }
                }
            }
        }
        item {
            Text(if (english) "Connected ${platformLabel(selectedPlatform)} bots"
                else "ربات‌های ${platformLabel(selectedPlatform)}",
                color = foreground, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        val visibleBots = bots.filter { it.platform == selectedPlatform }
        if (visibleBots.isEmpty()) {
            item {
                Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = card)) {
                    Text(if (english) "No connected bots on this platform yet."
                        else "هنوز رباتی برای این پلتفرم متصل نکرده‌ای.",
                        color = muted, modifier = Modifier.padding(16.dp), fontSize = 12.sp)
                }
            }
        }
        items(visibleBots, key = { it.id }) { bot ->
            Card(shape = RoundedCornerShape(19.dp), colors = CardDefaults.cardColors(containerColor = card)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(bot.name, color = foreground, fontWeight = FontWeight.Bold)
                            Text(if (bot.username.isNotBlank()) "@${bot.username}" else platformLabel(bot.platform),
                                color = muted, fontSize = 11.sp)
                            Text(if (bot.templateId.isBlank()) (if (english) "No template selected" else "بدون قالب")
                                else templates.firstOrNull { it.id == bot.templateId }?.let {
                                    if (english) it.titleEn else it.titleFa
                                } ?: bot.templateId, color = Violet, fontSize = 10.sp)
                        }
                        TextButton(onClick = {
                            val updated = bots.filterNot { it.id == bot.id }
                            bots = updated
                            scope.launch { withContext(Dispatchers.IO) { BotVault.save(context, updated) } }
                        }) { Text(if (english) "Remove" else "حذف", color = Color(0xFFE36B78)) }
                    }
                    OutlinedTextField(
                        value = chatId, onValueChange = { chatId = it },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(if (english) "Destination chat ID" else "شناسه چت مقصد") }
                    )
                    OutlinedTextField(
                        value = testMessage, onValueChange = { testMessage = it },
                        modifier = Modifier.fillMaxWidth(), minLines = 2,
                        label = { Text(if (english) "Message" else "متن پیام") }
                    )
                    OutlinedButton(
                        onClick = {
                            busy = true
                            status = if (english) "Sending…" else "در حال ارسال…"
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching { BotApi.sendText(bot.platform, bot.token, chatId.trim(), testMessage) }
                                }
                                status = result.fold(
                                    { if (english) "Test message sent." else it },
                                    { it.message ?: if (english) "Send failed." else "ارسال ناموفق بود." }
                                )
                                busy = false
                            }
                        },
                        enabled = !busy && chatId.isNotBlank() && testMessage.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (english) "Send test message" else "ارسال پیام آزمایشی")
                    }
                }
            }
        }
        item {
            Text(
                if (english) "VYRO currently verifies bot tokens and sends test messages. It does not yet run custom update handlers continuously. Always-on automation needs a server; Android may stop background work."
                else "در این نسخه، ویرو توکن را بررسی می‌کند و پیام آزمایشی می‌فرستد؛ هنوز پردازش دائمی پیام‌های ورودی و اجرای ۲۴ ساعته قالب‌ها پیاده‌سازی نشده است. برای فعالیت همیشگی به سرور نیاز داری.",
                color = muted, fontSize = 11.sp, lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun SettingsScreen(
    padding: PaddingValues, darkMode: Boolean, english: Boolean,
    foreground: Color, muted: Color, card: Color,
    onDark: (Boolean) -> Unit, onLanguage: () -> Unit
) {
    Column(Modifier.fillMaxSize().padding(padding).padding(20.dp)) {
        ScreenHeading(if (english) "Settings" else "تنظیمات",
            if (english) "Make VYRO feel like yours." else "ویرو را مطابق سلیقه خودت تنظیم کن.",
            foreground, muted)
        Spacer(Modifier.height(22.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(19.dp)).background(card).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.DarkMode, null, tint = Violet)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (english) "Dark mode" else "حالت شب", color = foreground, fontWeight = FontWeight.SemiBold)
                Text(if (english) "Switch light/dark appearance" else "تغییر پوسته روشن و تاریک",
                    color = muted, fontSize = 11.sp)
            }
            Switch(checked = darkMode, onCheckedChange = onDark)
        }
        Spacer(Modifier.height(11.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(19.dp)).background(card).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Language, null, tint = Cyan)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (english) "Language" else "زبان برنامه", color = foreground, fontWeight = FontWeight.SemiBold)
                Text(if (english) "English" else "فارسی", color = muted, fontSize = 11.sp)
            }
            TextButton(onClick = onLanguage) { Text(if (english) "فارسی" else "English") }
        }
        Spacer(Modifier.height(22.dp))
        Text("VYRO  •  1.1.0", color = muted, fontSize = 11.sp)
    }
}

@Composable
private fun OverviewCard(
    title: String, value: String, icon: ImageVector, accent: Color,
    card: Color, foreground: Color, muted: Color, modifier: Modifier = Modifier
) {
    Card(modifier, shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = card)) {
        Column(Modifier.padding(15.dp)) {
            Icon(icon, null, tint = accent)
            Spacer(Modifier.height(10.dp))
            Text(value, color = foreground, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Text(title, color = muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ScreenHeading(title: String, subtitle: String, foreground: Color, muted: Color) {
    Column {
        Text(title, color = foreground, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(5.dp))
        Text(subtitle, color = muted, fontSize = 12.sp, lineHeight = 18.sp,
            style = TextStyle(textDirection = androidx.compose.ui.text.style.TextDirection.ContentOrRtl))
    }
}

@Composable
private fun VyroMark() {
    Box(Modifier.size(45.dp).clip(RoundedCornerShape(15.dp))
        .background(Brush.linearGradient(listOf(Violet, Cyan))),
        contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(24.dp))
    }
}
