package dev.droidlux.ui.manage

import android.os.StatFs
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import dev.droidlux.engine.BootConfig
import dev.droidlux.engine.Catalog
import dev.droidlux.engine.Distro
import dev.droidlux.engine.Installer
import dev.droidlux.engine.Sessions
import dev.droidlux.ui.components.Logo
import dev.droidlux.ui.components.PageHeader
import dev.droidlux.ui.components.pagePadding
import dev.droidlux.ui.components.panel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class Usage(val systems: List<Distro>, val sizes: Map<String, Long>, val free: Long, val total: Long)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ManagePage(onOpenLinux: (String) -> Unit) {
    val ctx = LocalContext.current
    val changes by Installer.changes.collectAsState()
    val running by Sessions.running.collectAsState()
    val usage by produceState<Usage?>(null, changes) {
        value = withContext(Dispatchers.IO) {
            val st = StatFs(ctx.filesDir.path)
            val systems = Catalog.installed(ctx)
            Usage(systems, systems.associate { it.id to Installer.sizeOf(ctx, it.id) }, st.availableBytes, st.totalBytes)
        }
    }
    var confirm by remember { mutableStateOf<Distro?>(null) }
    var settingsFor by remember { mutableStateOf<Distro?>(null) }
    fun fmt(b: Long) = Formatter.formatShortFileSize(ctx, b)

    LazyColumn(contentPadding = pagePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PageHeader("Manage", "Your Linux systems, their space and how they boot.") }
        item {
            val u = usage
            Column(Modifier.fillMaxWidth().panel().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Storage", style = MaterialTheme.typography.titleMedium)
                if (u == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else {
                    val used = u.total - u.free
                    LinearProgressIndicator(progress = { used.toFloat() / u.total }, Modifier.fillMaxWidth().height(10.dp))
                    Text("${fmt(u.free)} free of ${fmt(u.total)} · DroidLux uses ${fmt(u.sizes.values.sum())}", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        val systems = usage?.systems.orEmpty()
        if (usage != null && systems.isEmpty()) item {
            Text("Nothing installed yet. Pick a system on the Install page, or boot your own file there.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
        }
        items(systems, key = { it.id }) { d ->
            val size = usage?.sizes?.get(d.id) ?: 0
            val limit = remember(changes, settingsFor) { BootConfig.load(ctx, d.id).storageLimitMb }
            Column(Modifier.fillMaxWidth().panel().padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Logo(if (d.custom) "" else d.id, d.name, d.color)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text("${d.name} ${d.version}", style = MaterialTheme.typography.titleLarge)
                        if (d.id in running) Text("Running", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
                if (limit > 0) {
                    val used = size / (1024f * 1024f) / limit
                    LinearProgressIndicator(progress = { used.coerceAtMost(1f) }, Modifier.fillMaxWidth(),
                        color = if (used > 0.9f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    Text("${fmt(size)} of $limit MB limit", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text("${fmt(size)} · your files and software stay between sessions", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onOpenLinux(d.id) }) { Text("Boot") }
                    FilledTonalButton(onClick = { settingsFor = d }) { Text("Boot settings") }
                    if (d.id in running) OutlinedButton(onClick = { Sessions.stopAll(ctx, d.id) }) { Text("Shut down") }
                    OutlinedButton(onClick = { confirm = d }) { Text("Delete") }
                }
            }
        }
    }

    settingsFor?.let { d -> BootSettingsScreen(d, onClose = { settingsFor = null }) }
    confirm?.let { d ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Delete ${d.name}?") },
            text = { Text("Everything inside it, including your files and installed software, is removed. This can't be undone.") },
            confirmButton = { TextButton(onClick = { Installer.remove(ctx, d.id); confirm = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}
