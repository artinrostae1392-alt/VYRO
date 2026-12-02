package com.vyro.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Violet = Color(0xFF7867F7)
private val Cyan = Color(0xFF42D8D0)
private val Night = Color(0xFF0B1020)
private val NightCard = Color(0xFF151D32)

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

    val background = if (darkMode) Night else Color(0xFFF4F6FC)
    val foreground = if (darkMode) Color(0xFFF7F8FF) else Color(0xFF172033)
    val muted = if (darkMode) Color(0xFF9AA6C1) else Color(0xFF758099)
    val card = if (darkMode) NightCard else Color.White

    MaterialTheme(
        colorScheme = if (darkMode) darkColorScheme(
            primary = Violet, secondary = Cyan, background = Night, surface = NightCard
        ) else lightColorScheme(
            primary = Violet, secondary = Color(0xFF159E9A),
            background = Color(0xFFF4F6FC), surface = Color.White
        )
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = background) {
            Scaffold(
                containerColor = background,
                bottomBar = {
                    NavigationBar(containerColor = card, tonalElevation = 0.dp) {
                        val labels = if (english) listOf("Home", "Bots", "Tools", "Settings")
                                     else listOf("خانه", "ربات‌ها", "ابزارها", "تنظیمات")
                        val icons = listOf(Icons.Filled.Dashboard, Icons.Filled.SmartToy,
                            Icons.Filled.Widgets, Icons.Filled.Settings)
                        labels.forEachIndexed { index, label ->
                            NavigationBarItem(
                                selected = selectedTab == index,
                                onClick = { selectedTab = index },
                                icon = { Icon(icons[index], contentDescription = label) },
                                label = { Text(label, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            ) { padding ->
                when (selectedTab) {
                    0 -> HomeScreen(padding, darkMode, english, foreground, muted, card,
                        onLanguage = { english = !english })
                    1 -> SimpleScreen(padding, if (english) "Your bots" else "ربات‌های شما",
                        if (english) "Connect and manage your Telegram bots from one place."
                        else "ربات‌های تلگرام خودت را از یک بخش متصل و مدیریت کن.",
                        Icons.Filled.SmartToy, foreground, muted, card)
                    2 -> SimpleScreen(padding, if (english) "Creative tools" else "ابزارهای هوشمند",
                        if (english) "Media, voice and music tools will live here."
                        else "ابزارهای رسانه‌ای، صدا و موسیقی در این بخش قرار می‌گیرند.",
                        Icons.Filled.Widgets, foreground, muted, card)
                    else -> SettingsScreen(padding, darkMode, english, foreground, muted, card,
                        onDark = { darkMode = it }, onLanguage = { english = !english })
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(
    padding: PaddingValues, darkMode: Boolean, english: Boolean,
    foreground: Color, muted: Color, card: Color, onLanguage: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(46.dp).clip(RoundedCornerShape(15.dp))
                        .background(Brush.linearGradient(listOf(Violet, Cyan))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null,
                        tint = Color.White, modifier = Modifier.size(25.dp))
                }
                Spacer(Modifier.width(11.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("VYRO", color = foreground, fontSize = 21.sp, fontWeight = FontWeight.Black,
                        letterSpacing = 2.sp)
                    Text(if (english) "BOT CONTROL CENTER" else "مرکز مدیریت ربات‌ها",
                        color = muted, fontSize = 10.sp, letterSpacing = 1.sp)
                }
                Surface(shape = CircleShape, color = card) {
                    Icon(Icons.Filled.NotificationsNone, contentDescription = null,
                        tint = foreground, modifier = Modifier.padding(11.dp).size(21.dp))
                }
            }
        }
        item {
            Column(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF6354E8), Color(0xFF258EAA))))
                    .padding(22.dp)
            ) {
                Text(if (english) "YOUR WORKSPACE" else "فضای کاری تو",
                    color = Color.White.copy(alpha = .78f), fontSize = 11.sp, letterSpacing = 1.4.sp)
                Spacer(Modifier.height(9.dp))
                Text(if (english) "Everything under control."
                    else "همه‌چیز، تحت کنترل تو.",
                    color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(if (english) "A fresh space for your bots and creative tools."
                    else "یک فضای تازه برای ربات‌ها و ابزارهای خلاقانه‌ات.",
                    color = Color.White.copy(alpha = .86f), fontSize = 13.sp)
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = Color.White.copy(alpha = .18f), shape = RoundedCornerShape(50)) {
                        Row(Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(7.dp).background(Cyan, CircleShape))
                            Spacer(Modifier.width(7.dp))
                            Text(if (english) "READY TO SET UP" else "آماده راه‌اندازی",
                                color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        item {
            Text(if (english) "OVERVIEW" else "نمای کلی", color = muted,
                fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard(if (english) "Bots" else "ربات‌ها", "0",
                    if (english) "Not connected" else "هنوز متصل نشده", Icons.Filled.SmartToy,
                    Violet, card, foreground, muted, Modifier.weight(1f))
                StatCard(if (english) "Tools" else "ابزارها", "04",
                    if (english) "Ready to explore" else "برای شروع آماده", Icons.Filled.Bolt,
                    Cyan, card, foreground, muted, Modifier.weight(1f))
            }
        }
        item {
            Text(if (english) "QUICK ACCESS" else "دسترسی سریع", color = muted,
                fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickRow(Icons.Filled.SmartToy, if (english) "Manage bots" else "مدیریت ربات‌ها",
                    if (english) "Connect a Telegram bot" else "اتصال ربات تلگرام",
                    Violet, card, foreground, muted)
                QuickRow(Icons.Filled.GraphicEq, if (english) "Voice studio" else "استودیوی صدا",
                    if (english) "Text and voice tools" else "ابزارهای متن و صدا",
                    Cyan, card, foreground, muted)
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (english) "A cleaner way to create." else "ساده‌تر بساز، بهتر مدیریت کن.",
                    color = foreground, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f))
                Surface(color = card, shape = CircleShape, onClick = onLanguage) {
                    Icon(Icons.Filled.Language, contentDescription = "Language",
                        tint = Violet, modifier = Modifier.padding(10.dp).size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun StatCard(
    title: String, value: String, subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector, accent: Color,
    card: Color, foreground: Color, muted: Color, modifier: Modifier = Modifier
) {
    Card(modifier = modifier, shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = card)) {
        Column(Modifier.padding(16.dp)) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(14.dp))
            Text(value, color = foreground, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text(title, color = foreground, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(3.dp))
            Text(subtitle, color = muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun QuickRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String,
    accent: Color, card: Color, foreground: Color, muted: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(19.dp))
            .background(card).padding(15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(43.dp).clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = accent)
        }
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = foreground, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(subtitle, color = muted, fontSize = 11.sp)
        }
        Text("›", color = accent, fontSize = 25.sp)
    }
}

@Composable
private fun SimpleScreen(
    padding: PaddingValues, title: String, subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    foreground: Color, muted: Color, card: Color
) {
    Column(Modifier.fillMaxSize().padding(padding).padding(24.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(82.dp).clip(RoundedCornerShape(26.dp))
            .background(Brush.linearGradient(listOf(Violet, Cyan))),
            contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(38.dp))
        }
        Spacer(Modifier.height(22.dp))
        Text(title, color = foreground, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(subtitle, color = muted, fontSize = 13.sp, textDirection = TextDirection.ContentOrRtl)
        Spacer(Modifier.height(22.dp))
        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = card)) {
            Text("در حال آماده‌سازی", color = Violet, modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                fontSize = 12.sp, fontWeight = FontWeight.Bold)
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
        Text(if (english) "Settings" else "تنظیمات",
            color = foreground, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(7.dp))
        Text(if (english) "Make VYRO feel like yours." else "ویرو را مطابق سلیقه خودت تنظیم کن.",
            color = muted, fontSize = 13.sp)
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(card).padding(17.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.DarkMode, contentDescription = null, tint = Violet)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(if (english) "Dark appearance" else "حالت شب",
                    color = foreground, fontWeight = FontWeight.SemiBold)
                Text(if (english) "Switch between light and dark" else "تغییر بین پوسته روشن و تاریک",
                    color = muted, fontSize = 11.sp)
            }
            Switch(checked = darkMode, onCheckedChange = onDark)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(card).padding(17.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Language, contentDescription = null, tint = Cyan)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(if (english) "Language" else "زبان برنامه",
                    color = foreground, fontWeight = FontWeight.SemiBold)
                Text(if (english) "English" else "فارسی",
                    color = muted, fontSize = 11.sp)
            }
            TextButtonLabel(if (english) "FA" else "EN", onLanguage)
        }
        Spacer(Modifier.height(24.dp))
        Text("VYRO  •  1.0.0", color = muted, fontSize = 11.sp)
    }
}

@Composable
private fun TextButtonLabel(label: String, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(12.dp), color = Violet.copy(alpha = .13f), onClick = onClick) {
        Text(label, color = Violet, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp), fontSize = 12.sp)
    }
}
