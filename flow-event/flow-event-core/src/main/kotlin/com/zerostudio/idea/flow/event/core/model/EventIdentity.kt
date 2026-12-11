package com.zerostudio.idea.flow.event.core.model

import com.zerostudio.idea.flow.event.core.scope.EventScopeId
import java.util.UUID

@JvmInline
public value class EventId(public val value: String) {
  init { require(value.isNotBlank()) { "EventId must not be blank" } }
  public companion object { public fun random(): EventId = EventId(UUID.randomUUID().toString()) }
}

@JvmInline
public value class CorrelationId(public val value: String) {
  init { require(value.isNotBlank()) { "CorrelationId must not be blank" } }
}

@JvmInline
public value class CausationId(public val value: String) {
  init { require(value.isNotBlank()) { "CausationId must not be blank" } }
}

/** Source-compatible name retained for metadata and existing core call sites. */
public typealias ScopeId = EventScopeId

@JvmInline
public value class EventSequence(public val value: Long) {
  init { require(value >= 0) { "EventSequence must be non-negative" } }
}
