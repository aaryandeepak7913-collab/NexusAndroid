package com.nexus.os

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private inline fun <reified E : Enum<E>> nxt(cur: E): E {
    val v = enumValues<E>()
    return v[(cur.ordinal + 1) % v.size]
}

private fun toggled(list: List<String>, id: String): String =
    (if (id in list) list - id else list + id).joinToString(",")

private fun Context.go(i: Intent) { runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    val nx = LocalNx.current
    Column(Modifier.fillMaxWidth().glass(nx, 24.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        DotText(title, 3.dp, nx.accent)
        content()
    }
}

@Composable
private fun CycleRow(label: String, value: String, onTap: () -> Unit) {
    val nx = LocalNx.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onTap), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        NT(label, 12, spacing = 1.5, modifier = Modifier.weight(1f))
        NT(value, 12, FontWeight.SemiBold, nx.accent)
    }
}

@Composable
private fun ToggleRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        NT(label, 12, spacing = 1.5, modifier = Modifier.weight(1f), maxLines = 2)
        Switch(on, onChange)
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, fmt: (Float) -> String, onDone: (Float) -> Unit) {
    val nx = LocalNx.current
    var v by remember(value) { mutableFloatStateOf(value) }
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            NT(label, 12, spacing = 1.5); NT(fmt(v), 12, color = nx.accent)
        }
        Slider(
            v, { v = it }, valueRange = range, onValueChangeFinished = { onDone(v) },
            colors = SliderDefaults.colors(thumbColor = nx.fg, activeTrackColor = nx.accent, inactiveTrackColor = nx.fg.copy(alpha = 0.2f)),
        )
    }
}

