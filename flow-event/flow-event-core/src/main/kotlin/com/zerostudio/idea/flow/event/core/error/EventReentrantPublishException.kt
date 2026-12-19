package com.zerostudio.idea.flow.event.core.error

/** Raised when nested event publication exceeds a configured reentrancy depth. */
public class EventReentrantPublishException(
  public val maximumDepth: Int,
) : IllegalStateException(
  "Event publication exceeded the maximum reentrancy depth of $maximumDepth",
) {
  init {
    require(maximumDepth > 0) { "maximumDepth must be positive" }
  }
}
