package com.zerostudio.idea.editor.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ZeroEditorMarkdownPrefixTest {

    @Test
    fun continuesUnorderedList() {
        val parsed = ZeroEditorMarkdownPrefix.parse("  - item")
        assertEquals("  - ", parsed?.nextPrefix)
        assertEquals("item", parsed?.body)
    }

    @Test
    fun incrementsOrderedList() {
        val parsed = ZeroEditorMarkdownPrefix.parse("  9) item")
        assertEquals("  10) ", parsed?.nextPrefix)
    }

    @Test
    fun continuesTaskListAsUnchecked() {
        val parsed = ZeroEditorMarkdownPrefix.parse("- [x] done")
        assertEquals("- [ ] ", parsed?.nextPrefix)
        assertEquals("done", parsed?.body)
    }

    @Test
    fun ignoresNonListLines() {
        assertEquals(null, ZeroEditorMarkdownPrefix.parse("plain text"))
    }

    @Test
    fun recognizesOnlySingleLineBreakEvents() {
        assertEquals(true, ZeroEditorMarkdownPrefix.isSingleLineBreak("\n"))
        assertEquals(true, ZeroEditorMarkdownPrefix.isSingleLineBreak("\r\n"))
        assertFalse(ZeroEditorMarkdownPrefix.isSingleLineBreak("paste\ntext"))
    }
}
