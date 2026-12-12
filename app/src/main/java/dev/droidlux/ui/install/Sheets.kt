package dev.droidlux.ui.install

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import dev.droidlux.engine.Catalog
import dev.droidlux.engine.Check
import dev.droidlux.engine.Compat
import dev.droidlux.engine.Distro
import dev.droidlux.engine.Installer
import dev.droidlux.engine.LinuxApp
import dev.droidlux.engine.Perf
import dev.droidlux.ui.components.CheckRow
import dev.droidlux.ui.components.JobStatus
import dev.droidlux.ui.components.Logo
import dev.droidlux.ui.components.SectionTitle
import dev.droidlux.ui.components.rememberDownloadConsent
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.RadioButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import dev.droidlux.ui.theme.LocalSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun networkChecks(ctx: Context, wifiOnly: Boolean): List<Check> {
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val online = Installer.online(ctx)
    return listOfNotNull(
        Check("Internet connection", online, if (online) "needed once to download" else "offline: connect to download"),
        if (wifiOnly && online) Check("Wi-Fi connection", !cm.isActiveNetworkMetered,
            if (cm.isActiveNetworkMetered) "on mobile data; Wi-Fi only is on in Settings" else "connected") else null,
    )
}

@Composable
private fun Fact(label: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.4f))
    Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.6f))
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DistroSheet(versions: List<Distro>, onDismiss: () -> Unit, onOpenLinux: (String) -> Unit) {
    val ctx = LocalContext.current
    var d by remember { mutableStateOf(versions.firstOrNull { Installer.isInstalled(ctx, it.id) } ?: versions.first()) }
    val settings = LocalSettings.current
    val uri = LocalUriHandler.current
    val jobs by Installer.jobs.collectAsState()
    val changes by Installer.changes.collectAsState()
    val job = jobs[d.id]
    val installed = remember(changes) { Installer.isInstalled(ctx, d.id) }
    val checks by produceState<List<Check>?>(null, d, changes) {
        value = withContext(Dispatchers.IO) { Compat.run(ctx, d) } + if (installed) emptyList() else networkChecks(ctx, settings.wifiOnly)
    }
    val dev = settings.device
    val consent = rememberDownloadConsent()
    var kit by remember { mutableStateOf(Catalog.KITS[1]) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.padding(horizontal = 24.dp), contentPadding = PaddingValues(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Logo(d.id, d.name, d.color, 56.dp)
                    Column(Modifier.padding(start = 14.dp)) {
                        Text(d.name, style = MaterialTheme.typography.headlineSmall)
                        Text(d.version, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            if (versions.size > 1) item {
                SectionTitle("Version")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    versions.forEach { v ->
                        val mark = when {
                            Installer.isInstalled(ctx, v.id) -> " · installed"
                            v == versions.first() -> " · newest"
                            else -> ""
                        }
                        FilterChip(selected = v == d, onClick = { d = v }, label = { Text(v.version + mark) })
                    }
                }
            }
            item { Text(d.description) }
            item {
                SectionTitle("On this device")
                Fact("Needs", "${d.minRamMb} MB RAM · ${(d.minFreeMb * Compat.SPACE_FACTOR).toLong()} MB free space")
                Fact("You have", "${dev.ramMb} MB RAM · ${dev.freeBytes / (1024 * 1024)} MB free · ${dev.cores} cores")
                Fact("How it runs", "Native ${dev.abi} code under proot: no emulation, but no own kernel. " +
                    "Expect near-native CPU speed and slower file access.")
                Fact("Not available", "systemd, kernel modules, Docker, direct Wi-Fi or Bluetooth control")
            }
            item { SectionTitle("Can this device run it?") }
            val list = checks
            if (list == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) } else items(list) { CheckRow(it) }
            if (job != null) item { JobStatus(job) }
            item {
                Spacer(Modifier.size(8.dp))
                if (installed) {
                    Button(onClick = { onDismiss(); onOpenLinux(d.id) }, Modifier.fillMaxWidth()) { Text("Boot ${d.name}") }
                } else {
                    val can = list != null && list.all { it.ok } && job?.running != true
                    val apps = remember { Catalog.apps(ctx) }
                    val desktop = apps.firstOrNull { it.id == "xfce" }?.install?.containsKey(d.family) == true
                    if (desktop) {
                        SectionTitle("Apps to start with")
                        Catalog.KITS.forEach { k ->
                            val kitApps = apps.filter { it.id in k.apps && it.install.containsKey(d.family) }
                            KitOption(k, kitApps.joinToString { it.name.substringBefore(" (") }, kitApps.sumOf { it.sizeMb }, kit == k) { kit = k }
                        }
                        val total = d.minFreeMb + 800 + apps.filter { it.id in kit.apps && it.install.containsKey(d.family) }.sumOf { it.sizeMb }
                        Button(onClick = { consent { Installer.install(ctx, d, full = true, kit = kit.apps) } }, enabled = can, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                            Text(if (job?.error != null) "Try again" else "Install with desktop · about ${"%.1f".format(total / 1000.0)} GB")
                        }
                        Text("Boots straight into the XFCE desktop. The apps install in the background; the desktop opens before they finish.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.size(8.dp))
                    }
                    OutlinedButton(onClick = { consent { Installer.install(ctx, d, full = false) } }, enabled = can, modifier = Modifier.fillMaxWidth()) {
                        Text(if (job?.error != null && !desktop) "Try again" else "Install minimal system")
                    }
                    Text("The base system only, opens in a terminal. Add the desktop or other software at any time.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (d.website.isNotBlank()) AssistChip({ runCatching { uri.openUri(d.website) } }, label = { Text("Website") })
                    if (d.source.isNotBlank()) AssistChip({ runCatching { uri.openUri(d.source) } }, label = { Text("Source code") })
                }
                if (d.license.isNotBlank()) Text(d.license, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AppSheet(app: LinuxApp, onDismiss: () -> Unit, onInfo: () -> Unit, onOpenLinux: (String) -> Unit) {
    val ctx = LocalContext.current
    val changes by Installer.changes.collectAsState()
    val jobs by Installer.jobs.collectAsState()
    val targets = remember(changes) { Catalog.installed(ctx).filter { app.install.containsKey(it.family) } }
    var target by remember(targets) { mutableStateOf(targets.firstOrNull()) }
    val job = jobs["app:${app.id}"]
    val consent = rememberDownloadConsent()
    val have = remember(changes, target) { target?.let { app.id in Installer.installedApps(ctx, it.id) } == true }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Logo(app.id, app.name, 0xFF607D8B, 56.dp)
                Text(app.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 14.dp).weight(1f))
                TextButton(onClick = onInfo) { Text("More info") }
            }
            Text(app.description)
            if (targets.isEmpty()) {
                Text(
                    "Install a Linux system that supports this first (${app.install.keys.joinToString { familyName(it) }}).",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                SectionTitle("Install into")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    targets.forEach { d -> FilterChip(target == d, { target = d }, label = { Text(d.name) }) }
                }
                if (have && job?.running != true) {
                    Text(
                        when (app.runs) {
                            "desktop" -> "Installed in ${target?.name}. Find it in the desktop's Applications menu."
                            "browser" -> "Installed in ${target?.name}. Start it from the terminal, then open its address in a browser."
                            else -> "Installed in ${target?.name}. Run it from the terminal."
                        } + if (app.notes.isNotBlank()) "\n${app.notes}" else "",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
                    )
                    Button(onClick = { onDismiss(); target?.let { onOpenLinux(it.id) } }, Modifier.fillMaxWidth()) { Text("Open ${target?.name}") }
                }
                val label = if (have) "Reinstall" else if (app.sizeMb > 0) "Install · about ${app.sizeMb} MB" else "Install"
                val go = { target?.let { t -> consent { Installer.installApp(ctx, t, app) } }; Unit }
                if (have) OutlinedButton(onClick = go, enabled = target != null && job?.running != true, modifier = Modifier.fillMaxWidth()) { Text(label) }
                else Button(onClick = go, enabled = target != null && job?.running != true, modifier = Modifier.fillMaxWidth()) { Text(label) }
            }
            if (job != null) JobStatus(job)
            OutlinedButton(onClick = onDismiss, Modifier.fillMaxWidth()) { Text("Close") }
        }
    }
}

@Composable
private fun KitOption(k: dev.droidlux.engine.Kit, names: String, sizeMb: Int, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .border(if (selected) 2.dp else 1.dp, if (selected) c.primary else c.outlineVariant, RoundedCornerShape(20.dp))
            .selectable(selected, onClick = onClick, role = Role.RadioButton).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(k.name + if (sizeMb > 0) " · about $sizeMb MB" else "", style = MaterialTheme.typography.titleSmall)
            Text(if (names.isNotEmpty()) names else k.description, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
    }
}

private fun familyName(f: String) = when (f) {
    "apt" -> "Ubuntu/Debian"; "apk" -> "Alpine"; "pacman" -> "Arch"; "dnf" -> "Fedora"; else -> f
}

/** Everything about one piece of software: what it is, where it comes from, and how it will run on this device. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AppInfoSheet(app: LinuxApp, onDismiss: () -> Unit) {
    val settings = LocalSettings.current
    val uri = LocalUriHandler.current
    val dev = settings.device
    val perf = remember(app) { Perf.estimate(app, dev) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.padding(horizontal = 24.dp), contentPadding = PaddingValues(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Logo(app.id, app.name, 0xFF607D8B, 56.dp)
                    Column(Modifier.padding(start = 14.dp)) {
                        Text(app.name, style = MaterialTheme.typography.headlineSmall)
                        Text(app.category, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            item { Text(app.description, style = MaterialTheme.typography.bodyLarge) }
            item {
                SectionTitle("On your ${dev.model}")
                Text(perf.label, style = MaterialTheme.typography.titleMedium,
                    color = if (perf.good) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                Text(perf.detail, style = MaterialTheme.typography.bodyMedium)
                Fact("Your hardware", "${dev.abi} · ${dev.cores} cores · ${dev.ramMb} MB RAM · ${dev.tier.name.lowercase()}-end")
                if (app.minRamMb > 0) Fact("Needs", "${app.minRamMb} MB RAM or more")
                if (app.sizeMb > 0) Fact("Download + install", "about ${app.sizeMb} MB")
            }
            item {
                SectionTitle("How it runs")
                Fact("Opens in", when (app.runs) {
                    "desktop" -> "The XFCE desktop (install it first)"; "browser" -> "Your browser, from inside Linux"; else -> "The terminal"
                })
                Fact("Works on", app.install.keys.joinToString { familyName(it) })
                Fact("Licence", app.license.ifBlank { "see website" })
                if (app.notes.isNotBlank()) Text(app.notes, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
            }
            item {
                SectionTitle("Links")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip({ runCatching { uri.openUri(app.website) } }, label = { Text("Website") })
                    if (app.source.isNotBlank()) AssistChip({ runCatching { uri.openUri(app.source) } },
                        label = { Text(if ("github.com" in app.source) "GitHub" else "Source code") })
                }
            }
        }
    }
}
