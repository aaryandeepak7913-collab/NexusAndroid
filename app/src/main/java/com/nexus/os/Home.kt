package com.nexus.os

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/**
 * Universal Gesture Engine. Watches touches without consuming them, so taps and pager swipes still work.
 * Assignments are read from settings at fire time.
 */
fun Modifier.gestureEngine(vm: NexusVM, act: MainActivity, swipe: Boolean): Modifier =
    pointerInput(swipe) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val startX = down.position.x
            val startY = down.position.y
            var fired = false
            var startDist = 0f
            var startMid = 0f
            val slop = viewConfiguration.touchSlop * 6
            do {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val pts = ev.changes.filter { it.pressed }
                if (!fired) {
                    if (pts.size >= 2) {
                        val a = pts[0].position
                        val b = pts[1].position
                        val dist = (a - b).getDistance()
                        val mid = (a.y + b.y) / 2
                        if (startDist == 0f) { startDist = dist; startMid = mid }
                        else if (dist < startDist * 0.65f) { fired = true; vm.act(vm.cfg.gPinch, act) }
                        else if (mid - startMid < -slop * 2) { fired = true; vm.act(vm.cfg.gTwoUp, act) }
                        else if (mid - startMid > slop * 2) { fired = true; vm.act(vm.cfg.gTwoDown, act) }
                    } else if (pts.size == 1 && swipe && startDist == 0f) {
                        val p = pts[0].position
                        val dy = p.y - startY
                        val dx = p.x - startX
                        if (abs(dy) > slop * 2 && abs(dy) > abs(dx) * 2) {
                            fired = true
                            if (dy < 0) vm.act(vm.cfg.gUp, act)
                            else if (startX / size.width > 0.6f && startY / size.height < 0.3f) vm.layer = Layer.CONTROL
                            else vm.act(vm.cfg.gDown, act)
                        }
                    }
                }
            } while (ev.changes.any { it.pressed })
        }
    }

@Composable
fun HomeLayer(vm: NexusVM, act: MainActivity) {
    val c = vm.cfg
    val items = vm.home
    fun cap(p: Int): Int = when {
        c.minimal -> 9
        p == 0 && c.homeClock -> c.cols * (c.rows - 2).coerceAtLeast(1)
        else -> c.cols * c.rows
    }
    var needed = 0
    run { var left = items.size; while (left > 0) { left -= cap(needed); needed++ } }
    val nPages = maxOf(c.pages.coerceAtLeast(1), needed)
    val total = nPages + 1 // page 0 is the Shelf
    val pager = rememberPagerState(initialPage = 1) { total }
    LaunchedEffect(vm.homeTick) { if (vm.homeTick > 0) pager.animateScrollToPage(1) }

    Box(
        Modifier.fillMaxSize()
            .gestureEngine(vm, act, pager.currentPage != 0 && !vm.edit)
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { vm.act(vm.cfg.gDouble, act) },
                    onLongPress = { vm.act(vm.cfg.gLong, act) },
                )
            },
    ) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            if (page == 0) Shelf(vm, act)
            else {
                val p = page - 1
                var start = 0
                for (q in 0 until p) start += cap(q)
                val slice = items.withIndex().drop(start).take(cap(p)).map { it.index to it.value }
                HomePage(vm, act, p, slice)
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (vm.edit) EditBar(vm, act)
            if (!c.minimal) {
                PageDots(pager.currentPage, total)
                Spacer(Modifier.height(8.dp))
                Dock(vm, act)
            }
        }
    }
}

@Composable
fun PageDots(cur: Int, total: Int) {
    val nx = LocalNx.current
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 0 until total) {
            Box(Modifier.size(if (i == cur) 7.dp else 5.dp).clip(CircleShape)
                .background(if (i == cur) nx.accent else nx.fg.copy(alpha = 0.3f)))
        }
    }
}

