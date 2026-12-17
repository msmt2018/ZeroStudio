package com.zerostudio.idea.flow.event.contracts.workspace

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions

import com.zerostudio.idea.flow.event.contracts.common.FileId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.ProgressSnapshot
import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import com.zerostudio.idea.flow.event.contracts.common.WorkspaceId
import com.zerostudio.idea.flow.event.contracts.common.WorkspacePath
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventVersion

/** Workspace, file, watcher and tree facts. File contents and platform File objects are excluded. */
public sealed interface WorkspaceEvent : Event

/**
 * Stable typed topic definitions for the Workspace / File contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object WorkspaceTopics {
  public val events: EventTopic<WorkspaceEvent> =
    EventTopic.of<WorkspaceEvent>("zerostudio.workspace.events", schemaVersion = ContractSchemaVersions.WORKSPACE)
}

/**
 * Reported transition labels in the Workspace / File domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class WorkspaceTransition { OPENED, CLOSED, SWITCHED, RESTORED }

/**
 * Workspace/file-domain WorkspaceLifecycleChanged metadata. The workspace, file, watcher, filesystem or tree owner
 * publishes the corresponding authoritative transition; file contents and platform file objects
 * remain outside Contracts. Runtime adapters assign the routing scope.
 */
public data class WorkspaceLifecycleChanged(
  public val workspaceId: WorkspaceId,
  public val transition: WorkspaceTransition,
  public val revision: EventVersion,
) : WorkspaceEvent

/**
 * Reported transition labels in the Workspace / File domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class FileTransition { CREATED, DELETED, MOVED, RENAMED, MODIFIED }

/**
 * Workspace/file-domain FileChanged metadata. The workspace, file, watcher, filesystem or tree owner
 * publishes the corresponding authoritative transition; file contents and platform file objects
 * remain outside Contracts. Runtime adapters assign the routing scope.
 */
public data class FileChanged(
  public val workspaceId: WorkspaceId,
  public val fileId: FileId,
  public val transition: FileTransition,
  /** Workspace-relative lexical path; never carries file content or a platform File object. */
  public val path: WorkspacePath,
  /** Previous workspace-relative path, present only for move and rename transitions. */
  public val previousPath: WorkspacePath? = null,
  /** Revision of file metadata; it is distinct from the document content revision.
   */
  public val metadataRevision: EventVersion,
) : WorkspaceEvent {
  init {
    require((transition == FileTransition.MOVED || transition == FileTransition.RENAMED) ==
      (previousPath != null)) {
      "A previousPath is required only for move and rename events"
    }
  }
}

/**
 * Category labels for the corresponding domain operation or resource in the Workspace / File domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class FileOperationKind { COPY, MOVE, DELETE, RENAME, COMPRESS, EXTRACT }
/**
 * Reported lifecycle or progress states in the Workspace / File domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class FileOperationStatus { STARTED, PROGRESS, COMPLETED, FAILED, CANCELLED }

/**
 * Workspace/file-domain FileOperationChanged metadata. The workspace, file, watcher, filesystem or tree owner
 * publishes the corresponding authoritative transition; file contents and platform file objects
 * remain outside Contracts. Runtime adapters assign the routing scope.
 */
public data class FileOperationChanged(
  public val workspaceId: WorkspaceId,
  /** Owner-issued identity for this file operation, stable for its lifetime.
   */
  public val operationId: OperationId,
  public val kind: FileOperationKind,
  public val status: FileOperationStatus,
  /** Aggregate work counters for this operation; file bytes and file content are not embedded.
   */
  public val progress: ProgressSnapshot? = null,
  public val failureCode: FailureCode? = null,
) : WorkspaceEvent {
  init {
    require(status == FileOperationStatus.PROGRESS == (progress != null)) {
      "Progress data is required only for progress events"
    }
    require(status == FileOperationStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed file operations"
    }
  }
}

/**
 * Reported lifecycle or progress states in the Workspace / File domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class WatcherStatus { STARTED, STOPPED, FAILED, RECONNECTED }

/**
 * Workspace/file-domain FileWatcherChanged metadata. The workspace, file, watcher, filesystem or tree owner
 * publishes the corresponding authoritative transition; file contents and platform file objects
 * remain outside Contracts. Runtime adapters assign the routing scope.
 */
