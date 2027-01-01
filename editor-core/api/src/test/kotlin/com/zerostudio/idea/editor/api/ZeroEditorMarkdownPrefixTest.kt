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
    fun preservesNestedUnorderedListIndentation() {
        val parsed = ZeroEditorMarkdownPrefix.parse("    * nested")
        assertEquals("    * ", parsed?.nextPrefix)
        assertEquals("nested", parsed?.body)
    }

    @Test
    fun incrementsNestedOrderedList() {
        val parsed = ZeroEditorMarkdownPrefix.parse("  >   12. nested")
        assertEquals("  >   13. ", parsed?.nextPrefix)
    }

    @Test
    fun continuesNestedBlockquotes() {
        val parsed = ZeroEditorMarkdownPrefix.parse("  > > quoted")
        assertEquals("  > > ", parsed?.nextPrefix)
        assertEquals("quoted", parsed?.body)
        assertEquals(0, parsed?.emptyLineRemovalStart)
    }

    @Test
    fun continuesListInsideBlockquote() {
        val parsed = ZeroEditorMarkdownPrefix.parse("> - item")
        assertEquals("> - ", parsed?.nextPrefix)
        assertEquals("item", parsed?.body)
    }

    @Test
    fun continuesTaskListInsideBlockquote() {
        val parsed = ZeroEditorMarkdownPrefix.parse("> 1. [x] done")
        assertEquals("> 2. [ ] ", parsed?.nextPrefix)
        assertEquals("done", parsed?.body)
    }

    @Test
    fun normalizesAdjacentBlockquoteMarkers() {
        val parsed = ZeroEditorMarkdownPrefix.parse(">>> nested")
        assertEquals("> > > ", parsed?.nextPrefix)
    }

    @Test
    fun emptyBlockquoteRemovesTheWholePrefix() {
        val parsed = ZeroEditorMarkdownPrefix.parse("  > ")
        assertEquals("", parsed?.body)
        assertEquals(0, parsed?.emptyLineRemovalStart)
    }

    @Test
    fun ignoresNonListAndNonBlockquoteLines() {
        assertEquals(null, ZeroEditorMarkdownPrefix.parse("plain text"))
        assertEquals(null, ZeroEditorMarkdownPrefix.parse("value > text"))
    }

    @Test
    fun rejectsOrderedListOverflow() {
        assertEquals(null, ZeroEditorMarkdownPrefix.parse("${Int.MAX_VALUE}. item"))
    }

    @Test
    fun recognizesOnlySingleLineBreakEvents() {
        assertEquals(true, ZeroEditorMarkdownPrefix.isSingleLineBreak("\n"))
        assertEquals(true, ZeroEditorMarkdownPrefix.isSingleLineBreak("\r\n"))
        assertFalse(ZeroEditorMarkdownPrefix.isSingleLineBreak("paste\ntext"))
    }
}
