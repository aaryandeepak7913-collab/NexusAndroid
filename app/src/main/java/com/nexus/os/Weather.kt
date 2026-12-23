package com.nexus.os

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JTextStyle
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class WxH(val hour: Int, val t: Float, val rain: Int)
data class WxD(val label: String, val hi: Float, val lo: Float, val rain: Int)
data class Wx(
    val temp: Float, val deltaY: Float?, val rainNow: Int,
    val hours: List<WxH>, val days: List<WxD>,
    val models: List<Pair<String, Float>>, val spread: Float,
)

/**
 * Mini "consensus weather": asks several free forecast models (Open-Meteo, no key, no account)
 * for the same place and averages them. Rain chance = share of models that expect rain.
 */
object WeatherRepo {
    val state = MutableStateFlow<Wx?>(null)
    val status = MutableStateFlow("idle") // idle | loading | ok | error
    private var lastKey = ""
    private var lastAt = 0L

    private const val BASE = "https://api.open-meteo.com/v1/forecast?hourly=temperature_2m,precipitation" +
        "&daily=temperature_2m_max,temperature_2m_min,precipitation_sum&past_days=1&forecast_days=7&timezone=auto&models="
    private const val FULL = "ecmwf_ifs025,gfs_seamless,icon_seamless,gem_seamless,meteofrance_seamless,jma_seamless,ukmo_seamless,cma_grapes_global,bom_access_global"
    private const val SAFE = "ecmwf_ifs025,gfs_seamless,icon_seamless,gem_seamless"

