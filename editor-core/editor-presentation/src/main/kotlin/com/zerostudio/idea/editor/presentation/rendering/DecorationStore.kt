package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.features.EditorDecoration
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/**
 * One provider's immutable decoration publication.
 *
 * A null computedRange denotes a complete document snapshot. A non-null range denotes a
 * range-scoped result; decorations retain their full document ranges and must intersect it.
 * Incomplete range results are not installed, preventing an in-flight provider from erasing
 * already visible decorations.
 */
class DecorationSourceSnapshot(
  val sourceId: String,
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val generation: Long,
  decorations: List<EditorDecoration>,
  val computedRange: TextRange? = null,
  val isComplete: Boolean = true,
) {
  val decorations: List<EditorDecoration> =
    Collections.unmodifiableList(ArrayList(decorations))

  init {
    require(sourceId.isNotBlank()) { "Decoration source id must not be blank" }
    require(generation >= 0L) { "Decoration source generation must be non-negative" }
    require(isComplete || computedRange != null) {
      "An incomplete decoration result must identify its computed range"
    }
    require(this.decorations.map(EditorDecoration::id).toSet().size == this.decorations.size) {
      "Decoration ids must be unique within one provider publication"
    }
    require(this.decorations.all { it.documentVersion == documentVersion }) {
      "Every decoration must use the publication's document version"
    }
    computedRange?.let { range ->
      require(this.decorations.all { intersects(it.range, range) }) {
        "Range-scoped decorations must intersect the computed range"
      }
    }
  }

  companion object {
    private fun intersects(left: TextRange, right: TextRange): Boolean =
      if (left.isEmpty) {
        left.start.byteOffset >= right.start.byteOffset &&
          left.start.byteOffset < right.end.byteOffset
      } else if (right.isEmpty) {
        right.start.byteOffset >= left.start.byteOffset &&
          right.start.byteOffset < left.end.byteOffset
      } else {
        left.start.byteOffset < right.end.byteOffset &&
          right.start.byteOffset < left.end.byteOffset
      }
  }
}

/** Provider namespace is retained so equal provider-local IDs never collide. */
data class DecorationEntry(
  val sourceId: String,
  val decoration: EditorDecoration,
) {
  init { require(sourceId.isNotBlank()) }
}

/** Immutable per-provider state retained by the store. */
class DecorationSourceState internal constructor(
  val sourceId: String,
  val generation: Long,
  val isWholeDocumentComplete: Boolean,
  coveredRanges: List<TextRange>,
  entries: List<DecorationEntry>,
) {
  val coveredRanges: List<TextRange> =
    Collections.unmodifiableList(ArrayList(coveredRanges))
  val entries: List<DecorationEntry> =
    Collections.unmodifiableList(ArrayList(entries))
}

/** Immutable, version-pinned view of all provider publications. */
class DecorationStoreSnapshot internal constructor(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  sources: List<DecorationSourceState>,
) {
  val sources: List<DecorationSourceState> =
    Collections.unmodifiableList(ArrayList(sources))
  val entries: List<DecorationEntry> = Collections.unmodifiableList(
    this.sources.flatMap { it.entries }.sortedWith(DecorationMerger.ENTRY_ORDER),
  )
  private val prefixMaximumEnd = LongArray(entries.size).also { prefix ->
    var maximum = -1L
    entries.forEachIndexed { index, entry ->
      maximum = maxOf(maximum, entry.decoration.range.end.byteOffset)
      prefix[index] = maximum
    }
  }

  /** First possible interval candidate; prefix maxima keep long spanning ranges discoverable. */
  internal fun firstCandidateIndex(visibleStart: Long): Int {
    var low = 0
    var high = prefixMaximumEnd.size
    while (low < high) {
      val middle = (low + high) ushr 1
      if (prefixMaximumEnd[middle] >= visibleStart) high = middle else low = middle + 1
    }
    return low
  }

  /** Exclusive upper bound by start offset; empty viewports include entries starting at the point. */
  internal fun endCandidateIndex(visibleEnd: Long, includeEqualStart: Boolean): Int {
    var low = 0
    var high = entries.size
    while (low < high) {
      val middle = (low + high) ushr 1
      val start = entries[middle].decoration.range.start.byteOffset
      val beyond = if (includeEqualStart) start > visibleEnd else start >= visibleEnd
      if (beyond) high = middle else low = middle + 1
    }
    return low
  }
}

enum class DecorationStoreUpdate {
  APPLIED,
  STALE_DOCUMENT_VERSION,
  STALE_SOURCE_GENERATION,
  INCOMPLETE_RESULT_IGNORED,
}

data class DecorationRebaseSummary(
  val retainedDecorationCount: Int,
  val invalidatedDecorationCount: Int,
  val sourcesRequiringRefresh: Set<String>,
)

/**
 * Thread-safe, document-scoped owner for provider decoration snapshots.
 *
 * Partial publications replace only their computed range. The store never reads document text,
 * owns a DocumentSnapshot, or performs document-to-pixel mapping.
 */
