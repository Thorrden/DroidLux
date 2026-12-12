package dev.droidlux.engine

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Per-system boot settings, saved as distros/<id>/config.json. Everything here maps to a real proot or shell
 * option; there are no settings that pretend to do something proot cannot (no RAM/CPU virtualisation, no radios).
 */
data class BootConfig(
    /** "terminal" or "desktop": what opens when the system is booted. */
    val startMode: String = "desktop",
    /** "root" or the name of a regular user (created on first boot). */
    val user: String = "root",
    /** "auto", "bash", "zsh", "fish" or "sh". */
    val shell: String = "auto",
    /** 0 = all cores, else Linux is pinned to this many of the fastest cores (taskset). */
    val cpuCores: Int = 0,
    /** Runs Linux at a lower priority so the phone stays responsive. */
    val lowPriority: Boolean = false,
    /** 0 = no limit, else a virtual-memory cap (ulimit -v) and a matching /proc/meminfo. */
    val memoryLimitMb: Int = 0,
    /** 0 = no limit, else installs stop once the system grows past this. */
    val storageLimitMb: Int = 0,
    /** "auto" or a height in pixels: 720, 900, 1080, 1440. */
    val resolution: String = "auto",
    /** 0 = auto (bigger on phones), else the X DPI. */
    val dpi: Int = 0,
    /** Phone storage at /mnt/phone (needs All files access). */
    val phoneStorage: Boolean = false,
    /** Android's /system and /apex, read-only, for running Android tools. */
    val androidSystem: Boolean = false,
    /** Stand-in /proc files where Android hides the real ones, so top, htop and free work. */
    val fakeProc: Boolean = true,
    val link2symlink: Boolean = true,
    val sysvipc: Boolean = true,
    /** Kernel version Linux sees; blank = the real one. */
    val kernelRelease: String = "",
    /** Space-separated DNS servers written to /etc/resolv.conf on every boot; blank = leave the file alone. */
    val dns: String = "1.1.1.1 8.8.8.8",
    val androidTimezone: Boolean = true,
    /** KEY=VALUE per line. */
    val env: String = "",
    /** host:guest per line. */
    val binds: String = "",
    /** Shell command run each time a terminal session starts. */
    val startup: String = "",
    /** Writes proot's own trace into the terminal; for debugging boots. */
    val verbose: Boolean = false,
) {
    fun envPairs() = env.lines().map { it.trim() }.filter { ENV.matches(it) }
    fun bindPairs() = binds.lines().map { it.trim() }.filter { BIND.matches(it) }
    fun dnsServers() = dns.split(' ', ',', '\n').map { it.trim() }.filter { IP.matches(it) }
    val validUser get() = user == "root" || USER.matches(user)

    fun toJson(): JSONObject = JSONObject()
        .put("startMode", startMode).put("user", user).put("shell", shell).put("cpuCores", cpuCores)
        .put("lowPriority", lowPriority).put("memoryLimitMb", memoryLimitMb).put("storageLimitMb", storageLimitMb)
        .put("resolution", resolution).put("dpi", dpi).put("phoneStorage", phoneStorage)
        .put("androidSystem", androidSystem).put("fakeProc", fakeProc).put("link2symlink", link2symlink)
        .put("sysvipc", sysvipc).put("kernelRelease", kernelRelease).put("dns", dns)
        .put("androidTimezone", androidTimezone).put("env", env).put("binds", binds).put("startup", startup)
        .put("verbose", verbose)

    companion object {
        val ENV = Regex("[A-Za-z_][A-Za-z0-9_]*=.*")
        val BIND = Regex("/[^:]+:/[^:]+")
        val IP = Regex("[0-9a-fA-F.:]{3,45}")
        val USER = Regex("[a-z_][a-z0-9_-]{0,31}")
        val KERNEL = Regex("[A-Za-z0-9._+-]{0,64}")

        fun fromJson(o: JSONObject): BootConfig {
            val d = BootConfig()
            return BootConfig(
                startMode = o.optString("startMode", d.startMode),
                user = o.optString("user", d.user).takeIf { it == "root" || USER.matches(it) } ?: "root",
                shell = o.optString("shell", d.shell),
                cpuCores = o.optInt("cpuCores", d.cpuCores),
                lowPriority = o.optBoolean("lowPriority", d.lowPriority),
                memoryLimitMb = o.optInt("memoryLimitMb", d.memoryLimitMb),
                storageLimitMb = o.optInt("storageLimitMb", d.storageLimitMb),
                resolution = o.optString("resolution", d.resolution),
                dpi = o.optInt("dpi", d.dpi),
                phoneStorage = o.optBoolean("phoneStorage", d.phoneStorage),
                androidSystem = o.optBoolean("androidSystem", d.androidSystem),
                fakeProc = o.optBoolean("fakeProc", d.fakeProc),
                link2symlink = o.optBoolean("link2symlink", d.link2symlink),
                sysvipc = o.optBoolean("sysvipc", d.sysvipc),
                kernelRelease = o.optString("kernelRelease", d.kernelRelease).takeIf { KERNEL.matches(it) } ?: "",
                dns = o.optString("dns", d.dns),
                androidTimezone = o.optBoolean("androidTimezone", d.androidTimezone),
                env = o.optString("env", d.env),
                binds = o.optString("binds", d.binds),
                startup = o.optString("startup", d.startup),
                verbose = o.optBoolean("verbose", d.verbose),
            )
        }

        private fun file(ctx: Context, id: String) = File(Proot.distrosDir(ctx), "$id/config.json")

        fun load(ctx: Context, id: String): BootConfig =
            runCatching { fromJson(JSONObject(file(ctx, id).readText())) }.getOrDefault(BootConfig())

        fun save(ctx: Context, id: String, c: BootConfig) = file(ctx, id).writeText(c.toJson().toString(2))
    }
}
