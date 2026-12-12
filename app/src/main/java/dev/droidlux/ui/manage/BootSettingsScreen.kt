package dev.droidlux.ui.manage

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.droidlux.engine.BootConfig
import dev.droidlux.engine.Distro
import dev.droidlux.engine.Sessions
import dev.droidlux.ui.components.ChoiceRow
import dev.droidlux.ui.components.FullScreen
import dev.droidlux.ui.components.SectionTitle
import dev.droidlux.ui.components.ToggleRow
import dev.droidlux.ui.components.panel
import dev.droidlux.ui.theme.LocalSettings

/** Every boot option for one system. Saved as you change it; applies the next time the system boots. */
@Composable
fun BootSettingsScreen(d: Distro, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val dev = LocalSettings.current.device
    var c by remember { mutableStateOf(BootConfig.load(ctx, d.id)) }
    val running by Sessions.running.collectAsState()
    fun set(n: BootConfig) { c = n; BootConfig.save(ctx, d.id, n) }

    FullScreen("${d.name} · boot settings", onClose) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (d.id in running) Text(
                "${d.name} is running. Changes apply the next time it boots.",
                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium,
            )
            if (d.id in running) TextButton(onClick = { Sessions.stopAll(ctx, d.id) }) { Text("Shut it down now") }

            Group("Startup") {
                ChoiceRow("Open with", null, listOf("terminal" to "Terminal", "desktop" to "Desktop"), c.startMode) { set(c.copy(startMode = it)) }
                Field("Log in as", c.user, "root, or a user name; new users are created on first boot",
                    error = if (c.validUser) null else "Lowercase letters, digits, - and _ only") { set(c.copy(user = it.trim().lowercase())) }
                ChoiceRow("Shell", "Missing shells fall back to bash or sh.",
                    listOf("auto" to "Auto", "bash" to "bash", "zsh" to "zsh", "fish" to "fish", "sh" to "sh"), c.shell) { set(c.copy(shell = it)) }
                Field("Run at every boot", c.startup, "e.g. service ssh start", mono = true) { set(c.copy(startup = it)) }
            }

            Group("Performance") {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    Text("CPU cores: " + if (c.cpuCores == 0) "all ${dev.cores}" else "${c.cpuCores} fastest", style = MaterialTheme.typography.bodyLarge)
                    Slider(
                        value = c.cpuCores.toFloat(), onValueChange = { set(c.copy(cpuCores = it.toInt())) },
                        valueRange = 0f..dev.cores.toFloat(), steps = (dev.cores - 1).coerceAtLeast(0),
                    )
                    Text("Fewer cores keeps the phone cooler and leaves room for Android.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                ToggleRow("Low priority", "Linux yields to Android apps, so the phone stays smooth.", c.lowPriority) { set(c.copy(lowPriority = it)) }
                val ramSteps = listOf(0, 512, 1024, 2048, 4096, 8192).filter { it == 0 || it < dev.ramMb }
                ChoiceRow("Memory limit", "A cap for programs started from the terminal. Browsers and Node may need it off.",
                    ramSteps.map { it to if (it == 0) "Off" else if (it < 1024) "$it MB" else "${it / 1024} GB" }, c.memoryLimitMb) {
                    set(c.copy(memoryLimitMb = it))
                }
                ChoiceRow("Storage limit", "Installs stop before the system grows past this.",
                    listOf(0, 2048, 5120, 10240, 20480).map { it to if (it == 0) "Off" else "${it / 1024} GB" }, c.storageLimitMb) {
                    set(c.copy(storageLimitMb = it))
                }
            }

            Group("Desktop") {
                ChoiceRow("Resolution", "Auto follows your screen and device speed.",
                    listOf("auto" to "Auto", "720" to "720p", "900" to "900p", "1080" to "1080p", "1440" to "1440p"), c.resolution) {
                    set(c.copy(resolution = it))
                }
                ChoiceRow("Text and icon size (DPI)", "Bigger is easier to tap.",
                    listOf(0 to "Auto", 96 to "96", 120 to "120", 144 to "144", 192 to "192"), c.dpi) { set(c.copy(dpi = it)) }
            }

            Group("Phone access") {
                Info("Internet", "Linux shares Android's connection (Wi-Fi, mobile data or VPN) automatically, online or off.")
                Info("Wi-Fi and Bluetooth hardware", "Not reachable from Linux without root: Android keeps the radios to itself. " +
                    "Connect in Android's settings; Linux then uses the connection.")
                val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
                val canRead = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
                    else ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
                ToggleRow("Phone storage", if (canRead) "Your files appear at /mnt/phone." else "Your files at /mnt/phone. Needs \"All files access\".",
                    c.phoneStorage) { on ->
                    set(c.copy(phoneStorage = on))
                    if (on && !canRead) runCatching {
                        if (Build.VERSION.SDK_INT >= 30) ctx.startActivity(
                            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")),
                        ) else legacy.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    }
                }
                ToggleRow("Android system folders", "/system, /apex and /vendor, read-only, to run Android tools.", c.androidSystem) {
                    set(c.copy(androidSystem = it))
                }
                ToggleRow("Use Android's time zone", "Sets TZ so clocks in Linux match the phone.", c.androidTimezone) { set(c.copy(androidTimezone = it)) }
                Field("DNS servers", c.dns, "Space-separated. Blank leaves /etc/resolv.conf alone.", mono = true) { set(c.copy(dns = it)) }
            }

            Group("Advanced boot") {
                ToggleRow("Stand-in /proc files", "Android hides some /proc files from apps; this lets top, htop and free work.", c.fakeProc) { set(c.copy(fakeProc = it)) }
                ToggleRow("Emulate hard links", "proot --link2symlink. Needed by most package managers.", c.link2symlink) { set(c.copy(link2symlink = it)) }
                ToggleRow("System V IPC", "proot --sysvipc. Needed by some databases and desktop apps.", c.sysvipc) { set(c.copy(sysvipc = it)) }
                ToggleRow("Verbose boot", "Prints proot's own trace in the terminal, for debugging.", c.verbose) { set(c.copy(verbose = it)) }
                Field("Kernel version Linux sees", c.kernelRelease, "Blank = the real one. Some old software wants a newer number.", mono = true,
                    error = if (BootConfig.KERNEL.matches(c.kernelRelease)) null else "Letters, digits, . _ + - only") {
                    set(c.copy(kernelRelease = it.trim()))
                }
                Field("Environment variables", c.env, "One KEY=value per line", mono = true, lines = 3,
                    error = c.env.lines().filter { it.isNotBlank() && !BootConfig.ENV.matches(it.trim()) }.firstOrNull()?.let { "Ignored: $it" }) {
                    set(c.copy(env = it))
                }
                Field("Extra folders", c.binds, "One /android/path:/linux/path per line", mono = true, lines = 3,
                    error = c.binds.lines().filter { it.isNotBlank() && !BootConfig.BIND.matches(it.trim()) }.firstOrNull()?.let { "Ignored: $it" }) {
                    set(c.copy(binds = it))
                }
                TextButton(onClick = { set(BootConfig()) }, modifier = Modifier.padding(horizontal = 12.dp)) { Text("Reset all to defaults") }
            }
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    SectionTitle(title, Modifier.padding(start = 4.dp))
    Column(Modifier.fillMaxWidth().panel().padding(vertical = 8.dp), content = content)
}

@Composable
private fun Info(title: String, text: String) = Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
    Text(title, style = MaterialTheme.typography.bodyLarge)
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Field(label: String, value: String, hint: String, mono: Boolean = false, lines: Int = 1, error: String? = null, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange,
        label = { Text(label) },
        supportingText = { Text(error ?: hint) },
        isError = error != null,
        singleLine = lines == 1, minLines = lines,
        textStyle = if (mono) MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodyMedium,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
}
