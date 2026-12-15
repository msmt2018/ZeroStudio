package com.zerostudio.idea.editor.presentation.folding

import com.zerostudio.idea.editor.api.features.FoldRegion
import com.zerostudio.idea.editor.api.features.FoldingSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/**
 * One transaction edit expressed in the same pre-transaction and post-transaction coordinate
 * spaces as every other edit in its batch. Ranges are canonical UTF-8 byte offsets and half-open.
 */
data class FoldingEditDelta(
  val oldRange: TextRange,
  val newRange: TextRange,
) {
  val byteDelta: Long
    get() = Math.subtractExact(newRange.length, oldRange.length)
}

/**
 * Exact, simultaneous edit mapping for one committed document transaction.
 *
 * Every old range belongs to [beforeVersion]; every new range belongs to [afterVersion]. Edits
 * must be ordered and non-overlapping in both coordinate spaces, and each new start must equal
 * its old start plus the cumulative delta of preceding edits. Ambiguous same-offset insertions
 * are rejected rather than assigned an invented ordering.
 */
class FoldingEditBatch(
  val documentId: DocumentId,
  val beforeVersion: DocumentVersion,
  val afterVersion: DocumentVersion,
  edits: List<FoldingEditDelta>,
) {
  val edits: List<FoldingEditDelta> =
    Collections.unmodifiableList(ArrayList(edits))

  init {
    require(afterVersion.value > beforeVersion.value) {
      "A folding edit batch must advance the document version"
    }
    var previousOldStart = -1L
    var previousOldEnd = 0L
    var previousNewEnd = 0L
    var cumulativeDelta = 0L
    this.edits.forEachIndexed { index, edit ->
      val oldStart = edit.oldRange.start.byteOffset
      val oldEnd = edit.oldRange.end.byteOffset
      val newStart = edit.newRange.start.byteOffset
      val newEnd = edit.newRange.end.byteOffset
      if (index > 0) {
        require(oldStart > previousOldStart) {
          "Edits must have strictly increasing old-range start offsets"
        }
        require(oldStart >= previousOldEnd) {
          "Old edit ranges must not overlap"
        }
        require(newStart >= previousNewEnd) {
          "New edit ranges must remain ordered and non-overlapping"
        }
      }
      val expectedNewStart = Math.addExact(oldStart, cumulativeDelta)
      require(newStart == expectedNewStart) {
        "New edit range does not match the cumulative old-to-new coordinate mapping"
      }
      val delta = Math.subtractExact(edit.newRange.length, edit.oldRange.length)
      cumulativeDelta = Math.addExact(cumulativeDelta, delta)
      previousOldStart = oldStart
      previousOldEnd = oldEnd
      previousNewEnd = newEnd
    }
  }
}

/**
 * Rebases provider-owned fold ranges through an exact committed edit mapping.
 *
 * A fold wholly after an edit is shifted by that edit's byte delta; a fold wholly before an edit
 * is unchanged. A fold touched by an edit is dropped (the corresponding user collapse state is
 * reconciled separately), matching the editor's established rule that edits inside a folded
 * structure open that structure. A range-scoped snapshot is rejected when an edit touches its
 * computation scope because its completeness claim is no longer valid.
 *
 * All mapping is performed in the original transaction coordinate space. No line-count or
 * UTF-16 approximation is used, and no document text is read.
 */
class FoldingEditRebaser(
  private val normalizer: FoldingRegionNormalizer = FoldingRegionNormalizer(),
) {
  fun rebase(
    snapshot: FoldingSnapshot,
    batch: FoldingEditBatch,
  ): FoldingSnapshot? {
    if (snapshot.documentId != batch.documentId ||
      snapshot.documentVersion != batch.beforeVersion
    ) {
      return null
    }

    val rebasedScope = snapshot.computedRange?.let { scope ->
      mapUnaffectedRange(scope, batch.edits) ?: return null
    }

    val rebasedRegions = ArrayList<FoldRegion>(snapshot.regions.size)
    snapshot.regions.forEach { region ->
      val mapped = mapUnaffectedRange(region.range, batch.edits) ?: return@forEach
      rebasedRegions += region.copy(range = mapped, parentId = null)
    }

    val normalized = try {
      normalizer.normalize(rebasedRegions)
    } catch (_: IllegalArgumentException) {
      return null
    } catch (_: ArithmeticException) {
      return null
    }

    return try {
      FoldingSnapshot(
        documentId = batch.documentId,
        documentVersion = batch.afterVersion,
        regions = normalized,
        computedRange = rebasedScope,
        isComplete = snapshot.isComplete,
      )
    } catch (_: IllegalArgumentException) {
      null
    }
  }

  /**
   * Maps [range] only if no edit intersects its half-open interval.
   *
   * An insertion exactly at range.start is before the range and shifts it. An insertion exactly
   * at range.end is after the range and leaves it unchanged.
   */
  private fun mapUnaffectedRange(
    range: TextRange,
    edits: List<FoldingEditDelta>,
  ): TextRange? {
    val rangeStart = range.start.byteOffset
    val rangeEnd = range.end.byteOffset
    var shift = 0L

    for (edit in edits) {
      val oldStart = edit.oldRange.start.byteOffset
      val oldEnd = edit.oldRange.end.byteOffset
      when {
        oldEnd <= rangeStart -> {
          shift = try {
            Math.addExact(shift, edit.byteDelta)
          } catch (_: ArithmeticException) {
            return null
          }
        }
        oldStart >= rangeEnd -> break
        else -> return null
      }
    }

    val mappedStart: Long
    val mappedEnd: Long
    try {
      mappedStart = Math.addExact(rangeStart, shift)
      mappedEnd = Math.addExact(rangeEnd, shift)
    } catch (_: ArithmeticException) {
      return null
    }
    if (mappedStart < 0L || mappedEnd < mappedStart) return null
    return TextRange(TextOffset(mappedStart), TextOffset(mappedEnd))
  }
}