@Composable
fun EditBar(vm: NexusVM, act: MainActivity) {
    val nx = LocalNx.current
    val onAccent = if (nx.accent.luminance() > 0.5f) Color.Black else Color.White
    val acts = listOf<Pair<String, () -> Unit>>(
        "DONE" to { vm.edit = false; vm.selected = -1 },
        "WIDGET" to { vm.picker = true },
        "WALLPAPER" to { act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper")) },
        "SETTINGS" to { vm.layer = Layer.SETTINGS },
    )
    Row(Modifier.padding(bottom = 10.dp).glass(nx, 28.dp, true).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        acts.forEach { (t, f) ->
            val done = t == "DONE"
            Box(Modifier.clip(RoundedCornerShape(22.dp)).background(if (done) nx.accent else Color.Transparent)
                .clickable(onClick = f).padding(horizontal = 11.dp, vertical = 9.dp)) {
                NT(t, 11, FontWeight.SemiBold, if (done) onAccent else nx.fg, spacing = 1.0)
            }
        }
    }
}

@Composable
fun HomePage(vm: NexusVM, act: MainActivity, p: Int, slice: List<Pair<Int, HomeItem>>) {
    val c = vm.cfg
    val cellH = c.iconSize.dp + (if (c.labels) 22.dp else 0.dp) + 26.dp
    Column(
        Modifier.fillMaxSize().statusBarsPadding()
            .padding(top = 64.dp, bottom = if (c.minimal) 48.dp else 170.dp, start = 14.dp, end = 14.dp),
    ) {
        if (p == 0 && c.homeClock) {
            val mod = if (c.minimal) Modifier.padding(bottom = 18.dp) else Modifier.fillMaxWidth().height(cellH * 2)
            Box(mod, contentAlignment = Alignment.CenterStart) {
                ClockWidget(c.clockStyle, Modifier.padding(start = 6.dp), big = c.minimal)
            }
        }
        if (c.minimal) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                slice.forEach { (i, item) -> MinimalRow(vm, act, i, item) }
            }
        } else {
            slice.chunked(c.cols).forEach { row ->
                Row(Modifier.fillMaxWidth().height(cellH)) {
                    row.forEach { (i, item) -> HomeCell(vm, act, i, item, Modifier.weight(1f).fillMaxHeight()) }
                    repeat(c.cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

fun homeClick(vm: NexusVM, act: MainActivity, idx: Int, item: HomeItem, b: Bounds?) {
    if (vm.edit) {
        if (vm.selected < 0) vm.selected = idx
        else if (vm.selected == idx) vm.selected = -1
        else { vm.swap(vm.selected, idx); vm.selected = -1 }
        return
    }
    when (item) {
        is HomeItem.App -> vm.byPkg[item.pkg]?.let { vm.launch(act, it, b) }
        is HomeItem.Folder -> vm.openFolder = idx
    }
}

fun homeLong(vm: NexusVM, idx: Int, item: HomeItem) {
    if (vm.edit) return
    when (item) {
        is HomeItem.App -> vm.byPkg[item.pkg]?.let { vm.menu = MenuTarget(it, "home", idx) }
        is HomeItem.Folder -> vm.edit = true
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeCell(vm: NexusVM, act: MainActivity, idx: Int, item: HomeItem, modifier: Modifier) {
    val nx = LocalNx.current
    val c = vm.cfg
    var b by remember { mutableStateOf<Bounds?>(null) }
    val isp = remember { MutableInteractionSource() }
    val pressed by isp.collectIsPressedAsState()
    val sel = vm.edit && vm.selected == idx
    val sc by animateFloatAsState(if (pressed) 0.86f else if (sel) 1.14f else 1f, animSpec(c), label = "cell")
    Box(
        modifier
            .onGloballyPositioned { r ->
                val q = r.boundsInWindow()
                b = Bounds(q.left.toInt(), q.top.toInt(), q.width.toInt(), q.height.toInt())
            }
            .scale(sc)
            .combinedClickable(
                interactionSource = isp, indication = null,
                onClick = { homeClick(vm, act, idx, item, b) },
                onLongClick = { homeLong(vm, idx, item) },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            when (item) {
                is HomeItem.App -> vm.byPkg[item.pkg]?.let { a ->
                    AppIcon(a, c.iconSize.dp, c.iconEff(),
                        if (sel) Modifier.border(2.dp, nx.accent, CircleShape) else Modifier)
                    if (c.labels) NT(a.label, 11, align = TextAlign.Center,
                        modifier = Modifier.widthIn(max = c.iconSize.dp + 20.dp).padding(top = 4.dp))
                }
                is HomeItem.Folder -> {
                    FolderTile(vm, item)
                    if (c.labels) NT(item.name, 11, align = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        if (vm.edit) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 4.dp).size(22.dp).clip(CircleShape)
                    .background(Color(0xFFE53935)).clickable { vm.removeHome(idx) },
                contentAlignment = Alignment.Center,
            ) { NT("-", 15, FontWeight.Bold, Color.White) }
        }
    }
}

@Composable
fun FolderTile(vm: NexusVM, f: HomeItem.Folder) {
    val nx = LocalNx.current
    val c = vm.cfg
    val s = c.iconSize.dp
    val shape = RoundedCornerShape(s * 0.28f)
    val base = Modifier.size(s).clip(shape)
    val look = if (c.folderStyle == FolderStyle.GLASS) base.background(nx.glass).border(0.5.dp, nx.stroke, shape)
    else base.border(1.5.dp, nx.fg, shape)
    Box(look, contentAlignment = Alignment.Center) {
        val apps = f.pkgs.mapNotNull { vm.byPkg[it] }.take(4)
        Column(verticalArrangement = Arrangement.spacedBy(s * 0.05f)) {
            apps.chunked(2).forEach { r ->
                Row(horizontalArrangement = Arrangement.spacedBy(s * 0.05f)) {
                    r.forEach { AppIcon(it, s * 0.36f, c.iconEff()) }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MinimalRow(vm: NexusVM, act: MainActivity, idx: Int, item: HomeItem) {
    val nx = LocalNx.current
    var b by remember { mutableStateOf<Bounds?>(null) }
    val name = when (item) {
        is HomeItem.App -> vm.byPkg[item.pkg]?.label ?: return
        is HomeItem.Folder -> "${item.name} (${item.pkgs.size})"
    }
    val sel = vm.edit && vm.selected == idx
    Row(
        Modifier.fillMaxWidth()
            .onGloballyPositioned { r ->
                val q = r.boundsInWindow()
                b = Bounds(q.left.toInt(), q.top.toInt(), q.width.toInt(), q.height.toInt())
            }
            .combinedClickable(onClick = { homeClick(vm, act, idx, item, b) }, onLongClick = { homeLong(vm, idx, item) })
            .padding(vertical = 8.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NT(name, 26, FontWeight.Light, if (sel) nx.accent else nx.fg, Modifier.weight(1f))
        if (vm.edit) NT("x", 16, color = Color(0xFFE53935), modifier = Modifier.clickable { vm.removeHome(idx) }.padding(8.dp))
    }
}

/** Icon with spring press feedback, scale-up launch and long-press menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppTile(
    vm: NexusVM, act: MainActivity, app: AppInfo, from: String, idx: Int = -1,
    labels: Boolean = vm.cfg.labels, size: Dp = vm.cfg.iconSize.dp, modifier: Modifier = Modifier,
) {
    val isp = remember { MutableInteractionSource() }
    val pressed by isp.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed) 0.86f else 1f, animSpec(vm.cfg), label = "tile")
    var b by remember { mutableStateOf<Bounds?>(null) }
    Column(
        modifier
            .onGloballyPositioned { r ->
                val q = r.boundsInWindow()
                b = Bounds(q.left.toInt(), q.top.toInt(), q.width.toInt(), q.height.toInt())
            }
            .scale(sc)
            .combinedClickable(
                interactionSource = isp, indication = null,
                onClick = { vm.launch(act, app, b) },
                onLongClick = { vm.menu = MenuTarget(app, from, idx) },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIcon(app, size, vm.cfg.iconEff())
        if (labels) NT(app.label, 11, align = TextAlign.Center,
            modifier = Modifier.widthIn(max = size + 20.dp).padding(top = 4.dp))
    }
}

@Composable
fun Dock(vm: NexusVM, act: MainActivity) {
    val nx = LocalNx.current
    val apps = vm.dockPkgs.mapNotNull { vm.byPkg[it] }
    Row(
        Modifier.padding(horizontal = 12.dp).glass(nx, 34.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (apps.isEmpty()) NT("LONG-PRESS AN APP > ADD TO DOCK", 11, color = nx.dim)
        apps.forEach { AppTile(vm, act, it, "dock", labels = false, size = vm.cfg.iconSize.coerceAtMost(50f).dp) }
    }
}

// ---------------- Shelf (OxygenOS-style page with widgets + predictions) ----------------

@Composable
fun ShelfWidget(vm: NexusVM, id: String) {
    val nx = LocalNx.current
    val sz = vm.cfg.wsz(id)
    val minH = when (sz) { "S" -> 0.dp; "L" -> 220.dp; else -> 120.dp }
    val mod = if (vm.edit) Modifier.border(1.dp, nx.accent, RoundedCornerShape(28.dp))
        .clickable { vm.save("wsz_$id", when (sz) { "S" -> "M"; "M" -> "L"; else -> "S" }) } else Modifier
    Box(mod) {
        WidgetCard(minH = minH) { if (id == "stack") WidgetStack(vm.cfg.stack) else WidgetById(id) }
        if (vm.edit) NT("SIZE $sz - TAP", 10, color = nx.accent, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp))
    }
}

@Composable
fun Shelf(vm: NexusVM, act: MainActivity) {
    val nx = LocalNx.current
    val c = vm.cfg
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 58.dp
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top, bottom = 170.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { DotText("SHELF", 5.dp, nx.fg, accent = nx.accent, accentFrom = 4) }
        item {
            val sug = vm.suggestions(5)
            if (sug.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().glass(nx, 28.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    NT("PREDICTED FOR NOW", 11, color = nx.dim, spacing = 2.0)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        sug.forEach { AppTile(vm, act, it, "shelf", labels = false, size = 48.dp) }
                    }
                }
            }
        }
        items(c.shelf) { id -> ShelfWidget(vm, id) }
        items(c.widgetIds) { id ->
            Box {
                HostedWidget(act, id)
                if (vm.edit) {
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(8.dp).size(26.dp).clip(CircleShape)
                            .background(Color(0xFFE53935))
                            .clickable { act.host.deleteAppWidgetId(id); vm.removeWidgetId(id) },
                        contentAlignment = Alignment.Center,
                    ) { NT("-", 16, FontWeight.Bold, Color.White) }
                }
            }
        }
        item {
            Box(Modifier.fillMaxWidth().glass(nx, 24.dp).clickable { vm.picker = true }.padding(16.dp), contentAlignment = Alignment.Center) {
                NT("+ ANDROID WIDGET", 12, FontWeight.SemiBold, nx.accent, spacing = 2.0)
            }
        }
    }
}

// ---------------- Overlays ----------------

@Composable
private fun Scrim(onClose: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center, content = content,
    )
}

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val nx = LocalNx.current
    Column(
        modifier.glass(nx, 28.dp, true)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .padding(18.dp),
        content = content,
    )
}

@Composable
fun AppMenu(vm: NexusVM, act: MainActivity) {
    val t = vm.menu ?: return
    val nx = LocalNx.current
    val pkgUri = Uri.parse("package:${t.app.pkg}")
    val opts = buildList<Pair<String, () -> Unit>> {
        if (t.src != "home") add("ADD TO HOME" to { vm.addHome(t.app.pkg) })
        if (t.src != "dock") add("ADD TO DOCK" to { vm.addDock(t.app.pkg) })
        add("ADD TO FOLDER" to { vm.folderPick = t.app })
        if (t.src == "home") add("REMOVE FROM HOME" to { vm.removeHome(t.idx) })
        if (t.src == "dock") add("REMOVE FROM DOCK" to { vm.removeDock(t.app.pkg) })
        if (t.src == "folder") add("REMOVE FROM FOLDER" to { vm.removeFromFolder(t.idx, t.app.pkg) })
        add("HIDE APP" to { vm.hide(t.app.pkg) })
        add("APP INFO" to { act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)) })
        add("UNINSTALL" to { act.startActivity(Intent(Intent.ACTION_DELETE, pkgUri)) })
    }
    Scrim({ vm.menu = null }) {
        Card(Modifier.widthIn(max = 300.dp).fillMaxWidth(0.82f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppIcon(t.app, 44.dp, vm.cfg.iconEff())
                NT(t.app.label, 17, FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            opts.forEach { (label, f) ->
                NT(label, 13, FontWeight.Medium,
                    if (label == "UNINSTALL") Color(0xFFFF5252) else nx.fg,
                    Modifier.fillMaxWidth().clickable { vm.menu = null; runCatching { f() } }.padding(vertical = 11.dp),
                    spacing = 1.5)
            }
        }
    }
}

@Composable
fun FolderPicker(vm: NexusVM) {
    val app = vm.folderPick ?: return
    val nx = LocalNx.current
    Scrim({ vm.folderPick = null }) {
        Card(Modifier.widthIn(max = 300.dp).fillMaxWidth(0.82f)) {
            DotText("FOLDER", 3.dp, nx.accent)
            Spacer(Modifier.height(8.dp))
            NT("+ NEW FOLDER", 14, FontWeight.SemiBold, nx.fg,
                Modifier.fillMaxWidth().clickable { vm.addToFolder(app.pkg, -1); vm.folderPick = null }.padding(vertical = 11.dp))
            vm.home.forEachIndexed { i, it ->
                if (it is HomeItem.Folder) {
                    NT(it.name, 14, color = nx.fg,
                        modifier = Modifier.fillMaxWidth().clickable { vm.addToFolder(app.pkg, i); vm.folderPick = null }.padding(vertical = 11.dp))
                }
            }
        }
    }
}

@Composable
fun FolderView(vm: NexusVM, act: MainActivity) {
    val idx = vm.openFolder
    val f = vm.home.getOrNull(idx) as? HomeItem.Folder ?: return
    val nx = LocalNx.current
    var name by remember(idx) { mutableStateOf(f.name) }
    Scrim({ vm.openFolder = -1 }) {
        Card(Modifier.fillMaxWidth(0.9f)) {
            BasicTextField(
                value = name,
                onValueChange = { name = it.take(14); vm.renameFolder(idx, name) },
                textStyle = TextStyle(color = nx.fg, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, fontFamily = nx.font),
                cursorBrush = SolidColor(nx.accent), singleLine = true,
            )
            Spacer(Modifier.height(16.dp))
            f.pkgs.mapNotNull { vm.byPkg[it] }.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                    row.forEach { a ->
                        AppTile(vm, act, a, "folder", idx, modifier = Modifier.weight(1f))
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
fun WidgetPicker(vm: NexusVM, act: MainActivity) {
    val nx = LocalNx.current
    val provs = remember {
        AppWidgetManager.getInstance(act).installedProviders
            .sortedBy { (it.loadLabel(act.packageManager) ?: "").lowercase() }
    }
    Scrim({ vm.picker = false }) {
        Card(Modifier.fillMaxWidth(0.9f).heightIn(max = 520.dp)) {
            DotText("WIDGETS", 4.dp, nx.accent)
            Spacer(Modifier.height(10.dp))
            LazyColumn {
                items(provs) { p ->
                    Row(
                        Modifier.fillMaxWidth().clickable { vm.picker = false; act.addWidget(p) }.padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        NT(p.loadLabel(act.packageManager) ?: "Widget", 14, modifier = Modifier.weight(1f))
                        NT(p.provider.packageName.substringAfterLast('.'), 10, color = nx.dim)
                    }
                }
            }
        }
    }
}