@Composable
fun SettingsLayer(vm: NexusVM, act: MainActivity) {
    val nx = LocalNx.current
    val c = vm.cfg
    val ctx = LocalContext.current
    val notifOn by LiveBus.listenerOn.collectAsState()
    val a11yOn = NexusAccessibility.inst != null
    val canWrite = Settings.System.canWrite(ctx)

    Column(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.62f)).statusBarsPadding().navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 64.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
        ) {
            DotText("SETTINGS", 4.dp, nx.fg, accent = nx.accent, accentFrom = 3)
            Glyph("close", nx.fg, 28.dp, Modifier.clickable { vm.layer = Layer.NONE })
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Section("LOOK") {
                CycleRow("THEME", c.theme.name) { vm.save("theme", nxt(c.theme)) }
                if (Build.VERSION.SDK_INT >= 31) ToggleRow("WALLPAPER COLOURS (MATERIAL YOU)", c.dyn) { vm.save("dyn", it) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf(0xFFFF3B30L, 0xFFFF9500L, 0xFFFFD60AL, 0xFF30D158L, 0xFF0A84FFL, 0xFFBF5AF2L, 0xFFFF2D92L, 0xFFFFFFFFL).forEach { col ->
                        Box(
                            Modifier.size(30.dp).clip(CircleShape).background(Color(col))
                                .then(if (c.accent == col) Modifier.border(2.dp, nx.fg, CircleShape) else Modifier)
                                .clickable { vm.save("accent", java.lang.Long.toHexString(col)) },
                        )
                    }
                }
                ToggleRow("MINIMAL VISUAL MODE (TEXT HOME, MONO)", c.minimal) { vm.save("minimal", it) }
                CycleRow("FONT", c.font.name) { vm.save("font", nxt(c.font)) }
                CycleRow("IMPORT FONT (.TTF / .OTF)", "PICK FILE") { act.pickFont() }
            }

            Section("ICONS AND HOME") {
                CycleRow("ICON PACK", c.iconStyle.name) { vm.save("iconStyle", nxt(c.iconStyle)) }
                SliderRow("ICON SIZE", c.iconSize, 40f..72f, { "${it.roundToInt()}" }) { vm.save("iconSize", it) }
                ToggleRow("APP LABELS", c.labels) { vm.save("labels", it) }
                CycleRow("FOLDER STYLE", c.folderStyle.name) { vm.save("folderStyle", nxt(c.folderStyle)) }
                SliderRow("GRID COLUMNS", c.cols.toFloat(), 3f..6f, { "${it.roundToInt()}" }) { vm.save("cols", it.roundToInt()) }
                SliderRow("GRID ROWS", c.rows.toFloat(), 3f..8f, { "${it.roundToInt()}" }) { vm.save("rows", it.roundToInt()) }
                SliderRow("HOME PAGES", c.pages.toFloat(), 1f..5f, { "${it.roundToInt()}" }) { vm.save("pages", it.roundToInt()) }
                ToggleRow("HOME CLOCK", c.homeClock) { vm.save("homeClock", it) }
                CycleRow("CLOCK STYLE", c.clockStyle.name) { vm.save("clockStyle", nxt(c.clockStyle)) }
            }

            Section("APP DRAWER") {
                SliderRow("COLUMNS (1 = LIST)", c.drawerCols.toFloat(), 1f..6f, { "${it.roundToInt()}" }) { vm.save("drawerCols", it.roundToInt()) }
                CycleRow("SORT", c.sort.name) { vm.save("sort", nxt(c.sort)) }
                ToggleRow("GROUP BY CATEGORY", c.catDrawer) { vm.save("catDrawer", it) }
                NT("Hidden apps: type a dot then the name in search, e.g. .bank", 11, color = nx.dim, maxLines = 3)
            }

            Section("MOTION") {
                CycleRow("ANIMATION PRESET", c.anim.name) { vm.save("anim", nxt(c.anim)) }
                SliderRow("SPEED", c.speed, 0.5f..2f, { "%.1fx".format(it) }) { vm.save("speed", it) }
                CycleRow("APP LAUNCH ANIMATION", c.launchAnim.name) { vm.save("launchAnim", nxt(c.launchAnim)) }
            }

            Section("GESTURES") {
                CycleRow("SWIPE UP", c.gUp.name) { vm.save("gUp", nxt(c.gUp)) }
                CycleRow("SWIPE DOWN", c.gDown.name) { vm.save("gDown", nxt(c.gDown)) }
                CycleRow("DOUBLE TAP", c.gDouble.name) { vm.save("gDouble", nxt(c.gDouble)) }
                CycleRow("PINCH IN", c.gPinch.name) { vm.save("gPinch", nxt(c.gPinch)) }
                CycleRow("TWO-FINGER SWIPE UP", c.gTwoUp.name) { vm.save("gTwoUp", nxt(c.gTwoUp)) }
                CycleRow("TWO-FINGER SWIPE DOWN", c.gTwoDown.name) { vm.save("gTwoDown", nxt(c.gTwoDown)) }
                CycleRow("LONG PRESS", c.gLong.name) { vm.save("gLong", nxt(c.gLong)) }
                NT("Swipe down from the top-right corner always opens Control Centre.", 11, color = nx.dim, maxLines = 3)
            }

            Section("DYNAMIC ISLAND AND LIVE ACTIVITIES") {
                ToggleRow("DYNAMIC ISLAND", c.island) { vm.save("island", it) }
                ToggleRow("NOTIFICATION PEEKS", c.peek) { vm.save("peek", it) }
                CycleRow("NOTIFICATION ACCESS (MEDIA, CALLS, NAV)", if (notifOn) "ON" else "OFF") {
                    ctx.go(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
            }

            Section("LOCK SCREEN") {
                CycleRow("CLOCK STYLE", c.lockStyle.name) { vm.save("lockStyle", nxt(c.lockStyle)) }
                ToggleRow("LEFT ALIGNED", c.lockLeft) { vm.save("lockLeft", it) }
                ToggleRow("GLANCE WIDGETS", c.lockWidgets) { vm.save("lockWidgets", it) }
                ToggleRow("SHOW WHEN SCREEN TURNS OFF", c.lockAtWake) { vm.save("lockAtWake", it) }
                CycleRow("PREVIEW LOCK SCREEN", "OPEN") { vm.layer = Layer.LOCK }
            }

            Section("CONTROL CENTRE TILES") {
                TILE_DEFS.forEach { d -> ToggleRow(d.label, d.id in c.tiles) { vm.save("tiles", toggled(c.tiles, d.id)) } }
            }

            Section("SHELF AND WIDGETS") {
                listOf("stack") .plus(WIDGET_IDS).forEach { id ->
                    ToggleRow("SHELF: ${id.uppercase()}", id in c.shelf) { vm.save("shelf", toggled(c.shelf, id)) }
                }
                NT("Smart Stack contains:", 11, color = nx.dim)
                WIDGET_IDS.filter { it != "weather" }.forEach { id ->
                    ToggleRow("STACK: ${id.uppercase()}", id in c.stack) { vm.save("stack", toggled(c.stack, id)) }
                }
                NT("Edit mode: tap a widget to resize it. Add Android widgets from the Shelf.", 11, color = nx.dim, maxLines = 3)
            }

            Section("WEATHER") {
                ToggleRow("FAHRENHEIT", c.wf) { vm.save("wf", it) }
                CycleRow("LOCATION (APPROXIMATE)", if (c.wlat != null) "UPDATE" else "SET") { act.requestLocation() }
                NT("Averages up to 9 forecast models from open-meteo.com. No key, no account. Only your location rounded to about 1 km is sent.", 11, color = nx.dim, maxLines = 4)
            }

            Section("FOCUS PROFILES") {
                CycleRow("PROFILE (OFF / WORK / ZEN)", c.focus.name) { vm.cycleFocus() }
                NT("Hidden while a profile is on:", 11, color = nx.dim)
                ALL_CATEGORIES.forEach { cat ->
                    ToggleRow(cat, cat in c.focusBlock) { vm.save("focusBlock", toggled(c.focusBlock, cat)) }
                }
                NT("ZEN also shows only your home and dock apps, in monochrome.", 11, color = nx.dim, maxLines = 3)
            }

            Section("HIDDEN APPS") {
                val hid = vm.apps.filter { it.pkg in vm.hidden }
                if (hid.isEmpty()) NT("NONE", 12, color = nx.dim)
                hid.forEach { a -> CycleRow(a.label.uppercase(), "UNHIDE") { vm.unhide(a.pkg) } }
            }

            Section("PERMISSIONS (ALL OPTIONAL)") {
                CycleRow("CONTACT SEARCH", if (vm.contacts) "ON" else "ALLOW") { if (!vm.contacts) act.requestContacts() }
                CycleRow("ACCESSIBILITY (REAL LOCK, RECENTS)", if (a11yOn) "ON" else "OFF") { ctx.go(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                CycleRow("WRITE SETTINGS (BRIGHTNESS SLIDER)", if (canWrite) "ON" else "ALLOW") {
                    ctx.go(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                }
                CycleRow("SET AS DEFAULT HOME APP", "OPEN") { ctx.go(Intent(Settings.ACTION_HOME_SETTINGS)) }
                CycleRow("WALLPAPER", "CHANGE") {
                    ctx.go(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper"))
                }
            }

            Section("ABOUT") {
                NT("No ads, no trackers, no accounts. Settings and usage counts stay on this device.", 12, color = nx.dim, maxLines = 4)
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}
