package com.zerostudio.idea.editor.document.io.external

import com.zerostudio.idea.editor.api.document.DocumentOpenResult
import com.zerostudio.idea.editor.api.document.DocumentReloadResult
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.document.io.load.DocumentOpenCoordinator

/**
 * The host supplies an atomic storage-replacement action because EditorDocument intentionally
 * exposes no public mutable-buffer replacement primitive. The temporary opened document is only
 * transferred to that action after a clean-state check.
 */
class DocumentReloadCoordinator(
  private val opener: DocumentOpenCoordinator,
  private val replaceCleanDocument: suspend (target: EditorDocument, replacement: EditorDocument) -> DocumentReloadResult,
) {
  suspend fun reload(document: EditorDocument): DocumentReloadResult {
    if (document.isDirty) {
      return DocumentReloadResult.Conflict(document.version, null)
    }
    val source = com.zerostudio.idea.editor.api.document.DocumentSource(
      java.net.URI(document.metadata.sourceName ?: return DocumentReloadResult.Failed(
        IllegalStateException("Document source identity is unavailable"),
      )),
      document.metadata.sourceName,
    )
    return when (val opened = opener.open(source)) {
      is DocumentOpenResult.Opened -> {
        try {
          if (document.isDirty) DocumentReloadResult.Conflict(document.version, null)
          else replaceCleanDocument(document, opened.document)
        } finally {
          opened.document.close()
        }
      }
      is DocumentOpenResult.Rejected -> DocumentReloadResult.Failed(IllegalStateException(opened.reason))
      is DocumentOpenResult.Failed -> DocumentReloadResult.Failed(opened.cause)
    }
  }
}