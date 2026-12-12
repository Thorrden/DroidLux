package dev.droidlux.ui.components

import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import dev.droidlux.ui.theme.LocalSettings
import kotlin.math.cos
import kotlin.math.sin

/** What glass panels on a page refract: the wallpaper. The floating bar refracts the whole screen instead. */
val LocalWallBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/**
 * The one surface style of the app. Liquid glass (Kyant0/AndroidLiquidGlass backdrop) when enabled,
 * otherwise a Material You tonal container. Every card, sheet and the dock go through here.
 */
@Composable
fun Modifier.panel(
    shape: Shape = RoundedCornerShape(28.dp),
    backdrop: Backdrop? = LocalWallBackdrop.current,
    tonal: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
): Modifier {
    val settings = LocalSettings.current
    if (!settings.glassOn || backdrop == null) return clip(shape).background(tonal)
    val tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.28f)
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur(12.dp.toPx())
            // Refraction needs Android 13 and a rounded-corner shape.
            if (Build.VERSION.SDK_INT >= 33 && shape is CornerBasedShape) lens(14.dp.toPx(), 28.dp.toPx())
        },
        onDrawSurface = { drawRect(tint) },
    )
}

/** Slowly drifting colour blobs behind the glass, so there is something to refract. */
@Composable
fun Wallpaper(modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val settings = LocalSettings.current
    if (!settings.glassOn) {
        Canvas(modifier) { drawRect(c.surface) }
        return
    }
    if (!settings.animateWallpaper || settings.reduceMotion) {
        Canvas(modifier) { drawBlobs(c.primary, c.tertiary, c.secondary, c.surface, 0.6f) }
        return
    }
    val t by rememberInfiniteTransition(label = "wall").animateFloat(
        // 10π so every blob frequency (1 and 0.8) completes whole cycles: the loop restarts without a jump.
        0f, (10 * Math.PI).toFloat(),
        infiniteRepeatable(tween(200_000, easing = LinearEasing), RepeatMode.Restart), label = "t",
    )
    Canvas(modifier) { drawBlobs(c.primary, c.tertiary, c.secondary, c.surface, t) }
}

private fun DrawScope.drawBlobs(a: Color, b: Color, c: Color, base: Color, t: Float) {
    drawRect(base)
    for ((color, phase) in listOf(a to 0f, b to 2.1f, c to 4.2f)) {
        val center = Offset(
            size.width * (0.5f + 0.35f * cos(t + phase)),
            size.height * (0.4f + 0.3f * sin(t * 0.8f + phase)),
        )
        drawCircle(
            Brush.radialGradient(listOf(color.copy(alpha = 0.55f), Color.Transparent), center, size.minDimension * 0.7f),
            radius = size.minDimension * 0.7f, center = center,
        )
    }
}

/**
 * A tappable glass card that also works with a TV remote or keyboard: the focused card grows and gets a ring.
 */
@Composable
fun Modifier.cardButton(shape: Shape = RoundedCornerShape(28.dp), onClick: () -> Unit): Modifier {
    var hasFocus by remember { mutableStateOf(false) }
    // Only show focus while navigating with a remote or keyboard, never after a touch.
    val focused = hasFocus && LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val scale by animateFloatAsState(if (focused) 1.04f else 1f, label = "focus")
    val ring = MaterialTheme.colorScheme.primary
    return graphicsLayer { scaleX = scale; scaleY = scale }
        .onFocusChanged { hasFocus = it.isFocused }
        .panel(shape)
        .then(if (focused) Modifier.border(3.dp, ring, shape) else Modifier)
        .clickable(onClick = onClick)
}
