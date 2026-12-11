package com.zerostudio.idea.flow.event.core.scope

/** Stable, strongly typed identity for an event scope. */
@JvmInline
public value class EventScopeId(public val value: String) {
  init {
    require(value.isNotBlank()) { "EventScopeId must not be blank" }
  }
}
