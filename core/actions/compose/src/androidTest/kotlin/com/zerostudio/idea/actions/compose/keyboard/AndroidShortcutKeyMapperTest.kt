package com.zerostudio.idea.actions.compose.keyboard

import android.view.KeyEvent
import com.zerostudio.idea.actions.core.shortcut.ShortcutKey
import com.zerostudio.idea.actions.core.shortcut.ShortcutModifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AndroidShortcutKeyMapperTest {
    @Test
    fun mapsLetterAndNormalizedCtrlShiftModifiers() {
        val event = KeyEvent(
            0L,
            0L,
            KeyEvent.ACTION_DOWN,
            KeyEvent.KEYCODE_C,
            0,
            KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON,
        )

        val stroke = AndroidShortcutKeyMapper.map(event)

        assertEquals(ShortcutKey.C, stroke?.key)
        assertEquals(
            setOf(ShortcutModifier.CTRL, ShortcutModifier.SHIFT),
            stroke?.modifiers,
        )
    }

    @Test
    fun mapsCtrlRightAltAsAltGraphWithoutLeakingCtrlOrAlt() {
        val modifiers = AndroidShortcutKeyMapper.mapModifiers(
            KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_RIGHT_ON,
        )

        assertEquals(setOf(ShortcutModifier.ALT_GRAPH), modifiers)
    }

    @Test
    fun preservesOrdinaryCtrlAltChordWhenAltIsOnTheLeft() {
        val modifiers = AndroidShortcutKeyMapper.mapModifiers(
            KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_LEFT_ON,
        )

        assertEquals(setOf(ShortcutModifier.CTRL, ShortcutModifier.ALT), modifiers)
    }

    @Test
    fun doesNotGuessAltGraphWhenDeviceReportsOnlyCtrlAlt() {
        val modifiers = AndroidShortcutKeyMapper.mapModifiers(
            KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_ON,
        )

        assertEquals(setOf(ShortcutModifier.CTRL, ShortcutModifier.ALT), modifiers)
    }

    @Test
    fun unsupportedKeysAndKeyUpEventsAreIgnored() {
        assertNull(AndroidShortcutKeyMapper.mapKeyCode(KeyEvent.KEYCODE_UNKNOWN))
        assertNull(
            AndroidShortcutKeyMapper.map(
                KeyEvent(
                    0L,
                    0L,
                    KeyEvent.ACTION_UP,
                    KeyEvent.KEYCODE_C,
                    0,
                    KeyEvent.META_CTRL_ON,
                ),
            ),
        )
        assertNull(
            AndroidShortcutKeyMapper.map(
                KeyEvent(
                    0L,
                    0L,
                    KeyEvent.ACTION_DOWN,
                    KeyEvent.KEYCODE_C,
                    1,
                    KeyEvent.META_CTRL_ON,
                ),
            ),
        )
    }

    @Test
    fun numpadEnterAndMainEnterShareLogicalKey() {
        assertEquals(
            ShortcutKey.ENTER,
            AndroidShortcutKeyMapper.mapKeyCode(KeyEvent.KEYCODE_NUMPAD_ENTER),
        )
        assertEquals(
            ShortcutKey.ENTER,
            AndroidShortcutKeyMapper.mapKeyCode(KeyEvent.KEYCODE_ENTER),
        )
    }
}
