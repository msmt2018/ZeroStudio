package com.zerostudio.idea.editor.document.paging

import java.util.concurrent.atomic.AtomicBoolean

/**
 * A temporary reservation against the page-load working-set budget.
 *
 * The reservation accounts for a page payload while it is being read and admitted to the resident
 * cache. It is deliberately separate from [DocumentPageLease]: a load reservation is transient
 * working memory, while a page lease pins already-admitted cache memory.
 */
class PageLoadReservation internal constructor(
  val reservedBytes: Long,
  private val releaseBytes: (Long) -> Unit,
) : AutoCloseable {
  private val released = AtomicBoolean(false)

  init {
    require(reservedBytes > 0L)
  }

  val isReleased: Boolean
    get() = released.get()

  override fun close() {
    if (released.compareAndSet(false, true)) {
      releaseBytes(reservedBytes)
    }
  }
}
