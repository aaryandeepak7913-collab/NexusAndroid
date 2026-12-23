package com.nexus.os

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalTime

enum class Layer { NONE, DRAWER, CONTROL, SETTINGS, LOCK }

/** src: "drawer" | "home" | "dock" | "folder" | "shelf"; idx = index in the home list (for home/folder). */
class MenuTarget(val app: AppInfo, val src: String, val idx: Int = -1)

class NexusVM(private val app: Application) : AndroidViewModel(app) {
    var cfg by mutableStateOf(Cfg(emptyPreferences()))
    var loaded = false
    var apps by mutableStateOf<List<AppInfo>>(emptyList())

    var layer by mutableStateOf(Layer.NONE)
    var edit by mutableStateOf(false)
    var openFolder by mutableIntStateOf(-1)
    var menu by mutableStateOf<MenuTarget?>(null)
    var folderPick by mutableStateOf<AppInfo?>(null)
    var picker by mutableStateOf(false)
    var selected by mutableIntStateOf(-1)
    var query by mutableStateOf("")
    var focusSearch by mutableStateOf(false)
    var homeTick by mutableIntStateOf(0)
    var contacts by mutableStateOf(false)
    var timerEnd by mutableLongStateOf(0L)
    var torch by mutableStateOf(false)
    var peek by mutableStateOf<NotifInfo?>(null)

    init {
        viewModelScope.launch {
            app.store.data.collect { cfg = Cfg(it); loaded = true; seedIfNeeded() }
        }
        viewModelScope.launch {
            LiveBus.peek.collectLatest { n ->
                if (n != null && cfg.peek) { peek = n; delay(4500); if (peek?.key == n.key) peek = null }
            }
        }
        refreshApps()
    }

    fun refreshApps() {
        viewModelScope.launch {
            val l = withContext(Dispatchers.IO) { IconLoader.clear(); loadApps(app) }
            apps = l
            seedIfNeeded()
        }
    }

    // ---------- derived ----------
    val home: List<HomeItem> by derivedStateOf { parseHome(cfg.homeRaw) }
    val dockPkgs: List<String> by derivedStateOf { cfg.dockRaw.split(",").filter { it.isNotBlank() } }
    val hidden: Set<String> by derivedStateOf { cfg.hiddenRaw.split(",").filter { it.isNotBlank() }.toSet() }
    val usage: Map<String, IntArray> by derivedStateOf { parseUsage(cfg.usageRaw) }
    val byPkg: Map<String, AppInfo> by derivedStateOf { apps.associateBy { it.pkg } }

    /** Apps allowed by hidden list + focus profile. */
    val visible: List<AppInfo> by derivedStateOf {
        val block = if (cfg.focus == Focus.OFF) emptySet() else cfg.focusBlock.toSet()
        val allow = if (cfg.focus == Focus.ZEN) (dockPkgs + home.flatMap { it.pkgs() }).toSet() else null
        apps.filter { it.pkg !in hidden && categoryName(it.category) !in block && (allow == null || it.pkg in allow) }
    }

    // ---------- smart suggestions ----------
    private fun bucket(): Int = when (LocalTime.now().hour) { in 0..5 -> 0; in 6..11 -> 1; in 12..17 -> 2; else -> 3 }
    fun score(pkg: String): Int { val u = usage[pkg] ?: return 0; return u[bucket()] * 3 + u.sum() }
    fun suggestions(n: Int): List<AppInfo> =
        visible.filter { score(it.pkg) > 0 }.sortedByDescending { score(it.pkg) }.take(n)

    private fun record(pkg: String) {
        val m = usage.toMutableMap()
        val a = (m[pkg] ?: IntArray(4)).copyOf()
        a[bucket()]++
        m[pkg] = a
        save("usage", encodeUsage(m))
    }

    fun launch(act: Activity, a: AppInfo, b: Bounds? = null) {
        record(a.pkg)
        act.launchApp(a, cfg.launchAnim, b)
    }

    fun save(k: String, v: Any) { viewModelScope.launch { app.put(k, v) } }

