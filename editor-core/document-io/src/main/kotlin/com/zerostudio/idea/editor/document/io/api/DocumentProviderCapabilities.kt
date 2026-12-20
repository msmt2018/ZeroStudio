package com.zerostudio.idea.editor.document.io.api

enum class CapabilitySupport { SUPPORTED, UNSUPPORTED, UNKNOWN }

data class DocumentProviderCapabilities(
  val read: CapabilitySupport = CapabilitySupport.UNKNOWN,
  val write: CapabilitySupport = CapabilitySupport.UNKNOWN,
  val seek: CapabilitySupport = CapabilitySupport.UNKNOWN,
  val metadata: CapabilitySupport = CapabilitySupport.UNKNOWN,
  val atomicReplace: CapabilitySupport = CapabilitySupport.UNKNOWN,
  val persistablePermission: CapabilitySupport = CapabilitySupport.UNKNOWN,
  val observeChanges: CapabilitySupport = CapabilitySupport.UNKNOWN,
  val durableSync: CapabilitySupport = CapabilitySupport.UNKNOWN,
) {
  fun supportsAtomicReplace(): Boolean = atomicReplace == CapabilitySupport.SUPPORTED
}