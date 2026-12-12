package dev.droidlux.ui.linux

import android.annotation.SuppressLint
import android.content.Context
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.webkit.WebView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The desktop viewer. External mice, keyboards and game controllers are read here, natively, and sent to the VNC server
 * as exact pointer and key events; touch and the on-screen keyboard still go to the web page.
 *
 * Mouse: real system cursor (no lag), all buttons, smooth wheel and touchpad scrolling in both directions.
 * Keyboard: every key goes through as a press and a release, so held keys, repeats, shortcuts and modifiers work.
 * Controller: left stick moves the pointer, right stick scrolls, D-pad = arrows, A = click, B = right click,
 * X = Enter, Y = Escape, L1/R1 = Page Up/Down, Start = Super, Select = Tab, stick press = middle click.
 */
@SuppressLint("ViewConstructor")
class DesktopWebView(context: Context) : WebView(context) {
    private fun js(code: String) = evaluateJavascript(code, null)
    private val density get() = resources.displayMetrics.density

    // ---------- mouse and touchpad ----------
    private var mask = 0
    private var scrollX = 0f
    private var scrollY = 0f

    private fun isMouse(e: MotionEvent) = e.isFromSource(InputDevice.SOURCE_MOUSE) || e.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE ||
        e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS // a pen points like a mouse, hovering included

    /** Touch mode: the pointer goes exactly where the finger is. Trackpad mode is handled by the page. */
    var touchMode = true

    /** Android buttons to RFB's mask: left 1, middle 2, right 4, back = X button 8 (128). */
    private fun buttons(state: Int) = (if (state and MotionEvent.BUTTON_PRIMARY != 0) 1 else 0) or
        (if (state and MotionEvent.BUTTON_TERTIARY != 0) 2 else 0) or
        (if (state and MotionEvent.BUTTON_SECONDARY != 0) 4 else 0) or
        (if (state and MotionEvent.BUTTON_BACK != 0) 128 else 0)

    private fun pointer(e: MotionEvent) {
        val pressing = e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE
        // Some mice, mouse emulators and injected events report a press with no button: treat it as the left button.
        mask = buttons(e.buttonState).let { if (it == 0 && pressing) 1 else it }
        js("dl.mouse(${e.x / density},${e.y / density},$mask)")
    }

