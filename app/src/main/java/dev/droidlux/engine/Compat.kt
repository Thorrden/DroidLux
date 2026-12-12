package dev.droidlux.engine

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit

data class Check(val label: String, val ok: Boolean, val detail: String)

/** Decides whether this device can install and boot a distro, before anything is downloaded. */
object Compat {
    // Download + extracted rootfs + headroom for package caches.
    const val SPACE_FACTOR = 2.5

    fun evaluate(distro: Distro, dev: DeviceInfo, engine: Check): List<Check> {
        val needMb = (distro.minFreeMb * SPACE_FACTOR).toLong()
        val freeMb = dev.freeBytes / (1024 * 1024)
        return listOf(
            Check("Android 10 or newer", dev.sdk >= 29, "API ${dev.sdk}"),
            Check("CPU supported", distro.rootfs.containsKey(dev.abi), dev.abi),
            Check("Enough memory", dev.ramMb >= distro.minRamMb, "${dev.ramMb} MB RAM, needs ${distro.minRamMb} MB"),
            Check("Free storage", freeMb >= needMb, "$freeMb MB free, needs $needMb MB"),
            engine,
        )
    }

    fun run(ctx: Context, distro: Distro): List<Check> = evaluate(distro, Device.info(ctx), engineCheck(ctx))

    @Volatile private var engineCache: Check? = null

    /** Runs the bundled proot once to prove this kernel lets us exec it. Cached: the answer can't change while running. */
    fun engineCheck(ctx: Context): Check = engineCache ?: probe(ctx).also { if (it.ok) engineCache = it }

    private fun probe(ctx: Context): Check {
        val bin = File(ctx.applicationInfo.nativeLibraryDir, "libproot.so")
        if (!bin.exists()) return Check("Linux engine (proot)", false, "not bundled in this build")
        return try {
            val p = Proot.env(ctx, ProcessBuilder(bin.path, "--version")).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            if (!p.waitFor(5, TimeUnit.SECONDS)) p.destroy()
            val ok = out.contains("proot", ignoreCase = true)
            Check("Linux engine (proot)", ok, if (ok) "runs" else out.take(120).ifBlank { "no output" })
        } catch (e: Exception) {
            Check("Linux engine (proot)", false, e.message ?: "cannot start")
        }
    }
}
