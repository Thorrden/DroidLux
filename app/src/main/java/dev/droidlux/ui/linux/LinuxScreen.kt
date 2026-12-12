package dev.droidlux.ui.linux

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.droidlux.engine.BootConfig
import dev.droidlux.engine.Catalog
import dev.droidlux.engine.Installer
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.droidlux.ui.components.Wallpaper
import dev.droidlux.ui.components.panel
import dev.droidlux.engine.Sessions
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.droidlux.engine.Tier
import dev.droidlux.ui.components.JobStatus
import dev.droidlux.ui.theme.LocalSettings
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val Term = Color(0xFF0B0E12)
private val Green = Color(0xFF3DDC84)

/**
 * Fullscreen Linux: a real terminal, or the XFCE desktop. Closing only hides this screen; the session keeps running
 * until the power button stops it. Installed software lives in the rootfs, so it always stays.
 */
@Composable
fun LinuxScreen(distroId: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val settings = LocalSettings.current
    val cfg = remember(distroId) { BootConfig.load(ctx, distroId) }
    val name = remember(distroId) { Catalog.find(ctx, distroId)?.name ?: distroId }
    var desktopMode by rememberSaveable {
        mutableStateOf(Sessions.desktopDistro == distroId || (distroId !in Sessions.running.value && cfg.startMode == "desktop"))
    }
    val activity = LocalView.current.context as? Activity
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) { if (Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS) }

    // Immersive fullscreen while Linux is in front.
    DisposableEffect(activity) {
        val w = activity?.window
        val c = w?.let { WindowCompat.getInsetsController(it, it.decorView) }
        c?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { c?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    // A desktop wants a wide screen; let the sensor pick which landscape.
    DisposableEffect(activity, desktopMode) {
        val before = activity?.requestedOrientation
        if (desktopMode && !settings.device.isTv) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { if (before != null) activity.requestedOrientation = before }
    }
    BackHandler(onBack = onClose)

    val controls: @Composable () -> Unit = {
        IconButton(onClick = { desktopMode = !desktopMode }) {
            Icon(if (desktopMode) Icons.Rounded.Terminal else Icons.Rounded.DesktopWindows,
                if (desktopMode) "Show terminal" else "Show desktop", tint = Color.White)
        }
        IconButton(onClick = onClose) { Icon(Icons.Rounded.CloseFullscreen, "Leave Linux running in the background", tint = Color.White) }
        IconButton(onClick = { Sessions.stopAll(ctx, distroId); onClose() }) {
            Icon(Icons.Rounded.PowerSettingsNew, "Shut down this Linux session", tint = Color(0xFFFF8A80))
        }
    }

    Box(Modifier.fillMaxSize().background(Term)) {
        if (desktopMode) DesktopPane(distroId, cfg, controls)
        else Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$name · ${cfg.user}", color = Green, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                controls()
            }
            TerminalPane(distroId, Modifier.weight(1f))
        }
    }
}

/** Receives events from the viewer page. Calls arrive on a WebView thread. */
private class ViewerBridge(val onModifiersReleased: () -> Unit, val onConnect: () -> Unit, val clip: ClipSync) {
    private val main = Handler(Looper.getMainLooper())
    @JavascriptInterface fun onModifiers(@Suppress("UNUSED_PARAMETER") s: String) { main.post(onModifiersReleased) }
    @JavascriptInterface fun onConnected() { main.post(onConnect) }
    @JavascriptInterface fun onClipboard(text: String) { main.post { clip.fromLinux(text) } }
}

/**
 * Keeps Android's clipboard and the Linux desktop's in step. [last] is the text both sides already share, so a copy
 * doesn't bounce back and forth.
 */
private class ClipSync(ctx: android.content.Context, val toLinux: (String) -> Unit) {
    private val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
    private val app = ctx.applicationContext
    private var last: String? = null
    private val listener = android.content.ClipboardManager.OnPrimaryClipChangedListener { push() }

    fun fromLinux(text: String) {
        if (text == last) return
        last = text
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Linux", text))
    }

    /** Sends Android's clipboard to Linux if it changed. Android only allows this while DroidLux is in front. */
    fun push() {
        val text = runCatching { cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(app)?.toString() }.getOrNull()
        if (text.isNullOrEmpty() || text == last) return
        last = text
        toLinux(text)
    }

