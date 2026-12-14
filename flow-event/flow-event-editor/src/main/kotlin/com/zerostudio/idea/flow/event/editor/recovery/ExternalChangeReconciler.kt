package com.zerostudio.idea.flow.event.editor.recovery

import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.editor.file.ExternalFileChangeDetected
import com.zerostudio.idea.flow.event.editor.file.ExternalFileChangeKind
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.TransactionId

public fun interface ExternalDocumentSnapshotProvider {
  public suspend fun acquire(event: ExternalFileChangeDetected): DocumentSnapshotLease?
}

public sealed interface ExternalChangeApplyResult {
  public data class Applied(
    public val transactionId: TransactionId,
    public val resultingRevision: DocumentRevision,
  ) : ExternalChangeApplyResult

  public data class Conflict(public val currentRevision: DocumentRevision) : ExternalChangeApplyResult
  public data class Rejected(public val failureCode: FailureCode) : ExternalChangeApplyResult
}

public fun interface ExternalDocumentChangeApplier {
  /** Must compare expectedDocumentRevision before applying the external snapshot atomically. */
  public suspend fun apply(
    event: ExternalFileChangeDetected,
    snapshot: DocumentSnapshotLease,
  ): ExternalChangeApplyResult
}

public sealed interface ExternalChangeReconcileResult {
  public data class Applied(
    public val transactionId: TransactionId,
    public val resultingRevision: DocumentRevision,
  ) : ExternalChangeReconcileResult

  public data class Conflict(public val currentRevision: DocumentRevision) : ExternalChangeReconcileResult
  public data object SnapshotUnavailable : ExternalChangeReconcileResult
  public data object UnsupportedChangeKind : ExternalChangeReconcileResult
  public data class Rejected(public val failureCode: FailureCode) : ExternalChangeReconcileResult
}

/** Acquires an immutable external snapshot and delegates the atomic merge/reload to editor-api. */
public class ExternalChangeReconciler(
  private val snapshotProvider: ExternalDocumentSnapshotProvider,
  private val applier: ExternalDocumentChangeApplier,
) {
  public suspend fun reconcile(event: ExternalFileChangeDetected): ExternalChangeReconcileResult {
    if (event.kind != ExternalFileChangeKind.CONTENT && event.kind != ExternalFileChangeKind.REPLACED) {
      return ExternalChangeReconcileResult.UnsupportedChangeKind
    }
    val snapshot = snapshotProvider.acquire(event)
      ?: return ExternalChangeReconcileResult.SnapshotUnavailable
    try {
      if (snapshot.descriptor.documentId != event.documentId) {
        return ExternalChangeReconcileResult.Rejected(FailureCode.INVALID_ARGUMENT)
      }
      return when (val result = applier.apply(event, snapshot)) {
        is ExternalChangeApplyResult.Applied ->
          ExternalChangeReconcileResult.Applied(result.transactionId, result.resultingRevision)
        is ExternalChangeApplyResult.Conflict ->
          ExternalChangeReconcileResult.Conflict(result.currentRevision)
        is ExternalChangeApplyResult.Rejected ->
          ExternalChangeReconcileResult.Rejected(result.failureCode)
      }
    } finally {
      snapshot.close()
    }
  }
}
