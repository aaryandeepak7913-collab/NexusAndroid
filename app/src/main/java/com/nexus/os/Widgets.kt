package com.nexus.os

import android.app.ActivityManager
import android.appwidget.AppWidgetManager
import android.os.Environment
import android.os.StatFs
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.time.format.TextStyle as JTextStyle

val WIDGET_IDS = listOf("weather", "clock", "battery", "system", "calendar", "music")

@Composable
fun WidgetCard(modifier: Modifier = Modifier, minH: Dp = 0.dp, content: @Composable BoxScope.() -> Unit) {
    val nx = LocalNx.current
    Box(modifier.fillMaxWidth().heightIn(min = minH).glass(nx, 28.dp).padding(16.dp), content = content)
}

@Composable
fun ClockWidget(style: ClockStyle, modifier: Modifier = Modifier, big: Boolean = false) {
    val nx = LocalNx.current
    val now by rememberNow()
    val h24 = DateFormat.is24HourFormat(LocalContext.current)
    val hh = now.format(DateTimeFormatter.ofPattern(if (h24) "HH" else "hh"))
    val mm = now.format(DateTimeFormatter.ofPattern("mm"))
    val date = now.format(DateTimeFormatter.ofPattern("EEE d MMM")).uppercase()
    Column(modifier) {
        when (style) {
            ClockStyle.DOT -> DotText("$hh:$mm", if (big) 9.dp else 6.dp, nx.fg, accent = nx.accent, accentFrom = 3)
            ClockStyle.BIG -> Text("$hh:$mm", fontSize = if (big) 96.sp else 62.sp, fontWeight = FontWeight.Thin, maxLines = 1)
            ClockStyle.STACK -> {
                val fs = if (big) 110.sp else 48.sp
                Text(hh, fontSize = fs, lineHeight = fs, fontWeight = FontWeight.Bold)
                Text(mm, fontSize = fs, lineHeight = fs, fontWeight = FontWeight.Bold, color = nx.accent)
            }
            ClockStyle.MINI -> NT("$hh:$mm", if (big) 40 else 22, FontWeight.Medium)
        }
        Spacer(Modifier.height(6.dp))
        NT(date, 12, color = nx.dim, spacing = 2.0)
    }
}

@Composable
fun BatteryWidget() {
    val nx = LocalNx.current
    val b by rememberBattery()
    val temp = "%.1f".format(b.temp)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            DotText("${b.pct}%", 5.dp, nx.fg)
            NT(if (b.charging) "CHARGING" else "BATTERY", 11, color = if (b.charging) nx.accent else nx.dim, spacing = 2.0)
        }
        LedBar(b.pct / 100f, if (b.pct <= 15 && !b.charging) Color(0xFFFF3B30) else nx.fg)
        NT("$temp °C", 11, color = nx.dim)
    }
}

@Composable
fun SystemWidget() {
    val nx = LocalNx.current
    val ctx = LocalContext.current
    var ram by remember { mutableFloatStateOf(0f) }
    var disk by remember { mutableFloatStateOf(0f) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val mi = ActivityManager.MemoryInfo()
                ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
                ram = 1f - mi.availMem.toFloat() / mi.totalMem.coerceAtLeast(1)
                val st = StatFs(Environment.getDataDirectory().path)
                disk = 1f - st.availableBytes.toFloat() / st.totalBytes.coerceAtLeast(1)
                delay(5000)
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            NT("RAM", 12, spacing = 2.0); NT("${(ram * 100).toInt()}%", 12, color = nx.dim)
        }
        LedBar(ram, nx.accent)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            NT("STORAGE", 12, spacing = 2.0); NT("${(disk * 100).toInt()}%", 12, color = nx.dim)
        }
        LedBar(disk, nx.fg)
    }
}

