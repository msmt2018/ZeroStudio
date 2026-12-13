package com.zerostudio.idea.flow.event.core.model

/** Identifier for the originating business operation shared by related events. */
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

/** Stable identifier for an application, workspace, project, document or other event scope. */
@JvmInline
public value class ScopeId(public val value: String) {
  init {
    require(value.isNotBlank()) { "ScopeId must not be blank" }
  }
}
