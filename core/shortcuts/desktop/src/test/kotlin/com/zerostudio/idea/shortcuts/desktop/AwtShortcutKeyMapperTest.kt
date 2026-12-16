package com.zerostudio.idea.shortcuts.desktop

import com.zerostudio.idea.shortcuts.core.ShortcutKey
import com.zerostudio.idea.shortcuts.core.ShortcutKeyLocation
import com.zerostudio.idea.shortcuts.core.ShortcutModifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.awt.event.InputEvent
import java.awt.event.KeyEvent

class AwtShortcutKeyMapperTest {
    @Test
    fun mapsCtrlShiftKeyAndPreservesNumpadLocation() {
        val event = KeyEvent(
            object : java.awt.Component() {}, KeyEvent.KEY_PRESSED, 1L,
            InputEvent.CTRL_DOWN_MASK or InputEvent.SHIFT_DOWN_MASK,
            KeyEvent.VK_S, 'S', KeyEvent.KEY_LOCATION_STANDARD,
        )
        val stroke = AwtShortcutKeyMapper.map(event)
        assertEquals(ShortcutKey.S, stroke?.key)
        assertEquals(setOf(ShortcutModifier.CTRL, ShortcutModifier.SHIFT), stroke?.modifiers)
        val numpad = KeyEvent(
            object : java.awt.Component() {}, KeyEvent.KEY_PRESSED, 1L, 0,
            KeyEvent.VK_NUMPAD1, '1', KeyEvent.KEY_LOCATION_NUMPAD,
        )
        assertEquals(ShortcutKey.DIGIT_1, AwtShortcutKeyMapper.map(numpad)?.key)
        assertEquals(ShortcutKeyLocation.NUMPAD, AwtShortcutKeyMapper.map(numpad)?.location)
    }

    @Test
    fun ignoresKeyReleaseAndUnsupportedKeyCodes() {
        val release = KeyEvent(object : java.awt.Component() {}, KeyEvent.KEY_RELEASED, 1L, 0, KeyEvent.VK_A, 'a')
        assertNull(AwtShortcutKeyMapper.map(release))
        assertNull(AwtShortcutKeyMapper.mapKeyCode(KeyEvent.VK_UNDEFINED))
    }

    @Test
    fun mapsFunctionKeysThroughF24() {
        assertEquals(ShortcutKey.F24, AwtShortcutKeyMapper.mapKeyCode(KeyEvent.VK_F24))
    }
}
