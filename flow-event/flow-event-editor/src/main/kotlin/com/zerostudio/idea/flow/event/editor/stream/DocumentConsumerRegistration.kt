package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.contracts.common.SubscriptionId

/** Registration identity and last acknowledged cursor for one active stream collector. */
public class DocumentConsumerRegistration internal constructor(
  internal val owner: DocumentChangeStream,
  public val subscriptionId: SubscriptionId,
  initialCursor: DocumentConsumerCursor,
) {
  @Volatile
  private var currentCursor: DocumentConsumerCursor = initialCursor

  public val cursor: DocumentConsumerCursor
    get() = currentCursor

  internal fun updateCursor(cursor: DocumentConsumerCursor) {
    currentCursor = cursor
  }
}
