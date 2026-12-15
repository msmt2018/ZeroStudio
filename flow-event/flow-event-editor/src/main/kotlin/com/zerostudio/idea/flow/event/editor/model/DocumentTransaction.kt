package com.zerostudio.idea.flow.event.editor.model
import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import java.util.Collections
/** Atomic mutation in beforeRevision coordinates; apply edits from highest offset to lowest. */
public class DocumentTransaction(
 public val id: OperationId, public val documentId: DocumentId,
 public val sourceEditorInstanceId: EditorInstanceId?,
 public val beforeRevision: DocumentRevision, public val afterRevision: DocumentRevision,
 edits: List<TextEdit>, public val kind: Kind = Kind.EDIT,
) {
 public val edits: List<TextEdit> = Collections.unmodifiableList(ArrayList(edits))
 init {
  require(afterRevision == beforeRevision.next()) { "A committed transaction advances exactly one revision" }
  require(this.edits.isNotEmpty())
  require(this.edits.zipWithNext().all { (a,b) ->
   a.range.endExclusive <= b.range.start && !(a.range.isEmpty && b.range.isEmpty && a.range.start == b.range.start)
  }) { "Edits must be ordered and non-overlapping in base-document coordinates" }
 }
 public enum class Kind { EDIT, UNDO, REDO, FORMAT, REPLACE, EXTERNAL, REMOTE, AI_PATCH }
}