package dev.droidlux

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.droidlux.engine.Installer
import dev.droidlux.engine.Sessions
import dev.droidlux.engine.Tier
import dev.droidlux.ui.components.LocalWallBackdrop
import dev.droidlux.ui.components.Wallpaper
import dev.droidlux.ui.components.panel
import dev.droidlux.ui.install.InstallPage
import dev.droidlux.ui.linux.LinuxScreen
import dev.droidlux.ui.manage.ManagePage
import dev.droidlux.ui.settings.SettingsPage
import dev.droidlux.ui.theme.DroidLuxTheme
import dev.droidlux.ui.theme.LocalSettings
import dev.droidlux.ui.theme.Settings

class MainActivity : ComponentActivity() {
    /** A rootfs file opened or shared into DroidLux, waiting for the user to confirm. */
    private val incoming = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settings = Settings(this)
        if (settings.device.tier == Tier.High) preferFastestRefreshRate()
        if (savedInstanceState == null) takeImport(intent)
        setContent { DroidLuxTheme(settings) { AppShell(incoming) } }
    }

    override fun onStart() {
        super.onStart()
        Sessions.pause(false)
    }

    override fun onStop() {
        super.onStop()
        // Installs keep going in the background (foreground service); a running system pauses unless allowed to run.
        val background = getSharedPreferences("settings", MODE_PRIVATE).getBoolean("background", false)
        if (!background && !Installer.busy && !isChangingConfigurations && Sessions.running.value.isNotEmpty()) Sessions.pause(true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeImport(intent)
    }

    private fun takeImport(i: Intent?) {
        incoming.value = when (i?.action) {
            Intent.ACTION_VIEW -> i.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        } ?: incoming.value
    }
}

/** On 90/120/144 Hz panels, ask for the top rate at the current resolution so scrolling and glass stay fluid. */
private fun ComponentActivity.preferFastestRefreshRate() {
    val display = if (Build.VERSION.SDK_INT >= 30) display else @Suppress("DEPRECATION") windowManager.defaultDisplay
    val current = display?.mode ?: return
    val best = display.supportedModes
        .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
        .maxByOrNull { it.refreshRate } ?: return
    window.attributes = window.attributes.also { it.preferredDisplayModeId = best.modeId }
}

enum class Page(val label: String, val icon: ImageVector) {
    Manage("Manage", Icons.Rounded.Storage),
    Install("Install", Icons.Rounded.Download),
    Settings("Settings", Icons.Rounded.Settings),
}

@Composable
fun AppShell(incoming: MutableState<Uri?>) {
    val ctx = LocalContext.current
    val settings = LocalSettings.current
    var page by rememberSaveable { mutableStateOf(Page.Install) }
    var linuxFor by rememberSaveable { mutableStateOf<String?>(null) }
    val wall = rememberLayerBackdrop()
    val screen = rememberLayerBackdrop()

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().layerBackdrop(screen)) {
            Wallpaper(Modifier.fillMaxSize().layerBackdrop(wall))
            CompositionLocalProvider(LocalWallBackdrop provides wall) {
                AnimatedContent(
                    targetState = page,
                    transitionSpec = {
                        if (settings.reduceMotion) EnterTransition.None togetherWith ExitTransition.None
                        else (fadeIn() + scaleIn(initialScale = 0.96f)) togetherWith fadeOut()
                    },
                    label = "page",
                ) { p ->
                    when (p) {
                        Page.Install -> InstallPage(onOpenLinux = { linuxFor = it })
                        Page.Manage -> ManagePage(onOpenLinux = { linuxFor = it })
                        Page.Settings -> SettingsPage()
                    }
                }
            }
        }
        FloatingBar(page, { page = it }, screen, Modifier.align(Alignment.BottomCenter))
        linuxFor?.let { id -> LinuxScreen(id, onClose = { linuxFor = null }) }
    }

    incoming.value?.let { uri ->
        AlertDialog(
            onDismissRequest = { incoming.value = null },
            title = { Text("Boot this file?") },
            text = { Text("DroidLux will unpack it as a new Linux system and try to boot it. If it can't, you'll see why, and the error log is kept.") },
            confirmButton = {
                TextButton(onClick = { Installer.importDisk(ctx, uri); incoming.value = null; page = Page.Install; linuxFor = null }) { Text("Boot it") }
            },
            dismissButton = { TextButton(onClick = { incoming.value = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun FloatingBar(page: Page, onSelect: (Page) -> Unit, backdrop: Backdrop, modifier: Modifier) {
    Row(
        modifier
            .navigationBarsPadding()
            .padding(bottom = 16.dp)
            .panel(CircleShape, backdrop, MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Page.entries.forEach { p -> BarItem(p, p == page, center = p == Page.Install) { onSelect(p) } }
    }
}

@Composable
private fun BarItem(p: Page, selected: Boolean, center: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) c.primary else Color.Transparent, label = "bg")
    val fg by animateColorAsState(if (selected) c.onPrimary else c.onSurface, label = "fg")
    val size by animateDpAsState(
        if (center) 60.dp else if (selected) 52.dp else 48.dp,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow), label = "size",
    )
    var hasFocus by remember { mutableStateOf(false) }
    val focused = hasFocus && LocalInputModeManager.current.inputMode == InputMode.Keyboard
    Box(
        Modifier
            .size(size)
            .onFocusChanged { hasFocus = it.isFocused }
            .then(if (focused) Modifier.border(3.dp, c.tertiary, CircleShape) else Modifier)
            .clip(CircleShape)
            .background(if (center && !selected) c.primaryContainer.copy(alpha = 0.6f) else bg)
            .clickable(role = Role.Tab, onClickLabel = p.label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(p.icon, contentDescription = p.label, tint = if (center && !selected) c.onPrimaryContainer else fg,
            modifier = Modifier.size(if (center) 30.dp else 24.dp))
    }
}
