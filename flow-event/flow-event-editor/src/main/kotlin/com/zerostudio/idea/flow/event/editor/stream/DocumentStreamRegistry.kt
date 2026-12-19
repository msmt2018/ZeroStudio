package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import java.util.concurrent.ConcurrentHashMap

/** Runtime-owned registry of one bounded delta stream per open logical Document. */
public class DocumentStreamRegistry {
  private val streams = ConcurrentHashMap<DocumentId, DocumentChangeStream>()

  public fun register(stream: DocumentChangeStream) {
    check(stream.state.value.lifecycle == DocumentStreamLifecycle.OPEN) {
      "Only an open document stream can be registered"
    }
    check(streams.putIfAbsent(stream.documentId, stream) == null) {
      "A document stream is already registered for this DocumentId"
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
    check(replacement.state.value.lifecycle == DocumentStreamLifecycle.OPEN)
    val current = streams[documentId]
    if (current == null) {
      return streams.putIfAbsent(documentId, replacement) == null
    }
    require(replacement.streamGeneration > current.streamGeneration) {
      "A replacement stream must use a strictly newer generation"
    }
    onRetiring(current)
    current.close(policy)
    // close() reports whether DRAIN completed gracefully, not whether the stream
    // reached its terminal state. A timed-out drain is still a closed stream.
    if (current.state.value.lifecycle != DocumentStreamLifecycle.CLOSED) return false
    if (streams.replace(documentId, current, replacement)) return true
    return streams.putIfAbsent(documentId, replacement) == null
  }

  public fun get(documentId: DocumentId): DocumentChangeStream? = streams[documentId]

  public suspend fun close(
    documentId: DocumentId,
    policy: DocumentStreamClosePolicy,
  ): Boolean {
    val stream = streams[documentId] ?: return true
    val drained = stream.close(policy)
    if (stream.state.value.lifecycle == DocumentStreamLifecycle.CLOSED) {
      streams.remove(documentId, stream)
    }
    return drained
  }

  public fun size(): Int = streams.size
}
