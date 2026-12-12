package dev.droidlux.ui.install

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import android.app.Activity
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.droidlux.engine.Catalog
import dev.droidlux.engine.Check
import dev.droidlux.engine.Compat
import dev.droidlux.engine.Device
import dev.droidlux.engine.Distro
import dev.droidlux.engine.Installer
import dev.droidlux.engine.Job
import dev.droidlux.engine.LinuxApp
import dev.droidlux.ui.components.JobProgress
import dev.droidlux.ui.components.JobStatus
import dev.droidlux.ui.components.Logo
import dev.droidlux.ui.components.PageHeader
import dev.droidlux.ui.components.SectionTitle
import dev.droidlux.ui.components.Watermark
import dev.droidlux.ui.components.cardButton
import dev.droidlux.ui.components.pagePadding
import dev.droidlux.ui.components.panel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun LazyGridScope.fullWidth(key: String? = null, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
fun InstallPage(onOpenLinux: (String) -> Unit) {
    val ctx = LocalContext.current
    var catalogRev by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { if (withContext(Dispatchers.IO) { Catalog.refresh(ctx) }) catalogRev++ }
    val groups = remember(catalogRev) { Catalog.groups(Catalog.distros(ctx)) }
    val apps = remember { Catalog.apps(ctx) }
    val changes by Installer.changes.collectAsState()
    val jobs by Installer.jobs.collectAsState()
    var sheetGroup by remember { mutableStateOf<List<Distro>?>(null) }
    var sheetApp by remember { mutableStateOf<LinuxApp?>(null) }
    var category by rememberSaveable { mutableStateOf("All") }
    var infoApp by remember { mutableStateOf<LinuxApp?>(null) }
    val customs = remember(changes) { Catalog.customs(ctx).filter { Installer.isInstalled(ctx, it.id) } }
    val online = remember(changes) { Installer.online(ctx) }
    // Check every system against this device once, then sort: what works here first.
    // Each card stands for its installed version if there is one, else the newest.
    val cards = remember(groups, changes) { groups.map { g -> (g.firstOrNull { Installer.isInstalled(ctx, it.id) } ?: g.first()) to g } }
    val checks by produceState<Map<String, List<Check>>?>(null, cards) {
        value = withContext(Dispatchers.IO) { cards.associate { (d, _) -> d.id to Compat.run(ctx, d) } }
    }
    val sorted = remember(checks) {
        val c = checks ?: return@remember cards.map { Triple(it.first, it.second, true) }
        cards.map { (d, g) -> Triple(d, g, c.getValue(d.id).all { ch -> ch.ok }) }.sortedByDescending { it.third }
    }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    val installedApps = remember(changes) { Catalog.installed(ctx).flatMap { Installer.installedApps(ctx, it.id) }.toSet() }
    val shown = remember(category, query) {
        val q = query.trim().lowercase()
        apps.filter { (category == "All" || it.category == category) && (q.isEmpty() || q in it.name.lowercase() || q in it.description.lowercase()) }
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(170.dp),
        contentPadding = pagePadding(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        fullWidth { PageHeader("DroidLux", "Real Linux on your device. No root needed.") }
        fullWidth {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("Systems", "Software · ${apps.size}").forEachIndexed { i, label ->
                    SegmentedButton(tab == i, { tab = i }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) }
                }
            }
        }
        if (tab == 0) {
            fullWidth { DeviceCard() }
            if (!online) fullWidth { OfflineNote() }
            fullWidth { SectionTitle("Runs on this device") }
            val (ok, no) = sorted.partition { it.third }
            items(ok, key = { it.second.first().group }, span = { GridItemSpan(minOf(2, maxLineSpan)) }) { (d, g, _) ->
                val installed = remember(changes) { Installer.isInstalled(ctx, d.id) }
                DistroCard(d, installed, g.firstNotNullOfOrNull { jobs[it.id] }, null, g.size) { sheetGroup = g }
            }
            items(customs, key = { it.id }, span = { GridItemSpan(minOf(2, maxLineSpan)) }) { d ->
                DistroCard(d, true, null, null) { onOpenLinux(d.id) }
            }
            fullWidth("import") { ImportCard(jobs[Installer.IMPORT]) }
            if (no.isNotEmpty()) {
                fullWidth { SectionTitle("Not supported on this device") }
                items(no, key = { it.second.first().group }, span = { GridItemSpan(minOf(2, maxLineSpan)) }) { (d, g, _) ->
                    val reason = checks?.get(d.id)?.firstOrNull { !it.ok }?.let { "${it.label}: ${it.detail}" }
                    DistroCard(d, false, null, reason, g.size) { sheetGroup = g }
                }
            }
        } else {
            fullWidth {
                OutlinedTextField(
                    query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(28.dp),
                    placeholder = { Text("Search ${apps.size} programs") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear search") } },
                )
            }
            fullWidth {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (listOf("All") + Catalog.CATEGORIES.filter { c -> apps.any { it.category == c } }).forEach { c ->
                        val n = if (c == "All") apps.size else apps.count { it.category == c }
                        FilterChip(selected = category == c, onClick = { category = c }, label = { Text("$c $n") })
                    }
                }
            }
            if (category == "AI" && query.isBlank()) fullWidth {
                Text(
                    "AI models run on the phone's CPU, offline. Small models (1 to 4 billion parameters) work best; " +
                        "they need about as much free RAM as the model file is big.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (shown.isEmpty()) fullWidth { Text("Nothing matches \"$query\".", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(shown, key = { it.id }) { a ->
                AppCard(a, jobs["app:${a.id}"], a.id in installedApps, onInfo = { infoApp = a }) { sheetApp = a }
            }
        }
        fullWidth { Watermark(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 96.dp)) }
    }

    sheetGroup?.let { g -> DistroSheet(g, onDismiss = { sheetGroup = null }, onOpenLinux) }
    sheetApp?.let { a -> AppSheet(a, onDismiss = { sheetApp = null }, onInfo = { sheetApp = null; infoApp = a }, onOpenLinux = onOpenLinux) }
    infoApp?.let { a -> AppInfoSheet(a, onDismiss = { infoApp = null }) }
}

@Composable
private fun DeviceCard() {
    val ctx = LocalContext.current
    val dev = remember { Device.info(ctx) }
    fun fmt(b: Long) = Formatter.formatShortFileSize(ctx, b)
    Row(Modifier.fillMaxWidth().panel().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Memory, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.padding(start = 14.dp)) {
            Text(dev.model, style = MaterialTheme.typography.titleMedium)
            Text(
                "${dev.abi} · ${dev.cores} cores · ${fmt(dev.ramBytes)} RAM · ${fmt(dev.freeBytes)} free · Android API ${dev.sdk}" +
                    (if (dev.isTv) " · TV" else "") + " · ${dev.tier.name.lowercase()}-end profile",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun OfflineNote() = Row(Modifier.fillMaxWidth().panel().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Rounded.CloudOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(
        "You're offline. Installed systems, the terminal, the desktop and importing your own files all still work.",
        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp),
    )
}

/** Pick or drag in a rootfs file. DroidLux tries to boot it and explains any failure. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ImportCard(job: Job?) {
    val ctx = LocalContext.current
    var hovering by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { Installer.importDisk(ctx, it) }
    }
    val target = remember {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) { hovering = true }
            override fun onExited(event: DragAndDropEvent) { hovering = false }
            override fun onEnded(event: DragAndDropEvent) { hovering = false }
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val drag = event.toAndroidDragEvent()
                (ctx as? Activity)?.requestDragAndDropPermissions(drag) // needed to read a file from another app
                val uri = drag.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri ?: return false
                Installer.importDisk(ctx, uri)
                return true
            }
        }
    }
    val shape = RoundedCornerShape(28.dp)
    Column(
        Modifier.fillMaxWidth()
            .dragAndDropTarget(shouldStartDragAndDrop = { e -> e.mimeTypes().isNotEmpty() }, target = target)
            .panel(shape)
            .then(if (hovering) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.FileOpen, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text("Boot your own Linux", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (hovering) "Drop it to try booting it" else "Choose or drop a root filesystem (.tar, .tar.gz, .tar.xz) or a Linux live .iso. DroidLux unpacks it and tries to boot it.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (job == null || !job.running) FilledTonalButton(onClick = { pick.launch(arrayOf("*/*")) }) { Text("Choose file") }
        if (job != null) {
            Text(job.title, style = MaterialTheme.typography.labelLarge)
            JobStatus(job, showLog = job.running)
            if (!job.running) TextButton(onClick = { Installer.dismiss(Installer.IMPORT) }) { Text("Dismiss") }
        }
    }
}

@Composable
private fun DistroCard(d: Distro, installed: Boolean, job: Job?, unsupported: String?, versions: Int = 1, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().alpha(if (unsupported != null) 0.55f else 1f).cardButton(onClick = onClick).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Logo(if (d.custom) "" else d.id, d.name, d.color)
        Text(d.name, style = MaterialTheme.typography.titleLarge)
        Text(d.version + (if (d.custom) " · your file" else "") + (if (versions > 1) " · $versions versions" else ""), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(d.description, style = MaterialTheme.typography.bodySmall, minLines = 2, maxLines = 2)
        when {
            unsupported != null -> Text(unsupported, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
            job?.running == true -> JobProgress(job)
            installed -> Text("Installed · tap for options", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun AppCard(a: LinuxApp, job: Job?, installed: Boolean, onInfo: () -> Unit, onClick: () -> Unit) {
    Box {
        Column(
            Modifier.fillMaxWidth().heightIn(min = 160.dp).cardButton(RoundedCornerShape(24.dp), onClick).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Logo(a.id, a.name, 0xFF607D8B, 36.dp)
            Text(a.category.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Text(a.name, style = MaterialTheme.typography.titleMedium)
            Text(a.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3)
            if (job?.running == true) JobProgress(job)
            else if (installed) Text("Installed", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        IconButton(onClick = onInfo, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)) {
            Icon(Icons.Outlined.Info, "About ${a.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
