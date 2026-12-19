package com.zerostudio.idea.flow.event.core.model

/** Stable identifier shared by events belonging to one logical operation. */
@JvmInline
public value class CorrelationId(public val value: String) {
  init {
    requireIdentifier(value, "CorrelationId")
  }
}
