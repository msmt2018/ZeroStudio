package com.zerostudio.idea.editor.document.io.provider

import com.zerostudio.idea.editor.document.io.api.CapabilitySupport
import com.zerostudio.idea.editor.document.io.api.DocumentProviderCapabilities
import org.junit.Assert.assertEquals
import org.junit.Test

class ProviderCapabilityResolverTest {
  @Test fun unknownIsRejectedByDefault() {
    val result = ProviderCapabilityResolver.evaluate(
      DocumentProviderCapabilities(atomicReplace = CapabilitySupport.UNKNOWN),
      ProviderCapabilityResolver.Requirement.ATOMIC_REPLACE,
    )
    assertEquals(
      ProviderCapabilityResolver.Decision.Rejected(
        ProviderCapabilityResolver.Requirement.ATOMIC_REPLACE,
        CapabilitySupport.UNKNOWN,
      ),
      result,
    )
  }

  @Test fun unknownCanBeAllowedOnlyByExplicitPolicy() {
    val capabilities = DocumentProviderCapabilities(read = CapabilitySupport.UNKNOWN)
    assertEquals(
      ProviderCapabilityResolver.Decision.Allowed,
      ProviderCapabilityResolver.evaluate(
        capabilities, ProviderCapabilityResolver.Requirement.READ, allowUnknown = true,
      ),
    )
  }
}