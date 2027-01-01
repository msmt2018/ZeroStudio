package com.zerostudio.idea.editor.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZeroEditorCursorTest {

    @Test
    fun ownedContentCreatesZeroEditorCursor() {
        val content = ZeroEditorContent("alpha")

        val cursor = content.cursor

        assertTrue(cursor is ZeroEditorCursor)
        cursor.set(0, 3)
        assertEquals(3, cursor.left().index)
        assertEquals(3, cursor.right().index)
    }

    @Test
    fun multiCursorSettingsAreDisabledByDefaultAndBounded() {
        val defaults = ZeroEditorMultiCursorSettings()

        assertTrue(!defaults.enabled)
        assertEquals(32, defaults.maximumCursorCount)
        assertEquals(256, ZeroEditorMultiCursorSettings.MAXIMUM_CURSOR_COUNT)
    }

    @Test(expected = IllegalArgumentException::class)
    fun multiCursorCountCannotBeBelowTwo() {
        ZeroEditorMultiCursorSettings(maximumCursorCount = 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun multiCursorCountCannotExceedTheBound() {
        ZeroEditorMultiCursorSettings(maximumCursorCount = 257)
    }
}
