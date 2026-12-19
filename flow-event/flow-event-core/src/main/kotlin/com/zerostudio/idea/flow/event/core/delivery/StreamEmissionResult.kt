package com.zerostudio.idea.flow.event.core.delivery

/**
 * Describes stream admission, not downstream processing completion.
 *
 * The subscriber count is a snapshot taken immediately before emission. Subscribers can cancel
 * concurrently, and an accepted value is not an acknowledgement from any consumer.
 */
public sealed interface StreamEmissionResult {
  /** The value was admitted to the shared stream. */
  public data class Accepted(public val subscriberCount: Int) : StreamEmissionResult {
    init {
      require(subscriberCount >= 0) { "subscriberCount must be non-negative" }
    }
  }

  /** No collector was active and no replay slot was configured; the value was not retained. */
  public data object NoSubscribers : StreamEmissionResult

  /** A non-suspending emission could not be admitted because the shared buffer was full. */
  public data object BufferFull : StreamEmissionResult

  /** One or more values were discarded by an explicitly lossy stream. */
  public data class Dropped(public val droppedCount: Long) : StreamEmissionResult {
    init { require(droppedCount > 0L) { "droppedCount must be positive" } }
  }

  /** The stream no longer accepts values because it has been closed or cancelled. */
  public data object Closed : StreamEmissionResult
}
