package com.zerostudio.idea.editor.api.model

import java.util.Collections

/**
 * Stable identity for one logical caret/selection in an editor session.
 *
 * Cursor identity is independent of its text offset. Implementations must preserve IDs when
 * transforming cursors through document edits, unless a cursor is explicitly removed or merged.
 */
@JvmInline
value class EditorCursorId(val value: String) {
  init {
    require(value.isNotBlank()) { "Cursor ID must not be blank" }
  }
}

/**
 * Resolves ambiguous visual positions at bidi and wrapped-line boundaries.
 *
 * This is a presentation affinity, not an offset encoding. The canonical position remains a
 * 64-bit UTF-8 byte offset in [TextOffset].
 */
enum class CursorAffinity {
  UPSTREAM,
  DOWNSTREAM,
}

/**
 * Stickiness of a cursor endpoint when text is inserted exactly at its current offset.
 * This is distinct from visual [CursorAffinity].
 */
enum class TextAnchorAffinity {
  BEFORE_INSERTION,
  AFTER_INSERTION,
}

/** A preferred vertical-navigation column with an explicit coordinate unit. */
data class PreferredColumn(
  val value: Long,
  val encoding: TextCoordinateEncoding,
) {
  init {
    require(value >= 0L) { "Preferred column must be non-negative" }
  }
}

/**
 * One logical caret or selection.
 *
 * [anchor] is the fixed end of a selection and [active] is the moving caret end. They are not
 * sorted: their order preserves selection direction. Both offsets use the editor's canonical
 * UTF-8 byte coordinate space and must be validated against a document snapshot before use.
 *
 * [preferredColumn] is retained by vertical-navigation commands so moving through short lines
 * does not destroy the user's intended column. Its UTF-8/UTF-16/UTF-32 unit is explicit and it is
 * never interpreted as a global document offset or a pixel coordinate.
 */
data class EditorCursor(
  val id: EditorCursorId,
  val anchor: TextOffset,
  val active: TextOffset,
  val affinity: CursorAffinity = CursorAffinity.DOWNSTREAM,
  val anchorAffinity: TextAnchorAffinity = TextAnchorAffinity.AFTER_INSERTION,
  val activeAffinity: TextAnchorAffinity = TextAnchorAffinity.AFTER_INSERTION,
  val preferredColumn: PreferredColumn? = null,
) {
  init {
  }

  val range: TextRange
    get() = if (anchor.byteOffset <= active.byteOffset) {
      TextRange(anchor, active)
    } else {
      TextRange(active, anchor)
    }

  val isCollapsed: Boolean get() = anchor == active
  val isReversed: Boolean get() = anchor.byteOffset > active.byteOffset
  val caret: TextOffset get() = active

  fun collapseToCaret(): EditorCursor = copy(anchor = active, preferredColumn = null)

  fun collapseToStart(): EditorCursor = copy(
    anchor = range.start,
    active = range.start,
    preferredColumn = null,
  )

  fun collapseToEnd(): EditorCursor = copy(
    anchor = range.end,
    active = range.end,
    preferredColumn = null,
  )

  fun withCaret(offset: TextOffset, extendSelection: Boolean = false): EditorCursor =
    if (extendSelection) copy(active = offset, preferredColumn = null)
    else copy(anchor = offset, active = offset, preferredColumn = null)
}

/**
 * Immutable ordered cursor collection for single- and multi-cursor editing.
 *
 * The primary cursor is identified by [primaryCursorId], never by list position. List order is
 * stable for deterministic rendering and command execution, but callers must not use it as
 * cursor identity. Empty sets and duplicate IDs are rejected.
 *
 * Overlapping selections are representable because pointer/IME state may temporarily produce
 * them. Text-mutating commands must call [coalescedForEditing] before generating simultaneous
 * edits, so one document range is never modified twice in a transaction.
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
