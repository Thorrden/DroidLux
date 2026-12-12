package dev.droidlux.engine

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import kotlin.concurrent.thread

/** Routes terminal events to whichever TerminalView is showing the session right now (if any). */
class TermClient(private val app: Context, private val distroId: String) : TerminalSessionClient {
    var view: TerminalView? = null

    override fun onTextChanged(s: TerminalSession) { view?.onScreenUpdated() }
    override fun onTitleChanged(s: TerminalSession) = Unit
    override fun onSessionFinished(s: TerminalSession) { view?.onScreenUpdated(); Sessions.finished(app, distroId, s) }
    override fun onCopyTextToClipboard(s: TerminalSession, text: String) {
        (app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Linux", text))
    }
    override fun onPasteTextFromClipboard(s: TerminalSession?) {
        val clip = (app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip ?: return
        val text = clip.getItemAt(0).coerceToText(app)?.toString() ?: return
        s?.emulator?.paste(text)
    }
    override fun onBell(s: TerminalSession) = Unit
    override fun onColorsChanged(s: TerminalSession) = Unit
    override fun onTerminalCursorStateChange(state: Boolean) = Unit
    override fun getTerminalCursorStyle(): Int = 0 // block
    override fun logError(tag: String?, message: String?) = Unit
    override fun logWarn(tag: String?, message: String?) = Unit
    override fun logInfo(tag: String?, message: String?) = Unit
    override fun logDebug(tag: String?, message: String?) = Unit
    override fun logVerbose(tag: String?, message: String?) = Unit
    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) = Unit
    override fun logStackTrace(tag: String?, e: Exception?) = Unit
}

/**
 * Long-lived Linux sessions: one terminal per system and at most one desktop. They outlive the screen showing them;
 * the foreground service keeps them alive in the background. Files always persist: they live in the rootfs.
 */
object Sessions {
    class Term(val session: TerminalSession, val client: TermClient)

    private val terms = mutableMapOf<String, Term>()
    /** Ids of systems with something running. */
    val running = MutableStateFlow<Set<String>>(emptySet())

    private fun refresh(ctx: Context) {
        running.value = terms.keys + listOfNotNull(desktopDistro)
        LinuxService.update(ctx)
    }

    /** The running terminal for [id], or a new one. Must be called on the main thread (the emulator needs a Looper). */
    fun terminal(ctx: Context, id: String): Term {
        terms[id]?.takeIf { it.session.isRunning }?.let { return it }
        val app = ctx.applicationContext
        ensureUser(app, id)
        val cmd = Proot.command(app, id, null, term = "xterm-256color")
        val env = (System.getenv() + Proot.envMap(app)).map { (k, v) -> "$k=$v" }
        val client = TermClient(app, id)
        val s = TerminalSession(cmd[0], app.filesDir.path, cmd.toTypedArray(), env.toTypedArray(), 5000, client)
        return Term(s, client).also { terms[id] = it; refresh(app) }
    }

    fun finished(ctx: Context, id: String, s: TerminalSession) {
        if (terms[id]?.session === s) { terms.remove(id); refresh(ctx) }
    }

    /** Creates the configured login user inside the system the first time it is used. */
    private fun ensureUser(ctx: Context, id: String) {
        val cfg = BootConfig.load(ctx, id)
        if (cfg.user == "root" || !cfg.validUser || Proot.passwd(Proot.rootfs(ctx, id), cfg.user) != null) return
        // Blocking is fine: it's a one-off and takes a second. useradd (glibc systems) or adduser (busybox).
        runCatching {
            val p = Proot.builder(ctx, id, "useradd -m -s /bin/sh ${cfg.user} 2>/dev/null || adduser -D ${cfg.user}").start()
            p.inputStream.readBytes(); p.waitFor()
        }
    }

    // ---- desktop ----
    const val DESKTOP_PORT = 6080
    private var desktop: Process? = null
    var desktopDistro: String? = null
        private set
    private var password = ""

    /** True when the XFCE desktop entry has been installed into this system. */
    fun hasDesktop(ctx: Context, id: String): Boolean {
        val r = Proot.rootfs(ctx, id)
        return (Fs.resolveIn(r, "usr/bin/Xvnc") != null || Fs.resolveIn(r, "usr/bin/Xtigervnc") != null) &&
            Fs.resolveIn(r, "usr/bin/startxfce4") != null && Fs.resolveIn(r, "usr/bin/websockify") != null
    }

    /** Copies DroidLux's helper files into the system (on every start, so app updates reach old installs). */
    fun installHelpers(ctx: Context, root: File) {
        for ((asset, dest, exec) in listOf(
            Triple("droidlux-desktop", "usr/local/bin/droidlux-desktop", true),
            Triple("bwrap", "usr/local/bin/bwrap", true),
            Triple("droidlux-postinstall", "usr/local/bin/droidlux-postinstall", true),
            Triple("droidlux-vnc.html", "usr/local/share/droidlux/vnc.html", false),
        )) {
            val f = File(root, dest)
            f.parentFile?.mkdirs()
            java.nio.file.Files.deleteIfExists(f.toPath())
            f.writeText(ctx.assets.open("linux/$asset").bufferedReader().use { it.readText() }.replace("\r\n", "\n"))
            if (exec) f.setExecutable(true, false)
        }
    }

