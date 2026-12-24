package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentConsumerId
import com.zerostudio.idea.flow.event.editor.processor.ConsumerRevisionState
import com.zerostudio.idea.flow.event.editor.processor.DocumentChangeApplier
import com.zerostudio.idea.flow.event.editor.recovery.DocumentSnapshotInstaller
import com.zerostudio.idea.flow.event.editor.stream.DocumentConsumerCursor
import com.zerostudio.idea.flow.event.editor.stream.DocumentConsumerRegistration
import com.zerostudio.idea.flow.event.editor.stream.EditorStreamHandle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Runtime owner for consumer projection lifecycles on one or more document streams.
 *
 * The caller supplies the projection's atomic applier and snapshot installer. This class owns
 * stream registration, journal replay/snapshot recovery orchestration and collector teardown;
 * it does not own document bytes or duplicate EditorSession state.
 */
public class EditorDocumentConsumerRuntime(
  private val ownerScope: CoroutineScope,
  private val config: EditorDocumentConsumerRuntimeConfig =
    EditorDocumentConsumerRuntimeConfig(),
  private val onFailure: (DocumentConsumerId, Throwable) -> Unit = { _, _ -> },
) {
  private val lifecycleMutex = Mutex()
  private val sessions = ConcurrentHashMap<DocumentConsumerId, EditorDocumentConsumerSession>()

  /**
   * Attaches a projection whose installed snapshot exactly matches the producer stream head.
   * A stale initial cursor is rejected rather than silently rebased.
   */
  public suspend fun attach(
    producer: EditorDocumentStreamSession,
    initialState: ConsumerRevisionState,
    applier: DocumentChangeApplier,
    snapshotInstaller: DocumentSnapshotInstaller,
  ): EditorDocumentConsumerSession = lifecycleMutex.withLock {
    val stream = producer.stream
    require(initialState.syncState == com.zerostudio.idea.flow.event.editor.processor.ConsumerSyncState.SYNCHRONIZED)
    require(initialState.documentId == stream.documentId)
    require(initialState.streamGeneration == stream.streamGeneration)
    require(initialState.revision == stream.state.value.lastCommittedRevision)
    require(initialState.sequence == stream.state.value.lastCommittedSequence)

    val consumerId = DocumentConsumerId(UUID.randomUUID().toString())
    val registration = stream.registerConsumer(
      subscriptionId = consumerId,
      cursor = initialState.toStreamCursor(),
    )
    try {
      val processor = com.zerostudio.idea.flow.event.editor.processor.DocumentChangeProcessor(
        initialState = initialState,
        applier = applier,
      )
      val recovery = EditorDocumentConsumerRecovery(
        producer = producer,
        registration = registration,
        processor = processor,
        stream = stream,
        snapshotInstaller = snapshotInstaller,
        config = config,
      )
      val handle = EditorStreamHandle(
        stream = stream,
        registration = registration,
        processor = processor,
        ownerScope = ownerScope,
        onRecoveryRequired = recovery::recover,
      )
      val session = EditorDocumentConsumerSession(
        consumerId = consumerId,
        processor = processor,
        registration = registration,
        stream = stream,
        handle = handle,
        journalDurability = producer.journal?.durability,
      )
      sessions[consumerId] = session
      handle.job.invokeOnCompletion { failure ->
        when {
          failure != null && failure !is CancellationException ->
            runCatching { onFailure(consumerId, failure) }
          failure == null &&
            producer.stream.state.value.lifecycle ==
              com.zerostudio.idea.flow.event.editor.stream.DocumentStreamLifecycle.OPEN ->
            runCatching {
              onFailure(
                consumerId,
                IllegalStateException(
                  "Consumer collection stopped while its producer stream remained open",
                ),
              )
            }
        }
      }
      session
    } catch (failure: Throwable) {
      // unregisterConsumer is idempotent for an unattached/detached registration and is the
      // public lifecycle boundary; do not inspect the stream's internal attachment flag here.
      runCatching { stream.unregisterConsumer(registration) }
      throw failure
    }
  }

  public fun get(consumerId: DocumentConsumerId): EditorDocumentConsumerSession? =
    sessions[consumerId]

  public fun sessionsFor(documentId: DocumentId): List<EditorDocumentConsumerSession> =
    sessions.values
      .filter { it.registration.cursor.documentId == documentId }
      .sortedBy { it.consumerId.value }

  public suspend fun close(consumerId: DocumentConsumerId): Boolean =
    lifecycleMutex.withLock {
      val session = sessions.remove(consumerId) ?: return@withLock true
      withContext(NonCancellable) { session.closeAndJoin() }
      true
    }

  public suspend fun closeAll(): Map<DocumentConsumerId, Boolean> =
    withContext(NonCancellable) {
      lifecycleMutex.withLock {
        val result = LinkedHashMap<DocumentConsumerId, Boolean>(sessions.size)
        sessions.keys.sortedBy { it.value }.forEach { id ->
          val session = sessions.remove(id) ?: return@forEach
          result[id] = try {
            session.closeAndJoin()
            true
          } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
            runCatching { onFailure(id, failure) }
            false
          }
        }
        result
      }
    }

  private fun ConsumerRevisionState.toStreamCursor(): DocumentConsumerCursor =
    DocumentConsumerCursor(
      documentId = documentId,
      streamGeneration = streamGeneration,
      revision = revision,
      sequence = sequence,
      lastTransactionId = lastTransactionId,
    )
}
