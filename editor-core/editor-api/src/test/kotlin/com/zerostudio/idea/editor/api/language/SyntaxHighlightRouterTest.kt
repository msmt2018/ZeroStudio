package com.zerostudio.idea.editor.api.language

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SyntaxHighlightRouterTest {
  private val descriptor = LanguageDescriptor(LanguageId("kotlin"), "Kotlin")
  private val request = SyntaxHighlightRequest(
    documentId = DocumentId("doc"),
    documentVersion = DocumentVersion(7),
    range = TextRange(TextOffset(0), TextOffset(64)),
  )

  @Test
  fun distinguishesUnavailableProviderFromEmptySuccessfulResult() = runBlocking {
    val session = session(capable = false, provider = null)

    assertEquals(
      SyntaxHighlightDispatchResult.Unavailable,
      SyntaxHighlightRouter().highlight(session, request),
    )
  }

  @Test
  fun rejectsCapabilityWithoutProvider() = runBlocking {
    val session = session(capable = true, provider = null)

    assertThrows(SyntaxHighlightProviderContractException::class.java) {
      runBlocking { SyntaxHighlightRouter().highlight(session, request) }
    }
  }

  @Test
  fun rejectsStaleProviderResultBeforePublication() = runBlocking {
    val provider = provider("windbell-tsh") { requested ->
      result(
        requested.copy(documentVersion = DocumentVersion(6)),
        providerId = "windbell-tsh",
      )
    }

    assertThrows(StaleSyntaxHighlightResultException::class.java) {
      runBlocking {
        SyntaxHighlightRouter().highlight(session(capable = true, provider = provider), request)
      }
    }
  }

  @Test
  fun rejectsProviderIdentityMismatch() = runBlocking {
    val provider = provider("windbell-tsh") { requested ->
      result(requested, providerId = "other-provider")
    }

    assertThrows(SyntaxHighlightProviderContractException::class.java) {
      runBlocking {
        SyntaxHighlightRouter().highlight(session(capable = true, provider = provider), request)
      }
    }
  }

  @Test
  fun rejectsTokenCountOverRequestBudget() = runBlocking {
    val boundedRequest = request.copy(maximumTokens = 1)
    val provider = provider("windbell-tsh") { requested ->
      SyntaxHighlightResult(
        documentId = requested.documentId,
        documentVersion = requested.documentVersion,
        requestedRange = requested.range,
        tokens = listOf(
          SyntaxToken(TextRange(TextOffset(1), TextOffset(2)), "identifier"),
          SyntaxToken(TextRange(TextOffset(3), TextOffset(4)), "identifier"),
        ),
        completeness = SyntaxHighlightCompleteness.TRUNCATED,
        providerId = "windbell-tsh",
      )
    }

    assertThrows(SyntaxHighlightProviderContractException::class.java) {
      runBlocking {
        SyntaxHighlightRouter().highlight(
          session(capable = true, provider = provider),
          boundedRequest,
        )
      }
    }
  }

  @Test
  fun rejectsEstimatedResultSizeOverRequestBudget() = runBlocking {
    val boundedRequest = request.copy(maximumEstimatedResultBytes = 1L)
    val provider = provider("windbell-tsh") { requested ->
      SyntaxHighlightResult(
        documentId = requested.documentId,
        documentVersion = requested.documentVersion,
        requestedRange = requested.range,
        tokens = listOf(
          SyntaxToken(TextRange(TextOffset(1), TextOffset(2)), "identifier"),
        ),
        completeness = SyntaxHighlightCompleteness.TRUNCATED,
        providerId = "windbell-tsh",
      )
    }

    assertThrows(SyntaxHighlightProviderContractException::class.java) {
      runBlocking {
        SyntaxHighlightRouter().highlight(
          session(capable = true, provider = provider),
          boundedRequest,
        )
      }
    }
  }

  @Test
  fun unsupportedLanguageDoesNotPublishProviderOutput() = runBlocking {
    val provider = object : SyntaxHighlightProvider {
      override val providerId = "windbell-tsh"
      override fun supports(language: LanguageDescriptor) = false
      override suspend fun highlight(request: SyntaxHighlightRequest): SyntaxHighlightResult =
        error("Unsupported provider must not be invoked")
    }

    assertEquals(
      SyntaxHighlightDispatchResult.Unavailable,
      SyntaxHighlightRouter().highlight(session(capable = true, provider = provider), request),
    )
  }

  private fun session(
    capable: Boolean,
    provider: SyntaxHighlightProvider?,
  ): LanguageSession = object : LanguageSession {
    override val descriptor = this@SyntaxHighlightRouterTest.descriptor
    override val capabilities = LanguageCapabilities(syntaxHighlighting = capable)
    override val syntaxHighlightProvider = provider
    override fun close() = Unit
  }

  private fun provider(
    id: String,
    highlight: suspend (SyntaxHighlightRequest) -> SyntaxHighlightResult,
  ): SyntaxHighlightProvider = object : SyntaxHighlightProvider {
    override val providerId = id
    override fun supports(language: LanguageDescriptor) = language.id == descriptor.id
    override suspend fun highlight(request: SyntaxHighlightRequest) = highlight(request)
  }

  private fun result(
    request: SyntaxHighlightRequest,
    providerId: String,
  ) = SyntaxHighlightResult(
    documentId = request.documentId,
    documentVersion = request.documentVersion,
    requestedRange = request.range,
    tokens = emptyList(),
    completeness = SyntaxHighlightCompleteness.COMPLETE,
    providerId = providerId,
  )
}
