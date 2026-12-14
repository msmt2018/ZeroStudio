package com.zerostudio.idea.flow.event.editor.lifecycle

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.ProjectId
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.editor.identity.DocumentMetadataRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration

/** Low-frequency document lifecycle facts; mutable state remains owned by editor-api/EditorSession. */
public sealed interface EditorDocumentLifecycleEvent : Event {
  public val documentId: DocumentId
}

public data class DocumentCreated(
  override val documentId: DocumentId,
  public val projectId: ProjectId?,
  public val operationId: OperationId,
  public val initialRevision: DocumentRevision,
) : EditorDocumentLifecycleEvent

public data class DocumentOpened(
  override val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId?,
  public val revision: DocumentRevision,
  public val isReadOnly: Boolean,
) : EditorDocumentLifecycleEvent

public data class DocumentOpenFailed(
  override val documentId: DocumentId,
  public val requestId: RequestId,
  public val failureCode: FailureCode,
) : EditorDocumentLifecycleEvent

public data class DocumentLoaded(
  override val documentId: DocumentId,
  public val revision: DocumentRevision,
  public val byteLength: Long,
  public val lineCount: Long,
  public val isPartial: Boolean,
) : EditorDocumentLifecycleEvent {
  init {
    require(byteLength >= 0L)
    require(lineCount >= 0L)
  }
}

public data class DocumentLoadFailed(
  override val documentId: DocumentId,
  public val requestId: RequestId,
  public val failureCode: FailureCode,
) : EditorDocumentLifecycleEvent

public data class DocumentCloseRequested(
  override val documentId: DocumentId,
  public val operationId: OperationId,
  public val revision: DocumentRevision,
) : EditorDocumentLifecycleEvent

public enum class DocumentCloseReason { USER, REPLACED, WORKSPACE_CLOSED, PROCESS_SHUTDOWN }

public data class DocumentClosed(
  override val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId?,
  public val revision: DocumentRevision,
  public val reason: DocumentCloseReason,
) : EditorDocumentLifecycleEvent

public data class DocumentDisposed(
  override val documentId: DocumentId,
  public val finalRevision: DocumentRevision,
  public val streamGeneration: StreamGeneration,
) : EditorDocumentLifecycleEvent

public data class DocumentDirtyChanged(
  override val documentId: DocumentId,
  public val revision: DocumentRevision,
  public val isDirty: Boolean,
) : EditorDocumentLifecycleEvent

public data class DocumentReadOnlyChanged(
  override val documentId: DocumentId,
  public val metadataRevision: DocumentMetadataRevision,
  public val isReadOnly: Boolean,
) : EditorDocumentLifecycleEvent

public enum class DocumentLineEnding { LF, CRLF, CR, MIXED, UNKNOWN }

public data class DocumentEncodingChanged(
  override val documentId: DocumentId,
  public val metadataRevision: DocumentMetadataRevision,
  public val encodingId: String,
) : EditorDocumentLifecycleEvent {
  init {
    require(encodingId.isNotBlank() && encodingId.length <= 64)
  }
}

public data class DocumentLineEndingChanged(
  override val documentId: DocumentId,
  public val metadataRevision: DocumentMetadataRevision,
  public val lineEnding: DocumentLineEnding,
) : EditorDocumentLifecycleEvent

public data class DocumentReloaded(
  override val documentId: DocumentId,
  public val beforeRevision: DocumentRevision,
  public val afterRevision: DocumentRevision,
  public val streamGeneration: StreamGeneration,
) : EditorDocumentLifecycleEvent {
  init { require(afterRevision >= beforeRevision) }
}

public data class DocumentOutOfSync(
  override val documentId: DocumentId,
  public val lastAppliedRevision: DocumentRevision,
  public val lastAppliedSequence: DocumentSequence,
  public val streamHeadRevision: DocumentRevision,
  public val streamHeadSequence: DocumentSequence,
) : EditorDocumentLifecycleEvent {
  init {
    require(streamHeadRevision >= lastAppliedRevision)
    require(streamHeadSequence >= lastAppliedSequence)
  }
}

public data class DocumentResynchronized(
  override val documentId: DocumentId,
  public val snapshotRevision: DocumentRevision,
  public val snapshotSequence: DocumentSequence,
  public val streamGeneration: StreamGeneration,
) : EditorDocumentLifecycleEvent
