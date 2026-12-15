package com.zerostudio.idea.flow.event.editor.lifecycle

import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.core.model.ScopeId

/** Exact event scope for view-local cursor, selection, viewport and renderer facts. */
public object EditorInstanceEventScope {
  public fun forEditorInstance(editorInstanceId: EditorInstanceId): ScopeId =
    ScopeId("editor:instance:" + editorInstanceId.value)
}
