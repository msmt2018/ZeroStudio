package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.SubscriptionId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration
import com.zerostudio.idea.flow.event.editor.model.DocumentChange
import com.zerostudio.idea.flow.event.editor.model.DocumentChangeBatch
import com.zerostudio.idea.flow.event.editor.journal.JournalAppendRejection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.first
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
 */
public class DocumentChangeStream(
  public val documentId: DocumentId,
  public val streamGeneration: StreamGeneration,
  initialRevision: DocumentRevision,
  initialSequence: DocumentSequence,
  public val config: DocumentStreamConfig = DocumentStreamConfig(),
) {
  private val mutex = Mutex()
  private val messages = MutableSharedFlow<DocumentStreamMessage>(
    replay = 0,
    extraBufferCapacity = config.bufferCapacity,
  )
  private val activeConsumers = ConcurrentHashMap<SubscriptionId, DocumentConsumerRegistration>()
  private val mutableState = kotlinx.coroutines.flow.MutableStateFlow(
    DocumentStreamState(
      documentId = documentId,
      streamGeneration = streamGeneration,
      lastCommittedRevision = initialRevision,
      lastCommittedSequence = initialSequence,
    ),
  )

  public val state: StateFlow<DocumentStreamState> = mutableState.asStateFlow()

  public suspend fun registerConsumer(
    subscriptionId: SubscriptionId,
    cursor: DocumentConsumerCursor,
  ): DocumentConsumerRegistration = mutex.withLock {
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
          message.value.changes.forEach { emit(it) }
        }
      }
      .onCompletion { detach(registration) }

  public suspend fun acknowledge(
    registration: DocumentConsumerRegistration,
    change: DocumentChange,
  ) {
    mutex.withLock {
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
  public suspend fun rebaseConsumer(
    registration: DocumentConsumerRegistration,
    cursor: DocumentConsumerCursor,
  ) {
    mutex.withLock {
      check(activeConsumers[registration.subscriptionId] === registration) {
        "Consumer registration is not active on this stream"
      }
      require(cursor.documentId == documentId && cursor.streamGeneration == streamGeneration)
      require(cursor.revision == mutableState.value.lastCommittedRevision &&
        cursor.sequence == mutableState.value.lastCommittedSequence) {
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
    mutex.withLock {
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

  public suspend fun publish(batch: DocumentChangeBatch): DocumentStreamPublishResult =
    mutex.withLock {
      validateNextBatch(batch)
      advanceCommittedCursor(batch)
      refreshSubscriberCounts()
      if (activeConsumers.isEmpty()) {
        incrementNoSubscriberCount()
        return@withLock DocumentStreamPublishResult.NoSubscribers
      }
      if (mutableState.value.requiresSnapshotForAllConsumers) {
        return@withLock DocumentStreamPublishResult.ConsumersRequireSnapshot
      }
      try {
        messages.emit(DocumentStreamMessage.Batch(batch))
      } catch (cancelled: CancellationException) {
        mutableState.value =
          mutableState.value.copy(requiresSnapshotForAllConsumers = true)
        throw cancelled
      }
      refreshSubscriberCounts()
      DocumentStreamPublishResult.Published
    }

  public fun tryPublish(batch: DocumentChangeBatch): DocumentStreamPublishResult {
    if (!mutex.tryLock()) return DocumentStreamPublishResult.ConcurrentPublisher
    try {
      validateNextBatch(batch)
      advanceCommittedCursor(batch)
      if (activeConsumers.isEmpty()) {
        incrementNoSubscriberCount()
        return DocumentStreamPublishResult.NoSubscribers
      }
      if (mutableState.value.requiresSnapshotForAllConsumers) {
        return DocumentStreamPublishResult.ConsumersRequireSnapshot
      }
      if (!messages.tryEmit(DocumentStreamMessage.Batch(batch))) {
        mutableState.value =
          mutableState.value.copy(
            backpressureCount = mutableState.value.backpressureCount + 1L,
            requiresSnapshotForAllConsumers = true,
          )
        refreshSubscriberCounts()
        return DocumentStreamPublishResult.Backpressured
      }
      refreshSubscriberCounts()
      return DocumentStreamPublishResult.Published
    } finally {
      mutex.unlock()
    }
  }

  public suspend fun close(policy: DocumentStreamClosePolicy): Boolean {
    mutex.withLock {
      if (mutableState.value.lifecycle == DocumentStreamLifecycle.CLOSED) return true
      mutableState.value = mutableState.value.copy(lifecycle = DocumentStreamLifecycle.CLOSING)
    }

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

    mutex.withLock {
      mutableState.value = mutableState.value.copy(lifecycle = DocumentStreamLifecycle.CLOSED)
    }
    return drained || policy == DocumentStreamClosePolicy.IMMEDIATE
  }

  private suspend fun attach(registration: DocumentConsumerRegistration) {
    mutex.withLock {
      check(mutableState.value.lifecycle == DocumentStreamLifecycle.OPEN) {
        "Document stream is closing"
      }
      check(registration.owner === this) {
        "Consumer registration belongs to a different stream"
      }
      check(registration.cursor.revision == mutableState.value.lastCommittedRevision &&
        registration.cursor.sequence == mutableState.value.lastCommittedSequence) {
        "Consumer cursor is stale; acquire a new snapshot before subscribing"
      }
      check(activeConsumers.putIfAbsent(registration.subscriptionId, registration) == null) {
        "Subscription ID is already active on this document stream"
      }
      refreshSubscriberCounts()
    }
  }

  private suspend fun detach(registration: DocumentConsumerRegistration) {
    mutex.withLock {
      activeConsumers.remove(registration.subscriptionId, registration)
      refreshSubscriberCounts()
    }
  }

  private fun validateNextBatch(batch: DocumentChangeBatch) {
    val current = mutableState.value
    check(current.lifecycle == DocumentStreamLifecycle.OPEN) { "Document stream is not open" }
    require(batch.inlinePayloadBytes <= config.maxBatchBytes) {
      "Batch exceeds the configured per-stream payload budget"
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
