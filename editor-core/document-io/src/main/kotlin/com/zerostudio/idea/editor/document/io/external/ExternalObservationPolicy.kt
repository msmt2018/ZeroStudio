package com.zerostudio.idea.editor.document.io.external

import com.zerostudio.idea.editor.document.io.api.CapabilitySupport
import com.zerostudio.idea.editor.document.io.api.DocumentProviderCapabilities

data class ExternalObservationPolicy(
  val observeChanges: Boolean,
  val pollIntervalMillis: Long?,
  val fingerprintFallback: Boolean,
  val minimumFingerprintIntervalMillis: Long,
) {
  init {
    require(pollIntervalMillis == null || pollIntervalMillis >= 1_000L)
    require(minimumFingerprintIntervalMillis >= 1_000L)
  }

  companion object {
    fun resolve(
      capabilities: DocumentProviderCapabilities,
      preferredPollIntervalMillis: Long = 30_000L,
      fingerprintFallback: Boolean = true,
    ): ExternalObservationPolicy {
      require(preferredPollIntervalMillis >= 1_000L)
      return when (capabilities.observeChanges) {
        CapabilitySupport.SUPPORTED -> ExternalObservationPolicy(true, null, false, 60_000L)
        CapabilitySupport.UNSUPPORTED -> ExternalObservationPolicy(
          false, preferredPollIntervalMillis, fingerprintFallback, 60_000L,
        )
        CapabilitySupport.UNKNOWN -> ExternalObservationPolicy(
          false, preferredPollIntervalMillis, fingerprintFallback, 120_000L,
        )
      }
    }
  }
}