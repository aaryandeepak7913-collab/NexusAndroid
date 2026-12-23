package com.nexus.os

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore

val Context.store by preferencesDataStore("nexus_settings")

enum class ThemeMode { SYSTEM, DARK, LIGHT }
enum class IconStyle { ORIGINAL, MONO, DOT }
enum class FontChoice { DOT, GROTESK, SERIF, MONO, CUSTOM }
enum class AnimPreset { SPRING, SMOOTH, SNAPPY, OFF }
enum class LaunchAnim { SCALE, FADE, NONE }
enum class SortMode { AZ, ZA, USAGE, RECENT }
enum class GAction { NONE, DRAWER, NOTIFICATIONS, CONTROL, LOCK, EDIT, SETTINGS, SEARCH, TORCH, CAMERA }
enum class ClockStyle { DOT, BIG, STACK, MINI }
enum class Focus { OFF, WORK, ZEN }
enum class FolderStyle { GLASS, OUTLINE }

/** Read-only snapshot of every setting. All values live in one DataStore as strings. */
class Cfg(private val p: Preferences) {
    fun s(k: String, d: String = ""): String = p[stringPreferencesKey(k)] ?: d
    private fun f(k: String, d: Float) = s(k).toFloatOrNull() ?: d
    private fun i(k: String, d: Int) = s(k).toIntOrNull() ?: d
    private fun b(k: String, d: Boolean) = s(k).toBooleanStrictOrNull() ?: d
    private inline fun <reified E : Enum<E>> e(k: String, d: E): E {
        val v = s(k)
        return enumValues<E>().firstOrNull { it.name == v } ?: d
    }
    fun list(k: String, d: String): List<String> = s(k, d).split(",").filter { it.isNotBlank() }

    val theme get() = e("theme", ThemeMode.DARK)
    val accent: Long get() = s("accent", "FFFF3B30").toLongOrNull(16) ?: 0xFFFF3B30L
    val dyn get() = b("dyn", false)
    val iconStyle get() = e("iconStyle", IconStyle.MONO)
    val iconSize get() = f("iconSize", 54f)
    val labels get() = b("labels", false)
    val cols get() = i("cols", 4)
    val rows get() = i("rows", 5)
    val pages get() = i("pages", 2)
    val font get() = e("font", FontChoice.DOT)
    val fontPath get() = s("fontPath")
    val anim get() = e("anim", AnimPreset.SPRING)
    val speed get() = f("speed", 1f)
    val launchAnim get() = e("launchAnim", LaunchAnim.SCALE)
    val minimal get() = b("minimal", false)
    val island get() = b("island", true)
    val peek get() = b("peek", true)
    val gUp get() = e("gUp", GAction.DRAWER)
    val gDown get() = e("gDown", GAction.NOTIFICATIONS)
    val gDouble get() = e("gDouble", GAction.LOCK)
    val gPinch get() = e("gPinch", GAction.EDIT)
    val gTwoUp get() = e("gTwoUp", GAction.SEARCH)
    val gTwoDown get() = e("gTwoDown", GAction.CONTROL)
    val gLong get() = e("gLong", GAction.SETTINGS)
    val drawerCols get() = i("drawerCols", 4)
    val sort get() = e("sort", SortMode.AZ)
    val catDrawer get() = b("catDrawer", false)
    val folderStyle get() = e("folderStyle", FolderStyle.GLASS)
    val homeClock get() = b("homeClock", true)
    val clockStyle get() = e("clockStyle", ClockStyle.DOT)
    val lockStyle get() = e("lockStyle", ClockStyle.DOT)
    val lockLeft get() = b("lockLeft", false)
    val lockWidgets get() = b("lockWidgets", true)
    val lockAtWake get() = b("lockAtWake", false)
    val focus get() = e("focus", Focus.OFF)
    val focusBlock get() = list("focusBlock", "SOCIAL,GAME,VIDEO")
    val tiles get() = list("tiles", "torch,timer,focus,minimal,lock,camera,calc,alarm,dnd,settings")
    val shelf get() = list("shelf", "weather,stack,calendar")
    val stack get() = list("stack", "clock,battery,system,music")
    val homeRaw get() = s("home")
    val dockRaw get() = s("dock")
    val hiddenRaw get() = s("hidden")
    val usageRaw get() = s("usage")
    val widgetIds get() = list("awids", "").mapNotNull { it.toIntOrNull() }
    val wlat: Double? get() = s("wlat").toDoubleOrNull()
    val wlon: Double? get() = s("wlon").toDoubleOrNull()
    val wf get() = b("wf", false)
    val seeded get() = b("seeded", false)
    fun wsz(id: String) = s("wsz_$id", "M")
}

suspend fun Context.put(k: String, v: Any) {
    store.edit { it[stringPreferencesKey(k)] = v.toString() }
}

/** Zen focus forces monochrome icons. */
fun Cfg.iconEff(): IconStyle =
    if (focus == Focus.ZEN && iconStyle == IconStyle.ORIGINAL) IconStyle.MONO else iconStyle
