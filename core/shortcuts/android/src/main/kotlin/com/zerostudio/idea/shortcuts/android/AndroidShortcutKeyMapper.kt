package com.zerostudio.idea.shortcuts.android

import android.view.KeyEvent
import com.zerostudio.idea.shortcuts.core.PhysicalKeyboardLayout
import com.zerostudio.idea.shortcuts.core.PhysicalKeyCode
import com.zerostudio.idea.shortcuts.core.ShortcutKey
import com.zerostudio.idea.shortcuts.core.ShortcutKeyLocation
import com.zerostudio.idea.shortcuts.core.ShortcutInputEvent
import com.zerostudio.idea.shortcuts.core.ShortcutInputSource
import com.zerostudio.idea.shortcuts.core.ShortcutModifier
import com.zerostudio.idea.shortcuts.core.ShortcutStroke

/** Android KeyEvent adapter. Core never imports Android framework classes. */
object AndroidShortcutKeyMapper {
    fun mapKeyCode(keyCode: Int): ShortcutKey? = when (keyCode) {
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> ShortcutKey.entries[keyCode - KeyEvent.KEYCODE_A]
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> ShortcutKey.valueOf("DIGIT_${keyCode - KeyEvent.KEYCODE_0}")
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> ShortcutKey.valueOf("DIGIT_${keyCode - KeyEvent.KEYCODE_NUMPAD_0}")
        in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> ShortcutKey.valueOf("F${keyCode - KeyEvent.KEYCODE_F1 + 1}")
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> ShortcutKey.ENTER
        KeyEvent.KEYCODE_ESCAPE -> ShortcutKey.ESCAPE
        KeyEvent.KEYCODE_SPACE -> ShortcutKey.SPACE
        KeyEvent.KEYCODE_TAB -> ShortcutKey.TAB
        KeyEvent.KEYCODE_DEL -> ShortcutKey.BACKSPACE
        KeyEvent.KEYCODE_FORWARD_DEL -> ShortcutKey.DELETE
        KeyEvent.KEYCODE_INSERT -> ShortcutKey.INSERT
        KeyEvent.KEYCODE_CAPS_LOCK -> ShortcutKey.CAPS_LOCK
        KeyEvent.KEYCODE_NUM_LOCK -> ShortcutKey.NUM_LOCK
        KeyEvent.KEYCODE_SCROLL_LOCK -> ShortcutKey.SCROLL_LOCK
        KeyEvent.KEYCODE_SYSRQ -> ShortcutKey.PRINT_SCREEN
        KeyEvent.KEYCODE_BREAK -> ShortcutKey.PAUSE
        KeyEvent.KEYCODE_MENU -> ShortcutKey.MENU
        KeyEvent.KEYCODE_HELP -> ShortcutKey.HELP
        KeyEvent.KEYCODE_CLEAR -> ShortcutKey.CLEAR
        KeyEvent.KEYCODE_MOVE_HOME -> ShortcutKey.HOME
        KeyEvent.KEYCODE_MOVE_END -> ShortcutKey.END
        KeyEvent.KEYCODE_PAGE_UP -> ShortcutKey.PAGE_UP
        KeyEvent.KEYCODE_PAGE_DOWN -> ShortcutKey.PAGE_DOWN
        KeyEvent.KEYCODE_DPAD_UP -> ShortcutKey.ARROW_UP
        KeyEvent.KEYCODE_DPAD_DOWN -> ShortcutKey.ARROW_DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> ShortcutKey.ARROW_LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> ShortcutKey.ARROW_RIGHT
        KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_NUMPAD_ADD -> ShortcutKey.PLUS
        KeyEvent.KEYCODE_NUMPAD_MULTIPLY -> ShortcutKey.ASTERISK
        KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> ShortcutKey.MINUS
        KeyEvent.KEYCODE_EQUALS -> ShortcutKey.EQUALS
        KeyEvent.KEYCODE_COMMA -> ShortcutKey.COMMA
        KeyEvent.KEYCODE_PERIOD -> ShortcutKey.PERIOD
        KeyEvent.KEYCODE_SLASH -> ShortcutKey.SLASH
        KeyEvent.KEYCODE_BACKSLASH -> ShortcutKey.BACKSLASH
        KeyEvent.KEYCODE_SEMICOLON -> ShortcutKey.SEMICOLON
        KeyEvent.KEYCODE_APOSTROPHE -> ShortcutKey.APOSTROPHE
        KeyEvent.KEYCODE_LEFT_BRACKET -> ShortcutKey.LEFT_BRACKET
        KeyEvent.KEYCODE_RIGHT_BRACKET -> ShortcutKey.RIGHT_BRACKET
        KeyEvent.KEYCODE_GRAVE -> ShortcutKey.GRAVE
        else -> null
    }

