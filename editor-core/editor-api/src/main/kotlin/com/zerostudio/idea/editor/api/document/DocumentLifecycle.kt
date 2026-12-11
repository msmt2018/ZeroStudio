package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import java.net.URI

/**
 * Policies applied while opening one logical document. Page/cache values are decoded UTF-8
 * budgets, not document-size limits. [readOnly] must be reflected in document metadata and
 * enforced by the document mutation boundary, not merely by disabling UI actions.
 */
data class DocumentOpenOptions(
  val detectEncoding: Boolean = true,
  val preserveMixedLineEndings: Boolean = true,
  val readOnly: Boolean = false,
  val initialPageBytes: Int = 256 * 1024,
  val maxCachedPageBytes: Long = 8L * 1024L * 1024L,
) {
  init {
    require(initialPageBytes > 0) { "Initial page size must be positive" }
    require(maxCachedPageBytes >= initialPageBytes.toLong()) {
      "The cache budget must be able to retain the initial page"
    }
  }
}

/**
 * Serialization policy for save/save-as. [insertFinalNewline] and [trimTrailingWhitespace] are
 * output-only transformations and must not mutate in-memory text or advance its version. A
 * successful save identifies the exact snapshot version serialized. If [atomicReplace] is true
 * but the destination cannot provide atomic replacement, the controller must fail rather than
 * silently weaken the requested guarantee.
 */
data class DocumentSaveOptions(
  val preserveOriginalEncoding: Boolean = true,
  val preserveOriginalBom: Boolean = true,
  val preserveMixedLineEndings: Boolean = true,
  val insertFinalNewline: Boolean? = null,
  val trimTrailingWhitespace: Boolean = false,
  val atomicReplace: Boolean = true,
)

/**
 * Stable source identity supplied by the host. [uri] is used for open de-duplication, external
 * change checks and save-as selection. [displayName] and [mimeType] are descriptive only and
 * must not be used as identity keys. URI normalization must not merge distinct resources.
 */
data class DocumentSource(
  val uri: URI,
  val displayName: String? = null,
  val mimeType: String? = null,
)

sealed interface DocumentOpenResult {
  /** Ownership transfers to the caller, which is responsible for closing the returned document. */
  data class Opened(val document: EditorDocument) : DocumentOpenResult
  /** A policy/format/permission refusal, not an I/O failure; no document is returned. */
  data class Rejected(val reason: String) : DocumentOpenResult
  /** Ordinary operational failure. Coroutine cancellation must propagate, not be wrapped. */
  data class Failed(val cause: Throwable) : DocumentOpenResult
}

sealed interface DocumentReloadResult {
  /** The version committed by the reload. */
  data class Reloaded(val version: DocumentVersion) : DocumentReloadResult
  /**
   * Reload was not applied because in-memory content must be preserved for conflict resolution.
   * Implementations must not overwrite dirty/current content on this path.
   */
  data class Conflict(val currentVersion: DocumentVersion, val externalVersion: String?) : DocumentReloadResult
  /** Ordinary operational failure. Coroutine cancellation must propagate. */
  data class Failed(val cause: Throwable) : DocumentReloadResult
}

/**
 * Point-in-time source observation. [observedVersion] is an opaque provider token, not a
 * [DocumentVersion]. [observedSizeBytes] describes source bytes, not decoded UTF-8 bytes. Null
 * means the provider cannot supply that field; implementations must not fabricate metadata.
 */
data class ExternalDocumentChange(
  val documentId: DocumentId,
  val observedVersion: String?,
  val observedSizeBytes: Long?,
  val observedModifiedAtMillis: Long?,
) {
  init {
    require(observedSizeBytes == null || observedSizeBytes >= 0L) {
      "Observed source size cannot be negative"
    }
  }
}

/**
 * Host-facing document lifecycle boundary.
 *
 * Implementations serialize lifecycle transitions per document while allowing ordinary edits
 * during save I/O. Save captures an immutable snapshot and reports that snapshot's version; edits
 * committed during I/O remain dirty. Save-as changes the backing source identity only after the
 * destination write commits; failure/cancellation leaves the previous identity intact.
 *
 * Reload is destructive and must return Conflict rather than silently overwrite dirty content.
 * Cancellation is structured: release acquired snapshots/streams in finally blocks and never
 * convert cancellation into Failed. The controller's ownership of a newly opened document ends
 * when Opened is returned; ownership then transfers to the caller.
 */
interface DocumentLifecycleController {
  suspend fun open(
    source: DocumentSource,
    options: DocumentOpenOptions = DocumentOpenOptions(),
  ): DocumentOpenResult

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

  /** Returns a fresh observation, or null when no external change is detectable. */
  suspend fun checkExternalChanges(document: EditorDocument): ExternalDocumentChange?
}
