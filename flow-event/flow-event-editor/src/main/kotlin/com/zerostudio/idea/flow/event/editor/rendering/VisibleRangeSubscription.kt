package com.zerostudio.idea.flow.event.editor.rendering

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.EditorViewRevision
import com.zerostudio.idea.flow.event.editor.interaction.EditorViewportSnapshot
import com.zerostudio.idea.flow.event.editor.model.TextByteRange
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

public data class VisibleRangeSnapshot(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val documentRevision: DocumentRevision,
  public val viewRevision: EditorViewRevision,
  public val range: TextByteRange,
)

/** Projects canonical EditorSession viewport state into a distinct visible-range Flow. */
public object VisibleRangeSubscription {
  public fun from(
    documentId: DocumentId,
    editorInstanceId: EditorInstanceId,
    documentRevision: Flow<DocumentRevision>,
    viewRevision: Flow<EditorViewRevision>,
    viewport: Flow<EditorViewportSnapshot>,
  ): Flow<VisibleRangeSnapshot> =
    kotlinx.coroutines.flow.combine(documentRevision, viewRevision, viewport) { doc, view, current ->
      VisibleRangeSnapshot(
        documentId = documentId,
        editorInstanceId = editorInstanceId,
        documentRevision = doc,
        viewRevision = view,
        range = current.visibleByteRange,
      )
    }.distinctUntilChanged()
}
