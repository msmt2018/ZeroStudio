package com.zerostudio.idea.flow.event.contracts.project

import com.zerostudio.idea.flow.event.contracts.common.BuildId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.ProgressSnapshot
import com.zerostudio.idea.flow.event.contracts.common.ProjectId
import com.zerostudio.idea.flow.event.contracts.common.TaskId
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventVersion

/** Project, module, build and task facts; logs remain on dedicated bounded streams. */
public sealed interface ProjectBuildEvent : Event

public object ProjectBuildTopics {
  public val events: EventTopic<ProjectBuildEvent> =
    EventTopic.of<ProjectBuildEvent>("zerostudio.project-build.events")
}

public enum class ProjectTransition { INITIALIZED, OPENED, CLOSED, SWITCHED, RELOADED }

public data class ProjectLifecycleChanged(
  public val projectId: ProjectId,
  public val transition: ProjectTransition,
  public val revision: EventVersion,
) : ProjectBuildEvent

public enum class ModuleTransition { ADDED, REMOVED, CHANGED, SYNC_STARTED, SYNC_COMPLETED }

public data class ModuleChanged(
  public val projectId: ProjectId,
  public val moduleId: String,
  public val transition: ModuleTransition,
  public val revision: EventVersion,
) : ProjectBuildEvent {
  init {
    require(moduleId.isNotBlank()) { "moduleId must not be blank" }
  }
}

public enum class BuildStatus { QUEUED, STARTED, PROGRESS, COMPLETED, FAILED, CANCELLED }

public data class BuildLifecycleChanged(
  public val buildId: BuildId,
  public val projectId: ProjectId,
  public val status: BuildStatus,
  public val progress: ProgressSnapshot? = null,
  public val failureCode: FailureCode? = null,
) : ProjectBuildEvent {
  init {
    require((status == BuildStatus.PROGRESS) == (progress != null)) {
      "Progress data is required only for progress events"
    }
    require((status == BuildStatus.FAILED) == (failureCode != null)) {
      "A failure code is required only for failed builds"
    }
  }
}

public enum class TaskStatus { QUEUED, STARTED, PROGRESS, COMPLETED, FAILED, CANCELLED }

public data class TaskLifecycleChanged(
  public val taskId: TaskId,
  public val buildId: BuildId,
  public val status: TaskStatus,
  public val progress: ProgressSnapshot? = null,
  public val failureCode: FailureCode? = null,
) : ProjectBuildEvent {
  init {
    require((status == TaskStatus.PROGRESS) == (progress != null)) {
      "Progress data is required only for progress events"
    }
    require((status == TaskStatus.FAILED) == (failureCode != null)) {
      "A failure code is required only for failed tasks"
    }
  }
}

public enum class DependencyStatus { RESOLVED, FAILED, CHANGED }

public data class DependencyResolutionChanged(
  public val projectId: ProjectId,
  public val coordinate: String,
  public val status: DependencyStatus,
  public val failureCode: FailureCode? = null,
) : ProjectBuildEvent {
  init {
    require(coordinate.isNotBlank()) { "coordinate must not be blank" }
    require((status == DependencyStatus.FAILED) == (failureCode != null)) {
      "A failure code is required only for failed dependency resolution"
    }
  }
}

public enum class GradleSyncStatus { STARTED, PROGRESS, COMPLETED, FAILED }

public data class GradleSyncChanged(
  public val projectId: ProjectId,
  public val operationId: OperationId,
  public val status: GradleSyncStatus,
  public val progress: ProgressSnapshot? = null,
  public val failureCode: FailureCode? = null,
) : ProjectBuildEvent {
  init {
    require((status == GradleSyncStatus.PROGRESS) == (progress != null)) {
      "Progress data is required only for sync progress"
    }
    require((status == GradleSyncStatus.FAILED) == (failureCode != null)) {
      "A failure code is required only for failed Gradle sync"
    }
  }
}

public enum class ArtifactTransition { CREATED, UPDATED, DELETED }

public data class ArtifactChanged(
  public val projectId: ProjectId,
  public val artifactId: String,
  public val transition: ArtifactTransition,
) : ProjectBuildEvent {
  init {
    require(artifactId.isNotBlank()) { "artifactId must not be blank" }
  }
}

public data class BuildState(
  public val buildId: BuildId,
  public val projectId: ProjectId,
  public val status: BuildStatus,
  public val progress: ProgressSnapshot? = null,
)

public enum class CompilationOutcome { COMPLETED, FAILED, CANCELLED }

public data class CompilationFinished(
  public val buildId: BuildId,
  public val projectId: ProjectId,
  public val outcome: CompilationOutcome,
  public val failureCode: FailureCode? = null,
) : ProjectBuildEvent {
  init {
    require((outcome == CompilationOutcome.FAILED) == (failureCode != null)) {
      "A failure code is required only for failed compilation"
    }
  }
}

public enum class EnvironmentComponent { SDK, JDK, NDK }

public data class BuildEnvironmentChanged(
  public val projectId: ProjectId,
  public val component: EnvironmentComponent,
  public val configurationRevision: EventVersion,
  public val valid: Boolean,
  public val failureCode: FailureCode? = null,
) : ProjectBuildEvent {
  init {
    require(valid == (failureCode == null)) {
      "A failure code is required only for an invalid build environment"
    }
  }
}