    private fun wheel(bit: Int) = js("dl.button(${mask or bit});dl.button($mask)")

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (isMouse(e)) { pointer(e); return true } // consumed: a right click must never fall through to Android as Back
        if (!touchMode) return super.dispatchTouchEvent(e)
        finger(e)
        return true
    }

    // ---------- touch mode, read natively so the pointer follows the finger without gesture delays ----------
    // One finger: tap = click, drag = drag with the left button, hold = right click.
    // Two fingers: drag = scroll in both directions, tap = right click.
    private var downX = 0f; private var downY = 0f; private var downAt = 0L
    private var dragging = false; private var held = false; private var fingers = 0
    private var lastX = 0f; private var lastY = 0f
    private val slop get() = 10 * density
    private val hold = Runnable { if (!dragging && fingers == 1) { held = true; at(downX, downY, 4); at(downX, downY, 0) } }

    private fun at(x: Float, y: Float, m: Int) { mask = m; js("dl.touch(${x / density},${y / density},$m)") }

    private fun finger(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; downAt = e.eventTime; dragging = false; held = false; fingers = 1
                at(e.x, e.y, 0) // move the pointer under the finger straight away, so hover effects show
                postDelayed(hold, 550)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                fingers = maxOf(fingers, e.pointerCount); removeCallbacks(hold)
                if (dragging) { dragging = false; at(e.x, e.y, 0) }
                lastX = avg(e, true); lastY = avg(e, false)
            }
            MotionEvent.ACTION_MOVE -> {
                if (held) return
                if (e.pointerCount >= 2) {
                    val x = avg(e, true); val y = avg(e, false)
                    scrollY += (y - lastY) / (40 * density); scrollX += (x - lastX) / (40 * density)
                    lastX = x; lastY = y
                    while (abs(scrollY) >= 1f) { wheel(if (scrollY > 0) 8 else 16); scrollY -= if (scrollY > 0) 1f else -1f }
                    while (abs(scrollX) >= 1f) { wheel(if (scrollX > 0) 32 else 64); scrollX -= if (scrollX > 0) 1f else -1f }
                    return
                }
                if (fingers > 1) return
                if (!dragging && abs(e.x - downX) + abs(e.y - downY) > slop) {
                    dragging = true; removeCallbacks(hold); at(downX, downY, 1)
                }
                if (dragging) at(e.x, e.y, 1)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold)
                val quick = e.eventTime - downAt < 300
                when {
                    e.actionMasked == MotionEvent.ACTION_CANCEL -> at(e.x, e.y, 0)
                    dragging -> at(e.x, e.y, 0)
                    held -> Unit
                    fingers >= 2 && quick -> { at(downX, downY, 4); at(downX, downY, 0) }
                    fingers == 1 -> { at(downX, downY, 1); at(downX, downY, 0) }
                }
                dragging = false; fingers = 0; scrollX = 0f; scrollY = 0f
            }
        }
    }

    private fun avg(e: MotionEvent, x: Boolean) = (0 until e.pointerCount).map { if (x) e.getX(it) else e.getY(it) }.average().toFloat()

    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
        if (isGamepad(e)) { stick(e); return true }
        if (!isMouse(e) && !e.isFromSource(InputDevice.SOURCE_TOUCHPAD)) return super.dispatchGenericMotionEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_SCROLL -> {
                // One notch is 1.0; touchpads send fractions. Accumulate so scrolling speed matches the hardware.
                scrollY += e.getAxisValue(MotionEvent.AXIS_VSCROLL)
                scrollX += e.getAxisValue(MotionEvent.AXIS_HSCROLL)
                while (abs(scrollY) >= 1f) { wheel(if (scrollY > 0) 8 else 16); scrollY -= if (scrollY > 0) 1f else -1f }
                while (abs(scrollX) >= 1f) { wheel(if (scrollX > 0) 64 else 32); scrollX -= if (scrollX > 0) 1f else -1f }
            }
            MotionEvent.ACTION_HOVER_EXIT -> Unit
            else -> pointer(e) // hover moves and button press/release
        }
        return true
    }

    // ---------- keyboard and controller buttons ----------
    private val down = HashMap<Int, Int>() // keyCode -> keysym sent on press, so the release matches

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val dev = e.device
        val physical = dev != null && !dev.isVirtual && e.deviceId != KeyCharacterMap.VIRTUAL_KEYBOARD
        if (!physical) return super.dispatchKeyEvent(e) // on-screen keyboards type through the page
        if (e.keyCode == KeyEvent.KEYCODE_BACK && e.isFromSource(InputDevice.SOURCE_MOUSE)) return true
        if (KeyEvent.isGamepadButton(e.keyCode) || e.isFromSource(InputDevice.SOURCE_GAMEPAD)) return gamepadButton(e)
        if (e.keyCode == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e) // TV remotes and phone buttons leave the desktop
        when (e.action) {
            KeyEvent.ACTION_DOWN -> {
                val ks = down[e.keyCode] ?: keysym(e) ?: return super.dispatchKeyEvent(e)
                down[e.keyCode] = ks
                js("dl.rawKey($ks,true)")
            }
            KeyEvent.ACTION_UP -> {
                val ks = down.remove(e.keyCode) ?: return true
                js("dl.rawKey($ks,false)")
            }
            KeyEvent.ACTION_MULTIPLE -> e.characters?.forEach { c -> js("dl.rawKey(${charSym(c.code)},true);dl.rawKey(${charSym(c.code)},false)") }
        }
        return true
    }

    private fun gamepadButton(e: KeyEvent): Boolean {
        val pressed = e.action == KeyEvent.ACTION_DOWN
        if (e.repeatCount > 0) return true
        val click = when (e.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_R2 -> 1
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_L2 -> 4
            KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR -> 2
            else -> 0
        }
        if (click != 0) {
            mask = if (pressed) mask or click else mask and click.inv()
            js("dl.button($mask)")
            return true
        }
        val ks = when (e.keyCode) {
            KeyEvent.KEYCODE_BUTTON_X -> 0xff0d
            KeyEvent.KEYCODE_BUTTON_Y -> 0xff1b
            KeyEvent.KEYCODE_BUTTON_L1 -> 0xff55
            KeyEvent.KEYCODE_BUTTON_R1 -> 0xff56
            KeyEvent.KEYCODE_BUTTON_START -> 0xffeb
            KeyEvent.KEYCODE_BUTTON_SELECT -> 0xff09
            KeyEvent.KEYCODE_DPAD_UP -> 0xff52
            KeyEvent.KEYCODE_DPAD_DOWN -> 0xff54
            KeyEvent.KEYCODE_DPAD_LEFT -> 0xff51
            KeyEvent.KEYCODE_DPAD_RIGHT -> 0xff53
            KeyEvent.KEYCODE_DPAD_CENTER -> 0xff0d
            else -> return true
        }
        js("dl.rawKey($ks,$pressed)")
        return true
    }

    // ---------- controller sticks: moved every frame while held ----------
    private var lx = 0f; private var ly = 0f; private var ry = 0f; private var rx = 0f
    private var hatX = 0; private var hatY = 0
    private var scrollAcc = 0f
    private var ticking = false

    private fun isGamepad(e: MotionEvent) = e.isFromSource(InputDevice.SOURCE_JOYSTICK) || e.isFromSource(InputDevice.SOURCE_GAMEPAD)

    private fun dead(v: Float) = if (abs(v) < DEADZONE) 0f else v

    private fun stick(e: MotionEvent) {
        lx = dead(e.getAxisValue(MotionEvent.AXIS_X)); ly = dead(e.getAxisValue(MotionEvent.AXIS_Y))
        rx = dead(e.getAxisValue(MotionEvent.AXIS_Z)); ry = dead(e.getAxisValue(MotionEvent.AXIS_RZ))
        // D-pads that report as a hat axis instead of keys
        val hx = e.getAxisValue(MotionEvent.AXIS_HAT_X).roundToInt(); val hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y).roundToInt()
        if (hx != hatX) { hatKey(hatX, 0xff51, 0xff53, false); hatKey(hx, 0xff51, 0xff53, true); hatX = hx }
        if (hy != hatY) { hatKey(hatY, 0xff52, 0xff54, false); hatKey(hy, 0xff52, 0xff54, true); hatY = hy }
        // Analog triggers on controllers that don't also send L2/R2 key events
        trigger(e.getAxisValue(MotionEvent.AXIS_RTRIGGER).coerceAtLeast(e.getAxisValue(MotionEvent.AXIS_GAS)), 1)
        trigger(e.getAxisValue(MotionEvent.AXIS_LTRIGGER).coerceAtLeast(e.getAxisValue(MotionEvent.AXIS_BRAKE)), 4)
        if (!ticking && (lx != 0f || ly != 0f || ry != 0f || rx != 0f)) { ticking = true; postOnAnimation(tick) }
    }

    private fun hatKey(v: Int, neg: Int, pos: Int, press: Boolean) { if (v != 0) js("dl.rawKey(${if (v < 0) neg else pos},$press)") }

    private val triggers = HashMap<Int, Boolean>()
    private fun trigger(v: Float, bit: Int) {
        val on = v > 0.5f
        if (triggers[bit] == on) return
        triggers[bit] = on
        mask = if (on) mask or bit else mask and bit.inv()
        js("dl.button($mask)")
    }

    private val tick = object : Runnable {
        override fun run() {
            if (lx == 0f && ly == 0f && ry == 0f && rx == 0f) { ticking = false; return }
            // Curve the stick so small moves are precise and full tilt crosses the screen in about a second.
            fun curve(v: Float) = v * abs(v) * 22f
            if (lx != 0f || ly != 0f) js("dl.move(${curve(lx)},${curve(ly)})")
            scrollAcc += ry * 0.25f
            while (abs(scrollAcc) >= 1f) { wheel(if (scrollAcc > 0) 16 else 8); scrollAcc -= if (scrollAcc > 0) 1f else -1f }
            postOnAnimation(this)
        }
    }

    companion object {
        private const val DEADZONE = 0.15f

        /** X11 keysym for a hardware key, or null to let Android handle it (volume, media keys and so on). */
        fun keysym(e: KeyEvent): Int? {
            SPECIAL[e.keyCode]?.let { return it }
            if (e.keyCode in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9) {
                val n = e.keyCode - KeyEvent.KEYCODE_NUMPAD_0
                return if (e.isNumLockOn) 0xffb0 + n else null
            }
            // The character the key types with Shift/Caps only; Ctrl and Alt are sent as their own keys.
            val ch = e.getUnicodeChar(e.metaState and (KeyEvent.META_SHIFT_MASK or KeyEvent.META_CAPS_LOCK_ON))
            if (ch == 0 || ch and KeyCharacterMap.COMBINING_ACCENT != 0) return null
            return charSym(ch)
        }

        fun charSym(c: Int) = if (c in 0x20..0xff) c else 0x01000000 + c

        private val SPECIAL = mapOf(
            KeyEvent.KEYCODE_ESCAPE to 0xff1b, KeyEvent.KEYCODE_TAB to 0xff09, KeyEvent.KEYCODE_ENTER to 0xff0d,
            KeyEvent.KEYCODE_NUMPAD_ENTER to 0xff8d, KeyEvent.KEYCODE_DEL to 0xff08, KeyEvent.KEYCODE_FORWARD_DEL to 0xffff,
            KeyEvent.KEYCODE_INSERT to 0xff63, KeyEvent.KEYCODE_MOVE_HOME to 0xff50, KeyEvent.KEYCODE_MOVE_END to 0xff57,
            KeyEvent.KEYCODE_PAGE_UP to 0xff55, KeyEvent.KEYCODE_PAGE_DOWN to 0xff56,
            KeyEvent.KEYCODE_DPAD_LEFT to 0xff51, KeyEvent.KEYCODE_DPAD_UP to 0xff52, KeyEvent.KEYCODE_DPAD_RIGHT to 0xff53,
            KeyEvent.KEYCODE_DPAD_DOWN to 0xff54, KeyEvent.KEYCODE_DPAD_CENTER to 0xff0d,
            KeyEvent.KEYCODE_SHIFT_LEFT to 0xffe1, KeyEvent.KEYCODE_SHIFT_RIGHT to 0xffe2,
            KeyEvent.KEYCODE_CTRL_LEFT to 0xffe3, KeyEvent.KEYCODE_CTRL_RIGHT to 0xffe4,
            KeyEvent.KEYCODE_ALT_LEFT to 0xffe9, KeyEvent.KEYCODE_ALT_RIGHT to 0xfe03, // right Alt is AltGr on most layouts
            KeyEvent.KEYCODE_META_LEFT to 0xffeb, KeyEvent.KEYCODE_META_RIGHT to 0xffec,
            KeyEvent.KEYCODE_CAPS_LOCK to 0xffe5, KeyEvent.KEYCODE_NUM_LOCK to 0xff7f, KeyEvent.KEYCODE_SCROLL_LOCK to 0xff14,
            KeyEvent.KEYCODE_SYSRQ to 0xff61, KeyEvent.KEYCODE_BREAK to 0xff13, KeyEvent.KEYCODE_MENU to 0xff67,
            KeyEvent.KEYCODE_SPACE to 0x20,
            KeyEvent.KEYCODE_NUMPAD_ADD to 0xffab, KeyEvent.KEYCODE_NUMPAD_SUBTRACT to 0xffad,
            KeyEvent.KEYCODE_NUMPAD_MULTIPLY to 0xffaa, KeyEvent.KEYCODE_NUMPAD_DIVIDE to 0xffaf,
            KeyEvent.KEYCODE_NUMPAD_DOT to 0xffae,
        ) + (0..11).associate { KeyEvent.KEYCODE_F1 + it to 0xffbe + it }
    }
}
