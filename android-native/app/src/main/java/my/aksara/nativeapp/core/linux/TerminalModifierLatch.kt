package my.aksara.nativeapp.core.linux

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The extra-key Ctrl and Alt modifiers of a terminal: one-shot latches that apply to exactly the next key or
 * character the terminal receives, and are then released.
 *
 * Termux's TerminalView reads the client's modifiers (readControlKey/readAltKey) for every key and every character it
 * receives. A latch that is only read stays engaged: after Ctrl, C sent ^C correctly, but the next character was
 * turned into a control code as well, and tapping Ctrl again (to interrupt again) switched the stale latch off, so the
 * next C reached the shell as a literal letter. The latch is therefore consumed where input is delivered:
 * [onCodePoint] for text from the soft keyboard or a hardware key's character, [keyDown] for keys handled as key codes
 * (Enter, Backspace, Tab, Escape, arrows, Home/End, Page Up/Down, Insert, Delete).
 *
 * Modifier keys and system keys (Back, volume) never consume a latch. Nothing here inspects or filters what is typed.
 */
internal class TerminalModifierLatch {
    var ctrl by mutableStateOf(false)
        private set
    var alt by mutableStateOf(false)
        private set
    val engaged get() = ctrl || alt

    fun toggleCtrl() { ctrl = !ctrl }
    fun toggleAlt() { alt = !alt }
    fun release() { ctrl = false; alt = false }

    /** The latched modifiers as KeyEvent meta state, released at the same time. */
    fun takeMeta(): Int {
        val meta = meta(ctrl, alt)
        release()
        return meta
    }

    /** A character was delivered: TerminalView has already applied the latched modifiers to it. */
    fun onCodePoint() = release()

    /**
     * A key press reached the terminal client before TerminalView reads the modifiers. While a latch is engaged, the
     * press is returned with the latched modifiers in its meta state (and the latch released) for the caller to
     * deliver instead, so the modifiers apply to this key alone; otherwise null and the press continues unchanged.
     */
    fun keyDown(event: KeyEvent): KeyEvent? {
        val meta = keyMeta(event.action, event.keyCode, event.isSystem) ?: return null
        return KeyEvent(event.downTime, event.eventTime, event.action, event.keyCode, event.repeatCount, event.metaState or meta,
            event.deviceId, event.scanCode, event.flags, event.source)
    }

    /**
     * The decision behind [keyDown], without the platform event: the latched meta state to add to this key (and the
     * latch released), or null when the key passes unchanged.
     */
    fun keyMeta(action: Int, keyCode: Int, system: Boolean): Int? {
        if (!engaged) return null
        // ACTION_MULTIPLE carries raw text (KEYCODE_UNKNOWN) that TerminalView writes as is: older IMEs, some paste
        // paths. It is the next input, so the latch ends with it instead of applying to the character after it.
        if (action == KeyEvent.ACTION_MULTIPLE && keyCode == KeyEvent.KEYCODE_UNKNOWN) { release(); return null }
        if (action != KeyEvent.ACTION_DOWN || !consumes(keyCode, system)) return null
        return takeMeta()
    }

    companion object {
        const val CTRL_META = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        const val ALT_META = KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON

        fun meta(ctrl: Boolean, alt: Boolean): Int = (if (ctrl) CTRL_META else 0) or (if (alt) ALT_META else 0)

        /** Modifier keys (Shift, Ctrl, Alt, Meta, Fn, Sym) and system keys pass through without consuming the latch. */
        fun consumes(keyCode: Int, system: Boolean): Boolean = !system && keyCode !in MODIFIER_KEYS

        private val MODIFIER_KEYS = setOf(
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT, KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT,
            KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT, KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT,
            KeyEvent.KEYCODE_FUNCTION, KeyEvent.KEYCODE_SYM, KeyEvent.KEYCODE_CAPS_LOCK, KeyEvent.KEYCODE_NUM_LOCK,
            KeyEvent.KEYCODE_SCROLL_LOCK, KeyEvent.KEYCODE_UNKNOWN
        )
    }
}

/**
 * Extra-key labels to Android key codes. Keys are delivered to TerminalView as key events, so Termux's key handler
 * produces the sequence the running program asked for (application cursor and keypad modes, modified keys such as
 * Ctrl+arrow), instead of fixed escape strings that ignore those modes.
 */
internal object TerminalExtraKeys {
    fun keyCode(label: String): Int? = when (label.uppercase(java.util.Locale.ROOT)) {
        "ESC" -> KeyEvent.KEYCODE_ESCAPE
        "TAB" -> KeyEvent.KEYCODE_TAB
        "ENTER" -> KeyEvent.KEYCODE_ENTER
        "HOME" -> KeyEvent.KEYCODE_MOVE_HOME
        "END" -> KeyEvent.KEYCODE_MOVE_END
        "PGUP" -> KeyEvent.KEYCODE_PAGE_UP
        "PGDN" -> KeyEvent.KEYCODE_PAGE_DOWN
        "↑" -> KeyEvent.KEYCODE_DPAD_UP
        "↓" -> KeyEvent.KEYCODE_DPAD_DOWN
        "←" -> KeyEvent.KEYCODE_DPAD_LEFT
        "→" -> KeyEvent.KEYCODE_DPAD_RIGHT
        "INS" -> KeyEvent.KEYCODE_INSERT
        "DEL" -> KeyEvent.KEYCODE_FORWARD_DEL
        else -> null
    }

    /** One press and release of [keyCode] with [meta], as a virtual keyboard sends it. */
    fun dispatch(view: com.termux.view.TerminalView, keyCode: Int, meta: Int) {
        val now = SystemClock.uptimeMillis()
        fun event(action: Int) = KeyEvent(now, now, action, keyCode, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
            KeyEvent.FLAG_SOFT_KEYBOARD, InputDevice.SOURCE_KEYBOARD)
        view.requestFocus()
        view.dispatchKeyEvent(event(KeyEvent.ACTION_DOWN))
        view.dispatchKeyEvent(event(KeyEvent.ACTION_UP))
    }
}
