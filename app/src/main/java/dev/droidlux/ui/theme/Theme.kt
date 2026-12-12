package dev.droidlux.ui.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import dev.droidlux.engine.Device
import dev.droidlux.engine.LinuxService
import dev.droidlux.engine.Tier

enum class ThemeMode { System, Light, Dark }

/** Launcher icon colours; each is an activity-alias in the manifest (see scripts/make_icons.py). */
enum class IconColor(val label: String, val top: Long, val bottom: Long) {
    Blue("Blue", 0xFF1E90FF, 0xFF0A56D6), Deep("Deep", 0xFF134E5E, 0xFF0B1A2B), Ocean("Ocean", 0xFF2BC0E4, 0xFF1D4ED8), Mint("Mint", 0xFFA8F0C6, 0xFF2E9E6B),
    Sunset("Sunset", 0xFFFFB36B, 0xFFE8456B), Grape("Grape", 0xFFB794F6, 0xFF5B21B6),
    Graphite("Graphite", 0xFF6B7280, 0xFF111827), Snow("Snow", 0xFFFFFFFF, 0xFFD9DEE5);

    val alias get() = "dev.droidlux.Icon$name"
}

/** User settings, persisted in SharedPreferences and observable by Compose. */
class Settings(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Snapshot of the hardware, taken once at start. */
    val device = Device.info(ctx)

    /** Liquid glass needs RenderEffect (Android 12+); older phones always get Material You. */
    val glassSupported = Build.VERSION.SDK_INT >= 31

    /** Weak GPUs (low-end phones, most TV boxes) default to the cheaper Material look; the user can still switch. */
    private val heavyEffectsByDefault = device.tier != Tier.Low && !device.isTv

    var glass by mutableStateOf(prefs.getBoolean("glass", heavyEffectsByDefault)); private set
    var dynamicColor by mutableStateOf(prefs.getBoolean("dynamic", true)); private set
    var theme by mutableStateOf(ThemeMode.valueOf(prefs.getString("theme", ThemeMode.System.name)!!)); private set
    var wifiOnly by mutableStateOf(prefs.getBoolean("wifiOnly", false)); private set
    /** The drifting wallpaper redraws every frame; off by default where that costs battery or frames. */
    var animateWallpaper by mutableStateOf(prefs.getBoolean("animateWallpaper", heavyEffectsByDefault)); private set
    var reduceMotion by mutableStateOf(prefs.getBoolean("reduceMotion", false)); private set
    /** Off: Linux pauses while you are away from DroidLux and resumes when you come back. */
    var keepAlive by mutableStateOf(prefs.getBoolean("background", false)); private set
    /** Runs the setup steps (desktop install, first-boot commands) automatically on boot. */
    var autoSetup by mutableStateOf(prefs.getBoolean("autoSetup", true)); private set
    var termFontSize by mutableStateOf(prefs.getInt("termFont", if (device.isTv) 20 else 14)); private set
    var extraKeys by mutableStateOf(prefs.getBoolean("extraKeys", !device.isTv)); private set
    /** "touch" (tap where you touch) or "trackpad" (drag a cursor like a laptop). */
    var touchMode by mutableStateOf(prefs.getString("touchMode", "touch")!!); private set
    var iconColor by mutableStateOf(runCatching { IconColor.valueOf(prefs.getString("icon", "Blue")!!) }.getOrDefault(IconColor.Blue)); private set

    val glassOn get() = glass && glassSupported

    private fun put(key: String, v: Any) = prefs.edit().apply {
        when (v) { is Boolean -> putBoolean(key, v); is Int -> putInt(key, v); else -> putString(key, v.toString()) }
    }.apply()

    fun updateGlass(v: Boolean) { glass = v; put("glass", v) }
    fun updateDynamic(v: Boolean) { dynamicColor = v; put("dynamic", v) }
    fun updateTheme(v: ThemeMode) { theme = v; put("theme", v.name) }
    fun updateWifiOnly(v: Boolean) { wifiOnly = v; put("wifiOnly", v) }
    fun updateAnimateWallpaper(v: Boolean) { animateWallpaper = v; put("animateWallpaper", v) }
    fun updateReduceMotion(v: Boolean) { reduceMotion = v; put("reduceMotion", v) }
    fun updateKeepAlive(v: Boolean) { keepAlive = v; put("background", v); LinuxService.update(ctx) }
    fun updateAutoSetup(v: Boolean) { autoSetup = v; put("autoSetup", v) }
    fun updateTermFontSize(v: Int) { termFontSize = v.coerceIn(8, 32); put("termFont", termFontSize) }
    fun updateExtraKeys(v: Boolean) { extraKeys = v; put("extraKeys", v) }
    fun updateTouchMode(v: String) { touchMode = v; put("touchMode", v) }

    /** Switches the launcher icon by enabling one activity-alias. Launchers can take a few seconds to notice. */
    init {
        // An app update can add launcher entries that default to enabled; keep exactly the chosen one visible.
        val pm = ctx.packageManager
        val stale = IconColor.entries.any { c ->
            val state = pm.getComponentEnabledSetting(ComponentName(ctx, c.alias))
            val on = if (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) c == IconColor.Blue else state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            on != (c == iconColor)
        }
        if (stale) updateIconColor(iconColor)
    }

    fun updateIconColor(v: IconColor) {
        val pm = ctx.packageManager
        IconColor.entries.forEach { c ->
            pm.setComponentEnabledSetting(
                ComponentName(ctx, c.alias),
                if (c == v) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
        iconColor = v; put("icon", v.name)
    }
}

val LocalSettings = staticCompositionLocalOf<Settings> { error("no settings") }

private val Brand = Color(0xFF3DDC84)

@Composable
fun DroidLuxTheme(settings: Settings, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val dark = when (settings.theme) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val scheme = when {
        settings.dynamicColor && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme(primary = Brand, secondary = Color(0xFFFFC531), tertiary = Color(0xFF7AB8FF))
        else -> lightColorScheme(primary = Color(0xFF006D3A), secondary = Color(0xFF8A6500), tertiary = Color(0xFF2F5F9E))
    }
    CompositionLocalProvider(LocalSettings provides settings) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
