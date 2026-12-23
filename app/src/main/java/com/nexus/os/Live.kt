package com.nexus.os

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDateTime

data class MediaInfo(
    val title: String, val artist: String, val playing: Boolean,
    val controller: MediaController, val art: Bitmap?,
)

data class NotifInfo(
    val key: String, val pkg: String, val label: String, val title: String,
    val text: String, val intent: PendingIntent?, val call: Boolean,
)

/** In-process bus between the notification listener and the UI. Nothing leaves the device. */
object LiveBus {
    val media = MutableStateFlow<MediaInfo?>(null)
    val ongoing = MutableStateFlow<List<NotifInfo>>(emptyList())
    val peek = MutableStateFlow<NotifInfo?>(null)
    val notifCount = MutableStateFlow(0)
    val listenerOn = MutableStateFlow(false)
}

private val LIVE_CATS = setOf(
    Notification.CATEGORY_CALL, Notification.CATEGORY_NAVIGATION,
    Notification.CATEGORY_PROGRESS, Notification.CATEGORY_STOPWATCH,
)

class NexusListener : NotificationListenerService() {
    private var cur: MediaController? = null

    private val mcb = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
    }
    private val sessionCb =
        MediaSessionManager.OnActiveSessionsChangedListener { updateMedia(it) }

    override fun onListenerConnected() {
        LiveBus.listenerOn.value = true
        val m = getSystemService(MediaSessionManager::class.java)
        val cn = ComponentName(this, NexusListener::class.java)
        runCatching {
            m.addOnActiveSessionsChangedListener(sessionCb, cn)
            updateMedia(m.getActiveSessions(cn))
        }
        refresh()
    }

    override fun onListenerDisconnected() {
        LiveBus.listenerOn.value = false
        runCatching { getSystemService(MediaSessionManager::class.java).removeOnActiveSessionsChangedListener(sessionCb) }
        runCatching { cur?.unregisterCallback(mcb) }
        cur = null
        LiveBus.media.value = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        refresh()
        val n = sbn.notification
        val quiet = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
            (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0 ||
            n.category == Notification.CATEGORY_TRANSPORT ||
            n.category == Notification.CATEGORY_PROGRESS ||
            sbn.packageName == packageName
        if (!quiet) info(sbn)?.let { LiveBus.peek.value = it }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) = refresh()

    private fun refresh() {
        val list = runCatching { activeNotifications?.toList() }.getOrNull() ?: emptyList()
        LiveBus.notifCount.value = list.count { it.isClearable }
        LiveBus.ongoing.value = list
            .filter { (it.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0 && it.notification.category in LIVE_CATS }
            .mapNotNull { info(it) }
    }

    private fun info(s: StatusBarNotification): NotifInfo? {
        val e = s.notification.extras ?: return null
        val t = e.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val x = e.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        if (t.isBlank() && x.isBlank()) return null
        val label = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(s.packageName, 0)).toString()
        }.getOrDefault(s.packageName)
        return NotifInfo(s.key, s.packageName, label, t, x, s.notification.contentIntent,
            s.notification.category == Notification.CATEGORY_CALL)
    }

    private fun updateMedia(l: List<MediaController>?) {
        val pick = l?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: l?.firstOrNull()
        if (pick?.sessionToken != cur?.sessionToken) {
            runCatching { cur?.unregisterCallback(mcb) }
            cur = pick
            runCatching { pick?.registerCallback(mcb) }
        }
        publish()
    }

    private fun publish() {
        val c = cur ?: run { LiveBus.media.value = null; return }
        val md = c.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
        if (title.isEmpty()) { LiveBus.media.value = null; return }
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
        val art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        LiveBus.media.value = MediaInfo(title, artist, c.playbackState?.state == PlaybackState.STATE_PLAYING, c, art)
    }
}

/** Optional: lets the launcher lock the screen and open Recents. Reads nothing. */
class NexusAccessibility : AccessibilityService() {
    override fun onServiceConnected() { inst = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onUnbind(intent: Intent?): Boolean { inst = null; return super.onUnbind(intent) }
    companion object { @Volatile var inst: NexusAccessibility? = null }
}

fun expandNotifications(ctx: Context) {
    val svc = NexusAccessibility.inst
    if (svc != null && svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)) return
    runCatching {
        val sb = ctx.getSystemService("statusbar")
        Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sb)
    }
}

// ---------- Battery + clock helpers ----------
data class Batt(val pct: Int = 0, val charging: Boolean = false, val temp: Float = 0f)

private fun parseBatt(i: Intent): Batt {
    val lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
    val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
    val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
    return Batt(lvl * 100 / sc, plugged && st != BatteryManager.BATTERY_STATUS_FULL,
        i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f)
}

@Composable
fun rememberBattery(): State<Batt> {
    val ctx = LocalContext.current
    val st = remember { mutableStateOf(Batt()) }
    DisposableEffect(Unit) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { st.value = parseBatt(i) }
        }
        ctx.registerReceiver(r, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { st.value = parseBatt(it) }
        onDispose { runCatching { ctx.unregisterReceiver(r) } }
    }
    return st
}

/** Ticks once a second, only while the launcher is on screen (battery friendly). */
@Composable
fun rememberNow(): State<LocalDateTime> {
    val s = remember { mutableStateOf(LocalDateTime.now()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                s.value = LocalDateTime.now()
                delay(1000L - System.currentTimeMillis() % 1000L)
            }
        }
    }
    return s
}
