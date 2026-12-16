package com.zerostudio.idea.shortcuts.android

import android.view.KeyEvent
import com.zerostudio.idea.shortcuts.core.ShortcutKey
import com.zerostudio.idea.shortcuts.core.ShortcutModifier
import com.zerostudio.idea.shortcuts.core.PhysicalKeyCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AndroidShortcutKeyMapperTest {
    @Test
    fun mapsLetterAndNormalizedCtrlShiftModifiers() {
        val event = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_C, 0,
            KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)
        val stroke = AndroidShortcutKeyMapper.map(event)
        assertEquals(ShortcutKey.C, stroke?.key)
        assertEquals(setOf(ShortcutModifier.CTRL, ShortcutModifier.SHIFT), stroke?.modifiers)
    }

    @Test
    fun mapsCtrlRightAltAsAltGraphWithoutLeakingCtrlOrAlt() {
        assertEquals(setOf(ShortcutModifier.ALT_GRAPH),
            AndroidShortcutKeyMapper.mapModifiers(KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_RIGHT_ON))
    }

    @Test
    fun preservesOrdinaryCtrlAltChordWhenAltIsOnTheLeft() {
        assertEquals(setOf(ShortcutModifier.CTRL, ShortcutModifier.ALT),
            AndroidShortcutKeyMapper.mapModifiers(KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_LEFT_ON))
    }

    @Test
    fun doesNotGuessAltGraphWhenDeviceReportsOnlyCtrlAlt() {
        assertEquals(setOf(ShortcutModifier.CTRL, ShortcutModifier.ALT),
            AndroidShortcutKeyMapper.mapModifiers(KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_ON))
    }

    @Test
    fun unsupportedKeysAndKeyUpEventsAreIgnored() {
        assertNull(AndroidShortcutKeyMapper.mapKeyCode(KeyEvent.KEYCODE_UNKNOWN))
        assertNull(AndroidShortcutKeyMapper.map(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_C)))
        assertNull(AndroidShortcutKeyMapper.map(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_C, 1, KeyEvent.META_CTRL_ON)))
    }

    @Test
    fun usbHidLayoutMapsPhysicalLettersAndLeftRightModifiers() {
        assertEquals(ShortcutKey.A, UsbHidUsKeyboardLayout.resolve(PhysicalKeyCode(0x07, 0x04)))
        assertEquals(ShortcutModifier.CTRL, UsbHidUsKeyboardLayout.resolveModifier(PhysicalKeyCode(0x07, 0xE0)))
        assertEquals(ShortcutModifier.META, UsbHidUsKeyboardLayout.resolveModifier(PhysicalKeyCode(0x07, 0xE7)))
    }

    @Test
    fun numpadEnterAndMainEnterShareLogicalKey() {
        assertEquals(ShortcutKey.ENTER, AndroidShortcutKeyMapper.mapKeyCode(KeyEvent.KEYCODE_NUMPAD_ENTER))
        assertEquals(ShortcutKey.ENTER, AndroidShortcutKeyMapper.mapKeyCode(KeyEvent.KEYCODE_ENTER))
    }
}
