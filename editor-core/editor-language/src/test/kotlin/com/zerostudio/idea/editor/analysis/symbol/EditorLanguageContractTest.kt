package com.zerostudio.idea.editor.analysis.symbol

import com.zerostudio.idea.editor.api.language.DocumentSymbol
import com.zerostudio.idea.editor.api.language.LanguageDescriptor
import com.zerostudio.idea.editor.api.language.LanguageId
import com.zerostudio.idea.editor.api.language.SymbolKind
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract tests for the editor-language API currently present in this module.
 *
 * The previous test referenced a PsiProject/PsiElement runtime that is not implemented in this
 * source set. These tests exercise the actual host-neutral language and symbol contracts instead.
 */
class EditorLanguageContractTest {
    @Test
    fun languageDescriptorDefensivelyCopiesMetadataSets() {
        val extensions = mutableSetOf("kt")
        val aliases = mutableSetOf("kotlin")
        val descriptor = LanguageDescriptor(
            id = LanguageId("kotlin"),
            displayName = "Kotlin",
            fileExtensions = extensions,
            aliases = aliases,
        )

        extensions += "kts"
        aliases += "kt"

        assertEquals(setOf("kt"), descriptor.fileExtensions)
        assertEquals(setOf("kotlin"), descriptor.aliases)
        assertThrows(UnsupportedOperationException::class.java) {
            (descriptor.fileExtensions as MutableSet<String>).add("java")
        }
    }

    @Test
    fun documentSymbolDefensivelyCopiesChildren() {
        val child = DocumentSymbol(
            name = "main",
            kind = SymbolKind.FUNCTION,
            range = range(1, 5),
            selectionRange = range(1, 5),
        )
        val children = mutableListOf(child)
        val parent = DocumentSymbol(
            name = "Sample",
            kind = SymbolKind.CLASS,
            range = range(0, 8),
            selectionRange = range(0, 8),
            children = children,
        )

        children.clear()

        assertEquals(1, parent.children.size)
        assertEquals("main", parent.children.single().name)
        assertNotSame(child, parent.children.single())
        assertThrows(UnsupportedOperationException::class.java) {
            (parent.children as MutableList<DocumentSymbol>).clear()
        }
    }

    @Test
    fun documentSymbolRejectsSelectionRangeOutsideSymbolRange() {
        assertThrows(IllegalArgumentException::class.java) {
            DocumentSymbol(
                name = "invalid",
                kind = SymbolKind.FUNCTION,
                range = range(2, 4),
                selectionRange = range(1, 3),
            )
        }
    }

    private fun range(start: Long, end: Long) = TextRange(
        start = TextOffset(start),
        end = TextOffset(end),
    )
}