    // ---------- first run ----------
    private fun seedIfNeeded() {
        if (!loaded || apps.isEmpty() || cfg.seeded) return
        val pm = app.packageManager
        val probes = listOf(
            Intent(Intent.ACTION_DIAL), Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
            Intent("android.media.action.STILL_IMAGE_CAMERA"),
        )
        val dock = probes.mapNotNull {
            pm.resolveActivity(it, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        }.filter { p -> apps.any { it.pkg == p } }.distinct()
        val homeItems = apps.filter { it.pkg !in dock }.take(8).map { HomeItem.App(it.pkg) }
        save("dock", dock.joinToString(","))
        saveHome(homeItems)
        save("seeded", true)
    }

    // ---------- home / dock editing ----------
    fun saveHome(l: List<HomeItem>) = save("home", encodeHome(l.filterNot { it is HomeItem.Folder && it.pkgs.isEmpty() }))
    fun addHome(pkg: String) { if (home.none { pkg in it.pkgs() }) saveHome(home + HomeItem.App(pkg)) }
    fun removeHome(i: Int) { if (i in home.indices) saveHome(home.toMutableList().also { it.removeAt(i) }) }
    fun swap(i: Int, j: Int) {
        val l = home.toMutableList()
        if (i !in l.indices || j !in l.indices) return
        val t = l[i]; l[i] = l[j]; l[j] = t
        saveHome(l)
    }
    fun addDock(pkg: String) { if (pkg !in dockPkgs) save("dock", (dockPkgs + pkg).takeLast(5).joinToString(",")) }
    fun removeDock(pkg: String) = save("dock", (dockPkgs - pkg).joinToString(","))
    fun hide(pkg: String) = save("hidden", (hidden + pkg).joinToString(","))
    fun unhide(pkg: String) = save("hidden", (hidden - pkg).joinToString(","))

    /** idx < 0 (or not a folder) creates a new folder. */
    fun addToFolder(pkg: String, idx: Int) {
        val l = ArrayList<HomeItem>()
        var target = -1
        home.forEachIndexed { i, x ->
            if (x is HomeItem.App && x.pkg == pkg) return@forEachIndexed
            val item = if (x is HomeItem.Folder) x.copy(pkgs = x.pkgs - pkg) else x
            if (i == idx) target = l.size
            l.add(item)
        }
        val f = if (target >= 0) l[target] as? HomeItem.Folder else null
        if (f != null) l[target] = f.copy(pkgs = f.pkgs + pkg)
        else l.add(HomeItem.Folder("FOLDER", listOf(pkg)))
        saveHome(l)
    }
    fun removeFromFolder(idx: Int, pkg: String) {
        val f = home.getOrNull(idx) as? HomeItem.Folder ?: return
        val l = home.toMutableList()
        l[idx] = f.copy(pkgs = f.pkgs - pkg)
        l.add(HomeItem.App(pkg))
        if (openFolder == idx) openFolder = -1
        saveHome(l)
    }
    fun renameFolder(idx: Int, name: String) {
        val f = home.getOrNull(idx) as? HomeItem.Folder ?: return
        val l = home.toMutableList()
        l[idx] = f.copy(name = name.ifBlank { "FOLDER" }.take(14))
        saveHome(l)
    }

    fun addWidgetId(id: Int) = save("awids", (cfg.widgetIds + id).joinToString(","))
    fun removeWidgetId(id: Int) = save("awids", (cfg.widgetIds - id).joinToString(","))

    // ---------- timer (a Live Activity that needs no permission) ----------
    fun startTimer(min: Int = 5) {
        val now = System.currentTimeMillis()
        timerEnd = (if (timerEnd > now) timerEnd else now) + min * 60_000L
    }
    fun cancelTimer() { timerEnd = 0L }
    fun timerDone(ctx: Context) {
        timerEnd = 0L
        runCatching {
            val v = ctx.getSystemService(Vibrator::class.java)
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(700, 255))
        }
        peek = NotifInfo("timer", "", "TIMER", "Time's up", "", null, false)
    }

    // ---------- weather location (approximate, rounded to 2 decimals) ----------
    private fun saveLocation(l: Location) {
        save("wlat", String.format(java.util.Locale.US, "%.2f", l.latitude))
        save("wlon", String.format(java.util.Locale.US, "%.2f", l.longitude))
    }

    fun updateLocation() {
        runCatching {
            val lm = app.getSystemService(LocationManager::class.java)
            val last = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
                .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
                .maxByOrNull { it.time }
            if (last != null) saveLocation(last)
            else if (Build.VERSION.SDK_INT >= 30) {
                lm.getCurrentLocation(LocationManager.NETWORK_PROVIDER, null, app.mainExecutor) { loc -> if (loc != null) saveLocation(loc) }
            }
        }
    }

    // ---------- system actions ----------
    fun toggleTorch() {
        runCatching {
            val cm = app.getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
                ?: return
            torch = !torch
            cm.setTorchMode(id, torch)
        }
    }

    fun lockNow() {
        val svc = NexusAccessibility.inst
        if (svc != null && Build.VERSION.SDK_INT >= 28 &&
            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)) return
        layer = Layer.LOCK
    }

    fun openCamera(act: Activity) {
        runCatching { act.startActivity(Intent("android.media.action.STILL_IMAGE_CAMERA").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun cycleFocus() {
        save("focus", when (cfg.focus) { Focus.OFF -> Focus.WORK; Focus.WORK -> Focus.ZEN; Focus.ZEN -> Focus.OFF })
    }

    fun act(a: GAction, activity: Activity) {
        when (a) {
            GAction.NONE -> {}
            GAction.DRAWER -> layer = Layer.DRAWER
            GAction.NOTIFICATIONS -> expandNotifications(activity)
            GAction.CONTROL -> layer = Layer.CONTROL
            GAction.LOCK -> lockNow()
            GAction.EDIT -> { edit = !edit; selected = -1 }
            GAction.SETTINGS -> layer = Layer.SETTINGS
            GAction.SEARCH -> { layer = Layer.DRAWER; focusSearch = true }
            GAction.TORCH -> toggleTorch()
            GAction.CAMERA -> openCamera(activity)
        }
    }

    fun back() {
        when {
            menu != null -> menu = null
            folderPick != null -> folderPick = null
            picker -> picker = false
            openFolder >= 0 -> openFolder = -1
            layer == Layer.LOCK -> {}
            layer != Layer.NONE -> { layer = Layer.NONE; query = ""; focusSearch = false }
            edit -> { edit = false; selected = -1 }
            else -> homeTick++
        }
    }

    fun goHome() {
        menu = null; folderPick = null; picker = false; openFolder = -1
        if (layer != Layer.LOCK) layer = Layer.NONE
        edit = false; selected = -1; query = ""; focusSearch = false
        homeTick++
    }
}
