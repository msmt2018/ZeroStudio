package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.text.Content
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ZeroEditorLineRangeOperationsTest {

    @Test
    fun extractsSelectedLinesWithoutInventingTrailingSeparator() {
        val content = Content("one\ntwo\nthree")
        assertEquals("two\nthree", ZeroEditorLineRangeOperations.extract(content, 1..2, "\n"))
    }

    @Test
    fun rejectsInvalidRanges() {
        val content = Content("one\ntwo")
        assertNull(ZeroEditorLineRangeOperations.extract(content, 2..2, "\n"))
        assertFalse(ZeroEditorLineRangeOperations.duplicate(content, 1..3, "\n"))
        assertNull(ZeroEditorLineRangeOperations.delete(content, -1..0))
        assertEquals("one\ntwo", content.toString())
    }

    @Test
    fun duplicatesSingleLineAtEndOfDocument() {
        val content = Content("one\ntwo")
        assertTrue(ZeroEditorLineRangeOperations.duplicate(content, 1..1, "\n"))
        assertEquals("one\ntwo\ntwo", content.toString())
    }

    @Test
    fun duplicatesMultipleLinesBeforeFollowingLine() {
        val content = Content("one\ntwo\nthree\nfour")
        assertTrue(ZeroEditorLineRangeOperations.duplicate(content, 1..2, "\n"))
        assertEquals("one\ntwo\nthree\ntwo\nthree\nfour", content.toString())
    }

    @Test
    fun deletesMiddleLinesAndKeepsFollowingLine() {
        val content = Content("one\ntwo\nthree\nfour")
        assertEquals(1, ZeroEditorLineRangeOperations.delete(content, 1..2))
        assertEquals("one\nfour", content.toString())
    }

    @Test
    fun deletesTailAndRemovesPrecedingSeparator() {
        val content = Content("one\ntwo\nthree")
        assertEquals(0, ZeroEditorLineRangeOperations.delete(content, 1..2))
        assertEquals("one", content.toString())
    }

    @Test
    fun deletingWholeDocumentLeavesOneEmptyLine() {
        val content = Content("one\ntwo")
        assertEquals(0, ZeroEditorLineRangeOperations.delete(content, 0..1))
        assertEquals("", content.toString())
        assertEquals(1, content.lineCount)
    }

    @Test
    fun preservesCrLfBetweenDuplicatedLines() {
        val content = Content("one\r\ntwo\r\nthree")
        assertTrue(ZeroEditorLineRangeOperations.duplicate(content, 0..1, "\r\n"))
        assertEquals("one\r\ntwo\r\none\r\ntwo\r\nthree", content.toString())
    }
}