    fun mapModifiers(metaState: Int): Set<ShortcutModifier> {
        val normalized = KeyEvent.normalizeMetaState(metaState)
        val result = LinkedHashSet<ShortcutModifier>(5)
        val altGraph = normalized and KeyEvent.META_CTRL_ON != 0 &&
            normalized and KeyEvent.META_ALT_RIGHT_ON != 0
        if (altGraph) result += ShortcutModifier.ALT_GRAPH else {
            if (normalized and KeyEvent.META_CTRL_ON != 0) result += ShortcutModifier.CTRL
            if (normalized and KeyEvent.META_ALT_ON != 0) result += ShortcutModifier.ALT
        }
        if (normalized and KeyEvent.META_SHIFT_ON != 0) result += ShortcutModifier.SHIFT
        if (normalized and KeyEvent.META_META_ON != 0) result += ShortcutModifier.META
        return result
    }

    fun mapInput(event: KeyEvent, physicalCode: PhysicalKeyCode? = null, deviceId: String? = null): ShortcutInputEvent? =
        map(event)?.let { stroke -> ShortcutInputEvent(stroke, ShortcutInputSource.HARDWARE, physicalCode, deviceId) }

    fun map(event: KeyEvent): ShortcutStroke? {
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) return null
        val key = mapKeyCode(event.keyCode) ?: return null
        val location = when {
            event.keyCode in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> ShortcutKeyLocation.NUMPAD
            event.keyCode == KeyEvent.KEYCODE_CTRL_LEFT || event.keyCode == KeyEvent.KEYCODE_SHIFT_LEFT ||
                event.keyCode == KeyEvent.KEYCODE_ALT_LEFT || event.keyCode == KeyEvent.KEYCODE_META_LEFT -> ShortcutKeyLocation.LEFT
            event.keyCode == KeyEvent.KEYCODE_CTRL_RIGHT || event.keyCode == KeyEvent.KEYCODE_SHIFT_RIGHT ||
                event.keyCode == KeyEvent.KEYCODE_ALT_RIGHT || event.keyCode == KeyEvent.KEYCODE_META_RIGHT -> ShortcutKeyLocation.RIGHT
            else -> ShortcutKeyLocation.STANDARD
        }
        return ShortcutStroke(key, mapModifiers(event.metaState), location)
    }

    fun isPrimaryModifierKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_CTRL_LEFT || keyCode == KeyEvent.KEYCODE_CTRL_RIGHT ||
            keyCode == KeyEvent.KEYCODE_META_LEFT || keyCode == KeyEvent.KEYCODE_META_RIGHT

    fun primaryModifier(metaState: Int): ShortcutModifier? {
        val normalized = KeyEvent.normalizeMetaState(metaState)
        return when {
            normalized and KeyEvent.META_CTRL_ON != 0 -> ShortcutModifier.CTRL
            normalized and KeyEvent.META_META_ON != 0 -> ShortcutModifier.META
            else -> null
        }
    }

    fun mapUnicodeShortcut(character: Char, metaState: Int): ShortcutStroke? {
        val key = when (character.lowercaseChar()) {
            in 'a'..'z' -> ShortcutKey.valueOf(character.uppercaseChar().toString())
            in '0'..'9' -> ShortcutKey.valueOf("DIGIT_$character")
            else -> null
        } ?: return null
        return ShortcutStroke(key, mapModifiers(metaState))
    }
}

