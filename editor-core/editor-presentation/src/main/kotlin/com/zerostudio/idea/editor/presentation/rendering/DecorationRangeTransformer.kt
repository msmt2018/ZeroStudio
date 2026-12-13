package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.features.EditorDecoration
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/** One canonical UTF-8 byte-range replacement in pre- and post-commit coordinates. */
data class DecorationEditDelta(
  val oldRange: TextRange,
  val newRange: TextRange,
)

/**
 * Complete ordered mapping for one document version transition.
 *
 * EditResult.changedRanges contains only post-commit ranges and cannot safely rebase old
 * decorations. Callers must provide the exact old/new range pairs from the authoritative edit
 * receipt; this class never attempts to infer them from text lengths or UI intent.
 */
class DecorationEditBatch(
  val documentId: DocumentId,
  val previousVersion: DocumentVersion,
  val newVersion: DocumentVersion,
  edits: List<DecorationEditDelta>,
) {
  val edits: List<DecorationEditDelta> =
    Collections.unmodifiableList(ArrayList(edits))

  init {
    require(
      previousVersion.value < Long.MAX_VALUE &&
        newVersion.value == previousVersion.value + 1L
    ) {
      "Decoration edit batches must describe exactly one contiguous document version transition"
    }
    var previousOldEnd = -1L
    var previousOldStart = -1L
    var previousNewEnd = -1L
    var previousNewStart = -1L
    this.edits.forEach { edit ->
      val oldStart = edit.oldRange.start.byteOffset
      val oldEnd = edit.oldRange.end.byteOffset
      val newStart = edit.newRange.start.byteOffset
      val newEnd = edit.newRange.end.byteOffset
      require(oldStart > previousOldStart && oldStart >= previousOldEnd) {
        "Old edit ranges must be sorted, unique and non-overlapping"
      }
      require(newStart > previousNewStart && newStart >= previousNewEnd) {
        "New edit ranges must be sorted, unique and non-overlapping"
      }
      previousOldStart = oldStart
      previousOldEnd = oldEnd
      previousNewStart = newStart
      previousNewEnd = newEnd
    }
  }
}

/**
 * Rebase version-bound ranges through an exact edit mapping.
 *
 * Edits touching decorated text invalidate that decoration. Edits before a decoration shift it
 * by their byte-length delta. An insertion at its start shifts the decoration after inserted
 * bytes; an insertion at its end leaves it unchanged. This keeps annotations attached to the
 * original text instead of expanding them over newly inserted content.
 */
class DecorationRangeTransformer {
  fun transform(
    decoration: EditorDecoration,
    batch: DecorationEditBatch,
  ): EditorDecoration? {
    require(decoration.documentVersion == batch.previousVersion) {
      "Decoration must be pinned to the edit batch's previous version"
    }
    val range = transformRange(decoration.range, batch) ?: return null
    return decoration.copy(range = range, documentVersion = batch.newVersion)
  }

  fun transformRange(
    range: TextRange,
    batch: DecorationEditBatch,
  ): TextRange? {
    var shift = 0L
    for (edit in batch.edits) {
      val old = edit.oldRange
      if (touches(range, old)) return null

      if (old.end.byteOffset <= range.start.byteOffset) {
        val delta = edit.newRange.length - old.length
        shift = try {
          Math.addExact(shift, delta)
        } catch (_: ArithmeticException) {
          return null
        }
      } else if (old.start.byteOffset >= range.end.byteOffset) {
        break
      }
    }

    val start = try {
      Math.addExact(range.start.byteOffset, shift)
    } catch (_: ArithmeticException) {
      return null
    }
    val end = try {
      Math.addExact(range.end.byteOffset, shift)
    } catch (_: ArithmeticException) {
      return null
    }
    if (start < 0L || end < start) return null
    return TextRange(TextOffset(start), TextOffset(end))
  }

  private fun touches(range: TextRange, edit: TextRange): Boolean {
    if (edit.isEmpty) {
      val point = edit.start.byteOffset
      return if (range.isEmpty) false else {
        point > range.start.byteOffset && point < range.end.byteOffset
      }
    }
    if (range.isEmpty) {
      val point = range.start.byteOffset
      return point >= edit.start.byteOffset && point < edit.end.byteOffset
    }
    return range.start.byteOffset < edit.end.byteOffset &&
      edit.start.byteOffset < range.end.byteOffset
  }
}
