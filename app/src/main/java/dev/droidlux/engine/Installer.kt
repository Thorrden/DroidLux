package dev.droidlux.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.provider.OpenableColumns
import android.system.Os
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

data class Job(
    val title: String,
    val step: String,
    val progress: Float? = null, // null = indeterminate
    val log: List<String> = emptyList(),
    val running: Boolean = true,
    val error: String? = null,
    /** Saved error log, when the job failed. */
    val logFile: String? = null,
)

/** A job failure whose message is already written for the user. */
class UserFacing(message: String) : Exception(message)

/**
 * Installs systems and software and imports the user's own rootfs files. Jobs live in an app-wide scope so they
 * keep going while the user switches pages; the foreground service keeps the process alive while they run.
 */
object Installer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val jobs = MutableStateFlow<Map<String, Job>>(emptyMap())
    /** Bumped whenever the set of installed systems changes. */
    val changes = MutableStateFlow(0)

    const val IMPORT = "import"
    private const val MARKER = ".droidlux-ok"

    fun isInstalled(ctx: Context, id: String) = File(Proot.distrosDir(ctx), "$id/$MARKER").exists()

    private fun appsFile(ctx: Context, id: String) = File(Proot.distrosDir(ctx), "$id/apps.txt")
    /** Software DroidLux installed into system [id]. */
    fun installedApps(ctx: Context, id: String): Set<String> =
        runCatching { appsFile(ctx, id).readLines().filter { it.isNotBlank() }.toSet() }.getOrDefault(emptySet()) +
            listOfNotNull("xfce".takeIf { Sessions.hasDesktop(ctx, id) }) // also when installed before DroidLux kept a list

    /** One package manager run at a time: a second install waits instead of failing on the package lock. */
    private val packages = Mutex()
    fun sizeOf(ctx: Context, id: String) = Fs.treeSize(File(Proot.distrosDir(ctx), id))

    fun online(ctx: Context): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    fun remove(ctx: Context, id: String) = scope.launch {
        kotlinx.coroutines.withContext(Dispatchers.Main) { Sessions.stopAll(ctx, id) }
        Fs.deleteTree(File(Proot.distrosDir(ctx), id))
        jobs.update { it - id }
        changes.update { it + 1 }
    }

    fun dismiss(key: String) = jobs.update { m -> if (m[key]?.running == true) m else m - key }

    private fun set(key: String, f: (Job) -> Job) = jobs.update { m -> m[key]?.let { m + (key to f(it)) } ?: m }
    private fun log(key: String, line: String) = set(key) { it.copy(log = (it.log + line).takeLast(600)) }
    private fun step(key: String, s: String, p: Float? = null) { set(key) { it.copy(step = s, progress = p) }; log(key, "» $s") }

    /** Ends job [key] as failed: plain reason on screen, full log saved to disk. */
    private fun fail(ctx: Context, key: String, e: Throwable) {
        val job = jobs.value[key] ?: return
        val reason = (e as? UserFacing)?.message ?: Importer.explainOutput(job.log) ?: e.message ?: e.toString()
        val lines = job.log + listOfNotNull(if (e !is UserFacing) e.stackTraceToString() else null)
        val file = runCatching { Logs.save(ctx, job.title, reason, lines) }.getOrNull()
        set(key) { it.copy(step = "Failed", running = false, error = reason, logFile = file?.path) }
    }

    private fun start(ctx: Context, key: String, title: String, first: String): Boolean {
        if (jobs.value[key]?.running == true) return false
        jobs.update { it + (key to Job(title, first)) }
        LinuxService.update(ctx)
        return true
    }

    private fun finish(ctx: Context) { changes.update { it + 1 }; LinuxService.update(ctx) }

    val busy get() = jobs.value.values.any { it.running }

    /**
     * Installs [d]. A [full] install opens in the desktop and goes on to install it and then the apps in [kit]
     * (in the background, each as its own job); a minimal one is the base system and opens in the terminal.
     */
    fun install(ctx: Context, d: Distro, full: Boolean = true, kit: List<String> = emptyList()) {
        if (!start(ctx, d.id, "${d.name} ${d.version}" + if (full) "" else " (minimal)", "Checking device")) return
        scope.launch {
            val dir = File(Proot.distrosDir(ctx), d.id)
            try {
                val failed = Compat.run(ctx, d).filterNot { it.ok }
                if (failed.isNotEmpty()) throw UserFacing(failed.joinToString("; ") { "${it.label}: ${it.detail}" })
                if (!online(ctx)) throw UserFacing("You're offline. Connect to the internet to download ${d.name}; everything after that works offline.")
                step(d.id, "Finding the newest image")
                val fs = resolve(d.rootfs.getValue(Build.SUPPORTED_ABIS.first()), Build.SUPPORTED_ABIS.first())

                val archive = File(ctx.cacheDir, "${d.id}.rootfs")
                log(d.id, "Source: ${fs.url}")
                // A damaged download is fetched once more from scratch before giving up.
                for (attempt in 1..2) {
                    download(d.id, fs.url, archive) { p -> set(d.id) { it.copy(step = "Downloading", progress = p) } }
                    step(d.id, "Verifying checksum")
                    if (Fs.sha256(archive) == fs.sha256) break
                    archive.delete()
                    if (attempt == 2) throw UserFacing("The download was damaged or changed on the way (checksum mismatch) twice. Try again later or on another network.")
                    log(d.id, "Checksum mismatch, downloading again")
                }

                step(d.id, "Unpacking")
                Fs.deleteTree(dir)
                val root = Proot.rootfs(ctx, d.id).apply { mkdirs() }
                archive.inputStream().use {
                    val raw = it.buffered(1 shl 16)
                    extract(if (fs.url.endsWith(".xz")) XZCompressorInputStream(raw) else GZIPInputStream(raw, 1 shl 16), root)
                }
                archive.delete()

                step(d.id, "Setting up")
                configure(ctx, root, d.family)
                testBoot(ctx, d.id)
                File(dir, MARKER).writeText(d.version)
                BootConfig.save(ctx, d.id, BootConfig.load(ctx, d.id).copy(startMode = if (full) "desktop" else "terminal"))
                set(d.id) { it.copy(step = if (full) "Ready · installing the desktop next" else "Ready", running = false, progress = 1f) }
                if (full) {
                    val apps = Catalog.apps(ctx)
                    // The desktop first, then the kit one by one; a failed app doesn't stop the rest.
                    val queue = (listOf("xfce") + kit).mapNotNull { id -> apps.firstOrNull { it.id == id } }
                    val mine = queue.filter { a -> a.install.containsKey(d.family) && start(ctx, "app:${a.id}", "${a.name} on ${d.name}", "Waiting") }
                    finish(ctx) // the system shows as installed while its apps arrive
                    mine.forEach { a -> runApp(ctx, d, a) }
                }
            } catch (e: Throwable) {
                Fs.deleteTree(dir) // roll back so a half-installed system never shows as installed
                fail(ctx, d.id, e)
            }
            finish(ctx)
        }
    }

    private suspend fun testBoot(ctx: Context, id: String) {
        step(id, "Test boot")
        val out = mutableListOf<String>()
        val code = Proot.exec(ctx, id, "echo DROIDLUX_OK && uname -m && (cat /etc/os-release 2>/dev/null | head -n 2)") {
            out += it; log(id, it)
        }
        if (out.none { "DROIDLUX_OK" in it }) {
            throw UserFacing(
                Importer.explainOutput(out)?.let { "The system didn't start: $it" }
                    ?: "The system didn't start (exit code $code). The log has proot's output.",
            )
        }
    }

    private val refresh = mapOf(
        "apt" to "apt-get update", "apk" to "apk update", "pacman" to "pacman -Sy --noconfirm",
        "dnf" to "dnf makecache", "zypper" to "zypper --non-interactive refresh", "xbps" to "xbps-install -S",
    )

    /** Installs [app] into the installed system [d]; output goes to the job log. */
    fun installApp(ctx: Context, d: Distro, app: LinuxApp) {
        if (!app.install.containsKey(d.family)) return
        if (!start(ctx, "app:${app.id}", "${app.name} on ${d.name}", "Waiting")) return
        scope.launch { runApp(ctx, d, app) }
    }

    private suspend fun runApp(ctx: Context, d: Distro, app: LinuxApp) {
        val key = "app:${app.id}"
        val cmd = app.install[d.family] ?: return
        if (jobs.value[key]?.running != true) return
        if (packages.isLocked) step(key, "Waiting for the other install to finish")
        packages.withLock {
            try {
                step(key, "Installing")
                if (!online(ctx)) throw UserFacing("You're offline. Software downloads from ${d.name}'s mirrors; connect and try again.")
                val limit = BootConfig.load(ctx, d.id).storageLimitMb
                if (limit > 0 && sizeOf(ctx, d.id) / (1024 * 1024) + app.sizeMb > limit)
                    throw UserFacing("${d.name} would grow past its storage limit of $limit MB. Raise it in Boot settings.")
                val free = StatFs(ctx.filesDir.path).availableBytes / (1024 * 1024)
                if (app.sizeMb > 0 && free < app.sizeMb * 1.3)
                    throw UserFacing("Not enough free space: ${app.name} needs about ${app.sizeMb} MB, $free MB is free.")
                // The helper makes programs work as fake root under proot (VLC's root check, Chromium's sandbox).
                val full = listOfNotNull(refresh[d.family], "( $cmd )", "(/usr/local/bin/droidlux-postinstall || true)").joinToString(" && ")
                Sessions.installHelpers(ctx, Proot.rootfs(ctx, d.id))
                var code = 0
                for (attempt in 1..MAX_TRIES) {
                    if (attempt > 1) {
                        val fix = repair(d.family, jobs.value[key]?.log.orEmpty())
                        step(key, "Fixing the problem and retrying ($attempt of $MAX_TRIES)")
                        if (fix.dns) Proot.rootfs(ctx, d.id).resolve("etc/resolv.conf").writeText("nameserver 9.9.9.9\nnameserver 1.1.1.1\nnameserver 8.8.8.8\n")
                        kotlinx.coroutines.delay(fix.waitMs)
                        if (fix.cmd != null) { log(key, "$ ${fix.cmd}"); Proot.exec(ctx, d.id, fix.cmd) { log(key, it) } }
                        if (!online(ctx)) throw UserFacing("The connection dropped. Connect and try again; the install continues from where it stopped.")
                        step(key, "Installing")
                    }
                    log(key, "$ $full")
                    code = Proot.exec(ctx, d.id, full) { log(key, it) }
                    if (code == 0) break
                }
                if (code != 0) throw UserFacing(
                    (Importer.explainOutput(jobs.value[key]?.log.orEmpty()) ?: "The installer stopped with exit code $code.") +
                        " DroidLux tried to repair it $MAX_TRIES times.",
                )
                appsFile(ctx, d.id).appendText("${app.id}\n")
                set(key) { it.copy(step = if (app.runs == "desktop") "Installed · in the desktop's app menu" else "Installed", running = false) }
            } catch (e: Throwable) {
                fail(ctx, key, e)
            }
            finish(ctx)
        }
    }

    private const val MAX_TRIES = 3
    const val LXC = "lxc:"
    const val LXC_BASE = "https://images.linuxcontainers.org"

    /**
     * Turns an "lxc:distro/release/variant" catalog entry into today's build on images.linuxcontainers.org (builds
     * rotate daily) and its checksum from the same build's SHA256SUMS. Pinned entries pass through unchanged.
     */
    private fun resolve(fs: Rootfs, abi: String): Rootfs {
        if (!fs.url.startsWith(LXC)) return fs
        val (distro, release, variant) = fs.url.removePrefix(LXC).split('/')
        val arch = if (abi == "arm64-v8a") "arm64" else "amd64"
        val path = fetchText("$LXC_BASE/meta/1.0/index-system").lineSequence().map { it.split(';') }
            .lastOrNull { it.size >= 6 && it[0] == distro && it[1] == release && it[2] == arch && it[3] == variant }?.get(5)
            ?: throw UserFacing("The image server no longer offers $distro $release for $arch. It may have reached end of life.")
        val sha = fetchText("$LXC_BASE${path}SHA256SUMS").lineSequence()
            .firstOrNull { it.trim().endsWith(" rootfs.tar.xz") }?.substringBefore(' ')
            ?: throw UserFacing("The image server didn't publish a checksum for this build, so it can't be verified. Try again later.")
        return Rootfs("$LXC_BASE${path}rootfs.tar.xz", sha.lowercase())
    }

    private fun fetchText(url: String): String = try {
        (URL(url).openConnection() as HttpURLConnection).run {
            connectTimeout = 15_000; readTimeout = 30_000
            if (responseCode != HttpURLConnection.HTTP_OK) throw UserFacing("The image server answered HTTP $responseCode. Try again later.")
            inputStream.bufferedReader().use { it.readText() }
        }
    } catch (e: java.io.IOException) {
        throw UserFacing("Couldn't reach the image server (${e.message}). Check the connection and try again.")
    }

    class Repair(val cmd: String?, val dns: Boolean = false, val waitMs: Long = 2_000)

    /**
     * What to do before retrying a failed package install, chosen from its output. Every command is safe to run
     * again: it finishes interrupted installs, refreshes package lists and clears stale locks.
     */
    internal fun repair(family: String, log: List<String>): Repair {
        val text = log.takeLast(80).joinToString("\n").lowercase()
        val dns = listOf("temporary failure resolving", "could not resolve", "name resolution", "failed to resolve", "dns").any { it in text }
        val lock = listOf("could not get lock", "unable to lock", "database is locked", "db.lck", "waiting for cache lock").any { it in text }
        val cmd = when (family) {
            "apt" -> buildString {
                if (lock) append("rm -f /var/lib/dpkg/lock /var/lib/dpkg/lock-frontend /var/lib/apt/lists/lock /var/cache/apt/archives/lock; ")
                if ("hash sum mismatch" in text || "is not signed" in text || "release file" in text) append("rm -rf /var/lib/apt/lists/*; ")
                append("DEBIAN_FRONTEND=noninteractive dpkg --configure -a; apt-get clean; apt-get update; DEBIAN_FRONTEND=noninteractive apt-get -f install -y")
            }
            "apk" -> (if (lock) "rm -f /lib/apk/db/lock; " else "") + "apk update; apk fix"
            "pacman" -> "rm -f /var/lib/pacman/db.lck; pacman -Syy --noconfirm"
            "dnf" -> "dnf clean all; dnf makecache"
            "zypper" -> "zypper --non-interactive clean -a; zypper --non-interactive refresh"
            else -> null
        }
        return Repair(cmd, dns, if (lock) 10_000 else 2_000)
    }

    /** Imports a rootfs the user picked or dropped, tries to boot it, and explains any failure. */
    fun importDisk(ctx: Context, uri: Uri) {
        val name = displayName(ctx, uri) ?: "custom system"
        if (!start(ctx, IMPORT, "Import $name", "Reading the file")) return
        scope.launch {
            val id = "custom-" + name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(24).ifEmpty { "linux" } +
                "-" + java.lang.Long.toString(System.currentTimeMillis() % 1_000_000, 36)
            val dir = File(Proot.distrosDir(ctx), id)
            try {
                val size = fileSize(ctx, uri)
                log(IMPORT, "File: $name (${size?.let { "${it / (1024 * 1024)} MB" } ?: "size unknown"})")
                val free = StatFs(ctx.filesDir.path).availableBytes
                // Images are compressed about 3:1; an ISO is also copied once before unpacking.
                if (size != null && free < size * 4)
                    throw UserFacing("Not enough free space. Unpacking needs about ${size * 4 / (1024 * 1024)} MB; ${free / (1024 * 1024)} MB is free.")

                val raw = ctx.contentResolver.openInputStream(uri) ?: throw UserFacing("DroidLux couldn't open that file.")
                CountingStream(raw).use { counted ->
                    val buf = BufferedInputStream(counted, 1 shl 16)
                    val kind = Importer.detect(peek(buf))
                    log(IMPORT, "Detected: ${kind.label}")
                    Importer.explain(kind)?.let { throw UserFacing(it) }
                    if (kind == Importer.Kind.Iso || kind == Importer.Kind.Squashfs) {
                        unpackImage(ctx, kind, buf, size, counted, File(dir, "rootfs").apply { mkdirs() })
                        return@use
                    }
                    val tar = when (kind) {
                        Importer.Kind.Gzip -> GZIPInputStream(buf, 1 shl 16)
                        Importer.Kind.Xz -> XZCompressorInputStream(buf)
                        Importer.Kind.Bzip2 -> BZip2CompressorInputStream(buf)
                        else -> buf
                    }.let { BufferedInputStream(it, 1 shl 16) }
                    if (kind != Importer.Kind.Tar) {
                        val inner = Importer.detect(peek(tar))
                        log(IMPORT, "Inside: ${inner.label}")
                        if (inner != Importer.Kind.Tar) throw UserFacing(
                            "Inside the ${kind.label} is a ${inner.label}. " + (Importer.explain(inner) ?: ""),
                        )
                    }
                    step(IMPORT, "Unpacking")
                    val root = File(dir, "rootfs").apply { mkdirs() }
                    extract(tar, root) {
                        if (size != null) set(IMPORT) { it.copy(progress = (counted.count.toFloat() / size).coerceAtMost(1f)) }
                    }
                }

                step(IMPORT, "Checking the system")
                val root = File(dir, "rootfs")
                Importer.hoistSingleDir(root)
                Importer.validate(root)?.let { throw UserFacing(it) }
                val os = Importer.osRelease(root)
                val family = Importer.family(root)
                val d = Distro(
                    id = id, name = os["NAME"] ?: name.substringBefore('.'), version = os["VERSION_ID"] ?: os["VERSION"] ?: "custom",
                    family = family, description = "Imported from $name" + if (family == "unknown") "" else " · $family packages",
                    minFreeMb = 0, minRamMb = 0, color = 0xFF607D8B, website = os["HOME_URL"] ?: "", rootfs = emptyMap(), custom = true,
                )
                log(IMPORT, "System: ${d.name} ${d.version}, package manager: $family")

                step(IMPORT, "Setting up")
                configure(ctx, root, family)
                Catalog.writeMeta(dir, d)
                testBoot(ctx, id)
                File(dir, MARKER).writeText(d.version)
                set(IMPORT) { it.copy(title = "Imported ${d.name}", step = "Ready · ${d.name} ${d.version}", running = false, progress = 1f) }
            } catch (e: Throwable) {
                Fs.deleteTree(dir)
                fail(ctx, IMPORT, e)
            }
            finish(ctx)
        }
    }

    /** What each package manager calls 7-Zip and squashfs-tools-ng (whose sqfs2tar turns a SquashFS into a tar stream). */
    private val IMAGE_TOOLS = mapOf(
        "apt" to "DEBIAN_FRONTEND=noninteractive apt-get install -y p7zip-full squashfs-tools-ng",
        "apk" to "apk add 7zip squashfs-tools-ng",
        "pacman" to "pacman -S --noconfirm --needed 7zip squashfs-tools-ng",
        "dnf" to "dnf install -y p7zip p7zip-plugins squashfs-tools-ng",
    )

    /**
     * Unpacks a live ISO or a SquashFS image into [root]. Android has no tools for these, so DroidLux borrows an
     * installed system: 7-Zip lists and extracts the ISO, sqfs2tar streams each SquashFS layer out as a tar, and
     * DroidLux's own tar extractor writes it (hard links included, which proot can't create).
     */
    private suspend fun unpackImage(ctx: Context, kind: Importer.Kind, input: InputStream, size: Long?, counted: CountingStream, root: File) {
        val what = if (kind == Importer.Kind.Iso) "an ISO" else "a SquashFS image"
        val helper = Catalog.installed(ctx).filter { it.family in IMAGE_TOOLS }.minByOrNull { IMAGE_TOOLS.keys.indexOf(it.family) }
            ?: throw UserFacing("To open $what, DroidLux borrows unpacking tools from a Linux system you already have. " +
                "Install Ubuntu, Debian, Alpine, Arch or Fedora first, then try again.")
        val work = File(ctx.cacheDir, "image-work").apply { Fs.deleteTree(this); mkdirs() }
        try {
            step(IMPORT, "Copying the image")
            val img = File(work, if (kind == Importer.Kind.Iso) "in.iso" else "layer0.sfs")
            img.outputStream().use { out ->
                val b = ByteArray(1 shl 16)
                var last = 0L
                while (true) {
                    val n = input.read(b); if (n < 0) break
                    out.write(b, 0, n)
                    if (size != null && counted.count - last > 4 shl 20) { last = counted.count; set(IMPORT) { it.copy(progress = (counted.count.toFloat() / size).coerceAtMost(1f)) } }
                }
            }
            log(IMPORT, "Unpacking with tools from ${helper.name}")
            if (helperRun(ctx, helper, work, "command -v sqfs2tar && (command -v 7z || command -v 7zz)") != 0) {
                step(IMPORT, "Adding unpacking tools to ${helper.name}")
                if (!online(ctx)) throw UserFacing("To open $what, DroidLux adds 7-Zip and squashfs-tools-ng to ${helper.name} once. That needs an internet connection.")
                val code = helperRun(ctx, helper, work, listOfNotNull(refresh[helper.family], IMAGE_TOOLS.getValue(helper.family)).joinToString(" && "))
                if (code != 0) throw UserFacing("Couldn't add the unpacking tools to ${helper.name} (exit code $code). The log has the details.")
            }
            val layers = if (kind == Importer.Kind.Squashfs) listOf("layer0.sfs") else {
                step(IMPORT, "Looking inside the ISO")
                val files = mutableListOf<String>()
                helperRun(ctx, helper, work, "Z=\$(command -v 7z || command -v 7zz); \"\$Z\" l -tiso -ba -slt /dlx/in.iso | sed -n 's/^Path = //p'", quiet = true) { files += it.trim() }
                log(IMPORT, "${files.size} files in the ISO")
                Importer.explainIso(files)?.let { throw UserFacing(it) }
                val picks = Importer.isoLayers(files)
                log(IMPORT, "Root filesystem: ${picks.joinToString(" + ")}")
                picks.mapIndexed { i, p ->
                    step(IMPORT, "Extracting ${p.substringAfterLast('/')}")
                    val code = helperRun(ctx, helper, work,
                        "Z=\$(command -v 7z || command -v 7zz); \"\$Z\" e -tiso -y -o/dlx/x /dlx/in.iso '$p' >/dev/null && mv '/dlx/x/${p.substringAfterLast('/')}' /dlx/layer$i.sfs")
                    if (code != 0) throw UserFacing("Couldn't extract $p from the ISO (exit code $code).")
                    "layer$i.sfs"
                }.also { File(work, "in.iso").delete() } // frees the space for unpacking
            }
            for ((i, layer) in layers.withIndex()) {
                step(IMPORT, "Unpacking the system" + if (layers.size > 1) " (layer ${i + 1} of ${layers.size})" else "")
                val cfg = BootConfig.load(ctx, helper.id).copy(binds = "${work.path}:/dlx")
                val p = Proot.env(ctx, ProcessBuilder(Proot.command(ctx, helper.id, "sqfs2tar /dlx/$layer", cfg = cfg, asRoot = true))).start()
                p.outputStream.close()
                kotlin.concurrent.thread(isDaemon = true) { p.errorStream.bufferedReader().forEachLine { log(IMPORT, it) } }
                p.inputStream.buffered(1 shl 16).use { extract(it, root) }
                val code = p.waitFor()
                if (code != 0) log(IMPORT, "sqfs2tar exit code $code (special files like device nodes are skipped)")
                File(work, layer).delete()
            }
        } finally {
            Fs.deleteTree(work)
        }
    }

    /** Runs [cmd] as root in [helper] with [work] at /dlx; logs the output unless [quiet]. */
    private suspend fun helperRun(ctx: Context, helper: Distro, work: File, cmd: String, quiet: Boolean = false, onLine: (String) -> Unit = {}): Int =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            val cfg = BootConfig.load(ctx, helper.id).copy(binds = "${work.path}:/dlx")
            val p = Proot.env(ctx, ProcessBuilder(Proot.command(ctx, helper.id, cmd, cfg = cfg, asRoot = true)).redirectErrorStream(true)).start()
            p.outputStream.close()
            p.inputStream.bufferedReader().forEachLine { onLine(it); if (!quiet) log(IMPORT, it) }
            p.waitFor()
        }

    private fun peek(s: BufferedInputStream): ByteArray {
        s.mark(Importer.HEAD + 1)
        val head = ByteArray(Importer.HEAD)
        var n = 0
        while (n < head.size) { val r = s.read(head, n, head.size - n); if (r < 0) break; n += r }
        s.reset()
        return head.copyOf(n)
    }

    private fun displayName(ctx: Context, uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment

    private fun fileSize(ctx: Context, uri: Uri): Long? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    }.getOrNull()

    private class CountingStream(s: InputStream) : FilterInputStream(s) {
        @Volatile var count = 0L
        override fun read(): Int = super.read().also { if (it >= 0) count++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count += it }
    }

    /** Downloads with resume; a dropped connection is retried with a growing pause before the job fails. */
    private suspend fun download(key: String, url: String, to: File, onProgress: (Float?) -> Unit) {
        for (attempt in 1..5) {
            try { return downloadOnce(url, to, onProgress) } catch (e: java.io.IOException) {
                if (attempt == 5) throw UserFacing("The download kept failing (${e.message}). Check the connection and try again; it resumes where it stopped.")
                log(key, "Connection problem (${e.message}), retrying in ${attempt * 3} s")
                kotlinx.coroutines.delay(attempt * 3_000L)
            }
        }
    }

    private fun downloadOnce(url: String, to: File, onProgress: (Float?) -> Unit) {
        val have = if (to.exists()) to.length() else 0L
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
        val resumed = c.responseCode == HttpURLConnection.HTTP_PARTIAL
        if (!resumed && c.responseCode != HttpURLConnection.HTTP_OK) throw UserFacing("The mirror answered HTTP ${c.responseCode}. Try again later.")
        val start = if (resumed) have else 0L
        val total = c.contentLengthLong.takeIf { it > 0 }?.plus(start)
        var done = start
        var last = 0L
        c.inputStream.use { input ->
            java.io.FileOutputStream(to, resumed).use { out ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (done - last > 256 * 1024) { last = done; onProgress(total?.let { done.toFloat() / it }) }
                }
            }
        }
    }

    internal fun extract(input: InputStream, root: File, onEntry: () -> Unit = {}) {
        val tar = TarArchiveInputStream(input)
        var entries = 0
        while (true) {
            val e = tar.nextEntry ?: break
            entries++
            if (entries % 200 == 0) onEntry()
            val dest = Fs.inside(root, e.name) ?: continue // skip entries that try to escape the rootfs
            when {
                e.isDirectory -> { dest.mkdirs(); chmod(dest, e.mode or 0b111_000_000) }
                e.isSymbolicLink -> { dest.parentFile?.mkdirs(); dest.delete(); Os.symlink(e.linkName, dest.path) }
                e.isLink -> { // hard link: Android forbids real ones for apps, copy instead
                    val src = Fs.inside(root, e.linkName) ?: continue
                    dest.parentFile?.mkdirs()
                    if (src.isFile) { src.copyTo(dest, overwrite = true); chmod(dest, e.mode) }
                }
                e.isFile -> {
                    dest.parentFile?.mkdirs()
                    dest.delete()
                    dest.outputStream().use { tar.copyTo(it) }
                    chmod(dest, e.mode or 0b110_000_000)
                }
                else -> Unit // device nodes etc.: proot binds the real /dev
            }
        }
        if (entries == 0) throw UserFacing("The archive is empty or isn't a tar archive.")
    }

    private fun chmod(f: File, mode: Int) = runCatching { Os.chmod(f.path, mode and 0xFFF) }

    /** One-time tweaks that make each package manager work (and stay small) under proot. */
    internal fun configure(ctx: Context, root: File, family: String) {
        fun write(path: String, text: String) = File(root, path).apply {
            parentFile?.mkdirs(); java.nio.file.Files.deleteIfExists(toPath()); writeText(text)
        }
        write("etc/resolv.conf", "nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
        write("etc/hosts", "127.0.0.1 localhost\n::1 localhost ip6-localhost ip6-loopback\n")
        File(root, "tmp").mkdirs(); chmod(File(root, "tmp"), "1777".toInt(8))
        File(root, "root").mkdirs()
        Sessions.installHelpers(ctx, root)
        when (family) {
            "apt" -> {
                // apt drops privileges to _apt, which fails under fake root. Skipping translations and docs saves space.
                write("etc/apt/apt.conf.d/99droidlux", "APT::Sandbox::User \"root\";\nDpkg::Use-Pty \"0\";\nAcquire::Languages \"none\";\n")
                write("etc/dpkg/dpkg.cfg.d/99droidlux-slim",
                    "path-exclude=/usr/share/doc/*\npath-include=/usr/share/doc/*/copyright\npath-exclude=/usr/share/man/*\n" +
                        "path-exclude=/usr/share/info/*\npath-exclude=/usr/share/locale/*\npath-include=/usr/share/locale/locale.alias\n")
            }
            "pacman" -> File(root, "etc/pacman.conf").takeIf { it.isFile }?.let { f ->
                // pacman 7's Landlock sandbox and disk-space check both fail under proot.
                val t = f.readText()
                if ("DisableSandbox" !in t) f.writeText(t.replace("[options]", "[options]\nDisableSandbox").replace(Regex("(?m)^CheckSpace"), "#CheckSpace"))
            }
        }
    }
}