/** Standard USB HID Keyboard/Keypad page (0x07), US physical-position interpretation. */
object UsbHidUsKeyboardLayout : PhysicalKeyboardLayout {
    override val id: String = "usb-hid-us"
    override fun resolveModifier(code: PhysicalKeyCode): ShortcutModifier? {
        if (code.page != 0x07) return null
        return when (code.usage) {
            0xE0, 0xE4 -> ShortcutModifier.CTRL
            0xE1, 0xE5 -> ShortcutModifier.SHIFT
            0xE2, 0xE6 -> ShortcutModifier.ALT
            0xE3, 0xE7 -> ShortcutModifier.META
            else -> null
        }
    }

    override fun resolve(code: PhysicalKeyCode): ShortcutKey? {
        if (code.page != 0x07) return null
        return when (code.usage) {
            in 0x04..0x1D -> ShortcutKey.entries[code.usage - 0x04]
            in 0x1E..0x27 -> ShortcutKey.valueOf("DIGIT_${if (code.usage == 0x27) 0 else code.usage - 0x1D}")
            0x28 -> ShortcutKey.ENTER
            0x29 -> ShortcutKey.ESCAPE
            0x2A -> ShortcutKey.BACKSPACE
            0x2B -> ShortcutKey.TAB
            0x2C -> ShortcutKey.SPACE
            0x2D -> ShortcutKey.MINUS
            0x2E -> ShortcutKey.EQUALS
            0x2F -> ShortcutKey.LEFT_BRACKET
            0x30 -> ShortcutKey.RIGHT_BRACKET
            0x31, 0x64 -> ShortcutKey.BACKSLASH
            0x33 -> ShortcutKey.SEMICOLON
            0x34 -> ShortcutKey.APOSTROPHE
            0x35 -> ShortcutKey.GRAVE
            0x36 -> ShortcutKey.COMMA
            0x37 -> ShortcutKey.PERIOD
            0x38 -> ShortcutKey.SLASH
            0x39 -> ShortcutKey.CAPS_LOCK
            0x3A -> ShortcutKey.F1
            0x46 -> ShortcutKey.PRINT_SCREEN
            0x47 -> ShortcutKey.SCROLL_LOCK
            0x48 -> ShortcutKey.PAUSE
            in 0x3B..0x45 -> ShortcutKey.valueOf("F${code.usage - 0x39}")
            in 0x68..0x73 -> ShortcutKey.valueOf("F${code.usage - 0x5B}")
            0x49 -> ShortcutKey.INSERT
            0x4A -> ShortcutKey.HOME
            0x4B -> ShortcutKey.PAGE_UP
            0x4C -> ShortcutKey.DELETE
            0x4D -> ShortcutKey.END
            0x4E -> ShortcutKey.PAGE_DOWN
            0x4F -> ShortcutKey.ARROW_RIGHT
            0x50 -> ShortcutKey.ARROW_LEFT
            0x51 -> ShortcutKey.ARROW_DOWN
            0x52 -> ShortcutKey.ARROW_UP
            0x53 -> ShortcutKey.NUM_LOCK
            0x54 -> ShortcutKey.SLASH
            0x55 -> ShortcutKey.ASTERISK
            0x56 -> ShortcutKey.MINUS
            0x57 -> ShortcutKey.PLUS
            0x58 -> ShortcutKey.ENTER
            in 0x59..0x61 -> ShortcutKey.valueOf("DIGIT_${code.usage - 0x58}")
            0x62 -> ShortcutKey.DIGIT_0
            0x63 -> ShortcutKey.PERIOD
            0x65 -> ShortcutKey.CONTEXT_MENU
            0x67 -> ShortcutKey.EQUALS
            else -> null
        }
    }
}
