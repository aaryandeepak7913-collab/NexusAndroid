package com.nexus.os

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

class Live(val id: String, val glyph: String, val title: String, val sub: String, val tap: (() -> Unit)? = null)

private fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(s / 60, s % 60)
}

@Composable
fun Equalizer(on: Boolean, color: Color) {
    val t = rememberInfiniteTransition(label = "eq")
    val a by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(420), RepeatMode.Reverse), label = "a")
    val b by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(310), RepeatMode.Reverse), label = "b")
    val c by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "c")
    Canvas(Modifier.size(18.dp, 16.dp)) {
        val hs = if (on) listOf(a, b, c) else listOf(0.3f, 0.3f, 0.3f)
        hs.forEachIndexed { i, v ->
            val h = this.size.height * v
            drawRoundRectBar(color, i * 6.5f.dp.toPx(), this.size.height - h, 4.dp.toPx(), h)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRoundRectBar(c: Color, x: Float, y: Float, w: Float, h: Float) {
    drawRoundRect(c, Offset(x, y), Size(w, h), androidx.compose.ui.geometry.CornerRadius(w / 2))
}

/** Interactive Dynamic Island: shows live activities (timer, calls, media, charging, notification peeks). */
@Composable
fun IslandLayer(vm: NexusVM, act: MainActivity) {
    val c = vm.cfg
    if (!c.island) return
    val nx = LocalNx.current
    val media by LiveBus.media.collectAsState()
    val ongoing by LiveBus.ongoing.collectAsState()
    val batt by rememberBattery()
    val now by rememberNow()
    var expanded by remember { mutableStateOf(false) }
    val left = vm.timerEnd - System.currentTimeMillis() + (now.nano * 0)

    val lives = buildList {
        vm.peek?.let { p ->
            add(Live("peek", "N", p.label.uppercase(),
                p.title + if (p.text.isNotBlank()) " - ${p.text}" else "") {
                p.intent?.let { runCatching { it.send() } }; vm.peek = null
            })
        }
        if (left > 0) add(Live("timer", "T", "TIMER", fmt(left)))
        ongoing.forEach { o ->
            add(Live(o.key, if (o.call) "C" else "L", o.label.uppercase(), o.title) { o.intent?.let { runCatching { it.send() } } })
        }
        media?.let { m -> add(Live("media", "M", m.title, m.artist)) }
        if (batt.charging) add(Live("charge", "B", "CHARGING", "${batt.pct}%"))
    }
    LaunchedEffect(lives.isEmpty()) { if (lives.isEmpty()) expanded = false }

    Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 6.dp), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visible = lives.isNotEmpty(),
            enter = scaleIn(animSpec(c)) + fadeIn(),
            exit = scaleOut(animSpec(c)) + fadeOut(),
        ) {
            val onAccent = if (nx.accent.luminance() > 0.5f) Color.Black else Color.White
            Column(
                Modifier
                    .animateContentSize(animSpec(c))
                    .widthIn(min = 140.dp, max = if (expanded) 360.dp else 250.dp)
                    .clip(RoundedCornerShape(if (expanded) 32.dp else 22.dp))
                    .background(Color.Black)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!expanded && lives.isNotEmpty()) {
                    val top = lives.first()
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(22.dp).clip(CircleShape).background(nx.accent), contentAlignment = Alignment.Center) {
                            NT(top.glyph, 11, FontWeight.Bold, onAccent)
                        }
                        NT(top.title, 12, FontWeight.Medium, Color.White, Modifier.weight(1f, fill = false))
                        when {
                            top.id == "timer" -> DotText(top.sub, 2.dp, nx.accent)
                            top.id == "media" -> Equalizer(media?.playing == true, nx.accent)
                            else -> {}
                        }
                        if (lives.size > 1) NT("+${lives.size - 1}", 11, color = Color(0x99FFFFFF))
                    }
                } else {
                    lives.forEach { l ->
                        Row(
                            Modifier.fillMaxWidth().then(if (l.tap != null) Modifier.clickable { l.tap.invoke() } else Modifier),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(Modifier.size(34.dp).clip(CircleShape).background(nx.accent), contentAlignment = Alignment.Center) {
                                NT(l.glyph, 14, FontWeight.Bold, onAccent)
                            }
                            Column(Modifier.weight(1f)) {
                                NT(l.title, 13, FontWeight.SemiBold, Color.White)
                                if (l.id == "timer") DotText(l.sub, 3.dp, nx.accent, Modifier.padding(top = 4.dp))
                                else NT(l.sub, 12, color = Color(0x99FFFFFF))
                            }
                            when (l.id) {
                                "media" -> media?.let { m ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Glyph("prev", Color.White, 22.dp, Modifier.clickable { m.controller.transportControls.skipToPrevious() })
                                        Glyph(if (m.playing) "pause" else "play", Color.White, 26.dp, Modifier.clickable {
                                            if (m.playing) m.controller.transportControls.pause() else m.controller.transportControls.play()
                                        })
                                        Glyph("next", Color.White, 22.dp, Modifier.clickable { m.controller.transportControls.skipToNext() })
                                    }
                                }
                                "timer" -> Glyph("close", Color.White, 24.dp, Modifier.clickable { vm.cancelTimer() })
                                else -> {}
                            }
                        }
                    }
                }
            }
        }
    }
}
