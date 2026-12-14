package com.zerostudio.idea.flow.event.editor.lifecycle

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.core.model.ScopeId

/** Stable exact-scope mapping shared by every EditorInstance attached to one Document. */
public object DocumentEventScope {
  public fun forDocument(documentId: DocumentId): ScopeId =
    ScopeId("editor:document:" + documentId.value)
}
