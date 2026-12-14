package com.zerostudio.idea.editorcore.actions

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.context.ActionDocumentSnapshot
import com.zerostudio.idea.actions.core.context.ActionSelectionSnapshot
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.editor.api.model.EditorMode
import com.zerostudio.idea.editor.api.session.EditorSession

/**
 * Captures a bounded, immutable Actions context from one coherent EditorSession publication.
 *
 * The document snapshot is a short-lived lease used only to validate and copy metadata. It is
 * always closed before this method returns; no document text, session object or UI object escapes.
 */
internal class EditorActionContextFactory {
  fun capture(
    sessionId: String,
    contextId: ActionContextId,
    revision: ActionRevision,
    session: EditorSession,
    projectId: String?,
    windowId: String?,
  ): ActionContext {
    require(sessionId.isNotBlank())
    val state = session.stateFlow.value
    val snapshot = session.document.snapshot()
    try {
      check(snapshot.version == state.documentVersion) {
        "Editor state and document snapshot versions are not synchronized"
      }
      val primary = state.cursor.primary
      val readOnly = snapshot.metadata.isReadOnly ||
        state.configuration.readOnly ||
        state.configuration.mode == EditorMode.READ_ONLY
      return ActionContext(
        id = contextId,
        revision = revision,
        projectId = projectId,
        editorSessionId = sessionId,
        windowId = windowId,
        languageId = session.language?.descriptor?.id?.value,
        document = ActionDocumentSnapshot(
          documentId = snapshot.documentId.value,
          version = snapshot.version.value,
          byteLength = snapshot.byteLength,
          lineCount = snapshot.lineCount,
          isReadOnly = readOnly,
        ),
        selection = ActionSelectionSnapshot(
          documentId = snapshot.documentId.value,
          documentVersion = snapshot.version.value,
          anchorByteOffset = primary.anchor.byteOffset,
          activeByteOffset = primary.active.byteOffset,
        ),
      )
    } finally {
      snapshot.close()
    }
  }
}
