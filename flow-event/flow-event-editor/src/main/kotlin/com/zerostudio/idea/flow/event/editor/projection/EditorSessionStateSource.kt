package com.zerostudio.idea.flow.event.editor.projection

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.editor.interaction.CursorSetChanged
import com.zerostudio.idea.flow.event.editor.interaction.EditorSelectionStateEvent
import com.zerostudio.idea.flow.event.editor.interaction.ViewportChanged
import kotlinx.coroutines.flow.StateFlow

/**
 * Read-only projection boundary implemented by EditorSession. It exposes existing state; it does
 * not create or own a parallel cursor, selection or viewport store.
 */
public interface EditorSessionStateSource {
  public val documentId: DocumentId
  public val editorInstanceId: EditorInstanceId
  public val cursorSet: StateFlow<CursorSetChanged?>
  public val selectionState: StateFlow<EditorSelectionStateEvent?>
  public val viewport: StateFlow<ViewportChanged?>
}