@Composable
fun CalendarWidget() {
    val nx = LocalNx.current
    val now by rememberNow()
    val ym = YearMonth.from(now)
    val today = now.dayOfMonth
    val first = ym.atDay(1).dayOfWeek.value - 1
    val days = ym.lengthOfMonth()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column {
            DotText(today.toString().padStart(2, '0'), 6.dp, nx.accent)
            Spacer(Modifier.height(10.dp))
            DotText(now.month.getDisplayName(JTextStyle.SHORT, Locale.getDefault()), 3.dp, nx.fg)
        }
        Canvas(Modifier.size(126.dp, 108.dp)) {
            val cw = this.size.width / 7
            val ch = this.size.height / 6
            for (i in 0 until 42) {
                val d = i - first + 1
                val c = Offset((i % 7 + 0.5f) * cw, (i / 7 + 0.5f) * ch)
                when {
                    d == today -> drawCircle(nx.accent, cw * 0.38f, c)
                    d in 1..days -> drawCircle(nx.fg.copy(alpha = 0.6f), cw * 0.2f, c)
                    else -> drawCircle(nx.fg.copy(alpha = 0.08f), cw * 0.14f, c)
                }
            }
        }
    }
}

@Composable
fun MusicWidget() {
    val nx = LocalNx.current
    val m by LiveBus.media.collectAsState()
    val on by LiveBus.listenerOn.collectAsState()
    val info = m
    if (info == null) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DotText("NO MEDIA", 3.dp, nx.fg)
            NT(if (on) "PLAY SOMETHING" else "ENABLE NOTIFICATION ACCESS IN SETTINGS", 11, color = nx.dim, maxLines = 2)
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            info.art?.let {
                Image(it.asImageBitmap(), null, Modifier.size(64.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                NT(info.title, 15, FontWeight.SemiBold)
                NT(info.artist, 12, color = nx.dim)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    Glyph("prev", nx.fg, 26.dp, Modifier.clickable { info.controller.transportControls.skipToPrevious() })
                    Glyph(if (info.playing) "pause" else "play", nx.accent, 26.dp, Modifier.clickable {
                        if (info.playing) info.controller.transportControls.pause() else info.controller.transportControls.play()
                    })
                    Glyph("next", nx.fg, 26.dp, Modifier.clickable { info.controller.transportControls.skipToNext() })
                }
            }
        }
    }
}

@Composable
fun WidgetById(id: String) {
    val nx = LocalNx.current
    when (id) {
        "clock" -> ClockWidget(nx.cfg.clockStyle)
        "battery" -> BatteryWidget()
        "system" -> SystemWidget()
        "calendar" -> CalendarWidget()
        "music" -> MusicWidget()
        "weather" -> WeatherWidget()
    }
}

/** Swipeable stack of widgets (Smart Stack). */
@Composable
fun WidgetStack(ids: List<String>) {
    val nx = LocalNx.current
    if (ids.isEmpty()) return
    val st = rememberPagerState { ids.size }
    Column {
        HorizontalPager(st, Modifier.fillMaxWidth().height(132.dp)) { p ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) { WidgetById(ids[p]) }
        }
        if (ids.size > 1) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
                ids.indices.forEach { i ->
                    Box(Modifier.padding(horizontal = 3.dp).size(if (i == st.currentPage) 7.dp else 5.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .then(Modifier.androidBg(if (i == st.currentPage) nx.accent else nx.fg.copy(alpha = 0.25f))))
                }
            }
        }
    }
}

private fun Modifier.androidBg(c: Color): Modifier = this.then(Modifier.background(c))

/** A real Android AppWidget hosted through AppWidgetHost. */
@Composable
fun HostedWidget(act: MainActivity, id: Int, modifier: Modifier = Modifier) {
    val info = remember(id) { AppWidgetManager.getInstance(act).getAppWidgetInfo(id) } ?: return
    val h = with(LocalDensity.current) { info.minHeight.toDp() }.coerceIn(80.dp, 360.dp)
    AndroidView(
        factory = { ctx -> act.host.createView(ctx, id, info) },
        modifier = modifier.fillMaxWidth().height(h).clip(RoundedCornerShape(24.dp)),
    )
}
