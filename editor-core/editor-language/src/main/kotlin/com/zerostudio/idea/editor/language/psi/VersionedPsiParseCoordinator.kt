package com.zerostudio.idea.editor.language.psi

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Per-document parse generation gate. A newer document version cancels older tickets and makes
 * their results unpublishable. It deliberately does not own document snapshots or copy source text.
 */
class VersionedPsiParseCoordinator {
  class ParseTicket internal constructor(
    val documentId: String,
    val documentVersion: Long,
    internal val generation: Long,
  ) {
    private val cancelled = AtomicBoolean(false)
    val isCancelled: Boolean get() = cancelled.get()
    internal fun cancel() { cancelled.set(true) }
    fun ensureActive() {
      if (isCancelled) throw java.util.concurrent.CancellationException(
        "PSI parse superseded: $documentId@$documentVersion",
      )
    }
  }

  data class ParseResult(
    val documentId: String,
    val documentVersion: Long,
    /** Absolute UTF-8 byte offsets in the authoritative document snapshot. */
    val windowStartOffset: Long,
    val windowEndOffset: Long,
    val root: PsiAstNode,
    val errors: List<PsiParseError>,
    val parsingTimeNs: Long,
    /** Bounded decoded source window; null only for externally constructed legacy results. */
    val sourceWindow: String? = null,
  ) {
    init {
      require(documentId.isNotBlank())
      require(documentVersion >= 0L)
      require(windowStartOffset >= 0L && windowEndOffset >= windowStartOffset)
      require(parsingTimeNs >= 0L)
    }
  }

  private data class State(val version: Long, val generation: Long, val ticket: ParseTicket)
  private val states = HashMap<String, State>()
  private var nextGeneration = 1L

  @Synchronized
  fun begin(documentId: String, documentVersion: Long): ParseTicket {
    require(documentId.isNotBlank())
    require(documentVersion >= 0L)
    val previous = states[documentId]
    require(previous == null || documentVersion >= previous.version) {
      "Cannot schedule an older PSI document version"
    }
    previous?.ticket?.cancel()
    val generation = nextGeneration++
    check(nextGeneration > 0L) { "PSI parse generation exhausted" }
    return ParseTicket(documentId, documentVersion, generation).also {
      states[documentId] = State(documentVersion, generation, it)
    }
  }

  @Synchronized
  fun isCurrent(ticket: ParseTicket): Boolean {
    val state = states[ticket.documentId] ?: return false
    return !ticket.isCancelled &&
      state.version == ticket.documentVersion &&
      state.generation == ticket.generation
  }

  @Synchronized
  fun publish(ticket: ParseTicket, result: ParseResult, consumer: (ParseResult) -> Unit): Boolean {
    if (result.documentId != ticket.documentId || result.documentVersion != ticket.documentVersion) {
      return false
    }
    if (!isCurrent(ticket)) return false
    consumer(result)
    return true
  }

  @Synchronized
  fun cancel(documentId: String) {
    states.remove(documentId)?.ticket?.cancel()
  }

  @Synchronized
  fun clear() {
    states.values.forEach { it.ticket.cancel() }
    states.clear()
  }
}
