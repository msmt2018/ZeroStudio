package com.zerostudio.idea.editor.api.model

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

