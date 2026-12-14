package com.zerostudio.idea.flow.event.editor.history

import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision

/** Maps authoritative editor-api version primitives into the Flow Event history vocabulary. */
public object HistoryRevisionMapper {
  public fun revision(editorApiVersion: Long): DocumentRevision =
    DocumentRevision(editorApiVersion)

  public fun operation(isRedo: Boolean): HistoryOperation =
    if (isRedo) HistoryOperation.REDO else HistoryOperation.UNDO
}
