package com.zerostudio.idea.editor.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZeroEditorHtmlTagParserTest {

    @Test
    fun parsesOpeningTagWithAttributes() {
        assertEquals("section", ZeroEditorHtmlTagParser.openingTagName("<section class=\"hero\""))
    }

    @Test
    fun ignoresClosingTagsAndDeclarations() {
        assertNull(ZeroEditorHtmlTagParser.openingTagName("</section"))
        assertNull(ZeroEditorHtmlTagParser.openingTagName("<!-- comment"))
        assertNull(ZeroEditorHtmlTagParser.openingTagName("<!DOCTYPE html"))
    }

    @Test
    fun ignoresVoidAndSelfClosingTags() {
        assertNull(ZeroEditorHtmlTagParser.openingTagName("<br"))
        assertNull(ZeroEditorHtmlTagParser.openingTagName("<img src=\"a\"/"))
    }

    @Test
    fun ignoresAnUnfinishedQuotedAttributeValue() {
        assertNull(ZeroEditorHtmlTagParser.openingTagName("""<div title="unfinished"""))
    }

    @Test
    fun ignoresAngleBracketsInsideQuotedAttributeValues() {
        assertNull(ZeroEditorHtmlTagParser.openingTagName("""<div title="value <section"""))
    }

    @Test
    fun ignoresMalformedAndOversizedPrefixes() {
        assertNull(ZeroEditorHtmlTagParser.openingTagName("<bad =tag"))
        assertNull(ZeroEditorHtmlTagParser.openingTagName("<div class= =value"))
        assertNull(ZeroEditorHtmlTagParser.openingTagName("<div".padEnd(8_193, 'x')))
    }
}
