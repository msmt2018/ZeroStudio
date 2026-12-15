package com.zerostudio.idea.editor.document.storage

import com.zerostudio.idea.editor.api.document.CommittedDocumentTransaction
import com.zerostudio.idea.editor.api.document.CommittedDocumentTransactionListener
import com.zerostudio.idea.editor.api.document.CommittedDocumentTransactionSubscription
import com.zerostudio.idea.editor.api.document.EditDeltaTransformer
import com.zerostudio.idea.editor.api.document.DocumentChangeListener
import com.zerostudio.idea.editor.api.document.DocumentChangeSubscription
import com.zerostudio.idea.editor.api.document.DocumentEditGroup
import com.zerostudio.idea.editor.api.document.DocumentHistory
import com.zerostudio.idea.editor.api.document.DocumentHistoryPolicy
import com.zerostudio.idea.editor.api.document.DocumentHistoryState
import com.zerostudio.idea.editor.api.document.DocumentFragmentPolicy
import com.zerostudio.idea.editor.api.document.DocumentWindow
import com.zerostudio.idea.editor.api.document.LargeDocumentAccess
import com.zerostudio.idea.editor.api.document.LargeDocumentPolicy
import com.zerostudio.idea.editor.api.document.EditApplyResult
import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.api.document.EditResult
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.document.HistoryOperationResult
import com.zerostudio.idea.editor.api.document.HistoryPosition
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.document.DocumentSaveHandler
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.api.model.TextAnchorAffinity
import java.io.OutputStream
import java.nio.charset.Charset
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Production mutable EditorDocument owner backed by PieceTreeDocumentBuffer.
 *
 * The owner serializes byte-coordinate validation, transaction commits, history navigation and
 * save checkpoints. Snapshots retain immutable Piece Tree roots and can outlive this owner.
 */