    /** Starts (or reuses) the desktop and returns the viewer URL once it is reachable. */
    suspend fun startDesktop(ctx: Context, id: String, width: Int, height: Int, dpi: Int): String = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        if (desktopDistro != id || desktop?.isAlive != true) {
            stopDesktop(app)
            repeat(25) { if (portOpen()) delay(200) } // let a stale server release the port
            installHelpers(app, Proot.rootfs(app, id))
            // VNC passwords are at most 8 chars; this one only guards 127.0.0.1 against other apps on the device.
            val abc = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
            val rnd = SecureRandom()
            password = String(CharArray(8) { abc[rnd.nextInt(abc.length)] })
            val cmd = Proot.command(app, id, "exec /usr/local/bin/droidlux-desktop $width $height $password $dpi")
            desktop = Proot.env(app, ProcessBuilder(cmd).redirectErrorStream(true)).start()
                .also { p -> thread(isDaemon = true) { runCatching { val b = ByteArray(8192); while (p.inputStream.read(b) >= 0) Unit } } }
            desktopDistro = id
            withContext(Dispatchers.Main) { refresh(app) }
        }
        repeat(150) {
            if (desktop?.isAlive != true) error("The desktop stopped while starting. Check /tmp/xvnc.log and /tmp/xfce.log inside the system.")
            if (portOpen()) return@withContext "http://127.0.0.1:$DESKTOP_PORT/droidlux.html?pw=$password"
            delay(200)
        }
        error("The desktop didn't start within 30 seconds.")
    }

    fun stopDesktop(ctx: Context) {
        desktop?.destroy()
        desktop = null
        desktopDistro = null
        killDesktopOrphans()
        running.update { terms.keys.toSet() }
        LinuxService.update(ctx)
    }

    /**
     * Killing proot does not take backgrounded daemons with it, and a previous app run may have left a desktop
     * holding the port. Uses the system pkill, which can only reach this app's own processes.
     * shortcut: matches by name; if users run their own Xvnc/xfce from the shell those stop too. Track PIDs for release.
     */
    private fun killDesktopOrphans() {
        val pattern = "Xvnc :1|Xtigervnc :1|websockify|xfce|xfwm4|xfdesktop|xfconfd|xfsettingsd|Thunar|dbus-launch|dbus-daemon|at-spi|tumblerd|forkserver"
        runCatching { ProcessBuilder("pkill", "-f", pattern).start().waitFor() }
    }

    fun stopAll(ctx: Context, id: String) {
        terms.remove(id)?.session?.finishIfRunning()
        if (desktopDistro == id) stopDesktop(ctx) else refresh(ctx)
    }

    fun stopEverything(ctx: Context) {
        terms.values.forEach { it.session.finishIfRunning() }
        terms.clear()
        stopDesktop(ctx)
    }

    /** True while Linux is frozen because the user left DroidLux. */
    @Volatile var paused = false
        private set

    /**
     * Freezes (SIGSTOP) or wakes (SIGCONT) every process of this app except the app itself: proot and everything
     * running under it. A frozen system uses no CPU or battery but keeps all its state.
     */
    fun pause(freeze: Boolean) {
        if (paused == freeze) return
        val me = android.os.Process.myPid()
        val uid = android.os.Process.myUid()
        File("/proc").listFiles()?.mapNotNull { it.name.toIntOrNull() }?.filter { it != me }?.forEach { pid ->
            val owner = runCatching { File("/proc/$pid/status").readLines().first { it.startsWith("Uid:") }.split(Regex("\\s+"))[1].toInt() }.getOrNull()
            if (owner == uid) android.os.Process.sendSignal(pid, if (freeze) SIGSTOP else SIGCONT)
        }
        paused = freeze
    }
    /**
     * Android 12+ kills an app's child processes beyond about 32 in total ("phantom processes"). A desktop needs more,
     * so it gets closed. Only the user can lift the limit; this says whether it is still on.
     */
    fun processLimitActive(ctx: android.content.Context): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 31) return false
        if (android.os.Build.VERSION.SDK_INT == 31) return true // Android 12 has no readable switch for it
        val flag = "settings_enable_monitor_phantom_procs"
        // adb writes the global setting; the Developer options switch (Android 14+) writes a feature-flag property.
        android.provider.Settings.Global.getString(ctx.contentResolver, flag)?.let { return it != "false" }
        return prop("persist.sys.fflag.override.$flag") != "false"
    }

    private fun prop(name: String): String = runCatching {
        ProcessBuilder("getprop", name).start().inputStream.bufferedReader().use { it.readText().trim() }
    }.getOrDefault("")

    private const val SIGSTOP = 19 // same number on arm64 and x86_64
    private const val SIGCONT = 18

    private fun portOpen() = runCatching { Socket().use { it.connect(InetSocketAddress("127.0.0.1", DESKTOP_PORT), 300) } }.isSuccess
}
