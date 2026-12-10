package com.zerostudio.idea.editor.analysis.symbol

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.language.DocumentSymbol
import com.zerostudio.idea.editor.api.language.DocumentSymbolProvider
import com.zerostudio.idea.editor.api.language.LanguageDescriptor
import com.zerostudio.idea.editor.api.language.LanguageId
import com.zerostudio.idea.editor.api.language.SymbolKind
import com.zerostudio.idea.editor.api.language.SymbolResolutionCompleteness
import com.zerostudio.idea.editor.api.language.SymbolResolutionRequest
import com.zerostudio.idea.editor.api.language.SymbolResolutionResult
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentSymbolResolverImplTest {
  private val language = LanguageDescriptor(
    id = LanguageId("kotlin"),
    displayName = "Kotlin",
    fileExtensions = setOf("kt", "kts"),
  )

  @Test
  fun selectsHighestPriorityProviderDeterministically() = runBlocking {
    val calls = mutableListOf<String>()
    val low = provider("low", 1, calls)
    val high = provider("high", 10, calls)
    val resolver = DocumentSymbolResolverImpl(listOf(low, high))

    val result = resolver.resolve(SymbolResolutionRequest(Snapshot(), language))

    assertEquals("high", result?.providerId)
    assertEquals(listOf("high"), calls)
    resolver.close()
  }

  @Test
  fun returnsNullWhenNoProviderSupportsLanguage() = runBlocking {
    val resolver = DocumentSymbolResolverImpl(listOf(
      object : DocumentSymbolProvider {
        override val id = "java-only"
        override val supportedLanguages = setOf(LanguageId("java"))
        override suspend fun resolve(request: SymbolResolutionRequest): SymbolResolutionResult =
          error("Provider must not be called")
        override fun close() = Unit
      },
    ))

    assertNull(resolver.resolve(SymbolResolutionRequest(Snapshot(), language)))
    resolver.close()
  }

  @Test
  fun closeWaitsForInFlightProviderRequestBeforeReleasingResources() = runBlocking {
    val entered = CompletableDeferred<Unit>()
    val resume = CompletableDeferred<Unit>()
    var closeCount = 0
    val blocking = object : DocumentSymbolProvider {
      override val id = "blocking"
      override val supportedLanguages = setOf(language.id)
      override suspend fun resolve(request: SymbolResolutionRequest): SymbolResolutionResult {
        entered.complete(Unit)
        resume.await()
        return result(request, id)
      }
      override fun close() {
        closeCount++
      }
    }
    val resolver = DocumentSymbolResolverImpl(listOf(blocking))
    val request = async { resolver.resolve(SymbolResolutionRequest(Snapshot(), language)) }

    entered.await()
    resolver.close()
    assertEquals(0, closeCount)

    resume.complete(Unit)
    assertEquals("blocking", request.await()?.providerId)
    assertEquals(1, closeCount)
  }

  @Test
  fun rejectsProviderResultsForStaleDocumentVersions() = runBlocking {
    val stale = object : DocumentSymbolProvider {
      override val id = "stale"
      override val supportedLanguages = setOf(language.id)
      override suspend fun resolve(request: SymbolResolutionRequest) = result(
        request,
        providerId = id,
        version = DocumentVersion(99),
      )
      override fun close() = Unit
    }
    val resolver = DocumentSymbolResolverImpl(listOf(stale))

    val failure = runCatching {
      resolver.resolve(SymbolResolutionRequest(Snapshot(), language))
    }.exceptionOrNull()

    assertTrue(failure is IllegalStateException)
    resolver.close()
  }

  private fun provider(
    providerId: String,
    providerPriority: Int,
    calls: MutableList<String>,
  ) = object : DocumentSymbolProvider {
    override val id = providerId
    override val priority = providerPriority
    override val supportedLanguages = setOf(language.id)
    override suspend fun resolve(request: SymbolResolutionRequest): SymbolResolutionResult {
      calls += id
      return result(request, id)
    }
    override fun close() = Unit
  }

  private fun result(
    request: SymbolResolutionRequest,
    providerId: String,
    version: DocumentVersion = request.snapshot.version,
  ) = SymbolResolutionResult(
    documentId = request.snapshot.documentId,
    documentVersion = version,
    providerId = providerId,
    symbols = listOf(
      DocumentSymbol(
        name = "Root",
        kind = SymbolKind.CLASS,
        range = TextRange(TextOffset(0), TextOffset(4)),
        selectionRange = TextRange(TextOffset(0), TextOffset(4)),
      ),
    ),
    completeness = SymbolResolutionCompleteness.COMPLETE,
  )

  private class Snapshot : DocumentSnapshot {
    override val documentId = DocumentId("resolver-test")
    override val version = DocumentVersion(7)
    override val byteLength = 8L
    override val lineCount = 1L
    override val metadata = DocumentMetadata()

    override suspend fun readBounded(range: TextRange, maxBytes: Int) =
      TextChunk(range, "", isComplete = true)

    override suspend fun offsetAt(coordinate: TextCoordinate) = TextOffset(0)

    override suspend fun coordinateAt(
      offset: TextOffset,
      encoding: TextCoordinateEncoding,
    ) = TextCoordinate(0, 0, encoding)

    override fun close() = Unit
  }
}
