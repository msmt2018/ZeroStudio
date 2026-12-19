package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.contracts.common.DocumentId

/** Runtime-owned registry of one bounded delta stream per open logical Document. */
public class DocumentStreamRegistry {
  private val stateLock = Any()
  private val streams = HashMap<DocumentId, DocumentChangeStream>()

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
   * A new stream generation is required; an old generation is never reopened in place.
   */
  public suspend fun replace(
    documentId: DocumentId,
    replacement: DocumentChangeStream,
    policy: DocumentStreamClosePolicy,
    onRetiring: suspend (DocumentChangeStream) -> Unit,
  ): Boolean {
    require(replacement.documentId == documentId)
    val current =
      synchronized(stateLock) {
        check(replacement.state.value.lifecycle == DocumentStreamLifecycle.OPEN)
        val existing = streams[documentId]
        if (existing == null) {
          streams[documentId] = replacement
          return true
        }
        require(replacement.streamGeneration > existing.streamGeneration) {
          "A replacement stream must use a strictly newer generation"
        }
        existing
      }

    onRetiring(current)
    current.close(policy)

    // Commit only if this operation still owns the exact entry it retired. Never
    // fall back to putIfAbsent: another registration/replacement may have won.
    return synchronized(stateLock) {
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
  ): Boolean {
    val stream = synchronized(stateLock) { streams[documentId] } ?: return true
    val drained = stream.close(policy)
    synchronized(stateLock) {
      if (
        stream.state.value.lifecycle == DocumentStreamLifecycle.CLOSED &&
        streams[documentId] === stream
      ) {
        streams.remove(documentId)
      }
    }
    return drained
  }

  public fun size(): Int = synchronized(stateLock) { streams.size }
}
