package com.zerostudio.idea.editor.language.file

import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.api.language.LanguageId
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A single-root view provider for one document snapshot.
 *
 * Language injection and multi-root views can be added as explicit providers later;
 * this implementation never fabricates extra files or copies document text.
 */
class ProgramFileViewProvider internal constructor(
  val rootFile: ProgramFile,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)

  val source: DocumentSource
    get() = rootFile.source

  val documentId: DocumentId
    get() = rootFile.documentId

  val documentVersion: DocumentVersion
    get() = rootFile.version

  fun findView(languageId: LanguageId): ProgramFile? {
    check(!closed.get()) { "ProgramFileViewProvider is closed" }
    check(!rootFile.isClosed()) { "ProgramFile snapshot lease is closed" }
    return rootFile.takeIf { it.language.id == languageId }
  }

  fun allFiles(): List<ProgramFile> {
    check(!closed.get()) { "ProgramFileViewProvider is closed" }
    check(!rootFile.isClosed()) { "ProgramFile snapshot lease is closed" }
    return listOf(rootFile)
  }

  override fun close() {
    if (closed.compareAndSet(false, true)) {
      rootFile.close()
    }
  }
}
