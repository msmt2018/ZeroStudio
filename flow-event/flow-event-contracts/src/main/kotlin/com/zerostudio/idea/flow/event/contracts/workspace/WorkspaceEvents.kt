package com.zerostudio.idea.flow.event.contracts.workspace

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

public object WorkspaceTopics {
  public val events: EventTopic<WorkspaceEvent> =
    EventTopic.of<WorkspaceEvent>("zerostudio.workspace.events")
}

public enum class WorkspaceTransition { OPENED, CLOSED, SWITCHED, RESTORED }

public data class WorkspaceLifecycleChanged(
  public val workspaceId: WorkspaceId,
  public val transition: WorkspaceTransition,
  public val revision: EventVersion,
) : WorkspaceEvent

public enum class FileTransition { CREATED, DELETED, MOVED, RENAMED, MODIFIED }

public data class FileChanged(
  public val workspaceId: WorkspaceId,
  public val fileId: FileId,
  public val transition: FileTransition,
  public val path: WorkspacePath,
  public val previousPath: WorkspacePath? = null,
  public val metadataRevision: EventVersion,
) : WorkspaceEvent {
  init {
    require((transition == FileTransition.MOVED || transition == FileTransition.RENAMED) ==
      (previousPath != null)) {
      "A previousPath is required only for move and rename events"
    }
  }
}

public enum class FileOperationKind { COPY, MOVE, DELETE, RENAME, COMPRESS, EXTRACT }
public enum class FileOperationStatus { STARTED, PROGRESS, COMPLETED, FAILED, CANCELLED }

public data class FileOperationChanged(
  public val workspaceId: WorkspaceId,
  public val operationId: OperationId,
  public val kind: FileOperationKind,
  public val status: FileOperationStatus,
  public val progress: ProgressSnapshot? = null,
  public val failureCode: FailureCode? = null,
) : WorkspaceEvent {
  init {
    require((status == FileOperationStatus.PROGRESS) == (progress != null)) {
      "Progress data is required only for progress events"
    }
    require((status == FileOperationStatus.FAILED) == (failureCode != null)) {
      "A failure code is required only for failed file operations"
    }
  }
}

public enum class WatcherStatus { STARTED, STOPPED, FAILED, RECONNECTED }

public data class FileWatcherChanged(
  public val workspaceId: WorkspaceId,
  public val watcherId: ResourceId,
  public val status: WatcherStatus,
  public val failureCode: FailureCode? = null,
) : WorkspaceEvent {
  init {
    require((status == WatcherStatus.FAILED) == (failureCode != null)) {
      "A failure code is required only for failed watchers"
    }
  }
}

public enum class FileSystemStatus { MOUNTED, UNMOUNTED, CHANGED, UNAVAILABLE }

public data class FileSystemChanged(
  public val workspaceId: WorkspaceId,
  public val status: FileSystemStatus,
  public val resourceId: ResourceId,
  public val failureCode: FailureCode? = null,
) : WorkspaceEvent {
  init {
    require((status == FileSystemStatus.UNAVAILABLE) == (failureCode != null)) {
      "A failure code is required only for unavailable file systems"
    }
  }
}

public enum class RecentFileTransition { ADDED, REMOVED, CLEARED }

public data class RecentFileChanged(
  public val workspaceId: WorkspaceId,
  public val transition: RecentFileTransition,
  public val fileId: FileId? = null,
) : WorkspaceEvent {
  init {
    require((transition == RecentFileTransition.CLEARED) == (fileId == null)) {
      "fileId is required except when the recent file list is cleared"
    }
  }
}

public data class FileTreeState(
  public val workspaceId: WorkspaceId,
  public val snapshot: ResourceId,
  public val selectedFileId: FileId?,
  public val expandedNodeCount: Int,
  public val revision: EventVersion,
) {
  init {
    require(expandedNodeCount >= 0) { "expandedNodeCount must be non-negative" }
  }
}

public enum class FileTreeTransition { EXPANDED, COLLAPSED, SELECTED, REFRESHED, NODE_CHANGED }

public data class FileTreeChanged(
  public val workspaceId: WorkspaceId,
  public val nodeId: ResourceId,
  public val transition: FileTreeTransition,
  public val revision: EventVersion,
) : WorkspaceEvent

public enum class FileMetadataKind { METADATA, PERMISSIONS, LOADED, RELEASED, UNAVAILABLE }

public data class FileMetadataChanged(
  public val workspaceId: WorkspaceId,
  public val fileId: FileId,
  public val revision: EventVersion,
  public val kind: FileMetadataKind,
  public val failureCode: FailureCode? = null,
) : WorkspaceEvent {
  init {
    require((kind == FileMetadataKind.UNAVAILABLE) == (failureCode != null)) {
      "A failure code is required only for unavailable file metadata"
    }
  }
}
