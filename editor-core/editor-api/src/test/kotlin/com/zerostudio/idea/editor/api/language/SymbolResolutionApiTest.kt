package com.zerostudio.idea.editor.api.language

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertThrows
import org.junit.Test

class SymbolResolutionApiTest {
  @Test
  fun resultDefensivelyCopiesNestedSymbolLists() {
    val range = TextRange(TextOffset(0), TextOffset(8))
    val nestedChildren = mutableListOf(
      DocumentSymbol(
        name = "method",
        kind = SymbolKind.METHOD,
        range = range,
        selectionRange = range,
      ),
    )
    val sourceSymbols = mutableListOf(
      DocumentSymbol(
        name = "Container",
        kind = SymbolKind.CLASS,
        range = range,
        selectionRange = range,
        children = nestedChildren,
      ),
    )

    val result = SymbolResolutionResult(
      documentId = DocumentId("document"),
      documentVersion = DocumentVersion(3),
      providerId = "tree-sitter-java",
      symbols = sourceSymbols,
      completeness = SymbolResolutionCompleteness.COMPLETE,
    )

    sourceSymbols.clear()
    nestedChildren.clear()

    assertEquals(1, result.symbols.size)
    assertEquals("Container", result.symbols.single().name)
    assertEquals("method", result.symbols.single().children.single().name)
    assertThrows(UnsupportedOperationException::class.java) {
      (result.symbols as MutableList).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      (result.symbols.single().children as MutableList).clear()
    }
  }

  @Test
  fun resultRejectsCyclicSymbolTreesWithoutRecursiveTraversal() {
    val range = TextRange(TextOffset(0), TextOffset(1))
    val children = mutableListOf<DocumentSymbol>()
    val root = DocumentSymbol(
      name = "cycle",
      kind = SymbolKind.CLASS,
      range = range,
      selectionRange = range,
      children = children,
    )
    children += root

    assertThrows(IllegalArgumentException::class.java) {
      SymbolResolutionResult(
        documentId = DocumentId("document"),
        documentVersion = DocumentVersion(1),
        providerId = "provider",
        symbols = listOf(root),
        completeness = SymbolResolutionCompleteness.COMPLETE,
      )
    }
  }

  @Test
  fun providerIdMustBeNonBlank() {
    assertThrows(IllegalArgumentException::class.java) {
      SymbolResolutionResult(
        documentId = DocumentId("document"),
        documentVersion = DocumentVersion(1),
        providerId = " ",
        symbols = emptyList(),
        completeness = SymbolResolutionCompleteness.PARTIAL,
      )
    }
  }
}
