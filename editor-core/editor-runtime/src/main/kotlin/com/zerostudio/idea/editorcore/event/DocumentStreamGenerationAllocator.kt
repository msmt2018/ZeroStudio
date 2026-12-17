package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration
import java.util.concurrent.atomic.AtomicLong

/**
 * Process-wide monotonic allocator for document producer lifetimes.
 *
 * A single sequence avoids retaining one counter for every document ever opened. Supplying the
 * currently active generation to [next] also fences replacement when the allocator was restored
 * from an older checkpoint. If generations must remain monotonic across process restarts, seed
 * [initialValue] from durable runtime metadata; the default is process-local only.
 */
public class DocumentStreamGenerationAllocator(
  initialValue: Long = NO_GENERATION,
) {
  private val lastAllocated = AtomicLong(initialValue)

  init {
    require(initialValue >= NO_GENERATION) {
      "Initial generation must be -1 (none) or a non-negative generation value"
    }
  }

  /** Returns a generation strictly newer than both this allocator and [previous]. */
  public fun next(previous: StreamGeneration? = null): StreamGeneration {
    while (true) {
      val observed = lastAllocated.get()
      val floor = maxOf(observed, previous?.value ?: NO_GENERATION)
      check(floor < Long.MAX_VALUE) { "Document stream generation space is exhausted" }
      val next = floor + 1L
      if (lastAllocated.compareAndSet(observed, next)) {
        return StreamGeneration(next)
      }
    }
  }

  public val lastAllocatedValue: Long?
    get() = lastAllocated.get().takeIf { it >= 0L }

  public companion object {
    public const val NO_GENERATION: Long = -1L
  }
}
