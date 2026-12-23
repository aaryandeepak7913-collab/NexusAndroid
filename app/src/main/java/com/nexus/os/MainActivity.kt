package com.nexus.os

import android.Manifest
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import java.io.File

class MainActivity : ComponentActivity() {
    private val vm: NexusVM by viewModels()
    lateinit var host: AppWidgetHost
    private var pendingId = -1
    private var resumed = false
    private var pausedAt = 0L

    private val reqContacts =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { vm.contacts = it }
    private val reqLocation =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) vm.updateLocation() }
    private val fontPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) importFont(uri) }

    private val pkgReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { vm.refreshApps() }
    }
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            val recent = SystemClock.elapsedRealtime() - pausedAt < 1500
            if ((resumed || recent) && vm.cfg.lockAtWake) vm.layer = Layer.LOCK
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        host = AppWidgetHost(this, 1024)
        vm.contacts = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        registerReceiver(pkgReceiver, IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply {
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        })
        registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        setContent { NexusRoot(vm, this) }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(pkgReceiver) }
        runCatching { unregisterReceiver(screenReceiver) }
        super.onDestroy()
    }

    override fun onStart() { super.onStart(); runCatching { host.startListening() } }
    override fun onStop() { runCatching { host.stopListening() }; super.onStop() }

    override fun onResume() {
        super.onResume()
        resumed = true
        vm.contacts = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    }

    override fun onPause() {
        resumed = false
        pausedAt = SystemClock.elapsedRealtime()
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) vm.goHome()
    }

    // ---- hosted Android widgets ----
    fun addWidget(p: AppWidgetProviderInfo) {
        pendingId = host.allocateAppWidgetId()
        val mgr = AppWidgetManager.getInstance(this)
        if (mgr.bindAppWidgetIdIfAllowed(pendingId, p.provider)) configureOrAdd(pendingId)
        else startActivityForResult(
            Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingId)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, p.provider),
            REQ_BIND,
        )
    }

    private fun configureOrAdd(id: Int) {
        val info = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)
        if (info?.configure != null) host.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_CFG, null)
        else vm.addWidgetId(id)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_BIND -> if (resultCode == RESULT_OK) configureOrAdd(pendingId) else host.deleteAppWidgetId(pendingId)
            REQ_CFG -> if (resultCode == RESULT_OK) vm.addWidgetId(pendingId) else host.deleteAppWidgetId(pendingId)
        }
    }

    // ---- settings helpers ----
    fun requestContacts() { reqContacts.launch(Manifest.permission.READ_CONTACTS) }
    fun requestLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) vm.updateLocation()
        else reqLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
    }
    fun pickFont() { fontPicker.launch(arrayOf("*/*")) }

    private fun importFont(uri: Uri) {
        runCatching {
            filesDir.listFiles { f -> f.name.startsWith("font_") }?.forEach { it.delete() }
            val out = File(filesDir, "font_${System.currentTimeMillis()}")
            contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
            vm.save("fontPath", out.absolutePath)
            vm.save("font", FontChoice.CUSTOM.name)
        }
    }

    companion object {
        private const val REQ_BIND = 71
        private const val REQ_CFG = 72
    }
}

@Composable
private fun TimerWatcher(vm: NexusVM) {
    val ctx = LocalContext.current
    LaunchedEffect(vm.timerEnd) {
        val end = vm.timerEnd
        if (end > 0) {
            val d = end - System.currentTimeMillis()
            if (d > 0) delay(d)
            if (vm.timerEnd == end) vm.timerDone(ctx)
        }
    }
}

@Composable
fun NexusRoot(vm: NexusVM, act: MainActivity) {
    NexusTheme(vm.cfg) {
        val c = vm.cfg
        BackHandler(true) { vm.back() }

        // Frosted backdrop behind overlays (Android 12+ when the device allows window blur)
        val blur by animateIntAsState(if (vm.layer != Layer.NONE) 70 else 0, label = "blur")
        LaunchedEffect(blur) {
            if (Build.VERSION.SDK_INT >= 31) runCatching {
                act.window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                val lp = act.window.attributes
                lp.blurBehindRadius = blur
                act.window.attributes = lp
            }
        }
        TimerWatcher(vm)

        Box(Modifier.fillMaxSize()) {
            HomeLayer(vm, act)
            AnimatedVisibility(
                vm.layer == Layer.DRAWER,
                enter = slideInVertically(animSpec(c)) { it / 3 } + fadeIn(),
                exit = slideOutVertically(animSpec(c)) { it / 3 } + fadeOut(),
            ) { DrawerLayer(vm, act) }
            AnimatedVisibility(
                vm.layer == Layer.CONTROL,
                enter = fadeIn() + scaleIn(animSpec(c), 0.92f),
                exit = fadeOut() + scaleOut(animSpec(c), 0.92f),
            ) { ControlLayer(vm, act) }
            AnimatedVisibility(
                vm.layer == Layer.SETTINGS,
                enter = slideInVertically(animSpec(c)) { it / 4 } + fadeIn(),
                exit = slideOutVertically(animSpec(c)) { it / 4 } + fadeOut(),
            ) { SettingsLayer(vm, act) }
            AnimatedVisibility(vm.layer == Layer.LOCK, enter = fadeIn(), exit = fadeOut()) { LockLayer(vm, act) }
            AnimatedVisibility(
                vm.openFolder >= 0,
                enter = scaleIn(animSpec(c), 0.85f) + fadeIn(),
                exit = fadeOut(),
            ) { FolderView(vm, act) }
            if (vm.menu != null) AppMenu(vm, act)
            if (vm.folderPick != null) FolderPicker(vm)
            if (vm.picker) WidgetPicker(vm, act)
            IslandLayer(vm, act)
        }
    }
}
