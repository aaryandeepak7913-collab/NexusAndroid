package com.nexus.os

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private class Section(val title: String, val apps: List<AppInfo>)

private fun buildSections(vm: NexusVM): List<Section> {
    val c = vm.cfg
    val v = vm.visible
    val out = ArrayList<Section>()
    when {
        c.sort == SortMode.USAGE -> out.add(Section("MOST USED", v.sortedByDescending { vm.score(it.pkg) }))
        c.sort == SortMode.RECENT -> out.add(Section("RECENT", v.sortedByDescending { it.installed }))
        c.catDrawer -> v.groupBy { categoryName(it.category) }.toSortedMap().forEach { (k, l) -> out.add(Section(k, l)) }
        else -> {
            val freq = vm.suggestions(4)
            if (freq.isNotEmpty()) out.add(Section("FREQUENT", freq))
            val week = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
            val fresh = v.filter { it.installed > week }.sortedByDescending { it.installed }.take(4)
            if (fresh.isNotEmpty()) out.add(Section("NEW", fresh))
            val sorted = if (c.sort == SortMode.ZA) v.sortedByDescending { it.label.lowercase() } else v
            sorted.groupBy { a ->
                val ch = a.label.firstOrNull()?.uppercaseChar()
                if (ch != null && ch.isLetter()) ch.toString() else "#"
            }.forEach { (k, l) -> out.add(Section(k, l)) }
        }
    }
    return out
}

private fun matches(a: AppInfo, s: String): Boolean {
    val l = a.label.lowercase()
    if (l.contains(s)) return true
    val initials = l.split(" ", "-").filter { it.isNotEmpty() }.joinToString("") { it.take(1) }
    return initials.startsWith(s)
}

private fun findContacts(ctx: Context, q: String): List<Triple<String, Long, String>> = runCatching {
    val out = ArrayList<Triple<String, Long, String>>()
    ctx.contentResolver.query(
        ContactsContract.Contacts.CONTENT_URI,
        arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
        "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} LIKE ?", arrayOf("%$q%"),
        "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} ASC",
    )?.use { cur ->
        while (cur.moveToNext() && out.size < 5) out.add(Triple(cur.getString(2) ?: "", cur.getLong(0), cur.getString(1) ?: ""))
    }
    out
}.getOrDefault(emptyList())

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ListRow(vm: NexusVM, act: MainActivity, a: AppInfo, showIcon: Boolean) {
    var b by remember { mutableStateOf<Bounds?>(null) }
    Row(
        Modifier.fillMaxWidth()
            .onGloballyPositioned { r ->
                val q = r.boundsInWindow()
                b = Bounds(q.left.toInt(), q.top.toInt(), q.width.toInt(), q.height.toInt())
            }
            .combinedClickable(onClick = { vm.launch(act, a, b) }, onLongClick = { vm.menu = MenuTarget(a, "drawer") })
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (showIcon) AppIcon(a, 40.dp, vm.cfg.iconEff())
        NT(a.label, if (showIcon) 16 else 24, if (showIcon) FontWeight.Normal else FontWeight.Light)
    }
}

@Composable
fun DrawerLayer(vm: NexusVM, act: MainActivity) {
    val nx = LocalNx.current
    val c = vm.cfg
    val ctx = LocalContext.current
    val fr = remember { FocusRequester() }
    LaunchedEffect(vm.focusSearch) {
        if (vm.focusSearch) { delay(300); runCatching { fr.requestFocus() }; vm.focusSearch = false }
    }
    val q = vm.query.trim()
    val searching = q.isNotEmpty()
    val hiddenMode = q.startsWith(".")
    val term = (if (hiddenMode) q.drop(1) else q).lowercase()
    val results = if (!searching) emptyList()
    else (if (hiddenMode) vm.apps.filter { it.pkg in vm.hidden } else vm.visible).filter { matches(it, term) }
    val contacts by produceState(emptyList<Triple<String, Long, String>>(), q, vm.contacts) {
        value = if (vm.contacts && q.length >= 2 && !hiddenMode)
            withContext(Dispatchers.IO) { findContacts(ctx, q) } else emptyList()
    }
    val cols = if (c.minimal) 1 else c.drawerCols
    val showIcon = !c.minimal

    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color(0x99000000))))
            .statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(64.dp))
        Row(
            Modifier.fillMaxWidth().glass(nx, 26.dp, true).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.weight(1f)) {
                if (vm.query.isEmpty()) NT("SEARCH APPS + CONTACTS", 12, color = nx.dim, spacing = 1.5)
                BasicTextField(
                    value = vm.query, onValueChange = { vm.query = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(fr), singleLine = true,
                    textStyle = TextStyle(color = nx.fg, fontSize = 15.sp, fontFamily = nx.font),
                    cursorBrush = SolidColor(nx.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { results.firstOrNull()?.let { vm.launch(act, it) } }),
                )
            }
            NT(c.sort.name, 11, FontWeight.SemiBold, nx.accent,
                Modifier.clickable { vm.save("sort", SortMode.entries[(c.sort.ordinal + 1) % SortMode.entries.size]) }.padding(4.dp))
            NT(if (c.catDrawer) "CAT" else "ALL", 11, FontWeight.SemiBold, nx.accent,
                Modifier.clickable { vm.save("catDrawer", !c.catDrawer) }.padding(4.dp))
            Glyph("close", nx.fg, 22.dp, Modifier.clickable { vm.query = ""; vm.layer = Layer.NONE })
        }
        Spacer(Modifier.height(12.dp))

        if (searching) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(results) { a -> ListRow(vm, act, a, showIcon) }
                items(contacts) { (name, id, key) ->
                    NT("CONTACT  $name", 15, modifier = Modifier.fillMaxWidth().clickable {
                        runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.getLookupUri(id, key))) }
                    }.padding(vertical = 12.dp))
                }
                item {
                    NT("SEARCH WEB: $q", 13, FontWeight.Medium, nx.accent, Modifier.fillMaxWidth().clickable {
                        runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://duckduckgo.com/?q=" + Uri.encode(q)))) }
                    }.padding(vertical = 14.dp), spacing = 1.0)
                }
            }
        } else {
            val sections = buildSections(vm)
            LazyVerticalGrid(
                GridCells.Fixed(cols), contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                sections.forEach { s ->
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        NT(s.title, 12, FontWeight.SemiBold, nx.accent, Modifier.padding(top = 8.dp), spacing = 3.0)
                    }
                    items(s.apps) { a ->
                        if (cols == 1) ListRow(vm, act, a, showIcon)
                        else AppTile(vm, act, a, "drawer", labels = true, size = (c.iconSize * 0.92f).dp)
                    }
                }
            }
        }
    }
}
