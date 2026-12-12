package dev.droidlux.engine

/** What to expect from a piece of software on this device. Rough, but honest: proot adds overhead and there's no GPU. */
data class Expectation(val label: String, val good: Boolean, val detail: String)

object Perf {
    fun estimate(app: LinuxApp, dev: DeviceInfo): Expectation {
        if (app.minRamMb > 0 && dev.ramMb < app.minRamMb)
            return Expectation("Not recommended", false, "Needs about ${app.minRamMb} MB of RAM; this device has ${dev.ramMb} MB.")
        val score = when (dev.tier) { Tier.Low -> 0; Tier.Mid -> 1; Tier.High -> 2 } - when (app.weight) { "heavy" -> 2; "medium" -> 1; else -> 0 }
        val gpu = if (app.runs == "desktop") " Graphics are drawn by the CPU (no GPU acceleration under proot)." else ""
        return when {
            score >= 1 -> Expectation("Smooth", true, "Should feel close to a desktop PC for this kind of work.$gpu")
            score == 0 -> Expectation("Usable", true, "Works fine; big jobs take a while.$gpu")
            else -> Expectation("Slow", false, "Will run, but expect waiting on this ${dev.tier.name.lowercase()}-end device.$gpu")
        }
    }
}
