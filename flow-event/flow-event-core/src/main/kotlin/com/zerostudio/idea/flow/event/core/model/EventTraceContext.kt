package com.zerostudio.idea.flow.event.core.model

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Optional, non-PII trace correlation carried by coroutine context.
 *
 * Trace context is deliberately not copied into EventMetadata automatically. Integrations decide
 * whether and how to project it into their own tracing system.
 */
public class EventTraceContext(
  public val traceId: String,
  public val spanId: String,
) : AbstractCoroutineContextElement(Key) {
  init {
    requireTraceIdentifier(traceId, "traceId")
    requireTraceIdentifier(spanId, "spanId")
  }

  public companion object Key : CoroutineContext.Key<EventTraceContext>
}

private fun requireTraceIdentifier(value: String, name: String) {
  require(value.isNotBlank()) { "$name must not be blank" }
  require(value.length <= 128) { "$name must not exceed 128 characters" }
  require(value.none(Char::isISOControl)) { "$name must not contain control characters" }
}
