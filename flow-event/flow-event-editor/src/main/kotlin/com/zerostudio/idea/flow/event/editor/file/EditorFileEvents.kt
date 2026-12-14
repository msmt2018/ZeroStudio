package com.zerostudio.idea.flow.event.editor.file

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.FileId
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.WorkspacePath
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentMetadataRevision
import com.zerostudio.idea.flow.event.core.api.Event

public sealed interface EditorFileEvent : Event

public data class DocumentFileAssociationChanged(
  public val documentId: DocumentId,
  public val fileId: FileId,
  public val path: WorkspacePath,
) : EditorFileEvent

public data class DocumentMetadataChanged(
  public val documentId: DocumentId,
  public val fileId: FileId,
  public val metadataRevision: DocumentMetadataRevision,
  /** Stable bit mask defined by the file adapter; does not expose raw metadata values. */
  public val changedFieldMask: Long,
) : EditorFileEvent {
  init { require(changedFieldMask != 0L) }
}

public enum class ExternalFileChangeKind { CONTENT, METADATA, RENAMED, DELETED, REPLACED }

public data class ExternalFileChangeDetected(
  public val documentId: DocumentId,
  public val fileId: FileId,
  public val expectedDocumentRevision: DocumentRevision,
  public val kind: ExternalFileChangeKind,
  public val operationId: OperationId,
) : EditorFileEvent

public data class ExternalFileRenameDetected(
  public val documentId: DocumentId,
  public val fileId: FileId,
  public val previousPath: WorkspacePath,
  public val newPath: WorkspacePath,
) : EditorFileEvent

public data class ExternalFileDeleted(
  public val documentId: DocumentId,
  public val fileId: FileId,
  public val expectedDocumentRevision: DocumentRevision,
) : EditorFileEvent

public data class ExternalFileReconciled(
  public val documentId: DocumentId,
  public val fileId: FileId,
  public val resultingRevision: DocumentRevision,
  public val operationId: OperationId,
) : EditorFileEvent
