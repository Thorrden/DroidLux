package dev.droidlux.ui.settings

import android.os.Build
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.droidlux.engine.Fs
import dev.droidlux.engine.Logs
import dev.droidlux.ui.components.ChoiceRow
import dev.droidlux.ui.components.NavRow
import dev.droidlux.ui.components.PageHeader
import dev.droidlux.ui.components.SectionTitle
import dev.droidlux.ui.components.ToggleRow
import dev.droidlux.ui.components.pagePadding
import dev.droidlux.ui.components.panel
import dev.droidlux.ui.theme.IconColor
import dev.droidlux.ui.theme.LocalSettings
import dev.droidlux.ui.theme.ThemeMode
import java.io.File

@Composable
fun SettingsPage() {
    val s = LocalSettings.current
    val ctx = LocalContext.current
    var credits by remember { mutableStateOf(false) }
    var logs by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val cacheSize = remember(refresh) { Fs.treeSize(ctx.cacheDir) }
    val logCount = remember(refresh, logs) { Logs.list(ctx).size }

    LazyColumn(contentPadding = pagePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageHeader("Settings", "Make DroidLux yours.") }

        item {
            Card("Look") {
                ToggleRow("Liquid glass", if (s.glassSupported) "Glass panels that bend the light behind them. Off uses Material You." else "Needs Android 12 or newer.",
                    s.glassOn, enabled = s.glassSupported, s::updateGlass)
                ToggleRow("Dynamic color", "Take colours from your wallpaper.", s.dynamicColor, enabled = Build.VERSION.SDK_INT >= 31, s::updateDynamic)
                ToggleRow("Moving background", "Slowly drifting colours behind the glass. Uses a little battery.", s.animateWallpaper,
                    enabled = s.glassOn, s::updateAnimateWallpaper)
                ToggleRow("Reduce motion", "Fewer animations everywhere.", s.reduceMotion, onChange = s::updateReduceMotion)
                ChoiceRow("Theme", null, ThemeMode.entries.map { it to it.name }, s.theme, s::updateTheme)
            }
        }
        item {
            Card("App icon") {
                Text("Background colour of the DroidLux icon on your home screen. Your launcher may take a moment to update.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp))
                FlowRow(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconColor.entries.forEach { c -> Swatch(c, c == s.iconColor) { s.updateIconColor(c) } }
                }
            }
        }
        item {
            Card("Linux") {
                ToggleRow("Run Linux in the background", "On: Linux keeps running when you leave DroidLux, with a notification. Off: it pauses and resumes when you come back.",
                    s.keepAlive, onChange = s::updateKeepAlive)
                ToggleRow("Set up automatically", "Boot straight into the desktop: DroidLux installs and starts it for you, and repairs failed installs on its own.",
                    s.autoSetup, onChange = s::updateAutoSetup)
                Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    Text("Terminal text size: ${s.termFontSize}", style = MaterialTheme.typography.bodyLarge)
                    Slider(s.termFontSize.toFloat(), { s.updateTermFontSize(it.toInt()) }, valueRange = 8f..32f, steps = 23)
                }
                ToggleRow("Extra keys", "Esc, Tab, Ctrl, Alt and arrows above the keyboard for touchscreens.", s.extraKeys, onChange = s::updateExtraKeys)
                ChoiceRow("Desktop touch", "Touch: tap where you want to click. Trackpad: drag a pointer like a laptop; two fingers to right-click and scroll.",
                    listOf("touch" to "Touch", "trackpad" to "Trackpad"), s.touchMode, s::updateTouchMode)
                Text("Per-system options (CPU, memory, storage, user, phone access…) are under Manage → Boot settings.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
        }
        item {
            Card("Downloads and storage") {
                ToggleRow("Download over Wi-Fi only", "Block system downloads on mobile data.", s.wifiOnly, onChange = s::updateWifiOnly)
                NavRow("Clear download cache", "${Formatter.formatShortFileSize(ctx, cacheSize)} of unfinished downloads and temporary files") {
                    ctx.cacheDir.listFiles()?.filter { it.name != "proot-tmp" }?.forEach { Fs.deleteTree(it) }
                    refresh++
                }
                NavRow("Error logs", if (logCount == 0) "No errors so far" else "$logCount saved on this device") { logs = true }
            }
        }
        item {
            Card("Privacy") {
                Text(
                    "DroidLux collects no data. No accounts, analytics, ads or trackers, and no crash reports leave your device. " +
                        "The only internet traffic is the downloads you start, straight from each project's official mirrors. " +
                        "Cloud backup is off, and error logs stay on the device unless you share one yourself.",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
        }
        item {
            Card("About") {
                NavRow("Credits and licences", "Every Linux system, app and library, with links and licence texts") { credits = true }
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("DroidLux ${appVersion(ctx)} · Apache-2.0 · Made by Thorrden", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Free and open source. Provided as is, without warranty of any kind. Linux distributions, programs and logos " +
                            "are trademarks of their owners; DroidLux is not affiliated with or endorsed by them.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("Device profile: ${s.device.tier.name.lowercase()}-end" + if (s.device.isTv) ", TV" else "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    if (credits) CreditsScreen(onClose = { credits = false })
    if (logs) LogsScreen(onClose = { logs = false; refresh++ })
}

private fun appVersion(ctx: android.content.Context) =
    runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""

@Composable
private fun Card(title: String, content: @Composable ColumnScope.() -> Unit) = Column {
    SectionTitle(title, Modifier.padding(start = 4.dp))
    Column(Modifier.fillMaxWidth().panel().padding(vertical = 8.dp), content = content)
}

@Composable
private fun Swatch(c: IconColor, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp)
            .background(Brush.linearGradient(listOf(Color(c.top), Color(c.bottom))), CircleShape)
            .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else Color(0x33000000), CircleShape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = "${c.label} icon" + if (selected) ", selected" else "" },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Rounded.Check, null, tint = if (c == IconColor.Snow || c == IconColor.Mint) Color.Black else Color.White)
    }
}

@Composable
fun LogsScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var files by remember { mutableStateOf(Logs.list(ctx)) }
    var open by remember { mutableStateOf<File?>(null) }
    dev.droidlux.ui.components.FullScreen("Error logs", onClose, actions = {
        if (files.isNotEmpty()) TextButton(onClick = { Logs.clear(ctx); files = Logs.list(ctx) }) { Text("Delete all") }
    }) {
        if (files.isEmpty()) Text("Nothing has failed yet. When an install, import or boot fails, its log is kept here.",
            modifier = Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn {
            items(files.size) { i ->
                val f = files[i]
                val why = remember(f) { runCatching { f.useLines { l -> l.firstOrNull { it.startsWith("Why:") } } }.getOrNull()?.removePrefix("Why:")?.trim() }
                NavRow(f.nameWithoutExtension, why ?: "") { open = f }
            }
        }
    }
    open?.let { dev.droidlux.ui.components.LogViewer(it) { open = null } }
}
