package com.zerostudio.idea.editorcore.app

import com.zerostudio.idea.editor.api.ZeroEditorLineEnding
import com.zerostudio.idea.editor.api.ZeroEditorSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class EditorDocumentSaveNormalizerTest {
    @Test
    fun normalizesLineEndingsTrimsTrailingWhitespaceAndAddsFinalNewline() {
        val settings = ZeroEditorSettings(
            lineEnding = ZeroEditorLineEnding.LF,
            trimTrailingWhitespace = true,
            insertFinalNewline = true,
        )

        assertEquals(
            "first\nsecond\n",
            EditorDocumentSaveNormalizer.normalize("first  \r\nsecond\t", settings),
        )
    }

    @Test
    fun preservesIntentionalBlankLinesWhenNormalizingCrLf() {
        val settings = ZeroEditorSettings(
            lineEnding = ZeroEditorLineEnding.CRLF,
            trimTrailingWhitespace = true,
            insertFinalNewline = false,
        )

        assertEquals(
            "one\r\n\r\n two",
            EditorDocumentSaveNormalizer.normalize("one \n\n two", settings),
        )
    }

    @Test
    fun leavesTrailingWhitespaceWhenTrimIsDisabled() {
        val settings = ZeroEditorSettings(
            lineEnding = ZeroEditorLineEnding.LF,
            trimTrailingWhitespace = false,
            insertFinalNewline = false,
        )

        assertEquals(
            "one  \ntwo\t",
            EditorDocumentSaveNormalizer.normalize("one  \r\ntwo\t", settings),
        )
    }

    @Test
    fun canAddFinalNewlineToAnEmptyDocument() {
        val settings = ZeroEditorSettings(insertFinalNewline = true)
        assertEquals("\n", EditorDocumentSaveNormalizer.normalize("", settings))
    }
}
