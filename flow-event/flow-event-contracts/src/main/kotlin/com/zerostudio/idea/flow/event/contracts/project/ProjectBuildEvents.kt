package com.zerostudio.idea.flow.event.contracts.project

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions

import com.zerostudio.idea.flow.event.contracts.common.requireStableId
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

/**
 * Stable typed topic definitions for the Project / Build contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object ProjectBuildTopics {
  public val events: EventTopic<ProjectBuildEvent> =
    EventTopic.of<ProjectBuildEvent>("zerostudio.project-build.events", schemaVersion = ContractSchemaVersions.PROJECT_BUILD)
}

/**
 * Reported transition labels in the Project / Build domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class ProjectTransition { INITIALIZED, OPENED, CLOSED, SWITCHED, RELOADED }

/**
 * ProjectLifecycleChanged is a Project/Build-domain contract describing an authoritative cross-module fact.
 * The owning Project/Build producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. project, module, build, task, dependency, sync, artifact and environment facts; build logs remain on bounded dedicated streams.
 */
public data class ProjectLifecycleChanged(
  public val projectId: ProjectId,
  public val transition: ProjectTransition,
  public val revision: EventVersion,
) : ProjectBuildEvent

/**
 * Reported transition labels in the Project / Build domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class ModuleTransition { ADDED, REMOVED, CHANGED, SYNC_STARTED, SYNC_COMPLETED }

/**
 * ModuleChanged is a Project/Build-domain contract describing an authoritative cross-module fact.
 * The owning Project/Build producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. project, module, build, task, dependency, sync, artifact and environment facts; build logs remain on bounded dedicated streams.
 */
public data class ModuleChanged(
  public val projectId: ProjectId,
  /** Stable module identity within the owning project; not a display name.
   */
  public val moduleId: String,
  public val transition: ModuleTransition,
  public val revision: EventVersion,
) : ProjectBuildEvent {
  init {
    requireStableId(moduleId, "moduleId")
  }
}

/**
 * Reported lifecycle or progress states in the Project / Build domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class BuildStatus { QUEUED, STARTED, PROGRESS, COMPLETED, FAILED, CANCELLED }

/**
 * BuildLifecycleChanged is a Project/Build-domain contract describing an authoritative cross-module fact.
 * The owning Project/Build producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. project, module, build, task, dependency, sync, artifact and environment facts; build logs remain on bounded dedicated streams.
 */
public data class BuildLifecycleChanged(
  public val buildId: BuildId,
  public val projectId: ProjectId,
  public val status: BuildStatus,
  /** Aggregate completed/total work counters for the reported build or task operation.
   */
  public val progress: ProgressSnapshot? = null,
  public val failureCode: FailureCode? = null,
) : ProjectBuildEvent {
  init {
    require(status == BuildStatus.PROGRESS == (progress != null)) {
      "Progress data is required only for progress events"
    }
    require(status == BuildStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed builds"
    }
  }
}

/**
 * Reported lifecycle or progress states in the Project / Build domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class TaskStatus { QUEUED, STARTED, PROGRESS, COMPLETED, FAILED, CANCELLED }

/**
 * TaskLifecycleChanged is a Project/Build-domain contract describing an authoritative cross-module fact.
 * The owning Project/Build producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. project, module, build, task, dependency, sync, artifact and environment facts; build logs remain on bounded dedicated streams.
 */
public data class TaskLifecycleChanged(
  public val taskId: TaskId,
  public val buildId: BuildId,
  public val status: TaskStatus,
  /** Aggregate completed/total work counters for the reported build or task operation.
   */
  public val progress: ProgressSnapshot? = null,
  public val failureCode: FailureCode? = null,
) : ProjectBuildEvent {
  init {
    require(status == TaskStatus.PROGRESS == (progress != null)) {
      "Progress data is required only for progress events"
    }
    require(status == TaskStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed tasks"
    }
  }
}

/**
 * Reported lifecycle or progress states in the Project / Build domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class DependencyStatus { RESOLVED, FAILED, CHANGED }

/**
 * DependencyResolutionChanged is a Project/Build-domain contract describing an authoritative cross-module fact.
 * The owning Project/Build producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. project, module, build, task, dependency, sync, artifact and environment facts; build logs remain on bounded dedicated streams.
 */
