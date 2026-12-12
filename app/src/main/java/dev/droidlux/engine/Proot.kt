package dev.droidlux.engine

import android.content.Context
import android.os.Environment
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.TimeZone

/** Builds and runs proot command lines. No root: proot fakes chroot and uid 0 via ptrace. */
object Proot {
    fun distrosDir(ctx: Context) = File(ctx.filesDir, "distros")
    fun rootfs(ctx: Context, id: String) = File(distrosDir(ctx), "$id/rootfs")

    private const val PATH = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
    private val FAKE_PROC = listOf("loadavg", "stat", "uptime", "version", "vmstat")

    fun envMap(ctx: Context): Map<String, String> {
        val lib = ctx.applicationInfo.nativeLibraryDir
        val tmp = File(ctx.cacheDir, "proot-tmp").apply { mkdirs() }
        return mapOf("PROOT_LOADER" to "$lib/libproot-loader.so", "PROOT_TMP_DIR" to tmp.path, "LD_LIBRARY_PATH" to lib)
    }

    fun env(ctx: Context, pb: ProcessBuilder): ProcessBuilder = pb.also { it.environment().putAll(envMap(ctx)) }

    /**
     * Full command line for distro [id]: runs [shellCmd], or an interactive login shell when null.
     * [asRoot] is for DroidLux's own jobs (installs, test boots): fake root and no user limits.
     */
    fun command(
        ctx: Context, id: String, shellCmd: String?, term: String = "dumb",
        cfg: BootConfig = BootConfig.load(ctx, id), asRoot: Boolean = false,
    ): List<String> {
        val root = rootfs(ctx, id)
        val args = mutableListOf<String>()
        val cores = Runtime.getRuntime().availableProcessors()
        if (!asRoot && cfg.lowPriority && File("/system/bin/nice").exists()) args += listOf("/system/bin/nice", "-n", "10")
        if (!asRoot && cfg.cpuCores in 1 until cores && File("/system/bin/taskset").exists()) {
            // The highest-numbered cores are the big ones on ARM big.LITTLE chips.
            val mask = ((1L shl cfg.cpuCores) - 1) shl (cores - cfg.cpuCores)
            args += listOf("/system/bin/taskset", java.lang.Long.toHexString(mask))
        }
        args += File(ctx.applicationInfo.nativeLibraryDir, "libproot.so").path
        args += "--kill-on-exit"
        args += "-L"
        if (cfg.link2symlink) args += "--link2symlink"
        if (cfg.sysvipc) args += "--sysvipc"
        if (cfg.kernelRelease.isNotBlank()) args += "--kernel-release=${cfg.kernelRelease}"
        if (cfg.verbose && !asRoot) args += listOf("-v", "1")

        val login = if (asRoot || cfg.user == "root") null else passwd(root, cfg.user)
        if (login == null) args += "-0" else args += "--change-id=${login.uid}:${login.gid}"
        val home = login?.home ?: "/root"
        val user = login?.name ?: "root"
        args += listOf("-r", root.path, "-w", home)

        args += listOf(
            "-b", "/dev", "-b", "/proc", "-b", "/sys",
            "-b", "/dev/urandom:/dev/random", "-b", "/proc/self/fd:/dev/fd",
            "-b", "${root.path}/tmp:/dev/shm",
        )
        val fake = prepareBoot(ctx, id, root, cfg)
        for ((guest, host) in fake) args += listOf("-b", "${host.path}:$guest")
        if (cfg.phoneStorage) {
            @Suppress("DEPRECATION") val phone = Environment.getExternalStorageDirectory()
            if (phone.canRead()) { File(root, "mnt/phone").mkdirs(); args += listOf("-b", "${phone.path}:/mnt/phone") }
        }
        if (cfg.androidSystem) for (d in listOf("/system", "/apex", "/vendor")) if (File(d).exists()) args += listOf("-b", d)
        for (b in cfg.bindPairs()) args += listOf("-b", b)

        args += listOf(
            envPath(root), "-i", "HOME=$home", "USER=$user", "LOGNAME=$user", "PATH=$PATH",
            "TERM=$term", "LANG=C.UTF-8", "TMPDIR=/tmp", "COLORTERM=truecolor",
        )
        if (asRoot) args += "DEBIAN_FRONTEND=noninteractive"
        if (cfg.androidTimezone) args += "TZ=${TimeZone.getDefault().id}"
        args += cfg.envPairs()

        val sh = shellPath(root, cfg.shell)
        val pre = buildList {
            if (!asRoot && cfg.memoryLimitMb > 0) add("ulimit -v ${cfg.memoryLimitMb.toLong() * 1024} 2>/dev/null")
            if (!asRoot && shellCmd == null && cfg.startup.isNotBlank()) add("( ${cfg.startup} )")
        }
        when {
            shellCmd != null -> args += listOf(sh, "-l", "-c", (pre + shellCmd).joinToString("; "))
            pre.isEmpty() -> args += listOf(sh, "-l")
            else -> args += listOf("/bin/sh", "-c", (pre + "exec $sh -l").joinToString("; "))
        }
        return args
    }

    /** Process running [shellCmd] as DroidLux's own fake root (installs, test boots). */
    fun builder(ctx: Context, id: String, shellCmd: String?): ProcessBuilder =
        env(ctx, ProcessBuilder(command(ctx, id, shellCmd, asRoot = true)).redirectErrorStream(true))

