package com.zerostudio.idea.editor.language.core

import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.api.LanguageToken
import java.util.Collections

/**
 * One source edit expressed in canonical UTF-8 byte coordinates before and after the edit.
 *
 * Ranges are half-open. Insertions are represented by an empty oldRange; deletions by an empty
 * newRange. The delta does not mutate documents or snapshots.
 */
data class TextEditSpan(
  val oldRange: TextRange,
  val newRange: TextRange,
) {
  init {
    require(oldRange.start.byteOffset >= 0L)
    require(newRange.start.byteOffset >= 0L)
  }
}

/**
 * Immutable invalidation description between two document revisions.
 *
 * A delta is applicable only to the exact prior identity. Frontend identity and revision must
 * remain unchanged; changing either requires a full parse rather than incremental reuse.
 */
class StructureDelta(
  val previous: LanguageFileIdentity,
  val current: LanguageFileIdentity,
  edits: List<TextEditSpan>,
  invalidatedElementIds: Set<ElementId>,
  val requiresFullReparse: Boolean = false,
) {
  val edits: List<TextEditSpan> = Collections.unmodifiableList(edits.toList())
  val invalidatedElementIds: Set<ElementId> =
    Collections.unmodifiableSet(LinkedHashSet(invalidatedElementIds))

  init {
    require(previous.documentId == current.documentId) {
      "A structure delta cannot cross document identities"
    }
    require(current.documentVersion.value > previous.documentVersion.value) {
      "A structure delta must advance the document version"
    }
    require(previous.languageId == current.languageId)
    if (!requiresFullReparse) {
      require(previous.frontendId == current.frontendId)
      require(previous.frontendRevision == current.frontendRevision) {
        "Frontend revision changes require a full parse"
      }
    }
    require(this.edits.zipWithNext().all { (left, right) ->
      left.oldRange.end.byteOffset <= right.oldRange.start.byteOffset
    }) { "Edit spans must be ordered and non-overlapping in old-document coordinates" }
  }

  fun canApplyTo(identity: LanguageFileIdentity): Boolean =
    !requiresFullReparse && identity == previous

  companion object {
    fun fullReparse(
      previous: LanguageFileIdentity,
      current: LanguageFileIdentity,
    ): StructureDelta = StructureDelta(
      previous = previous,
      current = current,
      edits = emptyList(),
      invalidatedElementIds = emptySet(),
      requiresFullReparse = true,
    )
  }
}

/**
 * Immutable interval index for element source ranges.
 *
 * Construction is O(n log n). Queries binary-search the start boundary and walk backwards only
 * while the prefix maximum end can still overlap the requested range.
 */
class ElementRangeIndex(elements: Collection<com.zerostudio.idea.editor.language.api.LanguageElement>) {
  private val entries = elements
    .map { Entry(it, it.range.start.byteOffset, it.range.end.byteOffset) }
    .sortedWith(compareBy<Entry> { it.start }.thenByDescending { it.end })
  private val prefixMaximumEnd = LongArray(entries.size)

  init {
    var maximum = Long.MIN_VALUE
    entries.forEachIndexed { index, entry ->
      maximum = maxOf(maximum, entry.end)
      prefixMaximumEnd[index] = maximum
    }
  }

  val size: Int
    get() = entries.size

  /** Returns elements intersecting [range], ordered by start then descending end. */
  fun intersecting(range: TextRange, maxResults: Int = 10_000): List<com.zerostudio.idea.editor.language.api.LanguageElement> {
    require(maxResults > 0)
    if (range.isEmpty || entries.isEmpty()) return emptyList()
    var low = 0
    var high = entries.size
    while (low < high) {
      val middle = (low + high) ushr 1
      if (entries[middle].start < range.end.byteOffset) low = middle + 1 else high = middle
    }

    val matches = ArrayList<com.zerostudio.idea.editor.language.api.LanguageElement>()
    var index = low - 1
    while (index >= 0 && prefixMaximumEnd[index] > range.start.byteOffset && matches.size < maxResults) {
      val entry = entries[index]
      if (entry.end > range.start.byteOffset && entry.start < range.end.byteOffset) {
        matches += entry.element
      }
      index--
    }
    matches.sortWith(
      compareBy<com.zerostudio.idea.editor.language.api.LanguageElement> { it.range.start.byteOffset }
        .thenByDescending { it.range.end.byteOffset },
    )
    return Collections.unmodifiableList(matches)
  }

  /** Returns the smallest containing element among the indexed entries. */
  fun smallestContaining(range: TextRange): com.zerostudio.idea.editor.language.api.LanguageElement? =
    entries.asSequence()
      .map { it.element }
      .filter {
        it.range.start.byteOffset <= range.start.byteOffset &&
          it.range.end.byteOffset >= range.end.byteOffset
      }
      .minByOrNull { it.range.length }

  private data class Entry(
    val element: com.zerostudio.idea.editor.language.api.LanguageElement,
    val start: Long,
    val end: Long,
  )
}

/** Bounded sequential cursor over an already validated, ordered token page. */
class TokenCursor(
  tokens: List<LanguageToken>,
  val startOffset: Long = 0L,
) {
  private val tokens = Collections.unmodifiableList(tokens.toList())
  private var index: Int

  init {
    require(startOffset >= 0L)
    var previousEnd = -1L
    this.tokens.forEach { token ->
      require(token.range.start.byteOffset >= previousEnd) {
        "Token ranges must be ordered and non-overlapping"
      }
      previousEnd = token.range.end.byteOffset
    }
    index = lowerBound(startOffset)
  }

  val hasNext: Boolean
    get() = index < tokens.size

  val position: Int
    get() = index

  fun peek(): LanguageToken? = tokens.getOrNull(index)

  fun next(): LanguageToken? =
    if (index < tokens.size) tokens[index++] else null

  /** Advances to the first token whose end is greater than [byteOffset]. */
  fun seek(byteOffset: Long) {
    require(byteOffset >= 0L)
    index = lowerBound(byteOffset)
  }

  fun remainingPage(limit: Int): List<LanguageToken> {
    require(limit > 0)
    val end = minOf(tokens.size.toLong(), index.toLong() + limit.toLong()).toInt()
    return Collections.unmodifiableList(tokens.subList(index, end).toList())
  }

  private fun lowerBound(byteOffset: Long): Int {
    var low = 0
    var high = tokens.size
    while (low < high) {
      val middle = (low + high) ushr 1
      if (tokens[middle].range.end.byteOffset <= byteOffset) low = middle + 1 else high = middle
    }
    return low
  }
}
