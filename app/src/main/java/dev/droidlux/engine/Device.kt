package dev.droidlux.engine

import android.app.ActivityManager
import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.StatFs

enum class Tier { Low, Mid, High }

data class DeviceInfo(
    val model: String,
    val abi: String,
    val sdk: Int,
    val cores: Int,
    val ramBytes: Long,
    val freeBytes: Long,
    val isTv: Boolean,
    val lowRam: Boolean,
) {
    val ramMb get() = ramBytes / (1024 * 1024)

    /** Drives how much eye candy and desktop resolution the device gets. */
    val tier: Tier
        get() = when {
            lowRam || ramMb < 3 * 1024 || cores <= 4 -> Tier.Low
            ramMb >= 6 * 1024 && cores >= 8 && sdk >= 33 -> Tier.High
            else -> Tier.Mid
        }
}

object Device {
    fun info(ctx: Context): DeviceInfo {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mem = ActivityManager.MemoryInfo().also(am::getMemoryInfo)
        val ui = ctx.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
        return DeviceInfo(
            model = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            abi = Build.SUPPORTED_ABIS.first(),
            sdk = Build.VERSION.SDK_INT,
            cores = Runtime.getRuntime().availableProcessors(),
            ramBytes = mem.totalMem,
            freeBytes = StatFs(ctx.filesDir.path).availableBytes,
            isTv = ui.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
                ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK),
            lowRam = am.isLowRamDevice,
        )
    }
}
