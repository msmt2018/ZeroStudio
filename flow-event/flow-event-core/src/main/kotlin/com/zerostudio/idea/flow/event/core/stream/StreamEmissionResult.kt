package com.zerostudio.idea.flow.event.core.stream

/** Reports stream admission, not completion of downstream processing. */
public sealed interface StreamEmissionResult {
  public data class Accepted(public val subscriberCount: Int) : StreamEmissionResult {
    init { require(subscriberCount >= 0) }
  }
  public data object NoSubscribers : StreamEmissionResult
  public data object BufferFull : StreamEmissionResult
}
