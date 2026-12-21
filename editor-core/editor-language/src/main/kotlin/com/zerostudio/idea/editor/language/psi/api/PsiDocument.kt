package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.language.api.LanguageFile
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity

/** State of the relation between the current document and its parsed structure. */
enum class PsiDocumentSyncState {
  COMMITTED,
  DIRTY,
  PARSING,
  FAILED,
  CLOSED,
}

data class PsiDocumentStatus(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val parsedVersion: DocumentVersion?,
  val state: PsiDocumentSyncState,
  val failureMessage: String? = null,
) {
  val isCommitted: Boolean
    get() = state == PsiDocumentSyncState.COMMITTED && parsedVersion == documentVersion
}

/** Immutable notification emitted when document/structure synchronization changes. */
data class PsiDocumentSyncEvent(
  val previous: PsiDocumentStatus?,
  val current: PsiDocumentStatus,
)

/** Listener handle; close removes the listener and is idempotent. */
fun interface PsiDocumentSubscription : AutoCloseable {
  override fun close()
}

/** Bridges committed PSI files and document invalidation into the persistent stub index. */
interface PsiDocumentStubLifecycle {
  suspend fun onCommitted(file: PsiFile)
  suspend fun onInvalidated(identity: LanguageFileIdentity)
}

/**
 * Manages document snapshots and PSI snapshots without imposing an EDT/read-action model.
 * Implementations must never block the caller thread waiting for parsing.
 */
interface PsiDocumentManager : AutoCloseable {
  fun status(documentId: DocumentId): PsiDocumentStatus?
  fun cachedFile(documentId: DocumentId): PsiFile?

  suspend fun getFile(
    document: DocumentSnapshot,
    languageFile: LanguageFile,
    forceRefresh: Boolean = false,
  ): PsiFile

  fun subscribe(
    documentId: DocumentId? = null,
    listener: (PsiDocumentSyncEvent) -> Unit,
  ): PsiDocumentSubscription

  suspend fun invalidate(
    documentId: DocumentId,
    currentVersion: DocumentVersion,
  )

  suspend fun closeDocument(documentId: DocumentId)

  /** Closes all manager-owned structure snapshots and rejects subsequent operations. */
  override fun close()
}
