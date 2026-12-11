package com.zerostudio.idea.flow.event.core.model

import com.zerostudio.idea.flow.event.core.scope.EventScopeId

/**
 * Identifier for the business operation that groups causally related events.
 *
 * This remains a separate type from [EventId] so correlation metadata cannot be confused with an
 * individual event occurrence.
 */
@JvmInline
public value class CorrelationId(public val value: String) {
  init {
    require(value.isNotBlank()) { "CorrelationId must not be blank" }
  }
}

/** Identifier of the event that directly caused the current event. */
@JvmInline
public value class CausationId(public val value: String) {
  init {
    require(value.isNotBlank()) { "CausationId must not be blank" }
  }
}

/** Source-compatible name retained for metadata and existing core call sites. */
public typealias ScopeId = EventScopeId