    fun start() = cm.addPrimaryClipChangedListener(listener)
    fun stop() = cm.removePrimaryClipChangedListener(listener)
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun DesktopPane(distroId: String, cfg: BootConfig, controls: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val settings = LocalSettings.current
    val changes by Installer.changes.collectAsState()
    val jobs by Installer.jobs.collectAsState()
    var url by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var expanded by remember { mutableStateOf(true) }
    var keys by remember { mutableStateOf(false) }
    val mods = remember { mutableStateOf(setOf<String>()) }
    val ready = remember(changes, jobs["app:xfce"]?.running) { Sessions.hasDesktop(ctx, distroId) }
    val config = LocalConfiguration.current
    fun js(code: String) = web?.evaluateJavascript(code, null)
    val clip = remember { ClipSync(ctx) { text -> web?.evaluateJavascript("dl.paste(${org.json.JSONObject.quote(text)})", null) } }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        clip.start()
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev -> if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME) clip.push() }
        owner.lifecycle.addObserver(obs)
        onDispose { clip.stop(); owner.lifecycle.removeObserver(obs) }
    }
    // The toolbar floats where the user dragged it last, measured from the top-right corner.
    val prefs = remember { ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
    var bar by remember { mutableStateOf(androidx.compose.ui.geometry.Offset(prefs.getFloat("barX", 0f), prefs.getFloat("barY", 0f))) }
    var area by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var barSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    fun clampBar(o: androidx.compose.ui.geometry.Offset) = if (area.width == 0) o else androidx.compose.ui.geometry.Offset(
        o.x.coerceIn(-(area.width - barSize.width).coerceAtLeast(0).toFloat(), 0f),
        o.y.coerceIn(0f, (area.height - barSize.height).coerceAtLeast(0).toFloat()),
    )

    if (!ready) {
        val distro = remember { Catalog.find(ctx, distroId) }
        val xfce = remember { Catalog.apps(ctx).first { it.id == "xfce" } }
        val job = jobs["app:xfce"]
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { controls() }
            val supported = distro != null && xfce.install.containsKey(distro.family)
            // Boot means boot: fetch the desktop without asking, unless the user turned automatic setup off.
            LaunchedEffect(supported) { if (supported && settings.autoSetup && jobs["app:xfce"] == null) Installer.installApp(ctx, distro!!, xfce) }
            Text(if (job?.running == true) "Setting up the ${distro?.name ?: "Linux"} desktop" else "The desktop isn't installed in this system yet",
                color = Color.White, style = MaterialTheme.typography.titleLarge)
            Text(
                if (supported) "About 800 MB, downloaded once. It keeps going if you switch to other apps, and the desktop opens by itself when it's ready."
                else "DroidLux has no desktop recipe for this system's package manager (${distro?.family}). Install XFCE, TigerVNC and noVNC yourself from the terminal.",
                color = Color.Gray,
            )
            Column(Modifier.widthIn(max = 720.dp).weight(1f, fill = false)) { if (job != null) CompositionLocalProvider(LocalContentColor provides Color.White.copy(alpha = 0.8f)) { JobStatus(job) } }
            if (supported && job?.running != true) Button(onClick = { Installer.installApp(ctx, distro!!, xfce) }) {
                Text(if (job?.error != null) "Try again" else "Install desktop")
            }
        }
        return
    }

    LaunchedEffect(distroId, attempt) {
        error = null
        val m = ctx.resources.displayMetrics
        // Landscape desktop sized to the device: fewer pixels on slow hardware, sharper on fast.
        val long = max(m.widthPixels, m.heightPixels); val short = min(m.widthPixels, m.heightPixels)
        val (w, h) = cfg.resolution.toIntOrNull()?.let { hh -> (hh.toFloat() * long / short).roundToInt() and 1.inv() to hh }
            ?: run {
                val cap = when (settings.device.tier) { Tier.Low -> 1280; Tier.Mid -> 1600; Tier.High -> 1920 }
                val ww = min(long, cap); ww to ((ww.toFloat() * short / long).roundToInt() and 1.inv())
            }
        val phone = config.smallestScreenWidthDp < 600 && !settings.device.isTv
        val dpi = cfg.dpi.takeIf { it > 0 } ?: if (phone) 120 else 96
        url = runCatching { Sessions.startDesktop(ctx, distroId, w, h, dpi) + "&mode=${settings.touchMode}" }
            .onFailure { error = it.message }.getOrNull()
    }

    val u = url
    when {
        error != null -> Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
            Text(error!!, color = Color(0xFFFF8A80), modifier = Modifier.padding(24.dp))
            Button(onClick = { attempt++ }) { Text("Try again") }
        }
        u == null -> Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = Green)
            Text("Booting ${remember { Catalog.find(ctx, distroId)?.name ?: "Linux" }}…", color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp))
        }
        else -> Box(Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize().imePadding(),
                factory = {
                    DesktopWebView(it).apply {
                        touchMode = settings.touchMode != "trackpad"
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        setBackgroundColor(android.graphics.Color.BLACK)
                        this.settings.javaScriptEnabled = true
                        this.settings.domStorageEnabled = true
                        keepScreenOn = true
                        addJavascriptInterface(ViewerBridge({ mods.value = emptySet() }, { clip.push() }, clip), "DroidLux")
                        webViewClient = WebViewClient() // stay inside the app
                        loadUrl(u)
                        isFocusableInTouchMode = true
                        requestFocus() // hardware keys come here first
                        web = this
                    }
                },
                onRelease = { it.destroy(); web = null },
            )
            // Floating controls: drag the handle to move them anywhere, or collapse them to a dot.
            Box(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp).onSizeChanged { area = it; bar = clampBar(bar) }) {
                Row(
                    Modifier.align(Alignment.TopEnd)
                        .offset { IntOffset(bar.x.roundToInt(), bar.y.roundToInt()) }
                        .onSizeChanged { barSize = it }
                        .background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.DragIndicator, "Move the toolbar", tint = Color.White.copy(alpha = 0.8f),
                        modifier = Modifier.padding(start = 6.dp, end = 2.dp).size(28.dp).pointerInput(Unit) {
                            detectDragGestures(
                                onDragEnd = { prefs.edit().putFloat("barX", bar.x).putFloat("barY", bar.y).apply() },
                            ) { change, d -> change.consume(); bar = clampBar(bar + d) }
                        },
                    )
                    if (expanded) {
                        IconButton(onClick = { js("dl.keyboard()"); keys = true }) { Icon(Icons.Rounded.Keyboard, "Show keyboard", tint = Color.White) }
                        val trackpad = settings.touchMode == "trackpad"
                        IconButton(onClick = {
                            val next = if (trackpad) "touch" else "trackpad"
                            settings.updateTouchMode(next); js("dl.setMode('$next')")
                            (web as? DesktopWebView)?.touchMode = next == "touch"
                        }) {
                            Icon(if (trackpad) Icons.Rounded.Mouse else Icons.Rounded.TouchApp,
                                if (trackpad) "Trackpad mode, switch to touch" else "Touch mode, switch to trackpad", tint = Color.White)
                        }
                        TextButton(onClick = { keys = !keys }) { Text("Keys", color = if (keys) Green else Color.White) }
                        controls()
                    }
                    IconButton(onClick = { expanded = !expanded }) { Icon(Icons.Rounded.MoreHoriz, if (expanded) "Hide controls" else "Show controls", tint = Color.White) }
                }
            }
            ProcessLimitNote(Modifier)
            if (keys) DesktopKeys(Modifier.align(Alignment.BottomCenter).imePadding(), mods.value,
                onLatch = { m -> val on = m !in mods.value; mods.value = if (on) mods.value + m else mods.value - m; js("dl.latch('$m', $on)") },
                onKey = { js("dl.key('$it')") },
                onCtrlAltDel = { js("dl.ctrlAltDel()") })
        }
    }
}

