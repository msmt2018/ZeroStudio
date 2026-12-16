package com.zerostudio.idea.shortcuts.desktop

import com.zerostudio.idea.shortcuts.core.ShortcutInputEvent
import com.zerostudio.idea.shortcuts.core.ShortcutInputSource
import com.zerostudio.idea.shortcuts.core.ShortcutKey
import com.zerostudio.idea.shortcuts.core.ShortcutKeyLocation
import com.zerostudio.idea.shortcuts.core.ShortcutModifier
import com.zerostudio.idea.shortcuts.core.ShortcutStroke
import java.awt.event.InputEvent
import java.awt.event.KeyEvent

/** Desktop JVM adapter for AWT/Swing hosts. */
object AwtShortcutKeyMapper {
    fun mapKeyCode(keyCode: Int): ShortcutKey? = when (keyCode) {
        in KeyEvent.VK_A..KeyEvent.VK_Z -> ShortcutKey.entries[keyCode - KeyEvent.VK_A]
        in KeyEvent.VK_0..KeyEvent.VK_9 -> ShortcutKey.valueOf("DIGIT_${keyCode - KeyEvent.VK_0}")
        in KeyEvent.VK_NUMPAD0..KeyEvent.VK_NUMPAD9 -> ShortcutKey.valueOf("DIGIT_${keyCode - KeyEvent.VK_NUMPAD0}")
        in KeyEvent.VK_F1..KeyEvent.VK_F12 -> ShortcutKey.valueOf("F${keyCode - KeyEvent.VK_F1 + 1}")
        in KeyEvent.VK_F13..KeyEvent.VK_F24 -> ShortcutKey.valueOf("F${keyCode - KeyEvent.VK_F13 + 13}")
        KeyEvent.VK_ENTER -> ShortcutKey.ENTER
        KeyEvent.VK_ESCAPE -> ShortcutKey.ESCAPE
        KeyEvent.VK_SPACE -> ShortcutKey.SPACE
        KeyEvent.VK_TAB -> ShortcutKey.TAB
        KeyEvent.VK_BACK_SPACE -> ShortcutKey.BACKSPACE
        KeyEvent.VK_DELETE -> ShortcutKey.DELETE
        KeyEvent.VK_INSERT -> ShortcutKey.INSERT
        KeyEvent.VK_CAPS_LOCK -> ShortcutKey.CAPS_LOCK
        KeyEvent.VK_NUM_LOCK -> ShortcutKey.NUM_LOCK
        KeyEvent.VK_SCROLL_LOCK -> ShortcutKey.SCROLL_LOCK
        KeyEvent.VK_PRINTSCREEN -> ShortcutKey.PRINT_SCREEN
        KeyEvent.VK_PAUSE -> ShortcutKey.PAUSE
        KeyEvent.VK_CONTEXT_MENU -> ShortcutKey.CONTEXT_MENU
        KeyEvent.VK_MENU -> ShortcutKey.MENU
        KeyEvent.VK_HELP -> ShortcutKey.HELP
        KeyEvent.VK_CLEAR -> ShortcutKey.CLEAR
        KeyEvent.VK_HOME -> ShortcutKey.HOME
        KeyEvent.VK_END -> ShortcutKey.END
        KeyEvent.VK_PAGE_UP -> ShortcutKey.PAGE_UP
        KeyEvent.VK_PAGE_DOWN -> ShortcutKey.PAGE_DOWN
        KeyEvent.VK_UP -> ShortcutKey.ARROW_UP
        KeyEvent.VK_DOWN -> ShortcutKey.ARROW_DOWN
        KeyEvent.VK_LEFT -> ShortcutKey.ARROW_LEFT
        KeyEvent.VK_RIGHT -> ShortcutKey.ARROW_RIGHT
        KeyEvent.VK_PLUS, KeyEvent.VK_ADD -> ShortcutKey.PLUS
        KeyEvent.VK_MINUS, KeyEvent.VK_SUBTRACT -> ShortcutKey.MINUS
        KeyEvent.VK_ASTERISK, KeyEvent.VK_MULTIPLY -> ShortcutKey.ASTERISK
        KeyEvent.VK_EQUALS -> ShortcutKey.EQUALS
        KeyEvent.VK_COMMA -> ShortcutKey.COMMA
        KeyEvent.VK_PERIOD, KeyEvent.VK_DECIMAL -> ShortcutKey.PERIOD
        KeyEvent.VK_SLASH, KeyEvent.VK_DIVIDE -> ShortcutKey.SLASH
        KeyEvent.VK_BACK_SLASH -> ShortcutKey.BACKSLASH
        KeyEvent.VK_SEMICOLON -> ShortcutKey.SEMICOLON
        KeyEvent.VK_QUOTE -> ShortcutKey.APOSTROPHE
        KeyEvent.VK_OPEN_BRACKET -> ShortcutKey.LEFT_BRACKET
        KeyEvent.VK_CLOSE_BRACKET -> ShortcutKey.RIGHT_BRACKET
        KeyEvent.VK_BACK_QUOTE -> ShortcutKey.GRAVE
        else -> null
    }

    fun mapModifiers(modifiersEx: Int): Set<ShortcutModifier> {
        val result = LinkedHashSet<ShortcutModifier>(5)
        val altGraph = modifiersEx and InputEvent.ALT_GRAPH_DOWN_MASK != 0
        if (altGraph) result += ShortcutModifier.ALT_GRAPH else {
            if (modifiersEx and InputEvent.CTRL_DOWN_MASK != 0) result += ShortcutModifier.CTRL
            if (modifiersEx and InputEvent.ALT_DOWN_MASK != 0) result += ShortcutModifier.ALT
        }
        if (modifiersEx and InputEvent.SHIFT_DOWN_MASK != 0) result += ShortcutModifier.SHIFT
        if (modifiersEx and InputEvent.META_DOWN_MASK != 0) result += ShortcutModifier.META
        return result
    }

    fun map(event: KeyEvent): ShortcutStroke? {
        if (event.id != KeyEvent.KEY_PRESSED) return null
        val key = mapKeyCode(event.keyCode) ?: return null
        val location = when (event.keyLocation) {
            KeyEvent.KEY_LOCATION_LEFT -> ShortcutKeyLocation.LEFT
            KeyEvent.KEY_LOCATION_RIGHT -> ShortcutKeyLocation.RIGHT
            KeyEvent.KEY_LOCATION_NUMPAD -> ShortcutKeyLocation.NUMPAD
            KeyEvent.KEY_LOCATION_STANDARD -> ShortcutKeyLocation.STANDARD
            else -> ShortcutKeyLocation.UNKNOWN
        }
        return ShortcutStroke(key, mapModifiers(event.modifiersEx), location)
    }

    fun mapInput(event: KeyEvent): ShortcutInputEvent? =
        map(event)?.let { ShortcutInputEvent(it, ShortcutInputSource.HARDWARE) }
}
