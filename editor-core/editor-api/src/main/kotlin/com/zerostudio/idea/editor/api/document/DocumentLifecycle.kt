package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import java.net.URI

data class DocumentOpenOptions(
  val detectEncoding: Boolean = true,
  val preserveMixedLineEndings: Boolean = true,
  val readOnly: Boolean = false,
  val initialPageBytes: Int = 256 * 1024,
  val maxCachedPageBytes: Long = 8L * 1024L * 1024L,
) {
  init {
    require(initialPageBytes > 0)
    require(maxCachedPageBytes >= initialPageBytes)
  }
}

data class DocumentSaveOptions(
  val preserveOriginalEncoding: Boolean = true,
  val preserveOriginalBom: Boolean = true,
  val preserveMixedLineEndings: Boolean = true,
  val insertFinalNewline: Boolean? = null,
  val trimTrailingWhitespace: Boolean = false,
  val atomicReplace: Boolean = true,
)

data class DocumentSource(
  val uri: URI,
  val displayName: String? = null,
  val mimeType: String? = null,
)

sealed interface DocumentOpenResult {
  data class Opened(val document: EditorDocument) : DocumentOpenResult
  data class Rejected(val reason: String) : DocumentOpenResult
  data class Failed(val cause: Throwable) : DocumentOpenResult
}

sealed interface DocumentReloadResult {
  data class Reloaded(val version: DocumentVersion) : DocumentReloadResult
  data class Conflict(val currentVersion: DocumentVersion, val externalVersion: String?) : DocumentReloadResult
  data class Failed(val cause: Throwable) : DocumentReloadResult
}

data class ExternalDocumentChange(
  val documentId: DocumentId,
  val observedVersion: String?,
  val observedSizeBytes: Long?,
  val observedModifiedAtMillis: Long?,
)

interface DocumentLifecycleController {
  suspend fun open(source: DocumentSource, options: DocumentOpenOptions = DocumentOpenOptions()): DocumentOpenResult
  suspend fun save(
    document: EditorDocument,
    options: DocumentSaveOptions = DocumentSaveOptions(),
  ): SaveResult
  suspend fun saveAs(
    document: EditorDocument,
    destination: DocumentSource,
    options: DocumentSaveOptions = DocumentSaveOptions(),
  ): SaveResult
  suspend fun reload(document: EditorDocument): DocumentReloadResult
  suspend fun checkExternalChanges(document: EditorDocument): ExternalDocumentChange?
}
