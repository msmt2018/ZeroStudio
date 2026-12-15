package com.zerostudio.idea.flow.event.editor.structure

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision

public data class SymbolOutlineChanged(
  public val documentId: DocumentId,
  public val documentRevision: DocumentRevision,
  public val symbolCount: Int,
) : EditorStructureEvent {
  init { require(symbolCount >= 0) }
}

public data class BreadcrumbsChanged(
  public val documentId: DocumentId,
  public val documentRevision: DocumentRevision,
  public val depth: Int,
) : EditorStructureEvent {
  init { require(depth >= 0) }
}
