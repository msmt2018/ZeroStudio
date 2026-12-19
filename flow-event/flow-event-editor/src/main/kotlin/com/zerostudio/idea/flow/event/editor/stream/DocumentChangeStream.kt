package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentConsumerId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration
import com.zerostudio.idea.flow.event.editor.journal.JournalAppendRejection
import com.zerostudio.idea.flow.event.editor.model.DocumentChange
import com.zerostudio.idea.flow.event.editor.model.DocumentChangeBatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

public sealed interface DocumentStreamPublishResult {
  public data object Published : DocumentStreamPublishResult
  public data object NoSubscribers : DocumentStreamPublishResult
  public data object Backpressured : DocumentStreamPublishResult
  public data object ConcurrentPublisher : DocumentStreamPublishResult
  public data object ConsumersRequireSnapshot : DocumentStreamPublishResult
  public data object JournalAppendRequiresSuspend : DocumentStreamPublishResult
  public data class JournalRejected(val reason: JournalAppendRejection) : DocumentStreamPublishResult
}

private sealed interface DocumentStreamMessage {
  data class Batch(val value: DocumentChangeBatch) : DocumentStreamMessage
  data object Closed : DocumentStreamMessage
}

/**
 * Bounded per-document ordered delta stream.
 *
 * One SharedFlow buffer is shared by all collectors; this intentionally applies backpressure from
 * the slowest collector rather than allocating one unbounded queue per subscriber. No replay is
 * provided: registration reserves its cursor before collection starts. If the stream head advances
 * before attachment, the reservation is marked behind and must complete snapshot recovery before
 * the collector can resume.
 *
 * Producer serialization is separate from the short state lock. The state lock is never held while
 * SharedFlow.emit suspends, allowing consumers to acknowledge and release buffer pressure.
 */
