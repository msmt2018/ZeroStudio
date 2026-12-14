package com.zerostudio.idea.flow.event.editor.interaction

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.EditorViewRevision
import com.zerostudio.idea.flow.event.editor.model.EditorPayloadLimits
import java.util.Collections

@JvmInline
public value class CursorId(public val value: String) {
  init {
    require(value.isNotBlank()) { "CursorId must not be blank" }
    require(value.length <= 128) { "CursorId must be at most 128 characters" }
  }
}

public enum class CursorAffinity { UPSTREAM, DOWNSTREAM }

public data class EditorCursor(
  public val id: CursorId,
  public val anchorByteOffset: Long,
  public val activeByteOffset: Long,
  public val affinity: CursorAffinity = CursorAffinity.DOWNSTREAM,
  public val isPrimary: Boolean = false,
) {
  init {
    require(anchorByteOffset >= 0L && activeByteOffset >= 0L) {
      "Cursor byte offsets must be non-negative"
    }
  }
}

public class CursorSetChanged(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val documentRevision: DocumentRevision,
  public val viewRevision: EditorViewRevision,
  cursors: List<EditorCursor>,
) : EditorInteractionEvent {
  public val cursors: List<EditorCursor> =
    Collections.unmodifiableList(ArrayList(cursors))

  init {
    require(this.cursors.isNotEmpty()) { "Cursor set cannot be empty" }
    require(this.cursors.size <= EditorPayloadLimits.MAX_CURSORS_PER_INSTANCE) {
      "Cursor set exceeds the per-instance limit"
    }
    require(this.cursors.map { it.id }.toSet().size == this.cursors.size) {
      "Cursor IDs must be unique within one editor instance"
    }
    require(this.cursors.count { it.isPrimary } == 1) {
      "Exactly one cursor must be primary"
    }
  }
}
