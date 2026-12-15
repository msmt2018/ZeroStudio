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
import kotlinx.coroutines.flow.Flow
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
 * provided: a new collector must present a snapshot cursor equal to the current committed cursor.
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
    DocumentConsumerRegistration(this, subscriptionId, cursor)
  }

  public fun events(registration: DocumentConsumerRegistration): Flow<DocumentChange> =
    messages.asSharedFlow()
      .onSubscription { attach(registration) }
      .takeWhile { it !is DocumentStreamMessage.Closed }
      .transform { message ->
        if (message is DocumentStreamMessage.Batch) {
          message.value.changes.forEach { change ->
            if (change.sequence > registration.cursor.sequence) emit(change)
          }
        }
      }
      .onCompletion { detach(registration) }

  public fun acknowledge(
    registration: DocumentConsumerRegistration,
    change: DocumentChange,
  ) {
    synchronized(stateLock) {
      check(activeConsumers[registration.subscriptionId] === registration) {
        "Consumer registration is not active on this stream"
      }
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
      if (mutableState.value.laggingSubscriberCount == 0) {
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
    val markedClosing =
      withTimeoutOrNull(config.closeTimeoutMillis) {
        publishMutex.withLock {
          synchronized(stateLock) {
            if (mutableState.value.lifecycle != DocumentStreamLifecycle.OPEN) {
              false
            } else {
              mutableState.value =
                mutableState.value.copy(lifecycle = DocumentStreamLifecycle.CLOSING)
              true
            }
          }
        }
      } ?: return false
    if (!markedClosing) return true

    val closeEmitted =
      when (policy) {
        DocumentStreamClosePolicy.DRAIN ->
          withTimeoutOrNull(config.closeTimeoutMillis) {
            messages.emit(DocumentStreamMessage.Closed)
            true
          } ?: false
        DocumentStreamClosePolicy.IMMEDIATE ->
          messages.tryEmit(DocumentStreamMessage.Closed)
      }

    val drained =
      if (policy == DocumentStreamClosePolicy.DRAIN && closeEmitted) {
        withTimeoutOrNull(config.closeTimeoutMillis) {
          mutableState.first { it.activeSubscriberCount == 0 }
          true
        } ?: false
      } else {
        false
      }

    synchronized(stateLock) {
      mutableState.value = mutableState.value.copy(lifecycle = DocumentStreamLifecycle.CLOSED)
    }
    return drained || policy == DocumentStreamClosePolicy.IMMEDIATE
  }

  private fun attach(registration: DocumentConsumerRegistration) {
    synchronized(stateLock) {
      check(mutableState.value.lifecycle == DocumentStreamLifecycle.OPEN) {
        "Document stream is closing"
      }
      check(registration.owner === this) {
        "Consumer registration belongs to a different stream"
      }
      check(
        registration.cursor.revision == mutableState.value.lastCommittedRevision &&
          registration.cursor.sequence == mutableState.value.lastCommittedSequence,
      ) {
        "Consumer cursor is stale; acquire a new snapshot before subscribing"
      }
      check(activeConsumers.putIfAbsent(registration.subscriptionId, registration) == null) {
        "Subscription ID is already active on this document stream"
      }
      refreshSubscriberCounts()
    }
  }

  private fun detach(registration: DocumentConsumerRegistration) {
    synchronized(stateLock) {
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
    val lagging =
      activeConsumers.values.count {
        it.cursor.sequence < current.lastCommittedSequence ||
          it.cursor.revision < current.lastCommittedRevision
      }
    mutableState.value =
      current.copy(
        activeSubscriberCount = activeConsumers.size,
        laggingSubscriberCount = lagging,
        requiresSnapshotForAllConsumers =
          if (activeConsumers.isNotEmpty() && lagging == 0) false
          else current.requiresSnapshotForAllConsumers,
      )
  }
}
