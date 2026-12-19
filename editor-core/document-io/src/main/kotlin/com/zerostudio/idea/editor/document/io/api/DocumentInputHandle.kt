package com.zerostudio.idea.editor.document.io.api

import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

class DocumentInputHandle(
  val stream: InputStream,
  val metadata: DocumentResourceMetadata,
  private val onClose: (() -> Unit)? = null,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)
  val isClosed: Boolean get() = closed.get()

  override fun close() {
    if (closed.compareAndSet(false, true)) {
      try {
        stream.close()
      } finally {
        onClose?.invoke()
      }
    }
  }
}