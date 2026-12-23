package com.nexus.os

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// 5x7 dot-matrix glyphs, rows separated by '/'
private val RAW = mapOf(
    '0' to ".###./#...#/#..##/#.#.#/##..#/#...#/.###.",
    '1' to "..#../.##../..#../..#../..#../..#../.###.",
    '2' to ".###./#...#/....#/...#./..#../.#.../#####",
    '3' to "#####/...#./..#../...#./....#/#...#/.###.",
    '4' to "...#./..##./.#.#./#..#./#####/...#./...#.",
    '5' to "#####/#..../####./....#/....#/#...#/.###.",
    '6' to "..##./.#.../#..../####./#...#/#...#/.###.",
    '7' to "#####/....#/...#./..#../.#.../.#.../.#...",
    '8' to ".###./#...#/#...#/.###./#...#/#...#/.###.",
    '9' to ".###./#...#/#...#/.####/....#/...#./.##..",
    'A' to ".###./#...#/#...#/#####/#...#/#...#/#...#",
    'B' to "####./#...#/#...#/####./#...#/#...#/####.",
    'C' to ".###./#...#/#..../#..../#..../#...#/.###.",
    'D' to "####./#...#/#...#/#...#/#...#/#...#/####.",
    'E' to "#####/#..../#..../####./#..../#..../#####",
    'F' to "#####/#..../#..../####./#..../#..../#....",
    'G' to ".###./#...#/#..../#.###/#...#/#...#/.###.",
    'H' to "#...#/#...#/#...#/#####/#...#/#...#/#...#",
    'I' to ".###./..#../..#../..#../..#../..#../.###.",
    'J' to "..###/...#./...#./...#./...#./#..#./.##..",
    'K' to "#...#/#..#./#.#../##.../#.#../#..#./#...#",
    'L' to "#..../#..../#..../#..../#..../#..../#####",
    'M' to "#...#/##.##/#.#.#/#.#.#/#...#/#...#/#...#",
    'N' to "#...#/##..#/#.#.#/#..##/#...#/#...#/#...#",
    'O' to ".###./#...#/#...#/#...#/#...#/#...#/.###.",
    'P' to "####./#...#/#...#/####./#..../#..../#....",
    'Q' to ".###./#...#/#...#/#...#/#.#.#/#..#./.##.#",
    'R' to "####./#...#/#...#/####./#.#../#..#./#...#",
    'S' to ".####/#..../#..../.###./....#/....#/####.",
    'T' to "#####/..#../..#../..#../..#../..#../..#..",
    'U' to "#...#/#...#/#...#/#...#/#...#/#...#/.###.",
    'V' to "#...#/#...#/#...#/#...#/#...#/.#.#./..#..",
    'W' to "#...#/#...#/#...#/#.#.#/#.#.#/##.##/#...#",
    'X' to "#...#/#...#/.#.#./..#../.#.#./#...#/#...#",
    'Y' to "#...#/#...#/.#.#./..#../..#../..#../..#..",
    'Z' to "#####/....#/...#./..#../.#.../#..../#####",
    ' ' to "...../...../...../...../...../...../.....",
    ':' to "...../..#../..#../...../..#../..#../.....",
    '-' to "...../...../...../#####/...../...../.....",
    '.' to "...../...../...../...../...../..#../..#..",
    '+' to "...../..#../..#../#####/..#../..#../.....",
    '%' to "##..#/##..#/...#./..#../.#.../#..##/#..##",
    '/' to "....#/....#/...#./..#../.#.../#..../#....",
)
private val GLYPHS: Map<Char, List<String>> = RAW.mapValues { it.value.split("/") }

/** Nothing-style dot-matrix text. Characters at index >= accentFrom use the accent colour. */
@Composable
fun DotText(
    text: String, dot: Dp, color: Color, modifier: Modifier = Modifier,
    off: Color = color.copy(alpha = 0.07f), accent: Color = color, accentFrom: Int = Int.MAX_VALUE,
) {
    val t = text.uppercase()
    val n = t.length.coerceAtLeast(1)
    Canvas(modifier.size(dot * (n * 6 - 1), dot * 7)) {
        val d = dot.toPx()
        t.forEachIndexed { ci, ch ->
            val rows = GLYPHS[ch] ?: GLYPHS[' ']!!
            val col = if (ci >= accentFrom) accent else color
            for (y in 0 until 7) for (x in 0 until 5) {
                val on = rows[y][x] == '#'
                drawCircle(if (on) col else off, d * 0.4f, Offset((ci * 6 + x + 0.5f) * d, (y + 0.5f) * d))
            }
        }
    }
}

