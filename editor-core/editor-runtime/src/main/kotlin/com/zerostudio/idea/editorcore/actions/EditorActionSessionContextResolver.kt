package com.zerostudio.idea.editorcore.actions

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.context.ActionValue
import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.session.EditorSession
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Opens and validates the exact document/session publication represented by an ActionContext.
 *
 * Every returned value owns one immutable DocumentSnapshot lease. Callers must close it in all
 * paths. No text is materialized and no session, snapshot or UI object is retained after close.
 */
internal class EditorActionSessionContextResolver(
  private val resolveSession: (sessionId: String) -> EditorSession?,
  private val isCurrentContext: (ActionContext) -> Boolean,
) {
  fun resolve(context: ActionContext): ResolvedEditorActionSession? {
    val sessionId = context.editorSessionId ?: return null
    val expectedDocument = context.document ?: return null
    val expectedSelection = context.selection ?: return null
    if (!isCurrentContext(context)) return null

    val session = resolveSession(sessionId) ?: return null
    val snapshot = session.document.snapshot()
    try {
      val state = session.state
      val fingerprint = (context.attribute(
        EditorActionContextFactory.STATE_FINGERPRINT_ATTRIBUTE,
      ) as? ActionValue.Text)?.value ?: run {
        snapshot.close()
        return null
      }
      val primary = state.cursor.primary
      val readOnly = snapshot.metadata.isReadOnly || state.configuration.readOnly
      val matches =
        state.documentVersion == snapshot.version &&
          session.document.version == snapshot.version &&
          snapshot.documentId.value == expectedDocument.documentId &&
          snapshot.version.value == expectedDocument.version &&
          snapshot.byteLength == expectedDocument.byteLength &&
          snapshot.lineCount == expectedDocument.lineCount &&
          readOnly == expectedDocument.isReadOnly &&
          expectedSelection.documentId == snapshot.documentId.value &&
          expectedSelection.documentVersion == snapshot.version.value &&
          expectedSelection.anchorByteOffset == primary.anchor.byteOffset &&
          expectedSelection.activeByteOffset == primary.active.byteOffset &&
          fingerprint == EditorActionContextFactory.stateFingerprint(state) &&
          session.state == state &&
          isCurrentContext(context)

      if (!matches) {
        snapshot.close()
        return null
      }
      return ResolvedEditorActionSession(
        session = session,
        snapshot = snapshot,
        state = state,
        context = context,
        isCurrentContext = isCurrentContext,
      )
    } catch (failure: Throwable) {
      snapshot.close()
      throw failure
    }
  }
}

/**
 * A version-pinned session and snapshot pair returned by [EditorActionSessionContextResolver].
 * [isCurrent] must be checked immediately before every externally visible mutation.
 */
internal class ResolvedEditorActionSession(
  val session: EditorSession,
  val snapshot: DocumentSnapshot,
  val state: com.zerostudio.idea.editor.api.session.EditorState,
  private val context: ActionContext,
  private val isCurrentContext: (ActionContext) -> Boolean,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)

  fun isCurrent(): Boolean {
    if (closed.get() || !isCurrentContext(context)) return false
    val currentState = session.state
    return currentState == state &&
      currentState.documentVersion == snapshot.version &&
      session.document.version == snapshot.version &&
      EditorActionContextFactory.stateFingerprint(currentState) ==
        (context.attribute(EditorActionContextFactory.STATE_FINGERPRINT_ATTRIBUTE) as? ActionValue.Text)?.value
  }

  override fun close() {
    if (closed.compareAndSet(false, true)) snapshot.close()
  }
}