public data class FileWatcherChanged(
  public val workspaceId: WorkspaceId,
  public val watcherId: ResourceId,
  public val status: WatcherStatus,
  public val failureCode: FailureCode? = null,
) : WorkspaceEvent {
  init {
    require(status == WatcherStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed watchers"
    }
  }
}

/**
 * Reported lifecycle or progress states in the Workspace / File domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class FileSystemStatus { MOUNTED, UNMOUNTED, CHANGED, UNAVAILABLE }

/**
 * Workspace/file-domain FileSystemChanged metadata. The workspace, file, watcher, filesystem or tree owner
 * publishes the corresponding authoritative transition; file contents and platform file objects
 * remain outside Contracts. Runtime adapters assign the routing scope.
 */
public data class FileSystemChanged(
  public val workspaceId: WorkspaceId,
  public val status: FileSystemStatus,
  public val resourceId: ResourceId,
  public val failureCode: FailureCode? = null,
) : WorkspaceEvent {
  init {
    require(status == FileSystemStatus.UNAVAILABLE == (failureCode != null)) {
      "A failure code is required only for unavailable file systems"
    }
  }
}

/**
 * Reported transition labels in the Workspace / File domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class RecentFileTransition { ADDED, REMOVED, CLEARED }

/**
 * Workspace/file-domain RecentFileChanged metadata. The workspace, file, watcher, filesystem or tree owner
 * publishes the corresponding authoritative transition; file contents and platform file objects
 * remain outside Contracts. Runtime adapters assign the routing scope.
 */
public data class RecentFileChanged(
  public val workspaceId: WorkspaceId,
  public val transition: RecentFileTransition,
  public val fileId: FileId? = null,
) : WorkspaceEvent {
  init {
    require(transition == RecentFileTransition.CLEARED == (fileId == null)) {
      "fileId is required except when the recent file list is cleared"
    }
  }
}

/**
 * Workspace/file-domain FileTreeState metadata. The workspace, file, watcher, filesystem or tree owner
 * publishes the corresponding authoritative transition; file contents and platform file objects
 * remain outside Contracts. Runtime adapters assign the routing scope.
 */
public data class FileTreeState(
  public val workspaceId: WorkspaceId,
  /** Opaque reference to a bounded file-tree snapshot; the tree contents are resolved separately.
   */
  public val snapshot: ResourceId,
  public val selectedFileId: FileId?,
  /** Number of expanded nodes represented by the file-tree state.
   */
  public val expandedNodeCount: Int,
  public val revision: EventVersion,
) {
  init {
    require(expandedNodeCount >= 0) { "expandedNodeCount must be non-negative" }
  }
}

/**
 * Reported transition labels in the Workspace / File domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class FileTreeTransition { EXPANDED, COLLAPSED, SELECTED, REFRESHED, NODE_CHANGED }

/**
 * Workspace/file-domain FileTreeChanged metadata. The workspace, file, watcher, filesystem or tree owner
 * publishes the corresponding authoritative transition; file contents and platform file objects
 * remain outside Contracts. Runtime adapters assign the routing scope.
 */
public data class FileTreeChanged(
  public val workspaceId: WorkspaceId,
  public val nodeId: ResourceId,
  public val transition: FileTreeTransition,
  public val revision: EventVersion,
) : WorkspaceEvent

/**
 * Category labels for the corresponding domain operation or resource in the Workspace / File domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class FileMetadataKind { METADATA, PERMISSIONS, LOADED, RELEASED, UNAVAILABLE }

/**
 * Workspace/file-domain FileMetadataChanged metadata. The workspace, file, watcher, filesystem or tree owner
 * publishes the corresponding authoritative transition; file contents and platform file objects
 * remain outside Contracts. Runtime adapters assign the routing scope.
 */
public data class FileMetadataChanged(
  public val workspaceId: WorkspaceId,
  public val fileId: FileId,
  public val revision: EventVersion,
  public val kind: FileMetadataKind,
  public val failureCode: FailureCode? = null,
) : WorkspaceEvent {
  init {
    require(kind == FileMetadataKind.UNAVAILABLE == (failureCode != null)) {
      "A failure code is required only for unavailable file metadata"
    }
  }
}
