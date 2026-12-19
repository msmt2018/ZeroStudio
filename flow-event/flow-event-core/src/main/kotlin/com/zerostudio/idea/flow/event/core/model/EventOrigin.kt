package com.zerostudio.idea.flow.event.core.model

/**
 * Stable, non-sensitive identifier for the component that originated an event.
 *
 * This is provenance metadata, not an authorization identity. It must never contain credentials,
 * access tokens, private data, or other secrets.
 */
@JvmInline
public value class EventOrigin(public val value: String) {
  init {
    requireIdentifier(value, "EventOrigin")
  }

  override fun toString(): String = value
}
