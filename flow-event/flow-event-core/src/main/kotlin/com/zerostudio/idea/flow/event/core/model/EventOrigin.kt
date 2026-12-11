package com.zerostudio.idea.flow.event.core.model

/**
 * Stable, non-sensitive identifier for the component that originated an event.
 *
 * This value is provenance metadata, not an authorization identity. It must never contain
 * credentials, access tokens, private data, or other secrets. Use a stable module/component
 * identifier rather than a display name so telemetry and diagnostics can aggregate origins.
 *
 * The legacy [EventMetadata.source] string remains supported; adapters can carry this typed
 * value alongside it until metadata migration is completed.
 */
@JvmInline
public value class EventOrigin(public val value: String) {
  init {
    require(value.isNotBlank()) { "EventOrigin must not be blank" }
  }

  override fun toString(): String = value
}