/** A row of LED dots, lit up to [frac]. */
@Composable
fun LedBar(frac: Float, color: Color, modifier: Modifier = Modifier, n: Int = 20) {
    Canvas(modifier.fillMaxWidth().height(10.dp)) {
        val step = this.size.width / n
        for (i in 0 until n) {
            val lit = i < (frac.coerceIn(0f, 1f) * n)
            drawCircle(if (lit) color else color.copy(alpha = 0.1f), step * 0.3f, Offset((i + 0.5f) * step, this.size.height / 2))
        }
    }
}

/** Tiny vector glyphs for media/transport controls. */
@Composable
fun Glyph(kind: String, color: Color, sz: Dp = 24.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(sz)) {
        val w = this.size.width
        val h = this.size.height
        fun tri(x0: Float, x1: Float): Path = Path().apply {
            moveTo(x0, h * 0.22f); lineTo(x1, h * 0.5f); lineTo(x0, h * 0.78f); close()
        }
        when (kind) {
            "play" -> drawPath(tri(w * 0.28f, w * 0.86f), color)
            "pause" -> {
                drawRoundRect(color, Offset(w * 0.2f, h * 0.18f), Size(w * 0.2f, h * 0.64f), CornerRadius(3f))
                drawRoundRect(color, Offset(w * 0.6f, h * 0.18f), Size(w * 0.2f, h * 0.64f), CornerRadius(3f))
            }
            "next" -> {
                drawPath(tri(w * 0.14f, w * 0.7f), color)
                drawRoundRect(color, Offset(w * 0.74f, h * 0.22f), Size(w * 0.12f, h * 0.56f), CornerRadius(2f))
            }
            "prev" -> {
                drawRoundRect(color, Offset(w * 0.14f, h * 0.22f), Size(w * 0.12f, h * 0.56f), CornerRadius(2f))
                drawPath(Path().apply {
                    moveTo(w * 0.86f, h * 0.22f); lineTo(w * 0.3f, h * 0.5f); lineTo(w * 0.86f, h * 0.78f); close()
                }, color)
            }
            else -> { // close
                drawLine(color, Offset(w * 0.25f, h * 0.25f), Offset(w * 0.75f, h * 0.75f), 4f, StrokeCap.Round)
                drawLine(color, Offset(w * 0.75f, h * 0.25f), Offset(w * 0.25f, h * 0.75f), 4f, StrokeCap.Round)
            }
        }
    }
}

private val GRAY = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/** One app icon in the active icon pack (original / monochrome / dot-matrix halftone). */
@Composable
fun AppIcon(app: AppInfo, size: Dp, style: IconStyle, modifier: Modifier = Modifier) {
    val nx = LocalNx.current
    val ctx = LocalContext.current
    val art by produceState<Art?>(null, app.pkg, style) {
        value = withContext(Dispatchers.Default) { IconLoader.load(ctx, app, style) }
    }
    val shape = if (style == IconStyle.ORIGINAL) RoundedCornerShape(size * 0.24f) else CircleShape
    val plate = if (style == IconStyle.ORIGINAL) Modifier
    else Modifier.background(if (nx.dark) Color(0xFF111111) else Color(0xFFF2F2F2)).border(0.5.dp, nx.stroke, CircleShape)
    Box(modifier.size(size).clip(shape).then(plate), contentAlignment = Alignment.Center) {
        when (val a = art) {
            is Art.Bmp -> Image(
                a.img, null,
                Modifier.fillMaxSize().then(if (a.kind == 1) Modifier.scale(1.3f) else Modifier),
                colorFilter = when (a.kind) { 1 -> ColorFilter.tint(nx.fg); 2 -> GRAY; else -> null },
            )
            is Art.Dots -> Canvas(Modifier.fillMaxSize().padding(size * 0.12f)) {
                val n = 16
                val cell = this.size.width / n
                for (i in 0 until n * n) {
                    val v = a.g[i]
                    if (v > 0.02f) drawCircle(
                        nx.fg.copy(alpha = 0.35f + 0.65f * v), cell * 0.46f * v.coerceAtLeast(0.25f),
                        Offset((i % n + 0.5f) * cell, (i / n + 0.5f) * cell),
                    )
                }
            }
            null -> {}
        }
    }
}