    /** Runs [shellCmd] to completion, streaming merged stdout/stderr lines. Returns the exit code. */
    suspend fun exec(ctx: Context, id: String, shellCmd: String, onLine: (String) -> Unit = {}): Int =
        withContext(Dispatchers.IO) {
            val p = builder(ctx, id, shellCmd).start()
            p.outputStream.close()
            p.inputStream.bufferedReader().forEachLine(onLine)
            p.waitFor()
        }

    data class Login(val name: String, val uid: Int, val gid: Int, val home: String)

    /** Looks [name] up in the rootfs's /etc/passwd. */
    fun passwd(root: File, name: String): Login? = runCatching {
        File(root, "etc/passwd").readLines().map { it.split(':') }.firstOrNull { it.size >= 6 && it[0] == name }
            ?.let { Login(name, it[2].toInt(), it[3].toInt(), it[5]) }
    }.getOrNull()

    private fun envPath(root: File) = if (Fs.resolveIn(root, "usr/bin/env") != null) "/usr/bin/env" else "/bin/env"

    fun shellPath(root: File, choice: String): String {
        fun has(name: String) = listOf("usr/bin/$name", "bin/$name").firstOrNull { Fs.resolveIn(root, it) != null }?.let { "/$it" }
        if (choice != "auto") has(choice)?.let { return it }
        return has("bash") ?: "/bin/sh"
    }

    /**
     * Writes per-boot files: resolv.conf, and stand-ins for /proc files Android 10+ hides from apps
     * (without them top, htop and free fail). Returns guest path -> host file to bind.
     */
    private fun prepareBoot(ctx: Context, id: String, root: File, cfg: BootConfig): Map<String, File> {
        val dns = cfg.dnsServers()
        if (dns.isNotEmpty()) File(root, "etc/resolv.conf").runCatching {
            java.nio.file.Files.deleteIfExists(toPath()); writeText(dns.joinToString("") { "nameserver $it\n" })
        }
        nameAndroidGroups(root)
        val out = mutableMapOf<String, File>()
        val dir = File(distrosDir(ctx), "$id/proc").apply { mkdirs() }
        if (cfg.fakeProc) for (name in FAKE_PROC) {
            if (File("/proc/$name").canRead()) continue
            val f = File(dir, name)
            f.writeText(fakeProc(name, cfg))
            out["/proc/$name"] = f
        }
        if (cfg.memoryLimitMb > 0) {
            val f = File(dir, "meminfo")
            f.writeText(meminfo(cfg.memoryLimitMb.toLong() * 1024))
            out["/proc/meminfo"] = f
        }
        return out
    }

    /** Android gives the app extra group ids; naming them in /etc/group stops "groups: cannot find name" at every login. */
    private fun nameAndroidGroups(root: File) = runCatching {
        val f = File(root, "etc/group").takeIf { it.isFile } ?: return@runCatching
        val mine = File("/proc/self/status").readLines().firstOrNull { it.startsWith("Groups:") }
            ?.substringAfter(':')?.trim()?.split(Regex("\\s+"))?.mapNotNull { it.toIntOrNull() }.orEmpty()
        val text = f.readText()
        val have = text.lines().mapNotNull { it.split(':').getOrNull(2)?.toIntOrNull() }.toSet()
        val missing = mine.filter { it !in have }
        if (missing.isNotEmpty()) f.appendText((if (text.endsWith("\n") || text.isEmpty()) "" else "\n") + missing.joinToString("") { "android_$it:x:$it:\n" })
    }

    private fun fakeProc(name: String, cfg: BootConfig): String = when (name) {
        "loadavg" -> "0.42 0.38 0.31 1/300 1000\n"
        "uptime" -> "%.2f %.2f\n".format(SystemClock.elapsedRealtime() / 1000.0, SystemClock.elapsedRealtime() / 250.0)
        "version" -> "Linux version ${cfg.kernelRelease.ifBlank { System.getProperty("os.version") ?: "6.1.0" }} (droidlux@android) #1 SMP PREEMPT\n"
        "vmstat" -> "nr_free_pages 100000\nnr_inactive_anon 1000\nnr_active_anon 1000\npgpgin 0\npgpgout 0\npswpin 0\npswpout 0\n"
        else -> buildString { // stat
            val cores = Runtime.getRuntime().availableProcessors()
            appendLine("cpu  1000 0 1000 100000 100 0 10 0 0 0")
            repeat(cores) { appendLine("cpu$it 100 0 100 10000 10 0 1 0 0 0") }
            appendLine("intr 0\nctxt 0\nbtime ${(System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 1000}")
            appendLine("processes 1\nprocs_running 1\nprocs_blocked 0\nsoftirq 0 0 0 0 0 0 0 0 0 0 0")
        }
    }

    private fun meminfo(limitKb: Long): String {
        val real = runCatching { File("/proc/meminfo").readLines() }.getOrDefault(emptyList())
        fun kb(key: String) = real.firstOrNull { it.startsWith("$key:") }?.filter(Char::isDigit)?.toLongOrNull()
        val avail = minOf(kb("MemAvailable") ?: limitKb, limitKb)
        return "MemTotal: $limitKb kB\nMemFree: $avail kB\nMemAvailable: $avail kB\nBuffers: 0 kB\nCached: 0 kB\n" +
            "SwapCached: 0 kB\nSwapTotal: 0 kB\nSwapFree: 0 kB\nShmem: 0 kB\n"
    }
}
