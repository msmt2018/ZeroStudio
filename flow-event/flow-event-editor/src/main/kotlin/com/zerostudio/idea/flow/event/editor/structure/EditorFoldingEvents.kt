package com.zerostudio.idea.flow.event.editor.structure

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.model.TextByteRange

public data class FoldingRegionsChanged(
  public val documentId: DocumentId,
  public val documentRevision: DocumentRevision,
  public val regionCount: Int,
) : EditorStructureEvent {
  init { require(regionCount >= 0) }
}

public data class FoldingStateChanged(
  public val documentId: DocumentId,
  public val documentRevision: DocumentRevision,
  public val range: TextByteRange,
  public val isCollapsed: Boolean,
) : EditorStructureEvent

public data class FoldingStateRestored(
  public val documentId: DocumentId,
  public val documentRevision: DocumentRevision,
  public val collapsedRegionCount: Int,
) : EditorStructureEvent {
  init { require(collapsedRegionCount >= 0) }
}
