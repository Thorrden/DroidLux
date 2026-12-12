package dev.droidlux.ui.components

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.droidlux.engine.Catalog
import dev.droidlux.engine.Check
import dev.droidlux.engine.Job
import java.io.File

@Composable
fun pagePadding(): PaddingValues {
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    return PaddingValues(start = 20.dp, end = 20.dp, top = safe.calculateTopPadding() + 24.dp, bottom = 150.dp)
}

@Composable
fun PageHeader(title: String, subtitle: String) = Column(Modifier.padding(bottom = 8.dp)) {
    Text(title, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
    Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = modifier.padding(top = 20.dp, bottom = 10.dp))

/** Faint signature: 60 % transparent and close to the background colour, readable only if you look for it. */
@Composable
fun Watermark(modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Text(
        "Made by Thorrden",
        modifier = modifier,
        style = MaterialTheme.typography.labelLarge,
        color = lerp(c.background, c.onBackground, 0.3f).copy(alpha = 0.4f),
    )
}

/** Brand logo on a light tile so dark logos stay visible in dark mode; falls back to a coloured letter. */
@Composable
fun Logo(id: String, name: String, color: Long, size: Dp = 44.dp) {
    val ctx = LocalContext.current
    val res = remember(id) { Catalog.logo(ctx, id) }
    Box(
        Modifier.size(size).background(if (res != 0) Color(0xFFF7F7F5) else Color(color), RoundedCornerShape(size / 3.5f)),
        contentAlignment = Alignment.Center,
    ) {
        if (res != 0) Image(painterResource(res), contentDescription = "$name logo", Modifier.size(size * 0.62f))
        else Text(name.take(1).uppercase(), color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun JobProgress(job: Job) = Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
    Text(job.step, style = MaterialTheme.typography.labelMedium)
    if (job.progress != null) LinearProgressIndicator(progress = { job.progress }, Modifier.fillMaxWidth())
    else LinearProgressIndicator(Modifier.fillMaxWidth())
}

/** Progress while running; afterwards the result, and for failures the reason plus a button to the saved log. */
@Composable
fun JobStatus(job: Job, showLog: Boolean = true) {
    var open by remember { mutableStateOf<File?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (job.running) JobProgress(job)
        else if (job.error != null) {
            Text("Why it failed", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
            Text(job.error, color = MaterialTheme.colorScheme.error)
            job.logFile?.let { f -> TextButton(onClick = { open = File(f) }) { Text("View error log") } }
        } else Text(job.step, color = MaterialTheme.colorScheme.primary)
        if (showLog && job.log.isNotEmpty()) LogBox(job.log)
    }
    open?.let { LogViewer(it) { open = null } }
}

@Composable
fun LogBox(lines: List<String>, modifier: Modifier = Modifier.heightIn(max = 260.dp)) {
    val state = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) state.scrollToItem(lines.lastIndex) }
    LazyColumn(modifier.fillMaxWidth().background(Color(0xFF0B0E12), RoundedCornerShape(16.dp)).padding(12.dp), state = state) {
        items(lines) { Text(it, color = Color(0xFFD7F5E3), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
fun CheckRow(c: Check) = Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
    Icon(
        if (c.ok) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel,
        contentDescription = if (c.ok) "passed" else "failed",
        tint = if (c.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
    )
    Column(Modifier.padding(start = 12.dp)) {
        Text(c.label, style = MaterialTheme.typography.bodyLarge)
        Text(c.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ToggleRow(title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

/** A segmented choice with a title; [options] are value to label. */
@Composable
fun <T> ChoiceRow(title: String, subtitle: String?, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, (v, label) ->
                SegmentedButton(selected == v, { onSelect(v) }, SegmentedButtonDefaults.itemShape(i, options.size)) {
                    Text(label, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun NavRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun LinkRow(logoId: String, name: String, color: Long, detail: String, url: String) {
    val uri = LocalUriHandler.current
    Row(
        Modifier.fillMaxWidth().clickable(enabled = url.isNotBlank(), role = Role.Button, onClickLabel = "Open website") {
            runCatching { uri.openUri(url) }
        }.padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Logo(logoId, name, color, 36.dp)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (url.isNotBlank()) Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A full-screen page over everything else (credits, logs, boot settings). Back closes it. */
@Composable
fun FullScreen(title: String, onClose: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 4.dp))
                    actions()
                }
                Column(Modifier.fillMaxSize().widthIn(max = 900.dp).align(Alignment.CenterHorizontally), content = content)
            }
        }
    }
}

/** Shows a saved log; the user can share it themselves (nothing is sent automatically). */
@Composable
fun LogViewer(file: File, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val text = remember(file) { runCatching { file.readText() }.getOrDefault("This log was deleted.") }
    FullScreen(file.nameWithoutExtension, onClose, actions = {
        IconButton(onClick = {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            ctx.startActivity(Intent.createChooser(send, "Share log"))
        }) { Icon(Icons.Rounded.Share, "Share log") }
    }) {
        SelectionContainer {
            Text(
                text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            )
        }
    }
}

/**
 * Asks once, before the first download, that the user accepts fetching systems and programs straight from their own
 * sources, which neither DroidLux nor the store it came from has checked. Returns a function that runs an action
 * right away once accepted, or after the user agrees.
 */
@Composable
fun rememberDownloadConsent(): (() -> Unit) -> Unit {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    pending?.let { go ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Downloads come from outside DroidLux") },
            text = {
                Text(
                    "DroidLux downloads Linux systems and programs directly from their own servers: system images from " +
                        "images.linuxcontainers.org and the distributions' mirrors, software from the package repositories of the " +
                        "system you install it into, and a few programs from their project's own website.\n\n" +
                        "These files are not built, reviewed or checked by DroidLux or by the app store you got DroidLux from. " +
                        "System images are checked against their published checksums and packages against their repository's " +
                        "signatures, but what's inside is up to each source. Only continue if you trust them.",
                )
            },
            confirmButton = {
                TextButton(onClick = { prefs.edit().putBoolean("downloadConsent", true).apply(); pending = null; go() }) { Text("I understand, continue") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
    return { action -> if (prefs.getBoolean("downloadConsent", false)) action() else pending = action }
}
