package com.zerostudio.idea.editor.document.io.external

import com.zerostudio.idea.editor.api.document.DocumentOpenResult
import com.zerostudio.idea.editor.api.document.DocumentReloadResult
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.document.io.load.DocumentOpenCoordinator
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore

/**
 * The host supplies an atomic storage-replacement action because EditorDocument intentionally
 * exposes no public mutable-buffer replacement primitive. The temporary opened document remains
 * alive only for the duration of the replacement callback.
 */
class DocumentReloadCoordinator(
  private val opener: DocumentOpenCoordinator,
  private val metadataStore: DocumentIoMetadataStore,
  private val replaceCleanDocument: suspend (target: EditorDocument, replacement: EditorDocument) -> DocumentReloadResult,
) {
  suspend fun reload(document: EditorDocument): DocumentReloadResult {
    if (document.isDirty) return DocumentReloadResult.Conflict(document.version, null)
    val initial = metadataStore.get(document.id)
      ?: return DocumentReloadResult.Failed(IllegalStateException("Document source identity is unavailable"))
    val source = com.zerostudio.idea.editor.api.document.DocumentSource(
      initial.resource.uri, initial.resource.displayName, initial.resource.mimeType,
    )
    return when (val opened = opener.open(source)) {
      is DocumentOpenResult.Opened -> {
        try {
          if (document.isDirty) DocumentReloadResult.Conflict(document.version, null)
          else replaceCleanDocument(document, opened.document)
        } finally {
          opened.document.close()
          metadataStore.remove(opened.document.id)
        }
      }
      is DocumentOpenResult.Rejected -> DocumentReloadResult.Failed(IllegalStateException(opened.reason))
      is DocumentOpenResult.Failed -> DocumentReloadResult.Failed(opened.cause)
    }
  }
}