    suspend fun refresh(ctx: Context, lat: Double, lon: Double) {
        val key = "%.2f,%.2f".format(Locale.US, lat, lon)
        val now = System.currentTimeMillis()
        if (key == lastKey && now - lastAt < 25 * 60_000L && state.value != null) return
        status.value = "loading"
        val file = File(ctx.cacheDir, "wx.json")
        val res = withContext(Dispatchers.IO) { runCatching { val t = fetch(lat, lon); t to parse(t) } }
        val ok = res.getOrNull()
        if (ok != null) {
            runCatching { file.writeText(ok.first) }
            state.value = ok.second; lastKey = key; lastAt = now; status.value = "ok"
        } else {
            status.value = "error"
            if (state.value == null) withContext(Dispatchers.IO) {
                runCatching { state.value = parse(file.readText()) }
            }
        }
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        try {
            if (c.responseCode != 200) throw IOException("http ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun fetch(lat: Double, lon: Double): String {
        val u = BASE.replace("?hourly", "?latitude=$lat&longitude=$lon&hourly")
        return try { get(u + FULL) } catch (e: IOException) { get(u + SAFE) }
    }

    private fun parse(text: String): Wx {
        val j = JSONObject(text)
        val off = j.optInt("utc_offset_seconds", 0)
        val h = j.getJSONObject("hourly")
        val times = h.getJSONArray("time")
        val sfx = h.keys().asSequence().filter { it.startsWith("temperature_2m") }
            .map { it.removePrefix("temperature_2m") }.toList()
        fun vals(p: String, i: Int): List<Double> = sfx.mapNotNull { s ->
            h.optJSONArray(p + s)?.let { a -> if (i in 0 until a.length() && !a.isNull(i)) a.getDouble(i) else null }
        }
        fun rain(i: Int): Int {
            val v = vals("precipitation", i)
            return if (v.isEmpty()) 0 else (100.0 * v.count { it >= 0.1 } / v.size).roundToInt()
        }
        val nowL = LocalDateTime.ofEpochSecond(System.currentTimeMillis() / 1000, 0, ZoneOffset.ofTotalSeconds(off))
        val target = nowL.withMinute(0).withSecond(0).withNano(0).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"))
        var idx = 0
        for (i in 0 until times.length()) if (times.getString(i) == target) { idx = i; break }

        val now = vals("temperature_2m", idx)
        if (now.isEmpty()) throw IOException("no data")
        val mean = now.average()
        val sd = sqrt(now.map { (it - mean) * (it - mean) }.average()).toFloat()
        val yest = vals("temperature_2m", idx - 24)
        val models = sfx.mapNotNull { s ->
            h.optJSONArray("temperature_2m$s")?.let { a ->
                if (idx < a.length() && !a.isNull(idx)) s.removePrefix("_") to a.getDouble(idx).toFloat() else null
            }
        }
        val hours = (1..12).mapNotNull { k ->
            val i = idx + k
            if (i >= times.length()) null else {
                val t = vals("temperature_2m", i)
                if (t.isEmpty()) null else WxH(times.getString(i).substring(11, 13).toInt(), t.average().toFloat(), rain(i))
            }
        }

        val d = j.getJSONObject("daily")
        val dt = d.getJSONArray("time")
        val dSfx = d.keys().asSequence().filter { it.startsWith("temperature_2m_max") }
            .map { it.removePrefix("temperature_2m_max") }.toList()
        fun dv(p: String, i: Int): List<Double> = dSfx.mapNotNull { s ->
            d.optJSONArray(p + s)?.let { a -> if (i in 0 until a.length() && !a.isNull(i)) a.getDouble(i) else null }
        }
        val today = nowL.toLocalDate().toString()
        var d0 = 0
        for (i in 0 until dt.length()) if (dt.getString(i) == today) { d0 = i; break }
        val days = (0 until 7).mapNotNull { k ->
            val i = d0 + k
            val hi = dv("temperature_2m_max", i)
            val lo = dv("temperature_2m_min", i)
            if (i >= dt.length() || hi.isEmpty() || lo.isEmpty()) null else {
                val pr = dv("precipitation_sum", i)
                val chance = if (pr.isEmpty()) 0 else (100.0 * pr.count { it >= 1.0 } / pr.size).roundToInt()
                val lbl = if (k == 0) "TODAY" else LocalDate.parse(dt.getString(i)).dayOfWeek
                    .getDisplayName(JTextStyle.SHORT, Locale.getDefault()).uppercase()
                WxD(lbl, hi.average().toFloat(), lo.average().toFloat(), chance)
            }
        }
        return Wx(
            mean.toFloat(), if (yest.isEmpty()) null else (mean - yest.average()).toFloat(),
            (0..2).maxOf { rain(idx + it) }, hours, days, models, sd,
        )
    }
}

private fun Float.u(f: Boolean): Int = (if (f) this * 9f / 5f + 32f else this).roundToInt()
private fun Float.du(f: Boolean): Float = if (f) this * 9f / 5f else this

@Composable
fun WeatherWidget() {
    val nx = LocalNx.current
    val c = nx.cfg
    val ctx = LocalContext.current
    val act = ctx as? MainActivity
    val wx by WeatherRepo.state.collectAsState()
    val st by WeatherRepo.status.collectAsState()
    val lat = c.wlat
    val lon = c.wlon
    val owner = LocalLifecycleOwner.current
    val app = ctx.applicationContext
    LaunchedEffect(lat, lon, owner) {
        if (lat != null && lon != null) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                WeatherRepo.refresh(app, lat, lon)
                delay(if (WeatherRepo.status.value == "error") 120_000L else 1_800_000L)
            }
        }
    }
    val f = c.wf
    val w = wx
    if (lat == null || lon == null) {
        Column(Modifier.fillMaxWidth().clickable { act?.requestLocation() }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DotText("WEATHER", 4.dp, nx.fg)
            NT("TAP TO USE YOUR APPROXIMATE LOCATION", 11, color = nx.dim, maxLines = 2, spacing = 1.0)
        }
        return
    }
    if (w == null) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DotText(if (st == "error") "OFFLINE" else "LOADING", 4.dp, nx.fg)
            NT(if (st == "error") "COULD NOT REACH THE FORECAST MODELS" else "ASKING THE MODELS", 11, color = nx.dim, spacing = 1.0)
        }
        return
    }
    val pager = rememberPagerState { 4 }
    Column {
        HorizontalPager(pager, Modifier.fillMaxWidth().height(150.dp)) { p ->
            when (p) {
                0 -> NowCard(w, f)
                1 -> HourlyCard(w, f)
                2 -> WeekCard(w, f)
                else -> ModelsCard(w, f)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
            for (i in 0 until 4) {
                Box(Modifier.padding(horizontal = 3.dp).size(if (i == pager.currentPage) 7.dp else 5.dp).clip(CircleShape)
                    .background(if (i == pager.currentPage) nx.accent else nx.fg.copy(alpha = 0.25f)))
            }
        }
    }
}

