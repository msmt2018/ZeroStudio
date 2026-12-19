package com.zerostudio.idea.flow.event.core.guard

import com.zerostudio.idea.flow.event.core.error.EventReentrantPublishException
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Coroutine-context-local guard against recursive event-publication loops.
 *
 * Each nested guarded call replaces the context element with an incremented immutable frame.
 * Child coroutines inherit the current depth, while independent top-level coroutines start at
 * depth zero. No thread-local state or global scope is used.
 */
public class ReentrantPublishGuard(
  public val maximumDepth: Int = 32,
) {
  private val key: CoroutineContext.Key<Frame> = object : CoroutineContext.Key<Frame> {}

  init {
    require(maximumDepth > 0) { "maximumDepth must be positive" }
  }

  /** Runs [block] with one additional publication frame in the current coroutine context. */
  public suspend fun <T> guarded(block: suspend () -> T): T {
    val context = kotlin.coroutines.coroutineContext
    val current = context[key]
    val nextDepth = if (current == null) 1 else current.depth + 1
    if (nextDepth > maximumDepth) {
      throw EventReentrantPublishException(maximumDepth)
    }
    return withContext(Frame(key, nextDepth)) { block() }
  }

  private class Frame(
    override val key: CoroutineContext.Key<*>,
    val depth: Int,
  ) : AbstractCoroutineContextElement(key)
}
