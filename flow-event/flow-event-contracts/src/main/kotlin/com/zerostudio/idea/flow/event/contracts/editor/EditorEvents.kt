package com.zerostudio.idea.flow.event.contracts.editor

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.ProjectId
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.contracts.common.ContractRevision
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Coarse document facts; content deltas, Journal entries and revision gates belong to Editor. */
public sealed interface EditorEvent : Event

public object EditorTopics {
  public val events: EventTopic<EditorEvent> =
    EventTopic.of<EditorEvent>("zerostudio.editor.events")
}

public enum class DocumentTransition { CREATED, OPENED, CLOSED, RENAMED, DELETED }

public data class DocumentLifecycleChanged(
  public val documentId: DocumentId,
  public val projectId: ProjectId,
  public val transition: DocumentTransition,
  public val revision: ContractRevision? = null,
) : EditorEvent

public data class DocumentDirtyChanged(
  public val documentId: DocumentId,
  public val revision: ContractRevision,
  public val dirty: Boolean,
) : EditorEvent

public enum class SaveOutcome { SAVED, FAILED, CANCELLED }

public data class DocumentSaveCompleted(
  public val requestId: RequestId,
  public val documentId: DocumentId,
  public val outcome: SaveOutcome,
  public val failureCode: FailureCode? = null,
) : EditorEvent {
  init {
    require((outcome == SaveOutcome.FAILED) == (failureCode != null)) {
      "A failure code is required only for failed saves"
    }
  }
}

public enum class EditorInstanceTransition { CREATED, DISPOSED, FOCUSED, BLURRED }

public data class EditorInstanceLifecycleChanged(
  public val editorInstanceId: EditorInstanceId,
  public val documentId: DocumentId,
  public val transition: EditorInstanceTransition,
) : EditorEvent

/** Latest document state belongs in StateFlow; it is not a replayed fact event. */
public data class DocumentState(
  public val documentId: DocumentId,
  public val revision: ContractRevision,
  public val dirty: Boolean,
  public val readOnly: Boolean,
)
