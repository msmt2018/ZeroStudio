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
import kotlinx.coroutines.CoroutineScope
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
  ) {
    fun abandon() {
      source.close()
      journal?.close()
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
      runCatching { streamRegistry.close(documentId, DocumentStreamClosePolicy.IMMEDIATE) }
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
      if (streamRegistry.get(documentId) === prepared.stream) {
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
    var drained = false
    try {
      session.stopProducerAndJoin()
      drained = streamRegistry.close(documentId, policy)
    } finally {
      if (!drained) {
        runCatching {
          streamRegistry.close(documentId, DocumentStreamClosePolicy.IMMEDIATE)
        }
      }
      session.closeJournal()
      sessions.remove(documentId)
    }
    drained
  }

  /** Closes all owned producers in stable DocumentId order. */
  public suspend fun closeAll(
    policy: DocumentStreamClosePolicy = DocumentStreamClosePolicy.DRAIN,
  ): Map<DocumentId, Boolean> = lifecycleMutex.withLock {
    val results = LinkedHashMap<DocumentId, Boolean>(sessions.size)
    sessions.keys.sortedBy { it.value }.forEach { documentId ->
      val session = sessions[documentId] ?: return@forEach
      var drained = false
      try {
        session.stopProducerAndJoin()
        drained = streamRegistry.close(documentId, policy)
      } finally {
        if (!drained) {
          runCatching {
            streamRegistry.close(documentId, DocumentStreamClosePolicy.IMMEDIATE)
          }
        }
        session.closeJournal()
        sessions.remove(documentId)
      }
      results[documentId] = drained
    }
    results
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
    try {
      val documentId = DocumentId(document.id.value)
      val stream = DocumentChangeStream(
        documentId = documentId,
        streamGeneration = generation,
        initialRevision = source.initialRevision,
        initialSequence = source.initialSequence,
        config = config.stream,
      )
      val journal = journalFactory?.create(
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
      )
    } catch (failure: Throwable) {
      source.close()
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
    )
  }
}
