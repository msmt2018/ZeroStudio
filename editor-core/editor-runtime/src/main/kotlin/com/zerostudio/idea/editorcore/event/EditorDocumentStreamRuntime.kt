package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.ProjectId
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration
import com.zerostudio.idea.flow.event.editor.journal.DocumentChangeJournal
import com.zerostudio.idea.flow.event.editor.stream.DocumentChangeDispatcher
import com.zerostudio.idea.flow.event.editor.stream.DocumentChangeStream
import com.zerostudio.idea.flow.event.editor.stream.DocumentStreamClosePolicy
import com.zerostudio.idea.flow.event.editor.stream.DocumentStreamPublishResult
import com.zerostudio.idea.flow.event.editor.stream.DocumentStreamRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Runtime owner for the complete EditorDocument -> committed Flow Event producer lifecycle.
 *
 * It allocates producer generations, seeds streams from the callback source's initial cursor,
 * constructs dispatchers, registers/replaces streams and tears down producer jobs. It does not
 * create consumer projections or claim Journal durability.
 */
public class EditorDocumentStreamRuntime(
  private val ownerScope: CoroutineScope,
  private val generationAllocator: DocumentStreamGenerationAllocator =
    DocumentStreamGenerationAllocator(),
  private val config: EditorDocumentStreamRuntimeConfig =
    EditorDocumentStreamRuntimeConfig(),
  private val journalFactory: EditorDocumentJournalFactory? = null,
  private val streamRegistry: DocumentStreamRegistry = DocumentStreamRegistry(),
  private val onDispatchResult: suspend (DocumentId, DocumentStreamPublishResult) -> Unit = { _, _ -> },
  private val onFailure: (DocumentId, Throwable) -> Unit = { _, _ -> },
) {
  private data class PreparedProducer(
    val source: EditorDocumentCommittedTransactionSource,
    val stream: DocumentChangeStream,
    val dispatcher: DocumentChangeDispatcher,
    val journal: DocumentChangeJournal?,
    val snapshotProvider: EditorDocumentSnapshotProvider,
  ) {
    fun abandon() {
      var failure: Throwable? = null
      try {
        source.close()
      } catch (caught: Throwable) {
        failure = caught
      }
      try {
        journal?.close()
      } catch (caught: Throwable) {
        if (failure == null) failure = caught
        else if (failure !== caught) failure.addSuppressed(caught)
      }
      failure?.let { throw it }
    }
  }

  private val lifecycleMutex = Mutex()
  private val sessions = ConcurrentHashMap<DocumentId, EditorDocumentStreamSession>()

  /** Opens a document producer. An already-open document must use [replace] explicitly. */
  public suspend fun open(
    document: EditorDocument,
    projectId: ProjectId? = null,
  ): EditorDocumentStreamSession = lifecycleMutex.withLock {
    val documentId = DocumentId(document.id.value)
    check(sessions[documentId] == null && streamRegistry.get(documentId) == null) {
      "A Flow Event producer is already registered for this document"
    }
    val prepared = prepare(document, projectId, previousGeneration = null)
    try {
      streamRegistry.register(prepared.stream)
      val session = activate(documentId, prepared)
      sessions[documentId] = session
      session
    } catch (failure: Throwable) {
      if (streamRegistry.get(documentId) === prepared.stream) {
        runCatching { streamRegistry.close(documentId, DocumentStreamClosePolicy.IMMEDIATE) }
      }
      runCatching { prepared.abandon() }
      throw failure
    }
  }

  /**
   * Replaces the producer lifetime for an already-open logical document.
   * The replacement gets a newer generation and consumers must acquire a fresh snapshot.
   */
  public suspend fun replace(
    document: EditorDocument,
    projectId: ProjectId? = null,
  ): EditorDocumentStreamSession = lifecycleMutex.withLock {
    val documentId = DocumentId(document.id.value)
    val previous = checkNotNull(sessions[documentId]) {
      "Cannot replace a document producer that is not owned by this runtime"
    }
    check(streamRegistry.get(documentId) === previous.stream) {
      "Runtime session and stream registry are out of sync"
    }
    val prepared = prepare(document, projectId, previous.streamGeneration)
    try {
      val replaced = streamRegistry.replace(
        documentId = documentId,
        replacement = prepared.stream,
        policy = DocumentStreamClosePolicy.IMMEDIATE,
        onRetiring = { previous.stopProducerAndJoin() },
      )
      check(replaced) { "The previous document stream could not be retired" }
      previous.closeJournal()
      val session = activate(documentId, prepared)
      sessions[documentId] = session
      session
    } catch (failure: Throwable) {
      if (streamRegistry.get(documentId) === prepared.stream ||
        streamRegistry.get(documentId) === previous.stream
      ) {
        runCatching { streamRegistry.close(documentId, DocumentStreamClosePolicy.IMMEDIATE) }
      }
      runCatching { previous.closeJournal() }
      runCatching { prepared.abandon() }
      sessions.remove(documentId)
      throw failure
    }
  }

  /**
   * Stops the producer, closes the stream and releases its journal.
   * A DRAIN timeout returns false and falls back to explicit IMMEDIATE closure.
   */
  public suspend fun close(
    documentId: DocumentId,
    policy: DocumentStreamClosePolicy = DocumentStreamClosePolicy.DRAIN,
  ): Boolean = lifecycleMutex.withLock {
    val session = sessions[documentId] ?: return@withLock true
    closeSessionLocked(documentId, session, policy)
  }

  /**
   * Closes every owned producer in stable DocumentId order.
   *
   * Cleanup is non-cancellable once started. A failure for one document is reported through
   * [onFailure] and represented as false; it does not prevent teardown of later documents.
   */
  public suspend fun closeAll(
    policy: DocumentStreamClosePolicy = DocumentStreamClosePolicy.DRAIN,
  ): Map<DocumentId, Boolean> = withContext(NonCancellable) {
    lifecycleMutex.withLock {
      val results = LinkedHashMap<DocumentId, Boolean>(sessions.size)
      sessions.keys.sortedBy { it.value }.forEach { documentId ->
        val session = sessions[documentId] ?: return@forEach
        results[documentId] = try {
          closeSessionLocked(documentId, session, policy)
        } catch (failure: Throwable) {
          if (failure is CancellationException) throw failure
          runCatching { onFailure(documentId, failure) }
          false
        }
      }
      results
    }
  }

  private suspend fun closeSessionLocked(
    documentId: DocumentId,
    session: EditorDocumentStreamSession,
    policy: DocumentStreamClosePolicy,
  ): Boolean {
    var drained = false
    var failure: Throwable? = null

    try {
      session.stopProducerAndJoin()
    } catch (caught: Throwable) {
      failure = caught
    }

    withContext(NonCancellable) {
      try {
        drained = streamRegistry.close(documentId, policy)
      } catch (caught: Throwable) {
        failure = combineFailures(failure, caught)
      }

      if (!drained) {
        try {
          streamRegistry.close(documentId, DocumentStreamClosePolicy.IMMEDIATE)
        } catch (caught: Throwable) {
          failure = combineFailures(failure, caught)
        }
      }

      try {
        session.closeJournal()
      } catch (caught: Throwable) {
        failure = combineFailures(failure, caught)
      } finally {
        sessions.remove(documentId, session)
      }
    }

    failure?.let { throw it }
    return drained
  }

  private fun combineFailures(
    current: Throwable?,
    next: Throwable,
  ): Throwable {
    if (current == null) return next
    if (current !== next) current.addSuppressed(next)
    return current
  }

  public fun get(documentId: DocumentId): EditorDocumentStreamSession? = sessions[documentId]

  public val openDocumentCount: Int
    get() = sessions.size

  private fun prepare(
    document: EditorDocument,
    projectId: ProjectId?,
    previousGeneration: StreamGeneration?,
  ): PreparedProducer {
    val generation = generationAllocator.next(previousGeneration)
    val source = EditorDocumentCommittedTransactionSource(
      document = document,
      streamGeneration = generation,
      projectId = projectId,
      bufferCapacity = config.callbackBufferCapacity,
    )
    var journal: DocumentChangeJournal? = null
    try {
      val documentId = DocumentId(document.id.value)
      val stream = DocumentChangeStream(
        documentId = documentId,
        streamGeneration = generation,
        initialRevision = source.initialRevision,
        initialSequence = source.initialSequence,
        config = config.stream,
      )
      journal = journalFactory?.create(
        documentId,
        generation,
        source.initialRevision,
        source.initialSequence,
      )
      return PreparedProducer(
        source = source,
        stream = stream,
        dispatcher = DocumentChangeDispatcher(stream, journal),
        journal = journal,
        snapshotProvider = EditorDocumentSnapshotProvider(document, generation),
      )
    } catch (failure: Throwable) {
      try {
        source.close()
      } catch (cleanupFailure: Throwable) {
        if (failure !== cleanupFailure) failure.addSuppressed(cleanupFailure)
      }
      try {
        journal?.close()
      } catch (cleanupFailure: Throwable) {
        if (failure !== cleanupFailure) failure.addSuppressed(cleanupFailure)
      }
      throw failure
    }
  }

  private fun activate(
    documentId: DocumentId,
    prepared: PreparedProducer,
  ): EditorDocumentStreamSession {
    val binding = EditorDocumentFlowEventBinding(
      source = prepared.source,
      dispatcher = prepared.dispatcher,
      ownerScope = ownerScope,
      onDispatchResult = { result -> onDispatchResult(documentId, result) },
      onFailure = { failure -> onFailure(documentId, failure) },
    )
    return EditorDocumentStreamSession(
      stream = prepared.stream,
      dispatcher = prepared.dispatcher,
      source = prepared.source,
      binding = binding,
      journal = prepared.journal,
      snapshotProviderOwner = prepared.snapshotProvider,
    )
  }
}
