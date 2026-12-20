package com.zerostudio.idea.editor.document.io.external

import com.zerostudio.idea.editor.document.io.api.CapabilitySupport
import com.zerostudio.idea.editor.document.io.api.DocumentProviderCapabilities
import org.junit.Assert.assertEquals
import org.junit.Test

class ExternalObservationPolicyTest {
  @Test fun unknownObservationUsesConservativePolling() {
    val policy = ExternalObservationPolicy.resolve(
      DocumentProviderCapabilities(observeChanges = CapabilitySupport.UNKNOWN),
    )
    assertEquals(false, policy.observeChanges)
    assertEquals(30_000L, policy.pollIntervalMillis)
    assertEquals(120_000L, policy.minimumFingerprintIntervalMillis)
  }
}