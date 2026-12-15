package com.zerostudio.idea.flow.event.editor.change
import com.zerostudio.idea.flow.event.editor.model.DocumentChange
import java.util.Collections
public class DocumentChangeBatch(changes: List<DocumentChange>) {
 public val changes: List<DocumentChange> = Collections.unmodifiableList(ArrayList(changes))
 init {
  require(this.changes.isNotEmpty())
  val first = this.changes.first()
  require(this.changes.all { it.documentId == first.documentId })
  require(this.changes.zipWithNext().all { (a,b) ->
   b.sequence == a.sequence.next() && b.beforeRevision == a.afterRevision
  }) { "Batch must preserve contiguous sequence and revision order" }
 }
 public val first: DocumentChange get() = changes.first()
 public val last: DocumentChange get() = changes.last()
}