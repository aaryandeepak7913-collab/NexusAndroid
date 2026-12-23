package com.nexus.os

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

class TileDef(val id: String, val short: String, val label: String)

val TILE_DEFS = listOf(
    TileDef("torch", "TC", "TORCH"), TileDef("timer", "TM", "TIMER"), TileDef("focus", "FC", "FOCUS"),
    TileDef("minimal", "MN", "MINIMAL"), TileDef("lock", "LK", "LOCK"), TileDef("camera", "CM", "CAMERA"),
    TileDef("calc", "CA", "CALC"), TileDef("alarm", "AL", "ALARM"), TileDef("dnd", "DN", "SOUND"),
    TileDef("settings", "ST", "SETTINGS"),
)

private fun Context.open(action: String) {
    runCatching { startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(
    short: String, label: String, on: Boolean, modifier: Modifier = Modifier,
    onLong: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val nx = LocalNx.current
    val bg by animateColorAsState(if (on) nx.accent else nx.fg.copy(alpha = 0.1f), label = "tile")
    val fgc = if (on) (if (nx.accent.luminance() > 0.5f) Color.Black else Color.White) else nx.fg
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp)).background(bg)
                .combinedClickable(onClick = onClick, onLongClick = onLong),
            contentAlignment = Alignment.Center,
        ) { DotText(short, 3.dp, fgc) }
        NT(label, 10, color = nx.dim, modifier = Modifier.padding(top = 4.dp), spacing = 1.0, align = TextAlign.Center)
    }
}

@Composable
private fun SliderCard(label: String, v: Float, enabled: Boolean = true, onTapDisabled: () -> Unit = {}, onChange: (Float) -> Unit) {
    val nx = LocalNx.current
    Column(
        Modifier.fillMaxWidth().glass(nx, 28.dp)
            .then(if (!enabled) Modifier.clickable(onClick = onTapDisabled) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            NT(label, 11, color = nx.dim, spacing = 2.0)
            NT(if (enabled) "${(v * 100).roundToInt()}%" else "TAP TO ALLOW", 11, color = nx.accent)
        }
        Slider(
            v, onChange, enabled = enabled,
            colors = SliderDefaults.colors(thumbColor = nx.fg, activeTrackColor = nx.accent, inactiveTrackColor = nx.fg.copy(alpha = 0.2f)),
        )
    }
}

/** iOS-style Control Centre built from things a launcher is allowed to do. */
@Composable
fun ControlLayer(vm: NexusVM, act: MainActivity) {
    val nx = LocalNx.current
    val c = vm.cfg
    val ctx = LocalContext.current
    val am = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    var vol by remember { mutableFloatStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol) }
    val canWrite = Settings.System.canWrite(ctx)
    var bright by remember {
        mutableFloatStateOf(runCatching { Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f))
    }
    val media by LiveBus.media.collectAsState()
    var drag by remember { mutableFloatStateOf(0f) }
    val none = remember { MutableInteractionSource() }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
            .clickable(interactionSource = none, indication = null) { vm.layer = Layer.NONE }
            .pointerInput(Unit) {
                detectVerticalDragGestures(onDragStart = { drag = 0f }, onDragEnd = { drag = 0f }) { _, d ->
                    drag += d
                    if (drag < -180f) { drag = 0f; vm.layer = Layer.NONE }
                }
            },
    ) {
        Column(
            Modifier.statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 70.dp, bottom = 24.dp)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f).glass(nx, 28.dp).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Tile("WF", "WI-FI", false, Modifier.weight(1f)) {
                            ctx.open(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS)
                        }
                        Tile("BT", "BLUETOOTH", false, Modifier.weight(1f)) { ctx.open(Settings.ACTION_BLUETOOTH_SETTINGS) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Tile("AP", "AIRPLANE", false, Modifier.weight(1f)) { ctx.open(Settings.ACTION_AIRPLANE_MODE_SETTINGS) }
                        Tile("DT", "DATA", false, Modifier.weight(1f)) { ctx.open(Settings.ACTION_WIRELESS_SETTINGS) }
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight().glass(nx, 28.dp).padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    val m = media
                    if (m == null) {
                        Column { DotText("NO", 3.dp, nx.fg); Spacer(Modifier.height(6.dp)); DotText("MEDIA", 3.dp, nx.dim) }
                        NT("PLAY SOMETHING", 10, color = nx.dim, spacing = 1.0)
                    } else {
                        Column {
                            NT(m.title, 14, FontWeight.SemiBold, maxLines = 2)
                            NT(m.artist, 11, color = nx.dim)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Glyph("prev", nx.fg, 24.dp, Modifier.clickable { m.controller.transportControls.skipToPrevious() })
                            Glyph(if (m.playing) "pause" else "play", nx.accent, 28.dp, Modifier.clickable {
                                if (m.playing) m.controller.transportControls.pause() else m.controller.transportControls.play()
                            })
                            Glyph("next", nx.fg, 24.dp, Modifier.clickable { m.controller.transportControls.skipToNext() })
                        }
                    }
                }
            }

            SliderCard("VOLUME", vol) {
                vol = it
                am.setStreamVolume(AudioManager.STREAM_MUSIC, (it * maxVol).roundToInt(), 0)
            }
            SliderCard("BRIGHTNESS", bright, canWrite, onTapDisabled = {
                runCatching {
                    act.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                }
            }) {
                bright = it
                runCatching {
                    Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                    Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (it * 255).roundToInt().coerceIn(1, 255))
                }
            }

            val defs = c.tiles.mapNotNull { id -> TILE_DEFS.firstOrNull { it.id == id } }
            Column(Modifier.fillMaxWidth().glass(nx, 28.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                defs.chunked(4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { d ->
                            val mod = Modifier.weight(1f)
                            when (d.id) {
                                "torch" -> Tile(d.short, d.label, vm.torch, mod) { vm.toggleTorch() }
                                "timer" -> Tile(d.short, d.label, vm.timerEnd > 0, mod, onLong = { vm.cancelTimer() }) { vm.startTimer(5) }
                                "focus" -> Tile(d.short, c.focus.name, c.focus != Focus.OFF, mod) { vm.cycleFocus() }
                                "minimal" -> Tile(d.short, d.label, c.minimal, mod) { vm.save("minimal", !c.minimal) }
                                "lock" -> Tile(d.short, d.label, false, mod) { vm.layer = Layer.NONE; vm.lockNow() }
                                "camera" -> Tile(d.short, d.label, false, mod) { vm.layer = Layer.NONE; vm.openCamera(act) }
                                "calc" -> Tile(d.short, d.label, false, mod) {
                                    runCatching {
                                        act.startActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                }
                                "alarm" -> Tile(d.short, d.label, false, mod) { ctx.open(AlarmClock.ACTION_SHOW_ALARMS) }
                                "dnd" -> Tile(d.short, d.label, false, mod) { ctx.open(Settings.ACTION_SOUND_SETTINGS) }
                                "settings" -> Tile(d.short, d.label, false, mod) { vm.layer = Layer.SETTINGS }
                                else -> Spacer(mod)
                            }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}
