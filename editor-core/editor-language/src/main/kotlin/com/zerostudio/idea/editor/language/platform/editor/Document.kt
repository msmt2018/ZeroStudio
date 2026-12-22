package com.zerostudio.idea.editor.language.platform.editor

import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.language.platform.codeInsight.multiverse.CodeInsightContext
import com.zerostudio.idea.editor.language.platform.vfs.VirtualFile
import java.util.concurrent.atomic.AtomicBoolean

/**
 * PSI adapter over the authoritative editor document. It never owns a second mutable text model.
 * Large-file callers should omit the flattening projection and use versioned document snapshots.
 */
class Document(
  val editorDocument: EditorDocument,
  val virtualFile: VirtualFile,
  val context: CodeInsightContext = CodeInsightContext.DEFAULT,
  private val committedTextProjection: (() -> CharSequence)? = null,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)
  val id: String get() = editorDocument.id.value
  val version: Long get() = editorDocument.version.value
  val modificationStamp: Long get() = version
  val byteLength: Long get() = editorDocument.byteLength
  val lineCount: Long get() = editorDocument.lineCount
  val isDirty: Boolean get() = editorDocument.isDirty
  val isClosed: Boolean get() = closed.get()

  /** Null means the host requires snapshot-backed reads rather than full text materialization. */
  fun committedTextProjection(): CharSequence? = committedTextProjection?.invoke()

  fun requireOpen() { check(!closed.get()) { "Document adapter is closed" } }
  override fun close() { closed.compareAndSet(false, true) }
  override fun equals(other: Any?): Boolean =
    other is Document && id == other.id && virtualFile.identity == other.virtualFile.identity
  override fun hashCode(): Int = 31 * id.hashCode() + virtualFile.identity.hashCode()
}
