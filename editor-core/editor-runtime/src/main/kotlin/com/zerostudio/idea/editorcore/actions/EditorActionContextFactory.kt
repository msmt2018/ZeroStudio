package com.zerostudio.idea.editorcore.actions

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.context.ActionDocumentSnapshot
import com.zerostudio.idea.actions.core.context.ActionValue
import com.zerostudio.idea.actions.core.context.ActionSelectionSnapshot
import com.zerostudio.idea.actions.core.context.ActionSemanticContext
import com.zerostudio.idea.actions.core.context.ActionSemanticSlot
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.editor.api.session.EditorSession
import java.net.URI
import java.security.MessageDigest
import java.util.ConcurrentModificationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.yield

/**
 * Captures the immutable editor metadata consumed by Unified Actions.
 *
 * The document snapshot and EditorState are accepted only when they identify the same document
 * version. The factory never copies document text or retains the snapshot/session. The caller
 * owns [revision] and must advance it whenever any action-relevant context changes, including
 * cursor/selection, focus, editability, project or active-file changes.
 */
class EditorActionContextFactory(
  private val maxSnapshotAttempts: Int = DEFAULT_MAX_SNAPSHOT_ATTEMPTS,
) {
  init {
    require(maxSnapshotAttempts in 1..MAX_ALLOWED_SNAPSHOT_ATTEMPTS) {
      "maxSnapshotAttempts must be between 1 and $MAX_ALLOWED_SNAPSHOT_ATTEMPTS"
    }
  }

  suspend fun capture(
    sessionId: String,
    contextId: ActionContextId,
    revision: ActionRevision,
    session: EditorSession,
    projectId: String? = null,
    windowId: String? = null,
    semanticSlots: Collection<ActionSemanticSlot> = emptyList(),
  ): ActionContext {
    require(sessionId.isNotBlank()) { "Editor session identity cannot be blank" }

    repeat(maxSnapshotAttempts) {
      currentCoroutineContext().ensureActive()
      val snapshot = session.document.snapshot()
      val captured = try {
        val state = session.stateFlow.value
        if (state.documentVersion != snapshot.version) {
          null
        } else {
          val primary = state.cursor.primary
          ActionContext(
            id = contextId,
            revision = revision,
            projectId = projectId,
            editorSessionId = sessionId,
            windowId = windowId,
            currentFileUri = snapshot.metadata.sourceName
              ?.let { source -> runCatching { URI(source) }.getOrNull() },
            document = ActionDocumentSnapshot(
              documentId = snapshot.documentId.value,
              version = snapshot.version.value,
              byteLength = snapshot.byteLength,
              lineCount = snapshot.lineCount,
              isReadOnly = snapshot.metadata.isReadOnly || state.configuration.readOnly,
            ),
            selection = ActionSelectionSnapshot(
              documentId = snapshot.documentId.value,
              documentVersion = snapshot.version.value,
              anchorByteOffset = primary.anchor.byteOffset,
              activeByteOffset = primary.active.byteOffset,
            ),
            attributes = mapOf(
              STATE_FINGERPRINT_ATTRIBUTE to ActionValue.Text(stateFingerprint(state)),
            ),
            semantic = ActionSemanticContext(
              listOf(
                ActionSemanticSlot.SelectionRange(
                  documentId = snapshot.documentId.value,
                  documentVersion = snapshot.version.value,
                  startByteOffset = minOf(primary.anchor.byteOffset, primary.active.byteOffset),
                  endByteOffset = maxOf(primary.anchor.byteOffset, primary.active.byteOffset),
                ),
              ) + semanticSlots.filter {
                it.key != com.zerostudio.idea.actions.core.context.ActionSemanticSlotKey.SELECTION_RANGE
              },
            ),
          )
        }
      } finally {
        snapshot.close()
      }

      if (captured != null) {
        currentCoroutineContext().ensureActive()
        return captured
      }
      yield()
    }

    throw ConcurrentModificationException(
      "Could not capture a consistent editor action context after $maxSnapshotAttempts attempts",
    )
  }

  internal companion object {
    const val STATE_FINGERPRINT_ATTRIBUTE = "editor.state-fingerprint"

    /**
     * Fixed-size SHA-256 fingerprint of action-relevant editor state. It contains no document
     * text and lets the gateway compare against synchronous session state before dispatch,
     * closing the StateFlow collector scheduling window for secondary-cursor/config-only changes.
     */
    fun stateFingerprint(state: com.zerostudio.idea.editor.api.session.EditorState): String {
      val encoded = buildString {
        append(state.documentVersion.value).append(';')
        append(state.cursor.primaryCursorId.value.length).append(':')
          .append(state.cursor.primaryCursorId.value).append(';')
        state.cursor.cursors.forEach { cursor ->
          append(cursor.id.value.length).append(':').append(cursor.id.value).append(';')
          append(cursor.anchor.byteOffset).append(';')
          append(cursor.active.byteOffset).append(';')
          append(cursor.affinity.name).append(';')
          append(cursor.anchorAffinity.name).append(';')
          append(cursor.activeAffinity.name).append(';')
          val preferred = cursor.preferredColumn
          if (preferred == null) append("-;")
          else append(preferred.value).append(':').append(preferred.encoding.name).append(';')
        }
        append(state.configuration.toString().length).append(':')
          .append(state.configuration.toString()).append(';')
        append(state.isFocused).append(';')
        append(state.isComposing).append(';')
        append(state.isSelecting).append(';')
        append(state.isBusy)
      }
      val digest = MessageDigest.getInstance("SHA-256").digest(encoded.toByteArray(Charsets.UTF_8))
      val hex = "0123456789abcdef"
      return buildString(digest.size * 2) {
        digest.forEach { byte ->
          val value = byte.toInt() and 0xff
          append(hex[value ushr 4])
          append(hex[value and 0x0f])
        }
      }
    }

    const val DEFAULT_MAX_SNAPSHOT_ATTEMPTS = 3
    const val MAX_ALLOWED_SNAPSHOT_ATTEMPTS = 16
  }
}