class PieceTreeEditorDocument(
  override val id: DocumentId,
  private val storage: PieceTreeDocumentBuffer,
  override val metadata: DocumentMetadata = DocumentMetadata(),
  private val saveHandler: DocumentSaveHandler,
  historyPolicy: DocumentHistoryPolicy = DocumentHistoryPolicy(),
  override val policy: LargeDocumentPolicy = LargeDocumentPolicy(),
  fragmentPolicy: DocumentFragmentPolicy = DocumentFragmentPolicy(
    pageSizeBytes = policy.pageSizeBytes,
    maxCachedBytes = policy.maxCachedPageBytes,
    maxReadBytes = policy.maxReadWindowBytes,
  ),
) : EditorDocument, LargeDocumentAccess {
  private val lock = ReentrantLock()
  private val listeners = CopyOnWriteArrayList<DocumentChangeListener>()
  private val committedListeners = CopyOnWriteArrayList<CommittedDocumentTransactionListener>()
  private val historyCheckpoints = LinkedHashMap<DocumentVersion, PieceTreeHistoryCheckpoint>()
  private val fragmentServer = PieceTreeDocumentFragmentServer(fragmentPolicy)
  @Volatile private var closed = false

  override val history: DocumentHistory = PieceTreeDocumentHistory(historyPolicy)

  init {
    lock.withLock {
      storage.configureHistory(historyPolicy)
      rememberHistoryCheckpointLocked()
    }
  }

  override val version: DocumentVersion
    get() = lock.withLock { ensureOpen(); DocumentVersion(storage.version.toLong()) }

  override val byteLength: Long
    get() = lock.withLock { ensureOpen(); storage.createUtf8CoordinateIndex().byteLength }

  override val lineCount: Long
    get() = lock.withLock { ensureOpen(); storage.lineCount.toLong() }

  override suspend fun readWindow(range: TextRange): DocumentWindow {
    val snapshot = snapshot()
    try {
      val lease = try {
        fragmentServer.acquire(snapshot, range, policy.maxReadWindowBytes)
      } catch (closedServer: IllegalStateException) {
        val chunk = snapshot.read(range, policy.maxReadWindowBytes)
        return DocumentWindow(
          documentId = id,
          version = snapshot.version,
          requestedRange = range,
          actualRange = chunk.range,
          text = chunk.text,
          isComplete = chunk.isComplete,
        )
      }
      try {
        val window = lease.window
        val text = window.fragments.joinToString(separator = "") { it.text }
        val actualEnd = window.fragments.lastOrNull()?.range?.end ?: range.start
        return DocumentWindow(
          documentId = id,
          version = snapshot.version,
          requestedRange = range,
          actualRange = TextRange(range.start, actualEnd),
          text = text,
          isComplete = window.isComplete,
        )
      } finally {
        lease.close()
      }
    } finally {
      snapshot.close()
    }
  }

  override suspend fun writeTo(
    output: OutputStream,
    charset: Charset,
    includeBom: Boolean,
  ): DocumentVersion {
    val captured = lock.withLock {
      ensureOpen()
      storage.snapshot() to storage.bom
    }
    return DocumentVersion(
      storage.writeSnapshotTo(captured.first, output, charset, includeBom, captured.second).toLong(),
    )
  }

  override suspend fun storageStatistics(): com.zerostudio.idea.editor.api.document.DocumentStorageStatistics =
    lock.withLock {
      ensureOpen()
      val tree = storage.statistics()
      val cache = fragmentServer.statistics()
      val index = storage.createUtf8CoordinateIndex()
      com.zerostudio.idea.editor.api.document.DocumentStorageStatistics(
        logicalByteLength = index.byteLength,
        residentTextBytes = Math.multiplyExact(tree.retainedUtf16Units, 2L),
        cachedPageBytes = cache.cachedBytes,
        cachedPageCount = cache.cachedPageCount,
        pieceCount = tree.pieceCount,
        version = DocumentVersion(tree.version.toLong()),
      )
    }

  override suspend fun compactIfNeeded(): Boolean = lock.withLock {
    ensureOpen()
    storage.compactIfNeeded(
      minimumGarbageUtf16Units = maxOf(1L, policy.compactGarbageThresholdBytes / 2L),
      maximumPieceCount = policy.compactPieceCountThreshold,
    )
  }

  override suspend fun discardCachedPages() {
    lock.withLock { ensureOpen() }
    fragmentServer.invalidate(id)
  }

  override fun snapshot() = lock.withLock {
    ensureOpen()
    storage.createEditorSnapshot(id, metadata)
  }

  override fun addChangeListener(listener: DocumentChangeListener): DocumentChangeSubscription {
    lock.withLock {
      ensureOpen()
      listeners += listener
    }
    return object : DocumentChangeSubscription {
      private val disposed = java.util.concurrent.atomic.AtomicBoolean(false)
      override fun close() {
        if (disposed.compareAndSet(false, true)) listeners -= listener
      }
    }
  }

  override fun addCommittedTransactionListener(
    listener: CommittedDocumentTransactionListener,
  ): CommittedDocumentTransactionSubscription {
    lock.withLock {
      ensureOpen()
      committedListeners += listener
    }
    return object : CommittedDocumentTransactionSubscription {
      private val disposed = java.util.concurrent.atomic.AtomicBoolean(false)
      override fun close() {
        if (disposed.compareAndSet(false, true)) committedListeners -= listener
      }
    }
  }

  override suspend fun apply(transaction: EditTransaction): EditApplyResult =
    applyTransaction(transaction)

  private fun applyTransaction(transaction: EditTransaction): EditApplyResult {
    val result = lock.withLock {
      ensureOpen()
      if (metadata.isReadOnly) {
        return EditApplyResult.Rejected("Document is read-only")
      }
      applyTransactionLocked(transaction)
    }
    if (result is EditApplyResult.Applied) {
      publishCommitted(
        CommittedDocumentTransaction(
          documentId = id,
          transactionId = transaction.transactionId ?: UUID.randomUUID().toString(),
          previousVersion = result.change.previousVersion,
          newVersion = result.change.newVersion,
          origin = transaction.origin,
          edits = transaction.edits,
          changedRangesAfterCommit = result.change.changedRanges,
          operationId = transaction.operationId,
          sourceEditorInstanceId = transaction.sourceEditorInstanceId,
        ),
      )
      publish(result.change)
    }
    return result
  }

  private fun applyTransactionLocked(transaction: EditTransaction): EditApplyResult {
    val currentVersion = DocumentVersion(storage.version.toLong())
    if (transaction.expectedVersion != currentVersion) {
      return EditApplyResult.VersionConflict(transaction.expectedVersion, currentVersion)
    }
    return try {
      val transformer = EditDeltaTransformer(transaction.edits)
      val changedRangesAfterCommit = transaction.edits.map { edit ->
        transformer.mapRange(
          edit.range,
          startAffinity = TextAnchorAffinity.BEFORE_INSERTION,
          endAffinity = TextAnchorAffinity.AFTER_INSERTION,
        )
      }
      val receipt = storage.applyByteEdits(
        expectedVersion = Math.toIntExact(transaction.expectedVersion.value),
        edits = transaction.edits,
      ) ?: return EditApplyResult.VersionConflict(
        transaction.expectedVersion,
        DocumentVersion(storage.version.toLong()),
      )
      rememberHistoryCheckpointLocked()
      EditApplyResult.Applied(
        EditResult(
          documentId = id,
          previousVersion = currentVersion,
          newVersion = DocumentVersion(receipt.version.toLong()),
          changedRanges = changedRangesAfterCommit,
        ),
      )
    } catch (failure: IllegalArgumentException) {
      EditApplyResult.Rejected(failure.message ?: "Invalid document edit")
    } catch (failure: ArithmeticException) {
      EditApplyResult.Rejected(failure.message ?: "Document offset exceeds storage range")
    } catch (failure: Exception) {
      EditApplyResult.Failed(failure)
    }
  }

  override suspend fun undo(): HistoryOperationResult = navigateHistory(undo = true)

  override suspend fun redo(): HistoryOperationResult = navigateHistory(undo = false)

  private fun navigateHistory(undo: Boolean): HistoryOperationResult {
    val result = lock.withLock {
      ensureOpen()
      val previousVersion = DocumentVersion(storage.version.toLong())
      val previousLength = storage.createUtf8CoordinateIndex().byteLength
      val changed = if (undo) storage.undo() else storage.redo()
      if (!changed) {
        return HistoryOperationResult.Unavailable(previousVersion)
      }
      rememberHistoryCheckpointLocked()
      val nextVersion = DocumentVersion(storage.version.toLong())
      val nextLength = storage.createUtf8CoordinateIndex().byteLength
      val changedRanges = if (nextLength > 0L) {
        listOf(TextRange(TextOffset(0L), TextOffset(nextLength)))
      } else {
        emptyList()
      }
      EditResult(id, previousVersion, nextVersion, changedRanges)
    }
    publishCommitted(
      CommittedDocumentTransaction(
        documentId = id,
        transactionId = UUID.randomUUID().toString(),
        previousVersion = result.previousVersion,
        newVersion = result.newVersion,
        origin = EditOrigin.UNDO_REDO,
        edits = emptyList(),
        changedRangesAfterCommit = result.changedRanges,
        isFullReplacement = true,
      ),
    )
    publish(result)
    return HistoryOperationResult.Applied(result.newVersion)
  }

  override suspend fun save(): SaveResult {
    val captured = lock.withLock {
      ensureOpen()
      val snapshot = storage.createEditorSnapshot(id, metadata)
      val checkpoint = storage.captureHistoryCheckpoint()
      snapshot to checkpoint
    }
    val snapshot = captured.first
    val checkpoint = captured.second
    val result = try {
      saveHandler.save(snapshot)
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
      throw cancelled
    } catch (failure: Exception) {
      SaveResult.Failed(failure)
    } finally {
      snapshot.close()
    }

    if (result !is SaveResult.Saved) return result
    if (result.version != snapshot.version) {
      return SaveResult.Failed(
        IllegalStateException("Save handler reported ${result.version} for snapshot ${snapshot.version}"),
      )
    }
    lock.withLock {
      if (!closed) {
        storage.markSaved(checkpoint)
        rememberHistoryCheckpointLocked()
      }
    }
    return result
  }

  override fun close() {
    lock.withLock {
      if (closed) return
      closed = true
      listeners.clear()
      committedListeners.clear()
      historyCheckpoints.clear()
      fragmentServer.close()
      storage.close()
    }
  }

  private fun rememberHistoryCheckpointLocked() {
    val checkpoint = storage.captureHistoryCheckpoint()
    historyCheckpoints[DocumentVersion(checkpoint.documentVersion.toLong())] = checkpoint
    val iterator = historyCheckpoints.entries.iterator()
    while (iterator.hasNext()) {
      val entry = iterator.next()
      if (!storage.isHistoryPositionReachable(entry.value.position)) iterator.remove()
    }
  }

  private fun markSaved(version: DocumentVersion): Boolean = lock.withLock {
    ensureOpen()
    val checkpoint = historyCheckpoints[version] ?: return false
    val marked = storage.markSaved(checkpoint)
    if (!marked) historyCheckpoints.remove(version)
    marked
  }

  private fun publishCommitted(transaction: CommittedDocumentTransaction) {
    committedListeners.forEach { listener ->
      try {
        listener.onTransactionCommitted(transaction)
      } catch (_: Exception) {
        // Observers cannot roll back a transaction that is already committed and visible.
      }
    }
  }

  private fun publish(change: EditResult) {
    listeners.forEach { listener ->
      try {
        listener.onDocumentChanged(change)
      } catch (_: Exception) {
        // Observers cannot roll back a transaction that is already committed and visible.
      }
    }
  }

  private fun ensureOpen() {
    check(!closed) { "Editor document is closed" }
  }

  private inner class PieceTreeDocumentHistory(
    initialPolicy: DocumentHistoryPolicy,
  ) : DocumentHistory {
    @Volatile private var currentPolicy = initialPolicy

    override val policy: DocumentHistoryPolicy
      get() = currentPolicy

    override val state: DocumentHistoryState
      get() = lock.withLock {
        ensureOpen()
        val state = storage.historyState
        DocumentHistoryState(
          documentVersion = DocumentVersion(state.documentVersion.toLong()),
          currentPosition = HistoryPosition(state.currentPosition),
          savePointPosition = state.savePointPosition?.let(::HistoryPosition),
          undoStepCount = state.undoStepCount,
          redoStepCount = state.redoStepCount,
          retainedPayloadBytes = state.retainedPayloadBytes,
          retainedStorageBytes = state.retainedStorageBytes,
        )
      }

    override fun updatePolicy(policy: DocumentHistoryPolicy) {
      lock.withLock {
        ensureOpen()
        currentPolicy = policy
        storage.configureHistory(policy)
        rememberHistoryCheckpointLocked()
      }
    }

    override fun beginGroup(label: String): DocumentEditGroup {
      require(label.isNotBlank())
      val baseVersion = lock.withLock {
        ensureOpen()
        DocumentVersion(storage.version.toLong())
      }
      return PieceTreeEditGroup(label, baseVersion)
    }

    override suspend fun undo(): HistoryOperationResult = this@PieceTreeEditorDocument.undo()

    override suspend fun redo(): HistoryOperationResult = this@PieceTreeEditorDocument.redo()

    override fun markSaved(version: DocumentVersion): Boolean =
      this@PieceTreeEditorDocument.markSaved(version)
  }

  private inner class PieceTreeEditGroup(
    override val label: String,
    private val baseVersion: DocumentVersion,
  ) : DocumentEditGroup {
    private val staged = ArrayList<EditTransaction>()
    private var completed = false

    override fun add(transaction: EditTransaction) {
      check(!completed) { "Edit group is already complete" }
      require(transaction.expectedVersion == baseVersion) {
        "Every grouped edit must use the group's base document version"
      }
      staged += transaction
    }

    override fun commit() {
      if (completed) return
      completed = true
      if (staged.isEmpty()) return
      val origins = staged.map { it.origin }.distinct()
      val combined = EditTransaction(
        expectedVersion = baseVersion,
        edits = staged.flatMap { it.edits },
        label = label,
        origin = origins.singleOrNull() ?: EditOrigin.SYSTEM,
      )
      staged.clear()
      when (val result = applyTransaction(combined)) {
        is EditApplyResult.Applied -> Unit
        is EditApplyResult.VersionConflict ->
          throw IllegalStateException("Document changed before edit group commit")
        is EditApplyResult.Rejected ->
          throw IllegalArgumentException(result.reason)
        is EditApplyResult.Failed ->
          throw IllegalStateException("Edit group commit failed", result.cause)
      }
    }

    override fun rollback() {
      if (completed) return
      completed = true
      staged.clear()
    }
  }
}
