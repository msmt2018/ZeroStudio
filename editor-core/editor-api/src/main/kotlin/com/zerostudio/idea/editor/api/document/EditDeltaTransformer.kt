package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.EditorCursorSet
import com.zerostudio.idea.editor.api.model.TextAnchorAffinity
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange

/**
 * Maps canonical UTF-8 byte offsets from a transaction's pre-edit version into its post-edit
 * version. Edits are interpreted simultaneously, in their original coordinate space.
 *
 * The mapper is deliberately independent of a storage engine: document implementations can use
 * it to restore cursor/selection state after an atomic commit. Replacement lengths are measured
 * in UTF-8 bytes, and endpoint stickiness is explicit for insertions and positions covered by a
 * replacement. Offsets must already be valid UTF-8 scalar boundaries in the source document.
 */
class EditDeltaTransformer(edits: List<TextEdit>) {
  private val edits: List<Delta>

  private data class Delta(
    val start: Long,
    val end: Long,
    val insertedBytes: Long,
    val removedBytes: Long,
  ) {
    val netChange: Long get() = insertedBytes - removedBytes
  }

  init {
    val ordered = edits.sortedWith(
      compareBy<TextEdit> { it.range.start.byteOffset }
        .thenBy { it.range.end.byteOffset },
    )
    for (index in 1 until ordered.size) {
      val previous = ordered[index - 1].range
      val current = ordered[index].range
      require(previous.end.byteOffset <= current.start.byteOffset) {
        "Edit ranges must not overlap"
      }
      require(previous.start != current.start || (!previous.isEmpty && !current.isEmpty)) {
        "Edits sharing a start offset are ambiguous"
      }
    }
    this.edits = ordered.map { edit ->
      Delta(
        start = edit.range.start.byteOffset,
        end = edit.range.end.byteOffset,
        insertedBytes = utf8Length(edit.replacement),
        removedBytes = edit.range.length,
      )
    }
  }

  /** Transform one offset using the endpoint's insertion stickiness. */
  fun map(
    offset: TextOffset,
    affinity: TextAnchorAffinity = TextAnchorAffinity.AFTER_INSERTION,
  ): TextOffset {
    val source = offset.byteOffset
    var accumulatedDelta = 0L

    for (edit in edits) {
      if (source < edit.start) break

      if (edit.start == edit.end && source == edit.start) {
        val mappedStart = checkedAdd(edit.start, accumulatedDelta)
        return TextOffset(
          if (affinity == TextAnchorAffinity.BEFORE_INSERTION) {
            mappedStart
          } else {
            checkedAdd(mappedStart, edit.insertedBytes)
          },
        )
      }

      if (source == edit.start) {
        val mappedStart = checkedAdd(edit.start, accumulatedDelta)
        return TextOffset(
          if (affinity == TextAnchorAffinity.BEFORE_INSERTION) {
            mappedStart
          } else {
            checkedAdd(mappedStart, edit.insertedBytes)
          },
        )
      }

      if (source < edit.end) {
        val mappedStart = checkedAdd(edit.start, accumulatedDelta)
        return TextOffset(
          if (affinity == TextAnchorAffinity.BEFORE_INSERTION) {
            mappedStart
          } else {
            checkedAdd(mappedStart, edit.insertedBytes)
          },
        )
      }

      // An endpoint at the replaced range's end is outside the removed interior and maps
      // to the replacement end, irrespective of insertion stickiness.
      accumulatedDelta = checkedAdd(accumulatedDelta, edit.netChange)
    }

    return TextOffset(checkedAdd(source, accumulatedDelta))
  }

  /** Preserves cursor identities, primary cursor, direction and affinity metadata. */
  fun transform(cursors: EditorCursorSet): EditorCursorSet =
    cursors.transformOffsets { offset, affinity -> map(offset, affinity) }

  /**
   * Maps an ordered range with explicit endpoint stickiness.
   *
   * The defaults preserve the conventional selection behavior: an insertion at the range start
   * remains inside the mapped selection, and an insertion at its end remains inside as well.
   * Callers that need a boundary to stay outside the selection can select the opposite affinity.
   */
  fun mapRange(
    range: TextRange,
    startAffinity: TextAnchorAffinity = TextAnchorAffinity.BEFORE_INSERTION,
    endAffinity: TextAnchorAffinity = TextAnchorAffinity.AFTER_INSERTION,
  ): TextRange =
    TextRange(map(range.start, startAffinity), map(range.end, endAffinity))

  companion object {
    private fun utf8Length(text: String): Long {
      var bytes = 0L
      var index = 0
      while (index < text.length) {
        val first = text[index]
        val codePoint = when {
          first.isHighSurrogate() -> {
            require(index + 1 < text.length && text[index + 1].isLowSurrogate()) {
              "Replacement contains an unpaired high surrogate"
            }
            Character.toCodePoint(first, text[index + 1])
          }
          first.isLowSurrogate() -> throw IllegalArgumentException(
            "Replacement contains an unpaired low surrogate",
          )
          else -> first.code
        }
        bytes = checkedAdd(bytes, when {
          codePoint <= 0x7F -> 1L
          codePoint <= 0x7FF -> 2L
          codePoint <= 0xFFFF -> 3L
          else -> 4L
        })
        index += if (codePoint > 0xFFFF) 2 else 1
      }
      return bytes
    }

    private fun checkedAdd(left: Long, right: Long): Long =
      Math.addExact(left, right)
  }
}
