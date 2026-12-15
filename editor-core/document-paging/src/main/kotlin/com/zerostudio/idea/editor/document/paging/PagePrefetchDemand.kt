package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion

/** Immutable bounded prefetch request, scoped to a document revision and engine generation. */
data class PagePrefetchDemand(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val generation: Long,
  val anchorPageIndex: Long,
  val pageIndices: List<Long>,
  val direction: Direction,
  val maxPages: Int,
) {
  enum class Direction { FORWARD, BACKWARD, NONE }

  init {
    require(generation >= 0L && anchorPageIndex >= 0L && maxPages > 0)
    require(pageIndices.size <= maxPages)
    require(pageIndices.all { it >= 0L && it != anchorPageIndex })
    require(pageIndices.distinct().size == pageIndices.size) { "Prefetch page indices must be unique" }
    require(pageIndices == orderByPriority(pageIndices, direction)) {
      "Prefetch page indices must be ordered by requested scroll direction"
    }
  }

  companion object {
    fun orderByPriority(indices: List<Long>, direction: Direction): List<Long> =
      when (direction) {
        Direction.FORWARD -> indices.sorted()
        Direction.BACKWARD -> indices.sortedDescending()
        Direction.NONE -> indices.sortedBy { it }
      }
  }
}
