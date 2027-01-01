package com.zerostudio.idea.editor.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZeroEditorHexColorParserTest {

    @Test
    fun parsesThreeDigitRgb() {
        assertEquals(0xFFFF0000.toInt(), ZeroEditorHexColorParser.parse("#f00"))
    }

    @Test
    fun parsesFourDigitRgba() {
        assertEquals(0xBB11AA22.toInt(), ZeroEditorHexColorParser.parse("#1a2b"))
    }

    @Test
    fun parsesSixDigitRgb() {
        assertEquals(0xFF123456.toInt(), ZeroEditorHexColorParser.parse("#123456"))
    }

    @Test
    fun parsesEightDigitCssRgbaIntoArgb() {
        assertEquals(0x80112233.toInt(), ZeroEditorHexColorParser.parse("#11223380"))
    }

    @Test
    fun rejectsInvalidLengthsAndDigits() {
        assertNull(ZeroEditorHexColorParser.parse("#12"))
        assertNull(ZeroEditorHexColorParser.parse("#12345"))
        assertNull(ZeroEditorHexColorParser.parse("#12GG56"))
        assertNull(ZeroEditorHexColorParser.parse("112233"))
    }
}
