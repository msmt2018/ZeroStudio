package com.zerostudio.idea.flow.event.editor.rendering

import com.zerostudio.idea.flow.event.editor.model.EditorPayloadLimits
import com.zerostudio.idea.flow.event.editor.model.TextByteRange
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Conflates superseded render invalidations while preserving the newest revision/generation.
 *
 * Ranges are merged only when document and layout revisions match. A revision change promotes
 * the pending work to a full invalidation because old byte coordinates may no longer be valid.
 */
public class RenderInvalidationCoalescer {
  private val lock = Any()
  private val mutablePending = MutableStateFlow<RenderInvalidation?>(null)

  public val pending: StateFlow<RenderInvalidation?> = mutablePending.asStateFlow()

  public fun invalidate(incoming: RenderInvalidation) {
    synchronized(lock) {
      mutablePending.value = merge(mutablePending.value, incoming)
    }
  }

  public fun clearThrough(generation: RenderGeneration) {
    synchronized(lock) {
      val current = mutablePending.value ?: return
      if (current.generation <= generation) mutablePending.value = null
    }
  }

  private fun merge(
    current: RenderInvalidation?,
    incoming: RenderInvalidation,
  ): RenderInvalidation {
    if (current == null) return incoming
    if (
      current.documentId != incoming.documentId ||
      current.editorInstanceId != incoming.editorInstanceId
    ) return incoming
    if (incoming.generation <= current.generation) return current

    if (
      current.documentRevision != incoming.documentRevision ||
      current.layoutRevision != incoming.layoutRevision ||
      current.fullInvalidation ||
      incoming.fullInvalidation
    ) return incoming.asFullInvalidation()

    val merged = ArrayList<TextByteRange>(current.ranges.size + incoming.ranges.size)
    val sorted = (current.ranges + incoming.ranges).sortedBy { it.start }
    for (range in sorted) {
      val last = merged.lastOrNull()
      if (last != null && range.start <= last.endExclusive) {
        merged[merged.lastIndex] =
          TextByteRange(last.start, maxOf(last.endExclusive, range.endExclusive))
      } else {
        merged += range
      }
      if (merged.size > EditorPayloadLimits.MAX_CHANGED_RANGES_PER_CHANGE) {
        return incoming.asFullInvalidation()
      }
    }
    return RenderInvalidation(
      documentId = incoming.documentId,
      editorInstanceId = incoming.editorInstanceId,
      documentRevision = incoming.documentRevision,
      layoutRevision = incoming.layoutRevision,
      generation = incoming.generation,
      ranges = merged,
    )
  }
}
