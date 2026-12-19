package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Runtime-owned registry of one bounded delta stream per open logical Document. */
public class DocumentStreamRegistry {
  private val stateLock = Any()
  private val streams = HashMap<DocumentId, DocumentChangeStream>()
  private val operationLocks = HashMap<DocumentId, OperationLock>()

  public fun register(stream: DocumentChangeStream) {
    synchronized(stateLock) {
      check(stream.state.value.lifecycle == DocumentStreamLifecycle.OPEN) {
        "Only an open document stream can be registered"
      }
      check(streams.putIfAbsent(stream.documentId, stream) == null) {
        "A document stream is already registered for this DocumentId"
      }
    }
  }

  /**
   * Replaces a stream after the runtime owner has retired its old collector/subscription jobs.
   * Operations for the same DocumentId are serialized; unrelated documents remain independent.
   */
  public suspend fun replace(
    documentId: DocumentId,
    replacement: DocumentChangeStream,
    policy: DocumentStreamClosePolicy,
    onRetiring: suspend (DocumentChangeStream) -> Unit,
  ): Boolean = withDocumentOperation(documentId) {
    require(replacement.documentId == documentId)
    check(replacement.state.value.lifecycle == DocumentStreamLifecycle.OPEN)

    val current =
      synchronized(stateLock) {
        val existing = streams[documentId]
        if (existing == null) {
          streams[documentId] = replacement
          return@withDocumentOperation true
        }
        require(replacement.streamGeneration > existing.streamGeneration) {
          "A replacement stream must use a strictly newer generation"
        }
        existing
      }

    onRetiring(current)
    current.close(policy)

    synchronized(stateLock) {
      if (
        current.state.value.lifecycle != DocumentStreamLifecycle.CLOSED ||
        streams[documentId] !== current
      ) {
        false
      } else {
        streams[documentId] = replacement
        true
      }
    }
  }

  public fun get(documentId: DocumentId): DocumentChangeStream? =
    synchronized(stateLock) { streams[documentId] }

  public suspend fun close(
    documentId: DocumentId,
    policy: DocumentStreamClosePolicy,
  ): Boolean = withDocumentOperation(documentId) {
    val stream = synchronized(stateLock) { streams[documentId] } ?: return@withDocumentOperation true
    val drained = stream.close(policy)
    synchronized(stateLock) {
      if (
        stream.state.value.lifecycle == DocumentStreamLifecycle.CLOSED &&
        streams[documentId] === stream
      ) {
        streams.remove(documentId)
      }
    }
    drained
  }

  public fun size(): Int = synchronized(stateLock) { streams.size }

  private suspend fun <T> withDocumentOperation(
    documentId: DocumentId,
    operation: suspend () -> T,
  ): T {
    val entry =
      synchronized(stateLock) {
        val current = operationLocks[documentId] ?: OperationLock().also {
          operationLocks[documentId] = it
        }
        current.users++
        current
      }

    try {
      return entry.mutex.withLock { operation() }
    } finally {
      synchronized(stateLock) {
        entry.users--
        check(entry.users >= 0)
        if (entry.users == 0 && !entry.mutex.isLocked) {
          operationLocks.remove(documentId, entry)
        }
      }
    }
  }

  private class OperationLock(
    val mutex: Mutex = Mutex(),
    var users: Int = 0,
  )
}
