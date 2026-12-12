package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Owns the admission and lifetime of immutable snapshots acquired from one document owner.
 *
 * Closing the owner is a one-way admission transition: no new leases may be created, while
 * already-issued leases remain readable until their callers close them. This allows a document
 * owner to release its mutable Piece Tree buffer without invalidating snapshots retained by save,
 * analysis, diff or background consumers.
 *
 * The registry does not own the underlying document storage. The supplied snapshot factory must
 * capture an immutable storage root atomically with its coordinate index. Each returned wrapper
 * owns exactly one such snapshot and releases it exactly once.
 */
class DocumentSnapshotLeaseRegistry(
  private val documentId: DocumentId,
) : AutoCloseable {

  private val lock = ReentrantLock()
  private val leases = LinkedHashSet<LeasedDocumentSnapshot>()
  private var ownerClosed = false

  /** Number of leases whose callers have not yet closed them. */
  val activeLeaseCount: Int
    get() = lock.withLock { leases.size }

  /** Whether the registry has stopped admitting new snapshots. */
  val isOwnerClosed: Boolean
    get() = lock.withLock { ownerClosed }

  /**
   * Captures and registers a snapshot as one admission operation.
   *
   * The factory executes under the registry lock so closeOwner() cannot return between admission
   * and registration. It must be a short, non-blocking snapshot capture operation; decoding and I/O
   * do not belong in this callback.
   */
  fun acquire(snapshotFactory: () -> DocumentSnapshot): DocumentSnapshot = lock.withLock {
    check(!ownerClosed) { "Document snapshot owner is closed" }
    val snapshot = snapshotFactory()
    if (snapshot.documentId != documentId) {
      snapshot.close()
      throw IllegalArgumentException(
        "Snapshot belongs to ${snapshot.documentId}, expected $documentId",
      )
    }

    LeasedDocumentSnapshot(snapshot, ::release).also(leases::add)
  }

  /**
   * Stops new lease acquisition without invalidating snapshots already returned to callers.
   *
   * The registry remains reachable through outstanding lease callbacks and becomes quiescent
   * after the final lease is closed. This method is idempotent.
   */
  fun closeOwner() {
    lock.withLock { ownerClosed = true }
  }

  /** Alias for owner shutdown; outstanding snapshot leases remain valid. */
  override fun close() = closeOwner()

  private fun release(lease: LeasedDocumentSnapshot) {
    lock.withLock { leases.remove(lease) }
  }

  private class LeasedDocumentSnapshot(
    private val delegate: DocumentSnapshot,
    private val onClosed: (LeasedDocumentSnapshot) -> Unit,
  ) : DocumentSnapshot {
    private val lock = ReentrantLock()
    private var closed = false
    private var delegateClosed = false
    private var activeOperations = 0

    override val documentId: DocumentId
      get() = withSnapshot { it.documentId }

    override val version
      get() = withSnapshot { it.version }

    override val byteLength: Long
      get() = withSnapshot { it.byteLength }

    override val lineCount: Long
      get() = withSnapshot { it.lineCount }

    override val metadata
      get() = withSnapshot { it.metadata }

    override suspend fun readBounded(range: TextRange, maxBytes: Int) =
      withSnapshotSuspending { it.readBounded(range, maxBytes) }

    override suspend fun offsetAt(coordinate: TextCoordinate): TextOffset =
      withSnapshotSuspending { it.offsetAt(coordinate) }

    override suspend fun coordinateAt(
      offset: TextOffset,
      encoding: TextCoordinateEncoding,
    ): TextCoordinate = withSnapshotSuspending { it.coordinateAt(offset, encoding) }

    override fun close() {
      val releaseDelegate = lock.withLock {
        if (closed) return
        closed = true
        takeDelegateForCloseIfIdle()
      }
      onClosed(this)
      releaseDelegate?.close()
    }

    private fun beginOperation(): DocumentSnapshot = lock.withLock {
      check(!closed) { "Document snapshot lease is closed" }
      activeOperations = Math.addExact(activeOperations, 1)
      delegate
    }

    private fun endOperation() {
      val releaseDelegate = lock.withLock {
        check(activeOperations > 0) { "Snapshot lease operation accounting underflow" }
        activeOperations--
        takeDelegateForCloseIfIdle()
      }
      releaseDelegate?.close()
    }

    private fun takeDelegateForCloseIfIdle(): DocumentSnapshot? {
      if (!closed || activeOperations != 0 || delegateClosed) return null
      delegateClosed = true
      return delegate
    }

    private fun <T> withSnapshot(block: (DocumentSnapshot) -> T): T {
      val snapshot = beginOperation()
      try {
        return block(snapshot)
      } finally {
        endOperation()
      }
    }

    private suspend fun <T> withSnapshotSuspending(
      block: suspend (DocumentSnapshot) -> T,
    ): T {
      val snapshot = beginOperation()
      try {
        return block(snapshot)
      } finally {
        endOperation()
      }
    }
  }
}