public data class DependencyResolutionChanged(
  public val projectId: ProjectId,
  /** Dependency coordinate used by the resolver; resolved artifact bytes are not embedded.
   */
  public val coordinate: String,
  public val status: DependencyStatus,
  public val failureCode: FailureCode? = null,
) : ProjectBuildEvent {
  init {
    requireStableId(coordinate, "coordinate")
    require(status == DependencyStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed dependency resolution"
    }
  }
}

/**
 * Reported lifecycle or progress states in the Project / Build domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class GradleSyncStatus { STARTED, PROGRESS, COMPLETED, FAILED }

/**
 * GradleSyncChanged is a Project/Build-domain contract describing an authoritative cross-module fact.
 * The owning Project/Build producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. project, module, build, task, dependency, sync, artifact and environment facts; build logs remain on bounded dedicated streams.
 */
public data class GradleSyncChanged(
  public val projectId: ProjectId,
  public val operationId: OperationId,
  public val status: GradleSyncStatus,
  /** Aggregate completed/total work counters for the reported build or task operation.
   */
  public val progress: ProgressSnapshot? = null,
  public val failureCode: FailureCode? = null,
) : ProjectBuildEvent {
  init {
    require(status == GradleSyncStatus.PROGRESS == (progress != null)) {
      "Progress data is required only for sync progress"
    }
    require(status == GradleSyncStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed Gradle sync"
    }
  }
}

/**
 * Reported transition labels in the Project / Build domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class ArtifactTransition { CREATED, UPDATED, DELETED }

/**
 * ArtifactChanged is a Project/Build-domain contract describing an authoritative cross-module fact.
 * The owning Project/Build producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. project, module, build, task, dependency, sync, artifact and environment facts; build logs remain on bounded dedicated streams.
 */
public data class ArtifactChanged(
  public val projectId: ProjectId,
  /** Stable artifact identity; artifact contents remain outside the event payload.
   */
  public val artifactId: String,
  public val transition: ArtifactTransition,
) : ProjectBuildEvent {
  init {
    requireStableId(artifactId, "artifactId")
  }
}

/**
 * BuildState is a Project/Build-domain contract describing an authoritative cross-module fact.
 * The owning Project/Build producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. project, module, build, task, dependency, sync, artifact and environment facts; build logs remain on bounded dedicated streams.
 */
public data class BuildState(
  public val buildId: BuildId,
  public val projectId: ProjectId,
  public val status: BuildStatus,
  /** Aggregate completed/total work counters for the reported build or task operation.
   */
  public val progress: ProgressSnapshot? = null,
) {
  init {
    require(status == BuildStatus.PROGRESS == (progress != null)) {
      "Progress data is required exactly for in-progress build snapshots"
    }
  }
}

/**
 * Terminal outcomes reported by the owning operation in the Project / Build domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class CompilationOutcome { COMPLETED, FAILED, CANCELLED }

/**
 * CompilationFinished is a Project/Build-domain contract describing an authoritative cross-module fact.
 * The owning Project/Build producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. project, module, build, task, dependency, sync, artifact and environment facts; build logs remain on bounded dedicated streams.
 */
public data class CompilationFinished(
  public val buildId: BuildId,
  public val projectId: ProjectId,
  public val outcome: CompilationOutcome,
  public val failureCode: FailureCode? = null,
) : ProjectBuildEvent {
  init {
    require(outcome == CompilationOutcome.FAILED == (failureCode != null)) {
      "A failure code is required only for failed compilation"
    }
  }
}

/**
 * Finite classification values used by domain event payloads in the Project / Build domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class EnvironmentComponent { SDK, JDK, NDK }

/**
 * BuildEnvironmentChanged is a Project/Build-domain contract describing an authoritative cross-module fact.
 * The owning Project/Build producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. project, module, build, task, dependency, sync, artifact and environment facts; build logs remain on bounded dedicated streams.
 */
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