class DecorationStore(
  val documentId: DocumentId,
  initialVersion: DocumentVersion,
  private val maxSources: Int = DEFAULT_MAX_SOURCES,
  private val maxDecorations: Int = DEFAULT_MAX_DECORATIONS,
) {
  private val lock = Any()
  private val sources = LinkedHashMap<String, DecorationSourceState>()
  private var version: DocumentVersion = initialVersion

  init {
    require(maxSources > 0)
    require(maxDecorations > 0)
  }

  val currentVersion: DocumentVersion
    get() = synchronized(lock) { version }

  fun replace(snapshot: DecorationSourceSnapshot): DecorationStoreUpdate = synchronized(lock) {
    require(snapshot.documentId == documentId) {
      "Decoration publication belongs to a different document"
    }
    if (snapshot.documentVersion != version) {
      return@synchronized DecorationStoreUpdate.STALE_DOCUMENT_VERSION
    }
    if (!snapshot.isComplete) {
      return@synchronized DecorationStoreUpdate.INCOMPLETE_RESULT_IGNORED
    }

    val previous = sources[snapshot.sourceId]
    if (previous != null && snapshot.generation <= previous.generation) {
      return@synchronized DecorationStoreUpdate.STALE_SOURCE_GENERATION
    }
    if (previous == null && sources.size >= maxSources) {
      throw IllegalStateException("Decoration source capacity exceeded")
    }

    val incoming = snapshot.decorations.map { DecorationEntry(snapshot.sourceId, it) }
    val nextEntries = if (snapshot.computedRange == null) {
      incoming
    } else {
      previous?.entries.orEmpty().filterNot {
        intersects(it.decoration.range, snapshot.computedRange)
      } + incoming
    }
    require(nextEntries.map { it.decoration.id }.toSet().size == nextEntries.size) {
      "Decoration ids must remain unique within one provider source"
    }
    val aggregateCount = sources.asSequence()
      .filterNot { it.key == snapshot.sourceId }
      .sumOf { it.value.entries.size.toLong() } + nextEntries.size.toLong()
    require(aggregateCount <= maxDecorations.toLong()) {
      "Aggregate decoration capacity exceeded: $aggregateCount > $maxDecorations"
    }

    val wholeDocumentComplete = if (snapshot.computedRange == null) {
      true
    } else {
      previous?.isWholeDocumentComplete == true
    }
    val nextCoveredRanges = if (snapshot.computedRange == null || wholeDocumentComplete) {
      emptyList()
    } else {
      val retained = previous?.coveredRanges.orEmpty().filterNot {
        intersects(it, snapshot.computedRange)
      }
      DecorationMerger.coalesceRanges(retained + snapshot.computedRange)
    }
    sources[snapshot.sourceId] = DecorationSourceState(
      sourceId = snapshot.sourceId,
      generation = snapshot.generation,
      isWholeDocumentComplete = wholeDocumentComplete,
      coveredRanges = nextCoveredRanges,
      entries = nextEntries,
    )
    DecorationStoreUpdate.APPLIED
  }

  /** Advances the store through one contiguous, explicit edit mapping. */
  fun advanceVersion(
    batch: DecorationEditBatch,
    transformer: DecorationRangeTransformer = DecorationRangeTransformer(),
  ): DecorationRebaseSummary = synchronized(lock) {
    require(batch.documentId == documentId) {
      "Decoration edit batch belongs to a different document"
    }
    require(batch.previousVersion == version) {
      "Decoration store version must match the edit batch's previous version"
    }

    var retainedCount = 0
    var invalidatedCount = 0
    val refreshSources = LinkedHashSet<String>()
    val rebased = LinkedHashMap<String, DecorationSourceState>(sources.size)

    sources.forEach { (sourceId, source) ->
      val nextEntries = ArrayList<DecorationEntry>(source.entries.size)
      source.entries.forEach { entry ->
        val transformed = transformer.transform(entry.decoration, batch)
        if (transformed == null) {
          invalidatedCount++
        } else {
          nextEntries += DecorationEntry(sourceId, transformed)
          retainedCount++
        }
      }
      val nextCoverage = source.coveredRanges.mapNotNull {
        transformer.transformRange(it, batch)
      }
      if (batch.edits.isNotEmpty()) refreshSources += sourceId
      rebased[sourceId] = DecorationSourceState(
        sourceId = sourceId,
        generation = source.generation,
        isWholeDocumentComplete = source.isWholeDocumentComplete && batch.edits.isEmpty(),
        coveredRanges = nextCoverage,
        entries = nextEntries,
      )
    }

    sources.clear()
    sources.putAll(rebased)
    version = batch.newVersion
    DecorationRebaseSummary(
      retainedDecorationCount = retainedCount,
      invalidatedDecorationCount = invalidatedCount,
      sourcesRequiringRefresh = Collections.unmodifiableSet(refreshSources),
    )
  }

  fun snapshot(): DecorationStoreSnapshot = synchronized(lock) {
    DecorationStoreSnapshot(documentId, version, sources.values.toList())
  }

  private fun intersects(left: TextRange, right: TextRange): Boolean =
    if (left.isEmpty) {
      left.start.byteOffset >= right.start.byteOffset &&
        left.start.byteOffset < right.end.byteOffset
    } else if (right.isEmpty) {
      right.start.byteOffset >= left.start.byteOffset &&
        right.start.byteOffset < left.end.byteOffset
    } else {
      left.start.byteOffset < right.end.byteOffset &&
        right.start.byteOffset < left.end.byteOffset
    }

  companion object {
    const val DEFAULT_MAX_SOURCES: Int = 128
    const val DEFAULT_MAX_DECORATIONS: Int = 100_000
  }
}
