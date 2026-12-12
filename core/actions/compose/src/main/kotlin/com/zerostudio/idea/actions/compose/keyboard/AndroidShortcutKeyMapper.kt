package com.zerostudio.idea.actions.compose.keyboard

import android.view.KeyEvent as AndroidKeyEvent
import com.zerostudio.idea.actions.core.shortcut.ShortcutKey
import com.zerostudio.idea.actions.core.shortcut.ShortcutModifier
import com.zerostudio.idea.actions.core.shortcut.ShortcutStroke

/**
 * Converts Android hardware-key events into the platform-neutral shortcut vocabulary.
 *
 * Only key-down events are intended to be passed to this mapper. Modifier state is taken from the
 * event's meta state (rather than the currently pressed-key set), so synthesized and repeat events
 * resolve consistently. AltGraph is normalized as a single semantic modifier because Android
 * devices commonly report it together with Ctrl+Alt.
 */
object AndroidShortcutKeyMapper {
    fun mapKeyCode(keyCode: Int): ShortcutKey? = when (keyCode) {
        AndroidKeyEvent.KEYCODE_A -> ShortcutKey.A
        AndroidKeyEvent.KEYCODE_B -> ShortcutKey.B
        AndroidKeyEvent.KEYCODE_C -> ShortcutKey.C
        AndroidKeyEvent.KEYCODE_D -> ShortcutKey.D
        AndroidKeyEvent.KEYCODE_E -> ShortcutKey.E
        AndroidKeyEvent.KEYCODE_F -> ShortcutKey.F
        AndroidKeyEvent.KEYCODE_G -> ShortcutKey.G
        AndroidKeyEvent.KEYCODE_H -> ShortcutKey.H
        AndroidKeyEvent.KEYCODE_I -> ShortcutKey.I
        AndroidKeyEvent.KEYCODE_J -> ShortcutKey.J
        AndroidKeyEvent.KEYCODE_K -> ShortcutKey.K
        AndroidKeyEvent.KEYCODE_L -> ShortcutKey.L
        AndroidKeyEvent.KEYCODE_M -> ShortcutKey.M
        AndroidKeyEvent.KEYCODE_N -> ShortcutKey.N
        AndroidKeyEvent.KEYCODE_O -> ShortcutKey.O
        AndroidKeyEvent.KEYCODE_P -> ShortcutKey.P
        AndroidKeyEvent.KEYCODE_Q -> ShortcutKey.Q
        AndroidKeyEvent.KEYCODE_R -> ShortcutKey.R
        AndroidKeyEvent.KEYCODE_S -> ShortcutKey.S
        AndroidKeyEvent.KEYCODE_T -> ShortcutKey.T
        AndroidKeyEvent.KEYCODE_U -> ShortcutKey.U
        AndroidKeyEvent.KEYCODE_V -> ShortcutKey.V
        AndroidKeyEvent.KEYCODE_W -> ShortcutKey.W
        AndroidKeyEvent.KEYCODE_X -> ShortcutKey.X
        AndroidKeyEvent.KEYCODE_Y -> ShortcutKey.Y
        AndroidKeyEvent.KEYCODE_Z -> ShortcutKey.Z
        AndroidKeyEvent.KEYCODE_0 -> ShortcutKey.DIGIT_0
        AndroidKeyEvent.KEYCODE_1 -> ShortcutKey.DIGIT_1
        AndroidKeyEvent.KEYCODE_2 -> ShortcutKey.DIGIT_2
        AndroidKeyEvent.KEYCODE_3 -> ShortcutKey.DIGIT_3
        AndroidKeyEvent.KEYCODE_4 -> ShortcutKey.DIGIT_4
        AndroidKeyEvent.KEYCODE_5 -> ShortcutKey.DIGIT_5
        AndroidKeyEvent.KEYCODE_6 -> ShortcutKey.DIGIT_6
        AndroidKeyEvent.KEYCODE_7 -> ShortcutKey.DIGIT_7
        AndroidKeyEvent.KEYCODE_8 -> ShortcutKey.DIGIT_8
        AndroidKeyEvent.KEYCODE_9 -> ShortcutKey.DIGIT_9
        AndroidKeyEvent.KEYCODE_F1 -> ShortcutKey.F1
        AndroidKeyEvent.KEYCODE_F2 -> ShortcutKey.F2
        AndroidKeyEvent.KEYCODE_F3 -> ShortcutKey.F3
        AndroidKeyEvent.KEYCODE_F4 -> ShortcutKey.F4
        AndroidKeyEvent.KEYCODE_F5 -> ShortcutKey.F5
        AndroidKeyEvent.KEYCODE_F6 -> ShortcutKey.F6
        AndroidKeyEvent.KEYCODE_F7 -> ShortcutKey.F7
        AndroidKeyEvent.KEYCODE_F8 -> ShortcutKey.F8
        AndroidKeyEvent.KEYCODE_F9 -> ShortcutKey.F9
        AndroidKeyEvent.KEYCODE_F10 -> ShortcutKey.F10
        AndroidKeyEvent.KEYCODE_F11 -> ShortcutKey.F11
        AndroidKeyEvent.KEYCODE_F12 -> ShortcutKey.F12
        AndroidKeyEvent.KEYCODE_F13 -> ShortcutKey.F13
        AndroidKeyEvent.KEYCODE_F14 -> ShortcutKey.F14
        AndroidKeyEvent.KEYCODE_F15 -> ShortcutKey.F15
        AndroidKeyEvent.KEYCODE_F16 -> ShortcutKey.F16
        AndroidKeyEvent.KEYCODE_F17 -> ShortcutKey.F17
        AndroidKeyEvent.KEYCODE_F18 -> ShortcutKey.F18
        AndroidKeyEvent.KEYCODE_F19 -> ShortcutKey.F19
        AndroidKeyEvent.KEYCODE_F20 -> ShortcutKey.F20
        AndroidKeyEvent.KEYCODE_F21 -> ShortcutKey.F21
        AndroidKeyEvent.KEYCODE_F22 -> ShortcutKey.F22
        AndroidKeyEvent.KEYCODE_F23 -> ShortcutKey.F23
        AndroidKeyEvent.KEYCODE_F24 -> ShortcutKey.F24
        AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> ShortcutKey.ENTER
        AndroidKeyEvent.KEYCODE_ESCAPE -> ShortcutKey.ESCAPE
        AndroidKeyEvent.KEYCODE_SPACE -> ShortcutKey.SPACE
        AndroidKeyEvent.KEYCODE_TAB -> ShortcutKey.TAB
        AndroidKeyEvent.KEYCODE_DEL -> ShortcutKey.BACKSPACE
        AndroidKeyEvent.KEYCODE_FORWARD_DEL -> ShortcutKey.DELETE
        AndroidKeyEvent.KEYCODE_INSERT -> ShortcutKey.INSERT
        AndroidKeyEvent.KEYCODE_MOVE_HOME -> ShortcutKey.HOME
        AndroidKeyEvent.KEYCODE_MOVE_END -> ShortcutKey.END
        AndroidKeyEvent.KEYCODE_PAGE_UP -> ShortcutKey.PAGE_UP
        AndroidKeyEvent.KEYCODE_PAGE_DOWN -> ShortcutKey.PAGE_DOWN
        AndroidKeyEvent.KEYCODE_DPAD_UP -> ShortcutKey.ARROW_UP
        AndroidKeyEvent.KEYCODE_DPAD_DOWN -> ShortcutKey.ARROW_DOWN
        AndroidKeyEvent.KEYCODE_DPAD_LEFT -> ShortcutKey.ARROW_LEFT
        AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> ShortcutKey.ARROW_RIGHT
        AndroidKeyEvent.KEYCODE_PLUS, AndroidKeyEvent.KEYCODE_NUMPAD_ADD -> ShortcutKey.PLUS
        AndroidKeyEvent.KEYCODE_MINUS, AndroidKeyEvent.KEYCODE_NUMPAD_SUBTRACT -> ShortcutKey.MINUS
        AndroidKeyEvent.KEYCODE_EQUALS -> ShortcutKey.EQUALS
        AndroidKeyEvent.KEYCODE_COMMA -> ShortcutKey.COMMA
        AndroidKeyEvent.KEYCODE_PERIOD -> ShortcutKey.PERIOD
        AndroidKeyEvent.KEYCODE_SLASH -> ShortcutKey.SLASH
        AndroidKeyEvent.KEYCODE_BACKSLASH -> ShortcutKey.BACKSLASH
        AndroidKeyEvent.KEYCODE_SEMICOLON -> ShortcutKey.SEMICOLON
        AndroidKeyEvent.KEYCODE_APOSTROPHE -> ShortcutKey.APOSTROPHE
        AndroidKeyEvent.KEYCODE_LEFT_BRACKET -> ShortcutKey.LEFT_BRACKET
        AndroidKeyEvent.KEYCODE_RIGHT_BRACKET -> ShortcutKey.RIGHT_BRACKET
        AndroidKeyEvent.KEYCODE_GRAVE -> ShortcutKey.GRAVE
        else -> null
    }

    fun mapModifiers(metaState: Int): Set<ShortcutModifier> {
        val normalized = AndroidKeyEvent.normalizeMetaState(metaState)
        val modifiers = LinkedHashSet<ShortcutModifier>(5)
        if (normalized and AndroidKeyEvent.META_ALT_GRAPH_ON != 0) {
            modifiers += ShortcutModifier.ALT_GRAPH
        } else {
            if (normalized and AndroidKeyEvent.META_CTRL_ON != 0) modifiers += ShortcutModifier.CTRL
            if (normalized and AndroidKeyEvent.META_ALT_ON != 0) modifiers += ShortcutModifier.ALT
        }
        if (normalized and AndroidKeyEvent.META_SHIFT_ON != 0) modifiers += ShortcutModifier.SHIFT
        if (normalized and AndroidKeyEvent.META_META_ON != 0) modifiers += ShortcutModifier.META
        return modifiers
    }

    fun map(event: AndroidKeyEvent): ShortcutStroke? {
        if (event.action != AndroidKeyEvent.ACTION_DOWN) return null
        val key = mapKeyCode(event.keyCode) ?: return null
        return ShortcutStroke(key, mapModifiers(event.metaState))
    }
}
