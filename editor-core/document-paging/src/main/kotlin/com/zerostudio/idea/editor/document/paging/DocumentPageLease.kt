package com.zerostudio.idea.editor.document.paging

import java.util.concurrent.atomic.AtomicBoolean

/** Immutable resident page payload with explicit resident-memory accounting. */
class ResidentDocumentPage(
  val descriptor: DocumentPageDescriptor,
  val text: String,
  val residentBytes: Long,
) {
  init { require(residentBytes >= text.length.toLong() * Char.SIZE_BYTES) }
}

/** Lease pins a page against eviction until close; close is idempotent and thread-safe. */
class DocumentPageLease internal constructor(
  val page: ResidentDocumentPage,
  private val releasePin: () -> Unit,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)
  val isClosed: Boolean get() = closed.get()
  override fun close() {
    if (closed.compareAndSet(false, true)) releasePin()
  }
}
