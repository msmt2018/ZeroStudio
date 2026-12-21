package com.zerostudio.idea.editor.language.tree

import kotlinx.coroutines.CancellationException
import java.util.Collections

/**
 * Single-flight lazy parser for one existing syntax subtree.
 *
 * The parser returns a complete replacement subtree in immutable record form. Parsing is performed
 * once per loader instance; all concurrent callers observe the same immutable records or the same
 * stable failure. A replacement is published only after IndexedSyntaxTree validates the complete
 * candidate tree.
 */
class SingleFlightLazySyntaxSubtree(
  val elementType: LanguageElementTypeId,
  private val replacementRootId: SyntaxNodeId,
  private val parser: (cancellation: () -> Unit) -> List<SyntaxNodeRecord>,
) {
  private val monitor = Object()
  private var currentState = LazyParseState.UNPARSED
  private var parsingThread: Thread? = null
  private var parsedRecords: List<SyntaxNodeRecord>? = null
  private var failure: Throwable? = null

  val state: LazyParseState
    get() = synchronized(monitor) { currentState }

  fun materialize(cancellation: () -> Unit = {}): List<SyntaxNodeRecord> {
    synchronized(monitor) {
      while (currentState == LazyParseState.PARSING) {
        check(parsingThread !== Thread.currentThread()) {
          "Recursive lazy syntax subtree parsing detected"
        }
        cancellation()
        try {
          monitor.wait(25L)
        } catch (interrupted: InterruptedException) {
          Thread.currentThread().interrupt()
          throw CancellationException("Interrupted while waiting for lazy syntax subtree")
        }
      }
      when (currentState) {
        LazyParseState.PARSED -> return parsedRecords!!
        LazyParseState.FAILED -> throw LazySyntaxSubtreeFailureException(elementType, failure!!)
        LazyParseState.UNPARSED -> {
          currentState = LazyParseState.PARSING
          parsingThread = Thread.currentThread()
        }
        LazyParseState.PARSING -> error("Unreachable lazy subtree state")
      }
    }

    try {
      cancellation()
      val records = parser(cancellation).toList()
      cancellation()
      require(records.isNotEmpty()) { "Lazy parser returned an empty replacement subtree" }
      require(records.map { it.id }.distinct().size == records.size) {
        "Lazy parser returned duplicate syntax node IDs"
      }
      require(records.any { it.id == replacementRootId }) {
        "Lazy parser did not return the designated replacement root"
      }
      val immutable = Collections.unmodifiableList(records)
      synchronized(monitor) {
        parsedRecords = immutable
        parsingThread = null
        currentState = LazyParseState.PARSED
        monitor.notifyAll()
      }
      return immutable
    } catch (cancelled: CancellationException) {
      resetAfterCancellation()
      throw cancelled
    } catch (interrupted: InterruptedException) {
      Thread.currentThread().interrupt()
      resetAfterCancellation()
      throw CancellationException("Lazy syntax subtree parsing was interrupted")
    } catch (error: Throwable) {
      synchronized(monitor) {
        failure = error
        parsingThread = null
        currentState = LazyParseState.FAILED
        monitor.notifyAll()
      }
      throw error
    }
  }

  private fun resetAfterCancellation() {
    synchronized(monitor) {
      failure = null
      parsedRecords = null
      parsingThread = null
      currentState = LazyParseState.UNPARSED
      monitor.notifyAll()
    }
  }

  /** Returns a new validated tree; [tree] remains unchanged. */
  fun materializeInto(
    tree: IndexedSyntaxTree,
    oldSubtreeRoot: SyntaxNodeId,
    cancellation: () -> Unit = {},
  ): IndexedSyntaxTree {
    val records = materialize(cancellation)
    cancellation()
    return tree.replaceSubtree(
      oldSubtreeRoot = oldSubtreeRoot,
      replacementRecords = records,
      replacementRootId = replacementRootId,
    )
  }
}

class LazySyntaxSubtreeFailureException(
  val elementType: LanguageElementTypeId,
  cause: Throwable,
) : IllegalStateException(
  "Lazy syntax subtree parsing failed for element type: ${elementType.value}",
  cause,
)
