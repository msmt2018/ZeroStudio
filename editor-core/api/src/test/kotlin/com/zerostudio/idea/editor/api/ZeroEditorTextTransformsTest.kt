package com.zerostudio.idea.editor.api

import org.junit.Assert.assertEquals
import org.junit.Test

class ZeroEditorTextTransformsTest {

    @Test
    fun convertsSelectedTextToUppercase() {
        assertEquals(
            "ZERO EDITOR",
            ZeroEditorTextTransforms.apply("Zero Editor", ZeroEditorTextTransform.UPPERCASE),
        )
    }

    @Test
    fun convertsSelectedTextToLowercase() {
        assertEquals(
            "zero editor",
            ZeroEditorTextTransforms.apply("ZERO EDITOR", ZeroEditorTextTransform.LOWERCASE),
        )
    }

    @Test
    fun togglesCharacterCaseWithoutChangingSymbols() {
        assertEquals(
            "zERO-42!",
            ZeroEditorTextTransforms.apply("Zero-42!", ZeroEditorTextTransform.TOGGLE_CASE),
        )
    }

    @Test
    fun reversesSelectedText() {
        assertEquals(
            "!rotidE oreZ",
            ZeroEditorTextTransforms.apply("Zero Editor!", ZeroEditorTextTransform.REVERSE),
        )
    }
}
