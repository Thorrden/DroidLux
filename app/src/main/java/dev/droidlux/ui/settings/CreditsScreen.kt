package dev.droidlux.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.droidlux.engine.Catalog
import dev.droidlux.ui.components.FullScreen
import dev.droidlux.ui.components.LinkRow

/** A credit: what it is, its licence, where to find it, and (for code shipped in the APK) the bundled licence text. */
private data class Credit(val name: String, val detail: String, val url: String, val licenseAsset: String? = null)

private val bundled = listOf(
    Credit("DroidLux", "This app · Apache-2.0 · Made by Thorrden", "", "apache-2.0.txt"),
    Credit("proot (Termux build)", "Runs Linux without root · GPL-2.0 · source: github.com/termux/proot", "https://github.com/termux/proot", "gpl-2.0.txt"),
    Credit("talloc", "Memory library used by proot · LGPL-3.0", "https://talloc.samba.org", "lgpl-3.0.txt"),
    Credit("libandroid-shmem", "Shared memory for proot · BSD-3-Clause", "https://github.com/termux/libandroid-shmem", "libandroid-shmem.txt"),
    Credit("Termux terminal-view", "Terminal emulator · Apache-2.0", "https://github.com/termux/termux-app", "apache-2.0.txt"),
    Credit("AndroidLiquidGlass", "Liquid glass effects by Kyant0 · Apache-2.0", "https://github.com/Kyant0/AndroidLiquidGlass", "apache-2.0.txt"),
    Credit("Apache Commons Compress", "Archive unpacking · Apache-2.0", "https://commons.apache.org/proper/commons-compress/", "apache-2.0.txt"),
    Credit("XZ for Java", "xz decompression · 0BSD", "https://tukaani.org/xz/java.html", "xz-java.txt"),
    Credit("Jetpack Compose, AndroidX, Kotlin", "UI toolkit and language · Apache-2.0", "https://developer.android.com/jetpack", "apache-2.0.txt"),
    Credit("Simple Icons", "Brand logos · CC0 (the marks remain their owners' trademarks)", "https://simpleicons.org"),
    Credit("Artefact", "Inspiration for the glass style · MIT/Apache-2.0 (no code copied)", "https://github.com/ArtefactApp/Artefact"),
)

private val insideLinux = listOf(
    Credit("noVNC", "Desktop viewer, installed from the system's mirrors · MPL-2.0", "https://novnc.com"),
    Credit("TigerVNC", "Desktop display server · GPL-2.0", "https://tigervnc.org"),
    Credit("websockify", "Connects the viewer to the display · LGPL-3.0", "https://github.com/novnc/websockify"),
)

@Composable
fun CreditsScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val distros = remember { Catalog.distros(ctx) }
    val apps = remember { Catalog.apps(ctx) }
    var license by remember { mutableStateOf<Credit?>(null) }

    FullScreen("Credits and licences", onClose) {
        LazyColumn(Modifier.fillMaxWidth()) {
            item { Header("Linux systems") }
            items(distros) { LinkRow(it.id, it.name, it.color, "${it.version} · ${it.website.removePrefix("https://")}", it.website) }
            item { Header("Software in the catalog") }
            items(apps) { LinkRow(it.id, it.name, 0xFF607D8B, listOf(it.license, it.website.removePrefix("https://")).filter(String::isNotBlank).joinToString(" · "), it.website) }
            item { Header("Inside DroidLux") }
            items(bundled) { c ->
                LinkRow("", c.name, 0xFF3DDC84, c.detail, c.url)
                if (c.licenseAsset != null) TextButton(onClick = { license = c }, modifier = Modifier.padding(start = 66.dp)) { Text("Read the licence") }
            }
            item { Header("Used inside Linux") }
            items(insideLinux) { c -> LinkRow("", c.name, 0xFF7AB8FF, c.detail, c.url) }
            item {
                Text(
                    "All trademarks and logos belong to their owners and are shown only to identify their software. " +
                        "Their use doesn't mean those projects endorse DroidLux. Every Linux system and program is downloaded from its own " +
                        "official mirrors under its own licence.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
            }
        }
    }
    license?.let { c ->
        val text = remember(c) { runCatching { ctx.assets.open("licenses/${c.licenseAsset}").bufferedReader().use { it.readText() } }.getOrDefault("") }
        FullScreen("${c.name} licence", onClose = { license = null }) {
            SelectionContainer {
                Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp))
            }
        }
    }
}

@Composable
private fun Header(text: String) = Text(
    text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp),
)
