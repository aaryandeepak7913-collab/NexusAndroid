package com.nexus.os

import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Typeface
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class Nx(
    val cfg: Cfg, val dark: Boolean, val mono: Boolean,
    val accent: Color, val fg: Color, val dim: Color,
    val glass: Color, val glassHi: Color, val stroke: Color,
    val font: FontFamily,
)

val LocalNx = staticCompositionLocalOf<Nx> { error("Nx missing") }

@Composable
fun NexusTheme(cfg: Cfg, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val dark = when (cfg.theme) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val mono = cfg.minimal || cfg.focus == Focus.ZEN
    val fg = if (dark) Color.White else Color(0xFF111111)
    val base = if (cfg.dyn && Build.VERSION.SDK_INT >= 31)
        (if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)).primary
    else Color(cfg.accent)
    val accent = if (mono) fg else base

    val custom = remember(cfg.fontPath) {
        runCatching { FontFamily(Typeface(android.graphics.Typeface.createFromFile(cfg.fontPath))) }.getOrNull()
    }
    val font: FontFamily = when (cfg.font) {
        FontChoice.DOT -> FontFamily.Monospace
        FontChoice.GROTESK -> FontFamily.SansSerif
        FontChoice.SERIF -> FontFamily.Serif
        FontChoice.MONO -> FontFamily.Monospace
        FontChoice.CUSTOM -> custom ?: FontFamily.Default
    }
    val nx = Nx(
        cfg, dark, mono, accent, fg, fg.copy(alpha = 0.6f),
        if (dark) Color(0x66000000) else Color(0x88FFFFFF),
        if (dark) Color(0xB0000000) else Color(0xDDFFFFFF),
        fg.copy(alpha = 0.14f), font,
    )
    MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = accent) else lightColorScheme(primary = accent)) {
        CompositionLocalProvider(LocalNx provides nx, LocalContentColor provides fg) {
            ProvideTextStyle(TextStyle(fontFamily = font, color = fg)) { content() }
        }
    }
}

fun Modifier.glass(nx: Nx, r: Dp = 24.dp, hi: Boolean = false): Modifier {
    val sh = RoundedCornerShape(r)
    return this.clip(sh).background(if (hi) nx.glassHi else nx.glass).border(0.5.dp, nx.stroke, sh)
}

/** Animation preset + speed from settings, used everywhere in the UI. */
fun <T> animSpec(c: Cfg): FiniteAnimationSpec<T> = when (c.anim) {
    AnimPreset.SPRING -> spring<T>(dampingRatio = 0.62f, stiffness = 380f * c.speed)
    AnimPreset.SMOOTH -> tween<T>((420 / c.speed).toInt(), easing = FastOutSlowInEasing)
    AnimPreset.SNAPPY -> tween<T>((170 / c.speed).toInt(), easing = LinearOutSlowInEasing)
    AnimPreset.OFF -> snap<T>()
}

@Composable
fun NT(
    s: String, size: Int = 14, w: FontWeight = FontWeight.Normal,
    color: Color = LocalNx.current.fg, modifier: Modifier = Modifier,
    maxLines: Int = 1, spacing: Double = 0.0, align: TextAlign? = null,
) {
    Text(
        s, modifier, color = color, fontSize = size.sp, fontWeight = w, maxLines = maxLines,
        overflow = TextOverflow.Ellipsis, letterSpacing = spacing.sp, textAlign = align,
    )
}
