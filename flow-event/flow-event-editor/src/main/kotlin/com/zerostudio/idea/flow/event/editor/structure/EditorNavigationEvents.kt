package com.zerostudio.idea.flow.event.editor.structure

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision

public data class JumpToLocationRequested(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val expectedRevision: DocumentRevision,
  public val offsetByte: Long,
) : EditorStructureEvent {
  init { require(offsetByte >= 0L) }
}

public data class NavigationLocationResolved(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val offsetByte: Long,
) : EditorStructureEvent {
  init { require(offsetByte >= 0L) }
}

public data class NavigationHistoryChanged(
  public val documentId: DocumentId,
  public val documentRevision: DocumentRevision,
  public val entryCount: Int,
) : EditorStructureEvent {
  init { require(entryCount >= 0) }
}
