package com.nexus.os

import android.app.AlarmManager
import android.text.format.DateFormat
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

@Composable
private fun LockClock(style: ClockStyle, hh: String, mm: String, h: Alignment.Horizontal) {
    val nx = LocalNx.current
    Column(horizontalAlignment = h) {
        when (style) {
            ClockStyle.DOT -> {
                DotText(hh, 10.dp, nx.fg)
                Spacer(Modifier.height(14.dp))
                DotText(mm, 10.dp, nx.accent)
            }
            ClockStyle.BIG -> Text("$hh:$mm", fontSize = 88.sp, fontWeight = FontWeight.Thin, maxLines = 1)
            ClockStyle.STACK -> {
                Text(hh, fontSize = 120.sp, lineHeight = 112.sp, fontWeight = FontWeight.Bold)
                Text(mm, fontSize = 120.sp, lineHeight = 112.sp, fontWeight = FontWeight.Bold, color = nx.accent)
            }
            ClockStyle.MINI -> NT("$hh:$mm", 30, FontWeight.Medium)
        }
    }
}

@Composable
private fun RoundBtn(label: String, onClick: () -> Unit) {
    val nx = LocalNx.current
    Box(Modifier.size(56.dp).clip(CircleShape).background(nx.glassHi).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        DotText(label, 3.dp, nx.fg)
    }
}

/** Launcher-level lock screen: customisable clock, glance info, shortcuts, swipe up to unlock. */
@Composable
fun LockLayer(vm: NexusVM, act: MainActivity) {
    val nx = LocalNx.current
    val c = vm.cfg
    val ctx = LocalContext.current
    var offY by remember { mutableFloatStateOf(0f) }
    val batt by rememberBattery()
    val notif by LiveBus.notifCount.collectAsState()
    val now by rememberNow()
    val alarmT = remember {
        runCatching { ctx.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime }.getOrNull()
    }
    val wx by WeatherRepo.state.collectAsState()
    val h24 = DateFormat.is24HourFormat(ctx)
    val hh = now.format(DateTimeFormatter.ofPattern(if (h24) "HH" else "hh"))
    val mm = now.format(DateTimeFormatter.ofPattern("mm"))
    val date = now.format(DateTimeFormatter.ofPattern("EEE d MMM")).uppercase()
    val alarmS = alarmT?.let { " | ALARM " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(it)) } ?: ""
    val wxS = wx?.let { w ->
        val t = if (c.wf) (w.temp * 9f / 5f + 32f).toInt() else w.temp.toInt()
        " | $t${if (c.wf) "F" else "C"} RAIN ${w.rainNow}%"
    } ?: ""
    val h = if (c.lockLeft) Alignment.Start else Alignment.CenterHorizontally

    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { translationY = offY; alpha = (1f + offY / 900f).coerceIn(0f, 1f) }
            .background(Brush.verticalGradient(listOf(Color(0x99000000), Color(0x33000000), Color(0xCC000000))))
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { d -> offY = (offY + d).coerceAtMost(0f) },
                onDragStopped = {
                    if (offY < -300f) { vm.layer = Layer.NONE }
                    else { animate(offY, 0f, 0f, animSpec(c)) { v, _ -> offY = v } }
                },
            ),
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 28.dp, vertical = 20.dp),
            horizontalAlignment = h,
        ) {
            Spacer(Modifier.height(70.dp))
            LockClock(c.lockStyle, hh, mm, h)
            Spacer(Modifier.height(16.dp))
            NT("$date$alarmS$wxS", 13, color = nx.dim, spacing = 2.0)
            if (c.lockWidgets) {
                Spacer(Modifier.height(24.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.width(130.dp).glass(nx, 22.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DotText("${batt.pct}%", 3.dp, if (batt.charging) nx.accent else nx.fg)
                        LedBar(batt.pct / 100f, nx.fg, n = 10)
                    }
                    Column(Modifier.width(130.dp).glass(nx, 22.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DotText("$notif", 3.dp, nx.fg)
                        NT(if (LiveBus.listenerOn.value) "NOTIFICATIONS" else "NOTIF ACCESS OFF", 10, color = nx.dim, spacing = 1.0)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                RoundBtn("TC") { vm.toggleTorch() }
                DotText("SWIPE UP", 2.dp, nx.dim)
                RoundBtn("CM") { vm.layer = Layer.NONE; vm.openCamera(act) }
            }
        }
    }
}