/**
 * Recommends lifting Android's process limit, which otherwise closes the desktop. Drawn in the app's own style:
 * liquid glass over the app wallpaper, or a Material card. Checked again whenever the user comes back.
 */
@Composable
private fun ProcessLimitNote(modifier: Modifier) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
    var active by remember { mutableStateOf(Sessions.processLimitActive(ctx)) }
    var later by rememberSaveable { mutableStateOf(prefs.getBoolean("limitNoteHidden", false)) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME) active = Sessions.processLimitActive(ctx)
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    if (!active || later) return

    val sdk = android.os.Build.VERSION.SDK_INT
    val devEnabled = android.provider.Settings.Global.getInt(ctx.contentResolver, android.provider.Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
    val c = MaterialTheme.colorScheme
    val wall = rememberLayerBackdrop()
    Box(modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }, contentAlignment = Alignment.Center) {
        Wallpaper(Modifier.fillMaxSize().layerBackdrop(wall))
        Column(
            Modifier.safeDrawingPadding().padding(20.dp).widthIn(max = 560.dp).panel(backdrop = wall)
                .verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.Memory, null, tint = c.primary, modifier = Modifier.size(32.dp))
                Column {
                    Text("Recommended", style = MaterialTheme.typography.labelLarge, color = c.primary)
                    Text("Keep the desktop from closing", style = MaterialTheme.typography.titleLarge, color = c.onSurface)
                }
            }
            Text(
                "Android closes apps that start more than 32 processes. A Linux desktop with a few programs open needs more, " +
                    "so Android can shut it down without warning. Turning this limit off only changes how Android manages " +
                    "background processes, and you can turn it back on at any time.",
                style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
            )
            val steps = when {
                sdk >= 34 && !devEnabled -> listOf(
                    "Open About phone and tap Build number seven times to show Developer options.",
                    "Open Developer options and turn on \"Disable child process restrictions\".",
                    "Come back to DroidLux.",
                )
                sdk >= 34 -> listOf("Open Developer options.", "Turn on \"Disable child process restrictions\".", "Come back to DroidLux.")
                else -> listOf("Connect the device to a computer with adb.", "Run the command below once.", "Come back to DroidLux.")
            }
            steps.forEachIndexed { n, step ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(28.dp).background(c.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                        Text("${n + 1}", style = MaterialTheme.typography.labelLarge, color = c.onPrimaryContainer)
                    }
                    Text(step, style = MaterialTheme.typography.bodyMedium, color = c.onSurface)
                }
            }
            if (sdk < 34) {
                val cmd = if (sdk >= 32) "adb shell settings put global settings_enable_monitor_phantom_procs false"
                else "adb shell device_config set_sync_disabled_for_tests persistent && adb shell device_config put activity_manager max_phantom_processes 2147483647"
                val clip = LocalClipboardManager.current
                Text(cmd, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = c.onSurface,
                    modifier = Modifier.fillMaxWidth().background(c.surfaceContainerHighest.copy(alpha = 0.7f), RoundedCornerShape(12.dp)).padding(12.dp))
                Button(onClick = { clip.setText(AnnotatedString(cmd)) }, Modifier.fillMaxWidth()) { Text("Copy command") }
            } else {
                Button(onClick = {
                    val action = if (devEnabled) android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS else android.provider.Settings.ACTION_DEVICE_INFO_SETTINGS
                    runCatching { ctx.startActivity(android.content.Intent(action)) }
                        .recoverCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) }
                }, Modifier.fillMaxWidth()) { Text(if (devEnabled) "Open Developer options" else "Open About phone") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClick = { prefs.edit().putBoolean("limitNoteHidden", true).apply(); later = true }) { Text("Don't show again") }
                OutlinedButton(onClick = { later = true }) { Text("Later") }
            }
        }
    }
}

@Composable
private fun DesktopKeys(modifier: Modifier, mods: Set<String>, onLatch: (String) -> Unit, onKey: (String) -> Unit, onCtrlAltDel: () -> Unit) {
    val keys = listOf("Escape" to "Esc", "Tab" to "Tab", "Ctrl" to "Ctrl", "Alt" to "Alt", "Super" to "Super", "Shift" to "Shift",
        "Left" to "←", "Down" to "↓", "Up" to "↑", "Right" to "→", "Home" to "Home", "End" to "End", "Delete" to "Del",
        "F1" to "F1", "F2" to "F2", "F4" to "F4", "F5" to "F5", "F11" to "F11")
    Row(modifier.fillMaxWidth().background(Color(0xE015191F)).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
        keys.forEach { (k, label) ->
            val modifierKey = k in setOf("Ctrl", "Alt", "Super", "Shift")
            val on = k in mods
            TextButton(onClick = { if (modifierKey) onLatch(k) else onKey(k) }) {
                Text(label, color = if (on) Green else Color.White, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
            }
        }
        TextButton(onClick = onCtrlAltDel) { Text("Ctrl+Alt+Del", color = Color.White) }
    }
}
