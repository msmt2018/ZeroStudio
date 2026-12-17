package com.zerostudio.idea.flow.event.runtime.monitoring

import java.util.concurrent.CancellationException

/**
 * Sanitized, fixed-cardinality failure category.
 *
 * The mapping deliberately does not retain exception class names, messages, stack traces or
 * Throwable references. Cancellation remains distinguishable from an operational failure while
 * still marking the observed Runtime operation as not successfully completed.
 */
public enum class RuntimeEventFailureKind {
  CANCELLED,
  INVALID_ARGUMENT,
  ILLEGAL_STATE,
  UNCLASSIFIED;

  public companion object {
    public fun from(cause: Throwable): RuntimeEventFailureKind = when (cause) {
      is CancellationException -> CANCELLED
      is IllegalArgumentException -> INVALID_ARGUMENT
      is IllegalStateException -> ILLEGAL_STATE
      else -> UNCLASSIFIED
    }
  }
}
