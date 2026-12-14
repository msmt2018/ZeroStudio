package com.zerostudio.idea.editor.presentation.rendering

import java.util.Collections

/**
 * Thread-safe invalidation coalescer.
 *
 * Producers may invalidate from document, analysis, input, or viewport threads.
 * At most one frame request is outstanding until the consumer calls
 * [consumePendingInvalidation]. Dirty rectangles are merged and bounded; an
 * overflow degrades to a full-frame invalidation rather than unbounded growth.
 */
class EditorDrawScheduler(
  private val maxDirtyRectangles: Int = DEFAULT_MAX_DIRTY_RECTANGLES,
  private val requestFrame: (generation: Long) -> Unit,
) {
  private val lock = Any()
  private val dirtyRectangles = ArrayList<EditorDirtyRegion>()
  private var fullFrameDirty = false
  private var frameRequested = false
  private var generation = 0L

  init {
    require(maxDirtyRectangles > 0)
  }

  fun invalidate(rectangle: EditorDirtyRegion? = null): Long {
    var shouldRequest = false
    val nextGeneration: Long
    synchronized(lock) {
      generation = Math.addExact(generation, 1L)
      nextGeneration = generation
      if (rectangle == null) {
        fullFrameDirty = true
        dirtyRectangles.clear()
      } else if (!fullFrameDirty) {
        addOrMerge(rectangle)
      }
      if (!frameRequested) {
        frameRequested = true
        shouldRequest = true
      }
    }

    if (shouldRequest) {
      dispatchFrameRequest(nextGeneration)
    }
    return nextGeneration
  }

  /**
   * Dispatches outside [lock]. If a failed callback raced with newer invalidations,
   * retry once for the newest coalesced generation instead of leaving pending work
   * marked as scheduled without an actual frame request.
   */
  private fun dispatchFrameRequest(initialGeneration: Long) {
    var requestedGeneration = initialGeneration
    var firstFailure: Throwable? = null
    while (true) {
      try {
        requestFrame(requestedGeneration)
        return
      } catch (failure: Throwable) {
        val previousFailure = firstFailure
        if (previousFailure == null) {
          firstFailure = failure
        } else if (previousFailure !== failure) {
          previousFailure.addSuppressed(failure)
        }

        val retryGeneration = synchronized(lock) {
          if (frameRequested && generation > requestedGeneration) {
            generation
          } else {
            frameRequested = false
            null
          }
        }
        if (retryGeneration == null) {
          throw checkNotNull(firstFailure)
        }
        requestedGeneration = retryGeneration
      }
    }
  }

  /** Requests a continuation frame for deferred renderer work without dirtying the viewport. */
  fun requestDeferredFrame(): Long {
    var shouldRequest = false
    val nextGeneration: Long
    synchronized(lock) {
      generation = Math.addExact(generation, 1L)
      nextGeneration = generation
      if (!frameRequested) {
        frameRequested = true
        shouldRequest = true
      }
    }
    if (shouldRequest) dispatchFrameRequest(nextGeneration)
    return nextGeneration
  }

  /** Returns and clears the pending invalidation; null means there is no work. */
  fun consumePendingInvalidation(): EditorDrawInvalidation? = synchronized(lock) {
    if (!frameRequested) return@synchronized null
    val result = EditorDrawInvalidation(
      generation = generation,
      fullFrame = fullFrameDirty,
      dirtyRectangles = Collections.unmodifiableList(ArrayList(dirtyRectangles)),
    )
    frameRequested = false
    fullFrameDirty = false
    dirtyRectangles.clear()
    result
  }

  /** Whether a producer has queued work that still needs a frame callback. */
  fun hasPendingInvalidation(): Boolean = synchronized(lock) { frameRequested }

  /** Drops queued work, typically when the owning editor surface is detached. */
  fun cancelPending() {
    synchronized(lock) {
      generation = Math.addExact(generation, 1L)
      frameRequested = false
      fullFrameDirty = false
      dirtyRectangles.clear()
    }
  }

  private fun addOrMerge(incoming: EditorDirtyRegion) {
    var merged = incoming
    var index = 0
    while (index < dirtyRectangles.size) {
      val current = dirtyRectangles[index]
      if (touches(current, merged)) {
        merged = union(current, merged)
        dirtyRectangles.removeAt(index)
        index = 0
      } else {
        index++
      }
    }
    dirtyRectangles += merged
    if (dirtyRectangles.size > maxDirtyRectangles) {
      dirtyRectangles.clear()
      fullFrameDirty = true
    }
  }

  private fun touches(a: EditorDirtyRegion, b: EditorDirtyRegion): Boolean =
    a.leftPx <= b.rightPx && a.rightPx >= b.leftPx &&
      a.topPx <= b.bottomPx && a.bottomPx >= b.topPx

  private fun union(a: EditorDirtyRegion, b: EditorDirtyRegion): EditorDirtyRegion =
    EditorDirtyRegion(
      leftPx = minOf(a.leftPx, b.leftPx),
      topPx = minOf(a.topPx, b.topPx),
      rightPx = maxOf(a.rightPx, b.rightPx),
      bottomPx = maxOf(a.bottomPx, b.bottomPx),
    )

  companion object {
    const val DEFAULT_MAX_DIRTY_RECTANGLES = 32
  }
}

class EditorDrawInvalidation(
  val generation: Long,
  val fullFrame: Boolean,
  dirtyRectangles: List<EditorDirtyRegion>,
) {
  val dirtyRectangles: List<EditorDirtyRegion> =
    Collections.unmodifiableList(ArrayList(dirtyRectangles))
}


/** Geometry-only invalidation; it intentionally carries no paint/style state. */
data class EditorDirtyRegion(
  val leftPx: Float,
  val topPx: Float,
  val rightPx: Float,
  val bottomPx: Float,
) {
  init {
    require(leftPx.isFinite() && topPx.isFinite())
    require(rightPx.isFinite() && bottomPx.isFinite())
    require(leftPx <= rightPx && topPx <= bottomPx)
  }
}
