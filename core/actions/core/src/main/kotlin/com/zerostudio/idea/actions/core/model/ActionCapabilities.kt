package com.zerostudio.idea.actions.core.model

/**
 * Declarative behavior capabilities used by renderers, command discovery and host integrations.
 * Capabilities describe support; runtime permission and availability remain ActionState concerns.
 */
data class ActionCapabilities(
  val supportsMultiSelection: Boolean = false,
  val supportsBatch: Boolean = false,
  val supportsRecent: Boolean = false,
  val supportsPinning: Boolean = false,
  val supportsAutomation: Boolean = false,
  val supportsUndo: Boolean = false,
  val supportsRedo: Boolean = false,
  val supportsCancellation: Boolean = true,
  val supportsProgress: Boolean = false,
  val requiresForeground: Boolean = false,
  val isIdempotent: Boolean = false,
  val isRepeatable: Boolean = true,
)