public class DocumentChangeStream(
  public val documentId: DocumentId,
  public val streamGeneration: StreamGeneration,
  initialRevision: DocumentRevision,
  initialSequence: DocumentSequence,
  public val config: DocumentStreamConfig = DocumentStreamConfig(),
) {
  private val publishMutex = Mutex()
  private val stateLock = Any()
  // Lifecycle completion is independent of the bounded, lossy SharedFlow data buffer.
  private val closedSignal = CompletableDeferred<Unit>()
  private val closeResult = CompletableDeferred<Boolean>()
  private val messages = MutableSharedFlow<DocumentStreamMessage>(
    replay = 0,
    extraBufferCapacity = config.bufferCapacity,
  )
  private val activeConsumers = ConcurrentHashMap<DocumentConsumerId, DocumentConsumerRegistration>()
  private val mutableState = kotlinx.coroutines.flow.MutableStateFlow(
    DocumentStreamState(
      documentId = documentId,
      streamGeneration = streamGeneration,
      lastCommittedRevision = initialRevision,
      lastCommittedSequence = initialSequence,
    ),
  )

  public val state: StateFlow<DocumentStreamState> = mutableState.asStateFlow()

  public fun registerConsumer(
    subscriptionId: DocumentConsumerId,
    cursor: DocumentConsumerCursor,
  ): DocumentConsumerRegistration = synchronized(stateLock) {
    require(cursor.documentId == documentId)
    require(cursor.streamGeneration == streamGeneration)
    require(cursor.revision == mutableState.value.lastCommittedRevision)
    require(cursor.sequence == mutableState.value.lastCommittedSequence)
    check(mutableState.value.lifecycle == DocumentStreamLifecycle.OPEN)
    val registration = DocumentConsumerRegistration(this, subscriptionId, cursor)
    check(activeConsumers.putIfAbsent(subscriptionId, registration) == null) {
      "Subscription ID is already registered on this document stream"
    }
    refreshSubscriberCounts()
    registration
  }

  public fun events(registration: DocumentConsumerRegistration): Flow<DocumentChange> =
    merge(
      messages.asSharedFlow().onSubscription { attach(registration) },
      flow {
        closedSignal.await()
        emit(DocumentStreamMessage.Closed)
      },
    )
      // Do not create an extra per-collector batch backlog outside the configured SharedFlow budget.
      .buffer(0)
      .takeWhile { it !is DocumentStreamMessage.Closed }
      .transform { message ->
        if (message is DocumentStreamMessage.Batch) {
          message.value.changes.forEach { change ->
            if (change.sequence > registration.cursor.sequence) emit(change)
          }
        }
      }
      .onCompletion { detach(registration) }

  /**
   * Releases a registration whose collector never attached or has already completed.
   * A collecting registration must detach through the Flow completion path first.
   */
  public fun unregisterConsumer(registration: DocumentConsumerRegistration): Boolean =
    synchronized(stateLock) {
      check(registration.owner === this) {
        "Consumer registration belongs to a different stream"
      }
      check(!registration.isAttached) {
        "A collecting consumer must detach through its Flow completion path"
      }
      val removed = activeConsumers.remove(registration.subscriptionId, registration)
      if (removed) {
        registration.markDetached()
        refreshSubscriberCounts()
      }
      removed
    }

  public fun acknowledge(
    registration: DocumentConsumerRegistration,
    change: DocumentChange,
  ) {
    synchronized(stateLock) {
      check(activeConsumers[registration.subscriptionId] === registration) {
        "Consumer registration is not active on this stream"
      }
      check(registration.isAttached) { "Consumer registration is not attached" }
      val cursor = registration.cursor
      require(change.documentId == documentId && change.streamGeneration == streamGeneration)
      require(change.sequence == cursor.sequence.next()) {
        "Consumer acknowledgement sequence is not contiguous"
      }
      require(change.beforeRevision == cursor.revision) {
        "Consumer acknowledgement revision is not contiguous"
      }
      require(change.sequence <= mutableState.value.lastCommittedSequence) {
        "Consumer cannot acknowledge a transaction that has not been committed to this stream"
      }
      require(change.afterRevision <= mutableState.value.lastCommittedRevision) {
        "Consumer acknowledgement revision is ahead of the stream head"
      }
      registration.updateCursor(
        DocumentConsumerCursor(
          documentId = documentId,
          streamGeneration = streamGeneration,
          revision = change.afterRevision,
          sequence = change.sequence,
          lastTransactionId = change.transactionId,
        ),
      )
      refreshSubscriberCounts()
    }
  }

  /** Moves an active consumer cursor to a snapshot that exactly matches the stream head. */
  public fun rebaseConsumer(
    registration: DocumentConsumerRegistration,
    cursor: DocumentConsumerCursor,
  ) {
    synchronized(stateLock) {
      check(activeConsumers[registration.subscriptionId] === registration) {
        "Consumer registration is not active on this stream"
      }
      require(cursor.documentId == documentId && cursor.streamGeneration == streamGeneration)
      require(
        cursor.revision == mutableState.value.lastCommittedRevision &&
          cursor.sequence == mutableState.value.lastCommittedSequence,
      ) {
        "Snapshot cursor is behind or ahead of the current stream head; resnapshot is required"
      }
      registration.updateCursor(cursor)
      refreshSubscriberCounts()
      if (
        mutableState.value.laggingSubscriberCount == 0 &&
          mutableState.value.pendingSubscriberCount == 0
      ) {
        mutableState.value =
          mutableState.value.copy(requiresSnapshotForAllConsumers = false)
      }
    }
  }

  /** Records an already-committed batch that cannot be delivered or journaled. */
  public suspend fun recordCommittedWithoutDelivery(
    batch: DocumentChangeBatch,
    journalFailure: Boolean,
  ) {
    publishMutex.withLock {
      synchronized(stateLock) {
        validateNextBatch(batch)
        advanceCommittedCursor(batch)
        mutableState.value =
          mutableState.value.copy(
            requiresSnapshotForAllConsumers = true,
            journalFailureCount =
              mutableState.value.journalFailureCount + if (journalFailure) 1L else 0L,
          )
        refreshSubscriberCounts()
      }
    }
  }

  public suspend fun publish(batch: DocumentChangeBatch): DocumentStreamPublishResult =
    publishMutex.withLock {
      val earlyResult =
        synchronized(stateLock) {
          validateNextBatch(batch)
          advanceCommittedCursor(batch)
          refreshSubscriberCounts()
          when {
            activeConsumers.isEmpty() -> {
              incrementNoSubscriberCount()
              DocumentStreamPublishResult.NoSubscribers
            }
            mutableState.value.pendingSubscriberCount > 0 ||
              mutableState.value.requiresSnapshotForAllConsumers ->
              DocumentStreamPublishResult.ConsumersRequireSnapshot
            else -> null
          }
        }
      if (earlyResult != null) return@withLock earlyResult

      try {
        messages.emit(DocumentStreamMessage.Batch(batch))
      } catch (cancelled: CancellationException) {
        synchronized(stateLock) {
          mutableState.value =
            mutableState.value.copy(requiresSnapshotForAllConsumers = true)
          refreshSubscriberCounts()
        }
        throw cancelled
      }
      synchronized(stateLock) { refreshSubscriberCounts() }
      DocumentStreamPublishResult.Published
    }

  public fun tryPublish(batch: DocumentChangeBatch): DocumentStreamPublishResult {
    if (!publishMutex.tryLock()) return DocumentStreamPublishResult.ConcurrentPublisher
    try {
      val earlyResult =
        synchronized(stateLock) {
          validateNextBatch(batch)
          advanceCommittedCursor(batch)
          refreshSubscriberCounts()
          when {
            activeConsumers.isEmpty() -> {
              incrementNoSubscriberCount()
              DocumentStreamPublishResult.NoSubscribers
            }
            mutableState.value.pendingSubscriberCount > 0 ||
              mutableState.value.requiresSnapshotForAllConsumers ->
              DocumentStreamPublishResult.ConsumersRequireSnapshot
            else -> null
          }
        }
      if (earlyResult != null) return earlyResult

      if (!messages.tryEmit(DocumentStreamMessage.Batch(batch))) {
        synchronized(stateLock) {
          mutableState.value =
            mutableState.value.copy(
              backpressureCount = mutableState.value.backpressureCount + 1L,
              requiresSnapshotForAllConsumers = true,
            )
          refreshSubscriberCounts()
        }
        return DocumentStreamPublishResult.Backpressured
      }
      synchronized(stateLock) { refreshSubscriberCounts() }
      return DocumentStreamPublishResult.Published
    } finally {
      publishMutex.unlock()
    }
  }

  public suspend fun close(policy: DocumentStreamClosePolicy): Boolean {
    val ownsClose = synchronized(stateLock) {
      if (mutableState.value.lifecycle != DocumentStreamLifecycle.OPEN) {
        false
      } else {
        mutableState.value =
          mutableState.value.copy(lifecycle = DocumentStreamLifecycle.CLOSING)
        // Reservations that never attached cannot consume a close marker.
        activeConsumers.values.filterNot { it.isAttached }.forEach { registration ->
          activeConsumers.remove(registration.subscriptionId, registration)
          registration.markDetached()
        }
        refreshSubscriberCounts()
        true
      }
    }

    if (!ownsClose) return closeResult.await()

    // Lifecycle ownership is established before waiting for an in-flight publisher. IMMEDIATE
    // closure signals collectors first, which releases a publisher suspended by SharedFlow
    // backpressure instead of waiting behind that publisher's mutex.
    return withContext(NonCancellable) {
      if (policy == DocumentStreamClosePolicy.IMMEDIATE) {
        closedSignal.complete(Unit)
        messages.tryEmit(DocumentStreamMessage.Closed)
      }

      val closeEmitted =
        if (policy == DocumentStreamClosePolicy.DRAIN) {
          withTimeoutOrNull(config.closeTimeoutMillis) {
            publishMutex.withLock {
              // The lock orders the terminal marker after any publish already in flight.
              messages.emit(DocumentStreamMessage.Closed)
            }
            true
          } ?: false
        } else {
          true
        }

      val drained =
        if (policy == DocumentStreamClosePolicy.DRAIN && closeEmitted) {
          withTimeoutOrNull(config.closeTimeoutMillis) {
            mutableState.first {
              it.activeSubscriberCount == 0 && it.pendingSubscriberCount == 0
            }
            true
          } ?: false
        } else {
          false
        }

      // Even a timed-out drain must become terminal. The independent signal prevents collectors
      // from being stranded when the bounded SharedFlow cannot accept its close marker.
      closedSignal.complete(Unit)
      synchronized(stateLock) {
        activeConsumers.values.filterNot { it.isAttached }.forEach { registration ->
          activeConsumers.remove(registration.subscriptionId, registration)
          registration.markDetached()
        }
        refreshSubscriberCounts()
        mutableState.value = mutableState.value.copy(lifecycle = DocumentStreamLifecycle.CLOSED)
      }

      val result = policy == DocumentStreamClosePolicy.IMMEDIATE || (closeEmitted && drained)
      closeResult.complete(result)
      result
    }
  }

  private fun attach(registration: DocumentConsumerRegistration) {
    synchronized(stateLock) {
      check(mutableState.value.lifecycle == DocumentStreamLifecycle.OPEN) {
        "Document stream is closing"
      }
      check(registration.owner === this) {
        "Consumer registration belongs to a different stream"
      }
      check(activeConsumers[registration.subscriptionId] === registration) {
        "Consumer registration is no longer reserved on this stream"
      }
      val cursorAtHead =
        registration.cursor.revision == mutableState.value.lastCommittedRevision &&
          registration.cursor.sequence == mutableState.value.lastCommittedSequence
      check(cursorAtHead || mutableState.value.requiresSnapshotForAllConsumers) {
        "Consumer cursor became stale before attachment without a recorded stream gap"
      }
      registration.markAttached()
      refreshSubscriberCounts()
    }
  }

  private fun detach(registration: DocumentConsumerRegistration) {
    synchronized(stateLock) {
      registration.markDetached()
      activeConsumers.remove(registration.subscriptionId, registration)
      refreshSubscriberCounts()
    }
  }

  private fun validateNextBatch(batch: DocumentChangeBatch) {
    val current = mutableState.value
    check(current.lifecycle == DocumentStreamLifecycle.OPEN) { "Document stream is not open" }
    require(batch.inlinePayloadBytes <= config.maxInlineBatchBytes) {
      "Batch exceeds the configured per-stream inline payload budget"
    }
    require(batch.editDescriptorCount + batch.changedRangeCount <= config.maxBatchStructuralItems) {
      "Batch exceeds the configured per-stream structural-item budget"
    }
    val first = batch.changes.first()
    check(first.documentId == documentId) { "Batch belongs to a different document" }
    check(first.streamGeneration == streamGeneration) { "Batch belongs to a different stream generation" }
    check(first.beforeRevision == current.lastCommittedRevision) {
      "Batch base revision does not match the stream cursor"
    }
    check(first.sequence == current.lastCommittedSequence.next()) {
      "Batch sequence does not continue the stream cursor"
    }
  }

  private fun advanceCommittedCursor(batch: DocumentChangeBatch) {
    val last = batch.changes.last()
    mutableState.value =
      mutableState.value.copy(
        lastCommittedRevision = last.afterRevision,
        lastCommittedSequence = last.sequence,
      )
  }

  private fun incrementNoSubscriberCount() {
    mutableState.value =
      mutableState.value.copy(
        noSubscriberPublishCount = mutableState.value.noSubscriberPublishCount + 1L,
      )
  }

  private fun refreshSubscriberCounts() {
    val current = mutableState.value
    val active = activeConsumers.values.count { it.isAttached }
    val pending = activeConsumers.size - active
    val lagging =
      activeConsumers.values.count { registration ->
        registration.isAttached &&
          (registration.cursor.sequence < current.lastCommittedSequence ||
            registration.cursor.revision < current.lastCommittedRevision)
      }
    val pendingBehind =
      activeConsumers.values.any { registration ->
        !registration.isAttached &&
          (registration.cursor.sequence < current.lastCommittedSequence ||
            registration.cursor.revision < current.lastCommittedRevision)
      }
    val requiresSnapshot =
      when {
        pendingBehind -> true
        active > 0 && pending == 0 && lagging == 0 -> false
        else -> current.requiresSnapshotForAllConsumers
      }
    mutableState.value =
      current.copy(
        activeSubscriberCount = active,
        pendingSubscriberCount = pending,
        laggingSubscriberCount = lagging,
        requiresSnapshotForAllConsumers = requiresSnapshot,
      )
  }
}
