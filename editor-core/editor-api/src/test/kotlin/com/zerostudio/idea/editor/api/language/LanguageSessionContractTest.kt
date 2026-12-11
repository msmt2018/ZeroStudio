package com.zerostudio.idea.editor.api.language

import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class LanguageSessionContractTest {
  private val descriptor = LanguageDescriptor(LanguageId("test-language"), "Test Language")
  private val version = DocumentVersion(1)

  @Test
  fun capabilityLookupCoversEveryAdvertisedFeature() {
    val capabilities = LanguageCapabilities(
      syntaxHighlighting = true,
      incrementalParsing = true,
      codeCompletion = true,
      completionResolve = true,
      signatureHelp = true,
      hover = true,
      documentHighlights = true,
      selectionRanges = true,
      diagnostics = true,
      documentSymbols = true,
      foldingRanges = true,
      formatting = true,
      formatOnType = true,
      codeActions = true,
      codeActionResolve = true,
      semanticTokens = true,
      inlayHints = true,
      codeLens = true,
      quickFixes = true,
      definition = true,
      declaration = true,
      references = true,
      implementations = true,
      workspaceSymbols = true,
      rename = true,
      prepareRename = true,
    )

    enumValues<LanguageFeature>().forEach { feature ->
      assertTrue("Expected $feature to be advertised", capabilities.supports(feature))
    }
    assertFalse(LanguageCapabilities().supports(LanguageFeature.CODE_COMPLETION))
    assertFalse(LanguageCapabilities().supports(LanguageFeature.SYNTAX_HIGHLIGHTING))
  }

  @Test
  fun dependentCapabilitiesRequireTheirBaseFeature() {
    assertThrows(IllegalArgumentException::class.java) {
      LanguageCapabilities(completionResolve = true)
    }
    assertThrows(IllegalArgumentException::class.java) {
      LanguageCapabilities(codeActionResolve = true)
    }
    assertThrows(IllegalArgumentException::class.java) {
      LanguageCapabilities(prepareRename = true)
    }
  }

  @Test
  fun unavailableFeatureIsNotReportedAsSuccessfulEmptyResult() {
    val session = TestSession(capabilities = LanguageCapabilities())

    val error = assertThrows(LanguageFeatureUnavailableException::class.java) {
      runBlocking { session.complete(TextOffset(0), "", version) }
    }
    assertEquals(LanguageId("test-language"), error.languageId)
    assertEquals(LanguageFeature.CODE_COMPLETION, error.feature)

    assertThrows(LanguageFeatureUnavailableException::class.java) {
      runBlocking { session.hover(TextOffset(0), version) }
    }
  }

  @Test
  fun advertisedFeatureWithoutImplementationFailsExplicitly() {
    val session = TestSession(capabilities = LanguageCapabilities(codeCompletion = true))

    val error = assertThrows(LanguageFeatureNotImplementedException::class.java) {
      runBlocking { session.complete(TextOffset(0), "pri", version) }
    }
    assertEquals(LanguageFeature.CODE_COMPLETION, error.feature)
  }

  @Test
  fun implementedEmptyResultRemainsAValidSuccessfulResult() {
    val session = object : TestSession(
      capabilities = LanguageCapabilities(codeCompletion = true),
    ) {
      override suspend fun complete(
        offset: TextOffset,
        prefix: String,
        version: DocumentVersion,
      ): List<CompletionItem> = emptyList()
    }

    assertTrue(runBlocking { session.complete(TextOffset(0), "missing", version) }.isEmpty())
    assertTrue(runBlocking { session.completeList(TextOffset(0), "missing", version) }.items.isEmpty())
  }

  @Test
  fun syntaxProviderPresenceMustMatchAdvertisedCapability() {
    val missingProvider = TestSession(
      capabilities = LanguageCapabilities(syntaxHighlighting = true),
    )
    assertThrows(LanguageCapabilityContractException::class.java) {
      missingProvider.validateCapabilityContract()
    }

    val unadvertisedProvider = TestSession(
      capabilities = LanguageCapabilities(),
      syntaxHighlightProvider = testSyntaxProvider(supportsLanguage = true),
    )
    assertThrows(LanguageCapabilityContractException::class.java) {
      unadvertisedProvider.validateCapabilityContract()
    }
  }

  @Test
  fun providerApplicabilityIsSeparateFromCapabilityPresence() {
    val session = TestSession(
      capabilities = LanguageCapabilities(syntaxHighlighting = true),
      syntaxHighlightProvider = testSyntaxProvider(supportsLanguage = false),
    )

    // A shared provider may be attached but not serve this language. The syntax router reports
    // Unavailable for that descriptor; the capability/provider presence contract remains valid.
    session.validateCapabilityContract()
  }

  @Test
  fun validSyntaxProviderAndCapabilityPassRegistrationValidation() {
    val session = TestSession(
      capabilities = LanguageCapabilities(syntaxHighlighting = true),
      syntaxHighlightProvider = testSyntaxProvider(supportsLanguage = true),
    )

    session.validateCapabilityContract()
  }

  private fun testSyntaxProvider(supportsLanguage: Boolean) = object : SyntaxHighlightProvider {
    override val providerId: String = "test.syntax"

    override fun supports(language: LanguageDescriptor): Boolean = supportsLanguage

    override suspend fun highlight(request: SyntaxHighlightRequest): SyntaxHighlightResult {
      throw UnsupportedOperationException("The test provider is not used for highlighting")
    }
  }

  private open inner class TestSession(
    override val capabilities: LanguageCapabilities,
    override val syntaxHighlightProvider: SyntaxHighlightProvider? = null,
  ) : LanguageSession {
    override val descriptor: LanguageDescriptor = this@LanguageSessionContractTest.descriptor

    override fun close() = Unit
  }
}
