package dev.droidlux.ui.linux

import android.graphics.Typeface
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.termux.terminal.TerminalSession
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import dev.droidlux.engine.Sessions
import dev.droidlux.ui.theme.LocalSettings

/** Modifier keys latched from the on-screen row; each applies to the next key only (like Termux). */
class Latch { var ctrl by mutableStateOf(false); var alt by mutableStateOf(false) }

private class ViewClient(
    private val latch: Latch,
    private val onFont: (Int) -> Unit,
    private val font: () -> Int,
) : TerminalViewClient {
    var view: TerminalView? = null
    override fun onScale(scale: Float): Float {
        if (scale < 0.9f || scale > 1.1f) { onFont(font() + if (scale > 1f) 1 else -1); return 1f }
        return scale
    }
    override fun onSingleTapUp(e: MotionEvent?) { view?.let { showKeyboard(it) } }
    override fun shouldBackButtonBeMappedToEscape() = false
    override fun shouldEnforceCharBasedInput() = true // predictive keyboards otherwise send whole words late
    override fun shouldUseCtrlSpaceWorkaround() = false
    override fun isTerminalViewSelected() = true
    override fun copyModeChanged(copyMode: Boolean) = Unit
    override fun onKeyDown(keyCode: Int, e: KeyEvent?, session: TerminalSession?) = false
    override fun onKeyUp(keyCode: Int, e: KeyEvent?) = false
    override fun onLongPress(event: MotionEvent?) = false
    override fun readControlKey() = latch.ctrl.also { if (it) latch.ctrl = false }
    override fun readAltKey() = latch.alt.also { if (it) latch.alt = false }
    override fun readShiftKey() = false
    override fun readFnKey() = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession?) = false
    override fun onEmulatorSet() = Unit
    override fun logError(tag: String?, message: String?) = Unit
    override fun logWarn(tag: String?, message: String?) = Unit
    override fun logInfo(tag: String?, message: String?) = Unit
    override fun logDebug(tag: String?, message: String?) = Unit
    override fun logVerbose(tag: String?, message: String?) = Unit
    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) = Unit
    override fun logStackTrace(tag: String?, e: Exception?) = Unit
}

fun showKeyboard(v: android.view.View) {
    v.requestFocus()
    v.context.getSystemService(InputMethodManager::class.java).showSoftInput(v, 0)
}

/** A real terminal (PTY, colours, vim/htop work) on the persistent session for [distroId]. */
@Composable
fun TerminalPane(distroId: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val settings = LocalSettings.current
    val density = LocalDensity.current
    val term = remember(distroId) { Sessions.terminal(ctx, distroId) }
    val latch = remember { Latch() }
    var view by remember { mutableStateOf<TerminalView?>(null) }
    val px = with(density) { settings.termFontSize.sp.toPx().toInt() }

    Column(modifier) {
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { c ->
                val client = ViewClient(latch, settings::updateTermFontSize) { settings.termFontSize }
                TerminalView(c, null).apply {
                    setTerminalViewClient(client)
                    client.view = this
                    setTextSize(px) // creates the renderer; setTypeface needs it
                    setTypeface(Typeface.MONOSPACE)
                    isFocusable = true
                    isFocusableInTouchMode = true
                    keepScreenOn = true
                    attachSession(term.session)
                    term.client.view = this
                    view = this
                    post { showKeyboard(this) }
                }
            },
            update = { it.setTextSize(px) },
            onRelease = { if (term.client.view === it) term.client.view = null },
        )
        if (settings.extraKeys) ExtraKeys(latch, view)
    }
}

private data class Key(val label: String, val code: Int = 0, val char: String? = null)

private val KEYS = listOf(
    Key("ESC", KeyEvent.KEYCODE_ESCAPE), Key("TAB", KeyEvent.KEYCODE_TAB), Key("CTRL"), Key("ALT"),
    Key("←", KeyEvent.KEYCODE_DPAD_LEFT), Key("↓", KeyEvent.KEYCODE_DPAD_DOWN), Key("↑", KeyEvent.KEYCODE_DPAD_UP),
    Key("→", KeyEvent.KEYCODE_DPAD_RIGHT), Key("HOME", KeyEvent.KEYCODE_MOVE_HOME), Key("END", KeyEvent.KEYCODE_MOVE_END),
    Key("PGUP", KeyEvent.KEYCODE_PAGE_UP), Key("PGDN", KeyEvent.KEYCODE_PAGE_DOWN),
    Key("-", char = "-"), Key("/", char = "/"), Key("|", char = "|"), Key("~", char = "~"),
)

@Composable
private fun ExtraKeys(latch: Latch, view: TerminalView?) {
    Row(Modifier.fillMaxWidth().background(Color(0xFF15191F)).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
        KEYS.forEach { k ->
            val on = (k.label == "CTRL" && latch.ctrl) || (k.label == "ALT" && latch.alt)
            TextButton(onClick = {
                val v = view ?: return@TextButton
                when {
                    k.label == "CTRL" -> latch.ctrl = !latch.ctrl
                    k.label == "ALT" -> latch.alt = !latch.alt
                    k.char != null -> { v.inputCodePoint(k.char.codePointAt(0), latch.ctrl, latch.alt); latch.ctrl = false; latch.alt = false }
                    else -> {
                        val mod = (if (latch.ctrl) com.termux.terminal.KeyHandler.KEYMOD_CTRL else 0) or
                            (if (latch.alt) com.termux.terminal.KeyHandler.KEYMOD_ALT else 0)
                        v.handleKeyCode(k.code, mod); latch.ctrl = false; latch.alt = false
                    }
                }
            }) {
                Text(k.label, color = if (on) Color(0xFF3DDC84) else Color.White, fontFamily = FontFamily.Monospace,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}
