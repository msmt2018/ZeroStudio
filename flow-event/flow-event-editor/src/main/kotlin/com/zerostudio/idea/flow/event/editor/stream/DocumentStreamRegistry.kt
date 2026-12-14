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

  public fun get(documentId: DocumentId): DocumentChangeStream? = streams[documentId]

  public suspend fun close(
    documentId: DocumentId,
    policy: DocumentStreamClosePolicy,
  ): Boolean {
    val stream = streams[documentId] ?: return true
    val closed = stream.close(policy)
    if (closed) streams.remove(documentId, stream)
    return closed
  }

  public fun size(): Int = streams.size
}
