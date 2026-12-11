package com.zerostudio.idea.editor.api.language

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SymbolResolutionApiTest {
  @Test
  fun resultDefensivelyCopiesNestedSymbolLists() {
    val range = TextRange(TextOffset(0), TextOffset(8))
    val nestedChildren = mutableListOf(DocumentSymbol("method", SymbolKind.METHOD, range, range))
    val sourceSymbols = mutableListOf(
      DocumentSymbol("Container", SymbolKind.CLASS, range, range, nestedChildren),
    )
    val result = result(symbols = sourceSymbols)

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
  fun providerIdMustBeNonBlank() {
    assertThrows(IllegalArgumentException::class.java) { result(providerId = " ") }
  }

  @Test
  fun resultMustMatchSnapshotDocumentIdentityAndVersion() {
    val request = request()
    assertThrows(StaleSymbolResolutionException::class.java) {
      result(documentId = DocumentId("other")).validateAgainst(request)
    }
    assertThrows(StaleSymbolResolutionException::class.java) {
      result(documentVersion = DocumentVersion(8)).validateAgainst(request)
    }
  }

  @Test
  fun resultRejectsRootAndNestedRangesOutsideSnapshot() {
    val request = request(byteLength = 10)
    assertThrows(SymbolResolutionContractException::class.java) {
      result(symbols = listOf(symbol("outside", 0, 11))).validateAgainst(request)
    }
    val parent = symbol("parent", 0, 10, children = listOf(symbol("child", 5, 11)))
    assertThrows(SymbolResolutionContractException::class.java) {
      result(symbols = listOf(parent)).validateAgainst(request)
    }
  }

  @Test
  fun childSymbolMustRemainInsideParentRange() {
    val parent = symbol("parent", 0, 8, children = listOf(symbol("child", 4, 9)))
    assertThrows(SymbolResolutionContractException::class.java) {
      result(symbols = listOf(parent)).validateAgainst(request(byteLength = 12))
    }
  }

  @Test
  fun requestLimitsApplyToEntireSymbolTree() {
    val root = symbol("root", 0, 10, children = listOf(symbol("child", 1, 2)))
    assertThrows(SymbolResolutionContractException::class.java) {
      result(symbols = listOf(root)).validateAgainst(request(maxSymbols = 1))
    }
  }

  @Test
  fun requestCanExplicitlyExcludeChildren() {
    val root = symbol("root", 0, 10, children = listOf(symbol("child", 1, 2)))
    assertThrows(SymbolResolutionContractException::class.java) {
      result(symbols = listOf(root)).validateAgainst(request(includeChildren = false))
    }
  }

  @Test
  fun deepSymbolTreeValidationDoesNotUseRecursiveTraversal() {
    val range = TextRange(TextOffset(0), TextOffset(10))
    var current = DocumentSymbol("leaf", SymbolKind.VARIABLE, range, range)
    repeat(20_000) { index ->
      current = DocumentSymbol(
        "node-$index", SymbolKind.NAMESPACE, range, range, listOf(current),
      )
    }

    val validated = result(symbols = listOf(current))
    validated.validateAgainst(request(maxSymbols = 20_001))
    var depth = 0
    var node = validated.symbols.single()
    while (node.children.isNotEmpty()) {
      depth++
      node = node.children.single()
    }
    assertEquals(20_000, depth)
  }

  @Test
  fun resolveValidatedReturnsNullOnlyForNoResultAndRejectsStaleResult() {
    val request = request()
    val noResult = object : DocumentSymbolResolver {
      override suspend fun resolve(request: SymbolResolutionRequest): SymbolResolutionResult? = null
      override fun close() = Unit
    }
    val stale = object : DocumentSymbolResolver {
      override suspend fun resolve(request: SymbolResolutionRequest): SymbolResolutionResult =
        result(documentVersion = DocumentVersion(99))
      override fun close() = Unit
    }

    kotlinx.coroutines.runBlocking {
      assertEquals(null, noResult.resolveValidated(request))
      assertThrows(StaleSymbolResolutionException::class.java) {
        kotlinx.coroutines.runBlocking { stale.resolveValidated(request) }
      }
    }
  }

  @Test
  fun validResultPassesSnapshotContract() {
    val range = TextRange(TextOffset(0), TextOffset(10))
    val root = symbol("root", 0, 10, children = listOf(symbol("child", 2, 4)))
    val valid = result(symbols = listOf(root))

    valid.validateAgainst(request())
    assertEquals(range, valid.symbols.single().range)
  }

  private fun request(
    byteLength: Long = 10,
    maxSymbols: Int = 100,
    includeChildren: Boolean = true,
  ): SymbolResolutionRequest = SymbolResolutionRequest(
    snapshot = TestSnapshot(DocumentId("document"), DocumentVersion(3), byteLength),
    language = LanguageDescriptor(LanguageId("test"), "Test"),
    maxSymbols = maxSymbols,
    includeChildren = includeChildren,
  )

  private fun result(
    documentId: DocumentId = DocumentId("document"),
    documentVersion: DocumentVersion = DocumentVersion(3),
    providerId: String = "test-provider",
    symbols: List<DocumentSymbol> = emptyList(),
  ): SymbolResolutionResult = SymbolResolutionResult(
    documentId, documentVersion, providerId, symbols, SymbolResolutionCompleteness.COMPLETE,
  )

  private fun symbol(
    name: String,
    start: Long,
    end: Long,
    children: List<DocumentSymbol> = emptyList(),
  ): DocumentSymbol {
    val range = TextRange(TextOffset(start), TextOffset(end))
    return DocumentSymbol(name, SymbolKind.NAMESPACE, range, range, children)
  }

  private class TestSnapshot(
    override val documentId: DocumentId,
    override val version: DocumentVersion,
    override val byteLength: Long,
  ) : DocumentSnapshot {
    override val lineCount: Long = 1
    override val metadata: DocumentMetadata = DocumentMetadata()

    override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk =
      throw UnsupportedOperationException("Symbol contract tests do not read document text")

    override suspend fun offsetAt(coordinate: TextCoordinate): TextOffset =
      throw UnsupportedOperationException("Symbol contract tests do not map coordinates")

    override suspend fun coordinateAt(
      offset: TextOffset,
      encoding: TextCoordinateEncoding,
    ): TextCoordinate =
      throw UnsupportedOperationException("Symbol contract tests do not map coordinates")

    override fun close() = Unit
  }
}
