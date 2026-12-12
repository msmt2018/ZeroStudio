package com.zerostudio.idea.editor.paged.engine

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange

/**
 * Linearizable state-transition guard for one Paged Document Engine session.
 *
 * Every asynchronous page operation captures [generation]. A completion is accepted only when
 * the session generation and requested document version still match. Detach/close/reattach
 * advance the generation, fencing late completions without relying on coroutine cancellation.
 *
 * This machine contains no cache and no text. The document model owns mutations; document-paging
 * owns page payloads and leases; this machine owns only orchestration state.
 */
class PagedDocumentStateMachine {
  private val monitor = Any()
  private var current: PagedDocumentEngineState = PagedDocumentEngineState.Detached(0L)

  fun state(): PagedDocumentEngineState = synchronized(monitor) { current }

  fun beginAttach(documentId: DocumentId): PagedDocumentEngineState.Attaching =
    synchronized(monitor) {
      ensureNotClosed()
      val next = PagedDocumentEngineState.Attaching(documentId, nextGeneration())
      current = next
      next
    }

  fun completeAttach(
    generation: Long,
    version: DocumentVersion,
    byteLength: Long,
    lineCount: Long,
  ): Boolean = synchronized(monitor) {
    val attaching = current as? PagedDocumentEngineState.Attaching ?: return false
    if (attaching.generation != generation) return false
    require(byteLength >= 0L) { "Document byte length must be non-negative" }
    require(lineCount > 0L) { "An open text document must expose at least one logical line" }
    current = PagedDocumentEngineState.Ready(
      documentId = attaching.documentId,
      version = version,
      byteLength = byteLength,
      lineCount = lineCount,
      generation = generation,
    )
    true
  }

  fun beginWindowRead(
    generation: Long,
    requestedRange: TextRange,
  ): PagedDocumentEngineState.Loading? = synchronized(monitor) {
    val ready = current as? PagedDocumentEngineState.Ready ?: return null
    if (ready.generation != generation) return null
    require(
      !requestedRange.isEmpty || ready.byteLength == 0L && requestedRange.start.byteOffset == 0L,
    ) { "Only an empty document may request an empty page window" }
    require(requestedRange.end.byteOffset <= ready.byteLength) {
      "Requested page window exceeds the attached document"
    }
    val loading = PagedDocumentEngineState.Loading(
      documentId = ready.documentId,
      version = ready.version,
      requestedRange = requestedRange,
      byteLength = ready.byteLength,
      lineCount = ready.lineCount,
      previousVisibleRange = ready.visibleRange,
      generation = generation,
    )
    current = loading
    loading
  }

  /**
   * Completes a window read only if it belongs to the active request and exact document version.
   * A partial result is allowed, but it must be a contiguous prefix of the requested byte range.
   */
  fun completeWindowRead(
    generation: Long,
    resultVersion: DocumentVersion,
    actualRange: TextRange,
    isComplete: Boolean,
  ): Boolean = synchronized(monitor) {
    val loading = current as? PagedDocumentEngineState.Loading ?: return false
    if (loading.generation != generation) return false
    if (resultVersion != loading.version) {
      current = PagedDocumentEngineState.Stale(
        documentId = loading.documentId,
        previousVersion = loading.version,
        currentVersion = resultVersion,
        invalidatedRange = loading.requestedRange,
        generation = generation,
      )
      return false
    }
    if (loading.requestedRange.isEmpty) {
      require(actualRange == loading.requestedRange && isComplete) {
        "An empty document window must be empty and complete"
      }
    } else {
      require(!actualRange.isEmpty) { "A non-empty page request must make forward progress" }
    }
    require(actualRange.start == loading.requestedRange.start) {
      "A page read must begin at the requested global byte offset"
    }
    require(actualRange.end.byteOffset <= loading.requestedRange.end.byteOffset) {
      "A page read cannot extend beyond its requested byte range"
    }
    require(
      if (isComplete) actualRange.end == loading.requestedRange.end
      else actualRange.end.byteOffset < loading.requestedRange.end.byteOffset,
    ) {
      "Page completeness must agree with the returned byte range"
    }
    current = PagedDocumentEngineState.Ready(
      documentId = loading.documentId,
      version = loading.version,
      byteLength = loading.byteLength,
      lineCount = loading.lineCount,
      visibleRange = actualRange,
      visibleRangeComplete = isComplete,
      generation = generation,
    )
    true
  }

  fun documentChanged(
    documentId: DocumentId,
    newVersion: DocumentVersion,
  ): Boolean = synchronized(monitor) {
    val (activeId, oldVersion, range, generation) = when (val state = current) {
      is PagedDocumentEngineState.Ready ->
        Quadruple(state.documentId, state.version, state.visibleRange, state.generation)
      is PagedDocumentEngineState.Loading ->
        Quadruple(state.documentId, state.version, state.requestedRange, state.generation)
      is PagedDocumentEngineState.Stale ->
        Quadruple(state.documentId, state.currentVersion, state.invalidatedRange, state.generation)
      else -> return false
    }
    if (activeId != documentId || newVersion.value <= oldVersion.value) return false
    current = PagedDocumentEngineState.Stale(
      documentId = documentId,
      previousVersion = oldVersion,
      currentVersion = newVersion,
      invalidatedRange = range,
      generation = generation,
    )
    true
  }

  fun fail(
    generation: Long,
    operation: PagedDocumentEngineState.Operation,
    reason: String,
  ): Boolean = synchronized(monitor) {
    require(reason.isNotBlank())
    if (current.generation != generation || current is PagedDocumentEngineState.Closed) return false
    val documentId = when (val state = current) {
      is PagedDocumentEngineState.Attaching -> state.documentId
      is PagedDocumentEngineState.Ready -> state.documentId
      is PagedDocumentEngineState.Loading -> state.documentId
      is PagedDocumentEngineState.Stale -> state.documentId
      is PagedDocumentEngineState.Failed -> state.documentId
      else -> null
    }
    current = PagedDocumentEngineState.Failed(documentId, operation, reason, generation)
    true
  }

  fun detach(): PagedDocumentEngineState.Detached = synchronized(monitor) {
    ensureNotClosed()
    PagedDocumentEngineState.Detached(nextGeneration()).also { current = it }
  }

  fun close(): PagedDocumentEngineState.Closed = synchronized(monitor) {
    current as? PagedDocumentEngineState.Closed ?: PagedDocumentEngineState.Closed(
      nextGeneration(),
    ).also { current = it }
  }

  private fun nextGeneration(): Long =
    Math.addExact(current.generation, 1L)

  private fun ensureNotClosed() {
    check(current !is PagedDocumentEngineState.Closed) { "Paged document engine is closed" }
  }

  private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
  )
}
