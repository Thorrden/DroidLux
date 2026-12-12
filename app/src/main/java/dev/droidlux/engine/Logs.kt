package dev.droidlux.engine

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Error logs, kept on the device only (files/logs). Nothing is ever uploaded; the user can share one by hand. */
object Logs {
    private const val KEEP = 50

    fun dir(ctx: Context) = File(ctx.filesDir, "logs").apply { mkdirs() }

    fun list(ctx: Context): List<File> = dir(ctx).listFiles { f -> f.name.endsWith(".log") }
        ?.sortedByDescending { it.lastModified() }.orEmpty()

    /** Writes a log and returns it. [reason] is the plain-language cause shown to the user. */
    fun save(ctx: Context, title: String, reason: String, lines: List<String>): File {
        val now = Date()
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(now)
        val slug = title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40)
        val f = File(dir(ctx), "$stamp-$slug.log")
        val dev = Device.info(ctx)
        f.writeText(buildString {
            appendLine("DroidLux error log")
            appendLine("What: $title")
            appendLine("When: $now")
            appendLine("Why:  $reason")
            appendLine("Device: ${dev.model} · ${dev.abi} · Android ${Build.VERSION.RELEASE} (API ${dev.sdk}) · ${dev.ramMb} MB RAM")
            appendLine()
            appendLine("---- output ----")
            lines.forEach(::appendLine)
        })
        list(ctx).drop(KEEP).forEach { it.delete() }
        return f
    }

    fun clear(ctx: Context) = list(ctx).forEach { it.delete() }
}
