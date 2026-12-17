package com.zerostudio.idea.flow.event.runtime.monitoring

import java.util.concurrent.CancellationException

/** Sanitized failure category; Runtime observations never retain exception messages or objects. */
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
