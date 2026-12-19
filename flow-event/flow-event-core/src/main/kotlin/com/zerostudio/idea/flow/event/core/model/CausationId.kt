package com.zerostudio.idea.flow.event.core.model

/** Identifier of the event that directly caused another event. */
@JvmInline
public value class CausationId(public val value: String) {
  init {
    requireIdentifier(value, "CausationId")
  }
}
