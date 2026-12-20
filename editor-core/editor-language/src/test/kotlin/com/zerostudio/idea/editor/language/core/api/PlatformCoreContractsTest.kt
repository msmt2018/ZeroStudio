package com.zerostudio.idea.editor.language.core.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformCoreContractsTest {
  @Test
  fun providerDescriptorDefensivelyCopiesCollections() {
    val languages = linkedSetOf("kotlin")
    val capabilities = linkedSetOf(CapabilityId("syntax.structure"))
    val context = linkedSetOf("project.revision")
    val attributes = linkedMapOf("frontend" to "test")

    val descriptor = ProviderDescriptor(
      id = ProviderId("provider.test"),
      revision = PlatformRevision("1"),
      supportedLanguageIds = languages,
      capabilities = capabilities,
      requiredContextKeys = context,
      attributes = attributes,
    )

    languages += "java"
    capabilities += CapabilityId("semantic.resolve")
    context += "workspace.id"
    attributes["frontend"] = "mutated"

    assertEquals(setOf("kotlin"), descriptor.supportedLanguageIds)
    assertEquals(setOf(CapabilityId("syntax.structure")), descriptor.capabilities)
    assertEquals(setOf("project.revision"), descriptor.requiredContextKeys)
    assertEquals("test", descriptor.attributes["frontend"])
  }

  @Test
  fun platformFailureDefensivelyCopiesAndFreezesAttributes() {
    val source = linkedMapOf("origin" to "frontend")
    val failure = PlatformFailure(
      code = PlatformFailureCode.PROVIDER_FAILURE,
      message = "provider failed",
      attributes = source,
    )

    source["origin"] = "mutated"
    source[""] = "invalid"

    assertEquals(mapOf("origin" to "frontend"), failure.attributes)
    assertThrows(UnsupportedOperationException::class.java) {
      (failure.attributes as MutableMap<String, String>)["later"] = "mutation"
    }
    assertEquals(failure, failure.copy())
  }

  @Test
  fun providerDescriptorSupportsWildcardAndExactLanguage() {
    val descriptor = ProviderDescriptor(
      id = ProviderId("provider.test"),
      revision = PlatformRevision("1"),
      supportedLanguageIds = setOf("kotlin", "java"),
      capabilities = setOf(CapabilityId("syntax.structure")),
    )

    assertTrue(descriptor.supportsLanguage("kotlin"))
    assertTrue(descriptor.supportsLanguage("java"))
    assertFalse(descriptor.supportsLanguage("rust"))
  }

  @Test
  fun operationBudgetRejectsNonPositiveLimits() {
    assertThrows(IllegalArgumentException::class.java) {
      OperationBudget(maxInputBytes = 0L)
    }
    assertThrows(IllegalArgumentException::class.java) {
      OperationBudget(maxDepth = 0)
    }
  }

  @Test
  fun truncatedOutcomeRequiresContinuationToken() {
    assertThrows(IllegalArgumentException::class.java) {
      PlatformOutcome.Success(
        value = listOf("item"),
        completeness = OperationCompleteness.TRUNCATED,
      )
    }

    val outcome = PlatformOutcome.Success(
      value = listOf("item"),
      completeness = OperationCompleteness.TRUNCATED,
      continuationToken = "next:1",
    )

    assertEquals(OperationCompleteness.TRUNCATED, outcome.completeness)
    assertEquals("next:1", outcome.continuationToken)
  }

  @Test
  fun requiredContextLookupFailsWithTypedException() {
    val context = PlatformOperationContext(attributes = mapOf("project" to "sample"))

    assertEquals("sample", context.requireAttribute("project"))
    val failure = assertThrows(MissingPlatformContextException::class.java) {
      context.requireAttribute("workspace")
    }
    assertEquals("workspace", failure.contextKey)
  }
}