@Composable
private fun NowCard(w: Wx, f: Boolean) {
    val nx = LocalNx.current
    val d = w.deltaY?.du(f)
    val dTxt = if (d == null) "--" else (if (d >= 0) "+" else "-") + "%.1f".format(Locale.US, kotlin.math.abs(d))
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column {
            Row(verticalAlignment = Alignment.Top) {
                DotText(w.temp.u(f).toString(), 8.dp, nx.fg)
                NT(if (f) " F" else " C", 14, FontWeight.Medium, nx.dim)
            }
            Spacer(Modifier.height(10.dp))
            NT("$dTxt VS YESTERDAY", 11, color = nx.dim, spacing = 1.5)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NT("CHANCE OF RAIN", 10, color = nx.dim, spacing = 1.5)
            DotText("${w.rainNow}%", 4.dp, nx.accent)
            LedBar(w.rainNow / 100f, nx.accent, Modifier.width(96.dp), n = 10)
        }
    }
}

@Composable
private fun HourlyCard(w: Wx, f: Boolean) {
    val nx = LocalNx.current
    if (w.hours.isEmpty()) return
    val lo = w.hours.minOf { it.t }
    val hi = w.hours.maxOf { it.t }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        NT("NEXT 12 HOURS  ${lo.u(f)} - ${hi.u(f)}", 10, color = nx.dim, spacing = 1.5)
        Canvas(Modifier.fillMaxWidth().height(70.dp)) {
            val step = this.size.width / w.hours.size
            w.hours.forEachIndexed { i, hr ->
                val x = (i + 0.5f) * step
                val y = if (hi - lo < 0.5f) this.size.height * 0.4f
                else this.size.height * 0.1f + (1f - (hr.t - lo) / (hi - lo)) * this.size.height * 0.5f
                drawCircle(nx.fg, 4.5f, Offset(x, y))
                val bh = this.size.height * 0.28f * (hr.rain / 100f)
                drawRoundRect(nx.accent, Offset(x - 3f, this.size.height - bh), Size(6f, max(bh, 2f)), CornerRadius(3f))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            w.hours.forEach { NT("%02d".format(it.hour), 9, color = nx.dim, modifier = Modifier.weight(1f), align = TextAlign.Center) }
        }
    }
}

@Composable
private fun WeekCard(w: Wx, f: Boolean) {
    val nx = LocalNx.current
    if (w.days.isEmpty()) return
    val gLo = w.days.minOf { it.lo }
    val gHi = w.days.maxOf { it.hi }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceBetween) {
        w.days.forEach { dd ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
                NT(dd.label.take(3), 9, color = nx.dim)
                Canvas(Modifier.width(8.dp).height(62.dp)) {
                    drawRoundRect(nx.fg.copy(alpha = 0.1f), Offset.Zero, this.size, CornerRadius(4f))
                    val span = max(gHi - gLo, 1f)
                    val top = (1f - (dd.hi - gLo) / span) * this.size.height
                    val bot = (1f - (dd.lo - gLo) / span) * this.size.height
                    drawRoundRect(nx.fg, Offset(0f, top), Size(this.size.width, max(bot - top, 8f)), CornerRadius(4f))
                }
                NT("${dd.hi.u(f)}", 10, FontWeight.SemiBold)
                NT("${dd.lo.u(f)}", 10, color = nx.dim)
                NT("${dd.rain}%", 9, color = nx.accent)
            }
        }
    }
}

@Composable
private fun ModelsCard(w: Wx, f: Boolean) {
    val nx = LocalNx.current
    val sp = w.spread.du(f)
    val label = when { sp < 1f -> "HIGH"; sp < 2.5f -> "MEDIUM"; else -> "LOW" }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        NT("CONSENSUS OF ${w.models.size} MODELS", 10, color = nx.dim, spacing = 1.5)
        if (w.models.isNotEmpty()) {
            val lo = w.models.minOf { it.second }
            val hi = w.models.maxOf { it.second }
            Canvas(Modifier.fillMaxWidth().height(44.dp)) {
                val span = max(hi - lo, 0.5f)
                val y = this.size.height / 2
                drawLine(nx.fg.copy(alpha = 0.15f), Offset(8f, y), Offset(this.size.width - 8f, y), 2f)
                w.models.forEach { m ->
                    val x = 8f + (m.second - lo) / span * (this.size.width - 16f)
                    drawCircle(nx.fg.copy(alpha = 0.6f), 6f, Offset(x, y))
                }
                val mx = 8f + (w.temp - lo) / span * (this.size.width - 16f)
                drawCircle(nx.accent, 11f, Offset(min(max(mx, 8f), this.size.width - 8f), y))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            DotText(label, 3.dp, nx.fg)
            NT("AGREEMENT  +/-%.1f".format(Locale.US, sp), 10, color = nx.dim, spacing = 1.0)
        }
    }
}
