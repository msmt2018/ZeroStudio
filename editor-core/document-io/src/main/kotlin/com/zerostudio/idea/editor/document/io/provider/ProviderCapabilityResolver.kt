package com.zerostudio.idea.editor.document.io.provider

import com.zerostudio.idea.editor.document.io.api.CapabilitySupport
import com.zerostudio.idea.editor.document.io.api.DocumentProviderCapabilities

/** Resolves an operation requirement without interpreting UNKNOWN as support. */
object ProviderCapabilityResolver {
  enum class Requirement { READ, WRITE, SEEK, METADATA, ATOMIC_REPLACE, PERSISTABLE_PERMISSION, OBSERVE_CHANGES, DURABLE_SYNC }

  sealed interface Decision {
    data object Allowed : Decision
    data class Rejected(val requirement: Requirement, val actual: CapabilitySupport) : Decision
  }

  fun evaluate(
    capabilities: DocumentProviderCapabilities,
    requirement: Requirement,
    allowUnknown: Boolean = false,
  ): Decision {
    val actual = when (requirement) {
      Requirement.READ -> capabilities.read
      Requirement.WRITE -> capabilities.write
      Requirement.SEEK -> capabilities.seek
      Requirement.METADATA -> capabilities.metadata
      Requirement.ATOMIC_REPLACE -> capabilities.atomicReplace
      Requirement.PERSISTABLE_PERMISSION -> capabilities.persistablePermission
      Requirement.OBSERVE_CHANGES -> capabilities.observeChanges
      Requirement.DURABLE_SYNC -> capabilities.durableSync
    }
    return if (actual == CapabilitySupport.SUPPORTED ||
      (actual == CapabilitySupport.UNKNOWN && allowUnknown)) Decision.Allowed
    else Decision.Rejected(requirement, actual)
  }

  fun require(
    capabilities: DocumentProviderCapabilities,
    requirement: Requirement,
    allowUnknown: Boolean = false,
  ) {
    when (val decision = evaluate(capabilities, requirement, allowUnknown)) {
      Decision.Allowed -> Unit
      is Decision.Rejected -> throw IllegalStateException(
        "Provider capability ${decision.requirement} is ${decision.actual}; explicit support is required",
      )
    }
  }
}