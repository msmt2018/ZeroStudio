package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.editor.identity.DocumentConsumerId

/** Registration identity and last acknowledged cursor for one document stream consumer. */
public class DocumentConsumerRegistration internal constructor(
  internal val owner: DocumentChangeStream,
  public val subscriptionId: DocumentConsumerId,
  initialCursor: DocumentConsumerCursor,
) {
  @Volatile
  private var currentCursor: DocumentConsumerCursor = initialCursor

  @Volatile
  private var attached: Boolean = false

  public val cursor: DocumentConsumerCursor
    get() = currentCursor

  internal val isAttached: Boolean
    get() = attached

  internal fun updateCursor(cursor: DocumentConsumerCursor) {
    currentCursor = cursor
  }

  internal fun markAttached() {
    check(!attached) { "Consumer registration is already attached" }
    attached = true
  }

  internal fun markDetached() {
    attached = false
  }
}
