package com.zerostudio.idea.editor.api.model

import java.util.Collections

/**
 * Immutable ordered cursor state for one editor session.
 *
 * The set always contains one or more cursors and identifies its primary cursor by stable ID,
 * never by list position. Use [single] for single-cursor sessions; secondary cursors are optional
 * and use the same value contract. Offsets remain canonical UTF-8 byte positions and must be
 * validated against the owning document snapshot before publication.
 */
class EditorCursorSet(
  cursors: List<EditorCursor>,
  val primaryCursorId: EditorCursorId,
) {
  val cursors: List<EditorCursor> = Collections.unmodifiableList(ArrayList(cursors))

  init {
    require(this.cursors.isNotEmpty()) { "An editor must have at least one cursor" }
    require(this.cursors.map { it.id }.toSet().size == this.cursors.size) {
      "Cursor IDs must be unique"
    }
    require(this.cursors.any { it.id == primaryCursorId }) {
      "Primary cursor must belong to the cursor set"
    }
  }

  val size: Int get() = cursors.size
  val isMultiCursor: Boolean get() = cursors.size > 1
  val primary: EditorCursor get() = cursors.first { it.id == primaryCursorId }

  operator fun get(id: EditorCursorId): EditorCursor? = cursors.firstOrNull { it.id == id }

  /** Returns a copy whose primary identity is [id], without changing deterministic cursor order. */
  fun withPrimary(id: EditorCursorId): EditorCursorSet {
    require(cursors.any { it.id == id }) { "Cannot select an unknown primary cursor" }
    return if (id == primaryCursorId) this else EditorCursorSet(cursors, id)
  }

  /** Moves one cursor to [offset], collapsing it unless [extendSelection] is true. */
  fun move(
    id: EditorCursorId,
    offset: TextOffset,
    extendSelection: Boolean = false,
  ): EditorCursorSet {
    val cursor = get(id) ?: throw IllegalArgumentException("Cannot move an unknown cursor")
    return replace(cursor.withCaret(offset, extendSelection))
  }

  /** Replaces one cursor's directional anchor/active endpoints without changing its identity. */
  fun select(
    id: EditorCursorId,
    anchor: TextOffset,
    active: TextOffset,
  ): EditorCursorSet {
    val cursor = get(id) ?: throw IllegalArgumentException("Cannot select an unknown cursor")
    return replace(cursor.copy(anchor = anchor, active = active, preferredColumn = null))
  }

  /** Keeps only the current primary cursor, retaining its stable ID and endpoint metadata. */
  fun clearSecondaryCursors(): EditorCursorSet = retainPrimary()

  fun replace(cursor: EditorCursor): EditorCursorSet {
    require(cursor.id in cursors.map { it.id }) { "Cannot replace an unknown cursor" }
    return EditorCursorSet(cursors.map { if (it.id == cursor.id) cursor else it }, primaryCursorId)
  }

  fun add(cursor: EditorCursor, makePrimary: Boolean = false): EditorCursorSet {
    require(cursor.id !in cursors.map { it.id }) { "Cursor ID already exists" }
    return EditorCursorSet(
      cursors + cursor,
      if (makePrimary) cursor.id else primaryCursorId,
    )
  }

  fun remove(id: EditorCursorId): EditorCursorSet {
    require(id in cursors.map { it.id }) { "Cannot remove an unknown cursor" }
    require(cursors.size > 1) { "An editor must retain at least one cursor" }
    val remaining = cursors.filterNot { it.id == id }
    val nextPrimary = if (id == primaryCursorId) remaining.first().id else primaryCursorId
    return EditorCursorSet(remaining, nextPrimary)
  }

  fun retainPrimary(): EditorCursorSet = EditorCursorSet(listOf(primary), primaryCursorId)

  /**
   * Maps both ends through a document edit transform while preserving cursor identity,
   * selection direction and visual affinity. The mapper must be monotonic for offsets in the
   * same document version transition and must return valid UTF-8 scalar boundaries.
   */
  fun mapOffsets(mapper: (TextOffset) -> TextOffset): EditorCursorSet =
    EditorCursorSet(
      cursors.map { cursor ->
        cursor.copy(
          anchor = mapper(cursor.anchor),
          active = mapper(cursor.active),
        )
      },
      primaryCursorId,
    )

  /**
   * Maps endpoints with their independent insertion stickiness. This is the preferred operation
   * for applying document edit deltas because an insertion exactly at an endpoint may keep that
   * endpoint before the inserted text or move it after the inserted text.
   */
  fun transformOffsets(
    mapper: (TextOffset, TextAnchorAffinity) -> TextOffset,
  ): EditorCursorSet = EditorCursorSet(
    cursors.map { cursor ->
      cursor.copy(
        anchor = mapper(cursor.anchor, cursor.anchorAffinity),
        active = mapper(cursor.active, cursor.activeAffinity),
      )
    },
    primaryCursorId,
  )

  /**
   * Returns a deterministic set safe for one simultaneous edit transaction.
   *
   * Non-empty overlapping ranges and duplicate carets are merged. Adjacent non-empty ranges are
   * kept separate. If a merged group contains the primary cursor, its identity and selection
   * direction are retained; otherwise the first cursor in document-order sorting owns the result.
   */
  fun coalescedForEditing(): EditorCursorSet {
    if (cursors.size < 2) return this
    val sorted = cursors.sortedWith(
      compareBy<EditorCursor> { it.range.start.byteOffset }
        .thenBy { it.range.end.byteOffset }
        .thenBy { if (it.id == primaryCursorId) 0 else 1 },
    )
    val output = ArrayList<EditorCursor>(sorted.size)
    var group = ArrayList<EditorCursor>()
    var groupEnd = -1L

    fun flush() {
      if (group.isEmpty()) return
      val owner = group.firstOrNull { it.id == primaryCursorId } ?: group.first()
      val start = group.minOf { it.range.start.byteOffset }
      val end = group.maxOf { it.range.end.byteOffset }
      val merged = if (owner.isReversed) {
        owner.copy(anchor = TextOffset(end), active = TextOffset(start), preferredColumn = null)
      } else {
        owner.copy(anchor = TextOffset(start), active = TextOffset(end), preferredColumn = null)
      }
      output += merged
      group = ArrayList()
      groupEnd = -1L
    }

    for (cursor in sorted) {
      val range = cursor.range
      val overlaps = group.isNotEmpty() && (
        range.start.byteOffset < groupEnd ||
          group.any { it.isCollapsed && it.active == range.start }
        )
      if (!overlaps) flush()
      group += cursor
      groupEnd = maxOf(groupEnd, range.end.byteOffset)
    }
    flush()

    val primary = output.firstOrNull { it.id == primaryCursorId }?.id ?: output.first().id
    return EditorCursorSet(output, primary)
  }

  override fun equals(other: Any?): Boolean =
    other is EditorCursorSet &&
      cursors == other.cursors &&
      primaryCursorId == other.primaryCursorId

  override fun hashCode(): Int = 31 * cursors.hashCode() + primaryCursorId.hashCode()

  override fun toString(): String =
    "EditorCursorSet(size=$size, primaryCursorId=$primaryCursorId)"

  companion object {
    fun single(
      offset: TextOffset = TextOffset(0L),
      id: EditorCursorId = EditorCursorId("primary"),
    ): EditorCursorSet = EditorCursorSet(
      listOf(EditorCursor(id = id, anchor = offset, active = offset)),
      id,
    )

    /** Compatibility bridge for the former selection-list state model. */
    fun fromLegacy(state: EditorCursorState): EditorCursorSet {
      val cursors = state.selections.mapIndexed { index, selection ->
        EditorCursor(
          id = EditorCursorId("legacy-$index"),
          anchor = selection.anchor,
          active = selection.active,
        )
      }
      return EditorCursorSet(cursors, cursors[state.primarySelectionIndex].id)
    }
  }
}
