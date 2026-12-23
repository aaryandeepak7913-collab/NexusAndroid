package com.nexus.os

import android.app.Activity
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.concurrent.ConcurrentHashMap

data class AppInfo(val pkg: String, val cls: String, val label: String, val installed: Long, val category: Int)
data class Bounds(val x: Int, val y: Int, val w: Int, val h: Int)

fun categoryName(c: Int): String = when (c) {
    0 -> "GAME"; 1 -> "AUDIO"; 2 -> "VIDEO"; 3 -> "IMAGE"
    4 -> "SOCIAL"; 5 -> "NEWS"; 6 -> "MAPS"; 7 -> "PRODUCTIVITY"
    else -> "OTHER"
}
val ALL_CATEGORIES = listOf("SOCIAL", "GAME", "VIDEO", "AUDIO", "IMAGE", "NEWS", "MAPS", "PRODUCTIVITY", "OTHER")

fun loadApps(ctx: Context): List<AppInfo> {
    val pm = ctx.packageManager
    val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(q, 0).mapNotNull { r ->
        val ai = r.activityInfo ?: return@mapNotNull null
        if (ai.packageName == ctx.packageName) return@mapNotNull null
        val t = runCatching { pm.getPackageInfo(ai.packageName, 0).firstInstallTime }.getOrDefault(0L)
        AppInfo(ai.packageName, ai.name, r.loadLabel(pm).toString(), t, ai.applicationInfo.category)
    }.distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
}

fun Activity.launchApp(a: AppInfo, anim: LaunchAnim, b: Bounds?) {
    val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        .setComponent(ComponentName(a.pkg, a.cls))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    val opts: ActivityOptions? = when {
        anim == LaunchAnim.SCALE && b != null ->
            ActivityOptions.makeScaleUpAnimation(window.decorView, b.x, b.y, b.w, b.h)
        anim == LaunchAnim.FADE -> ActivityOptions.makeCustomAnimation(this, R.anim.nx_in, R.anim.nx_out)
        anim == LaunchAnim.NONE -> ActivityOptions.makeCustomAnimation(this, 0, 0)
        else -> null
    }
    runCatching { startActivity(i, opts?.toBundle()) }
}

// ---------- Home layout model ----------
sealed class HomeItem {
    data class App(val pkg: String) : HomeItem()
    data class Folder(val name: String, val pkgs: List<String>) : HomeItem()
}

fun HomeItem.pkgs(): List<String> = when (this) {
    is HomeItem.App -> listOf(pkg)
    is HomeItem.Folder -> pkgs
}

fun parseHome(s: String): List<HomeItem> = s.split("|").filter { it.isNotBlank() }.mapNotNull {
    when {
        it.startsWith("a:") -> HomeItem.App(it.substring(2))
        it.startsWith("f:") -> {
            val p = it.split(":", limit = 3)
            HomeItem.Folder(p.getOrElse(1) { "FOLDER" }, p.getOrElse(2) { "" }.split(",").filter { x -> x.isNotBlank() })
        }
        else -> null
    }
}

fun encodeHome(l: List<HomeItem>): String = l.joinToString("|") {
    when (it) {
        is HomeItem.App -> "a:${it.pkg}"
        is HomeItem.Folder -> "f:${it.name.replace(Regex("[:|,;]"), " ")}:${it.pkgs.joinToString(",")}"
    }
}

// ---------- Usage (4 time-of-day buckets per app, stored locally only) ----------
fun parseUsage(s: String): Map<String, IntArray> = s.split(";").mapNotNull { e ->
    val kv = e.split("=")
    if (kv.size != 2) null else {
        val a = kv[1].split(",").mapNotNull { it.toIntOrNull() }
        if (a.size == 4) kv[0] to a.toIntArray() else null
    }
}.toMap()

fun encodeUsage(m: Map<String, IntArray>): String =
    m.entries.sortedByDescending { it.value.sum() }.take(120)
        .joinToString(";") { "${it.key}=${it.value.joinToString(",")}" }

// ---------- Icons ----------
sealed class Art {
    /** kind 0 = original, 1 = themed monochrome layer (tinted), 2 = grayscale fallback */
    class Bmp(val img: ImageBitmap, val kind: Int) : Art()
    class Dots(val g: FloatArray) : Art()
}

object IconLoader {
    private val cache = ConcurrentHashMap<String, Art>()

    fun load(ctx: Context, a: AppInfo, style: IconStyle): Art {
        val key = "${a.pkg}|$style"
        cache[key]?.let { return it }
        val d: Drawable = runCatching { ctx.packageManager.getActivityIcon(ComponentName(a.pkg, a.cls)) }
            .getOrNull() ?: ctx.packageManager.defaultActivityIcon
        val mono: Drawable? =
            if (Build.VERSION.SDK_INT >= 33 && d is AdaptiveIconDrawable) d.monochrome else null
        val art: Art = when (style) {
            IconStyle.ORIGINAL -> Art.Bmp(d.render(160).asImageBitmap(), 0)
            IconStyle.MONO ->
                if (mono != null) Art.Bmp(mono.render(160).asImageBitmap(), 1)
                else Art.Bmp(d.render(160).asImageBitmap(), 2)
            IconStyle.DOT ->
                if (mono != null) Art.Dots(dots(mono.render(16, 1.5f), true))
                else Art.Dots(dots(d.render(16), false))
        }
        cache[key] = art
        return art
    }

    fun clear() = cache.clear()

    private fun Drawable.render(sz: Int, scale: Float = 1f): Bitmap {
        val b = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        c.scale(scale, scale, sz / 2f, sz / 2f)
        setBounds(0, 0, sz, sz)
        draw(c)
        return b
    }

    /** Turns an icon into a 16x16 halftone grid of dot sizes. */
    private fun dots(b: Bitmap, hasMono: Boolean): FloatArray {
        val n = b.width
        val px = IntArray(n * n)
        b.getPixels(px, 0, n, 0, 0, n, n)
        val luma = FloatArray(n * n)
        val al = FloatArray(n * n)
        var sum = 0f
        var cnt = 0f
        for (k in px.indices) {
            val c = px[k]
            val a = (c ushr 24) / 255f
            val r = (c shr 16) and 255
            val g = (c shr 8) and 255
            val bl = c and 255
            luma[k] = (0.3f * r + 0.59f * g + 0.11f * bl) / 255f
            al[k] = a
            if (a > 0.5f) { sum += luma[k]; cnt++ }
        }
        val mean = if (cnt > 0) sum / cnt else 0.5f
        return FloatArray(n * n) { k ->
            if (al[k] < 0.15f) 0f
            else if (hasMono) al[k]
            else al[k] * (0.55f + (luma[k] - mean) * 1.8f).coerceIn(0.1f, 1f)
        }
    }
}
