package com.zerostudio.idea.editor.language.file

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.language.LanguageDescriptor
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One language view of one immutable document snapshot.
 *
 * This is the PSI-facing file abstraction. It deliberately has no dependency on
 * VirtualFile, Android storage APIs, or a second text buffer. The host opens the
 * source through document-io and transfers one snapshot lease to this object.
 */
class ProgramFile internal constructor(
  val source: DocumentSource,
  val language: LanguageDescriptor,
  private val snapshot: DocumentSnapshot,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)

  val documentId: DocumentId
    get() = snapshot.documentId

  val version: DocumentVersion
    get() = snapshot.version

  val metadata: DocumentMetadata
    get() = snapshot.metadata

  val byteLength: Long
    get() = snapshot.byteLength

  val lineCount: Long
    get() = snapshot.lineCount

  val name: String
    get() = source.displayName
      ?.takeIf(String::isNotBlank)
      ?: source.uri.path
        ?.substringAfterLast('/')
        ?.takeIf(String::isNotBlank)
      ?: source.uri.toString()

  val uri = source.uri

  suspend fun read(range: TextRange, maxBytes: Int = DocumentSnapshot.DEFAULT_MAX_READ_BYTES): TextChunk {
    check(!closed.get()) { "ProgramFile is closed" }
    return snapshot.read(range, maxBytes)
  }

  suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk {
    check(!closed.get()) { "ProgramFile is closed" }
    return snapshot.readBounded(range, maxBytes)
  }

  override fun close() {
    if (closed.compareAndSet(false, true)) {
      snapshot.close()
    }
  }

  internal fun isClosed(): Boolean = closed.get()
}
