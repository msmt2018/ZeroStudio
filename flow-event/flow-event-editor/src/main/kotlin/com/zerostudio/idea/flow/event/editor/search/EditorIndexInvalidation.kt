package com.zerostudio.idea.flow.event.editor.search

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.model.TextByteRange
import java.util.Collections

/** Range-scoped invalidation for search/symbol indexes; no full document copy is carried. */
public class EditorIndexInvalidation(
  public val documentId: DocumentId,
  public val documentRevision: DocumentRevision,
  ranges: List<TextByteRange>,
  public val fullInvalidation: Boolean = false,
) {
  public val ranges: List<TextByteRange> =
    Collections.unmodifiableList(ArrayList(ranges))

  init {
    require(fullInvalidation || this.ranges.isNotEmpty())
    require(!fullInvalidation || this.ranges.isEmpty())
    for (index in 1 until this.ranges.size) {
      require(this.ranges[index - 1].endExclusive <= this.ranges[index].start) {
        "Index invalidation ranges must be sorted and non-overlapping"
      }
    }
  }
}
