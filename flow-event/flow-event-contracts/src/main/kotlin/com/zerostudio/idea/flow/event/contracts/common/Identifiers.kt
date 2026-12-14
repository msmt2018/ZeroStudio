package com.zerostudio.idea.flow.event.contracts.common

import com.zerostudio.idea.flow.event.core.model.EventVersion

internal fun requireStableId(value: String, name: String) {
  require(value.isNotBlank()) { "$name must not be blank" }
  require(value.length <= 256) { "$name must be at most 256 characters" }
}

@JvmInline public value class WorkspaceId(public val value: String) {
  init { requireStableId(value, "WorkspaceId") }
}

@JvmInline public value class ProjectId(public val value: String) {
  init { requireStableId(value, "ProjectId") }
}

@JvmInline public value class DocumentId(public val value: String) {
  init { requireStableId(value, "DocumentId") }
}

@JvmInline public value class EditorInstanceId(public val value: String) {
  init { requireStableId(value, "EditorInstanceId") }
}

@JvmInline public value class ResourceId(public val value: String) {
  init { requireStableId(value, "ResourceId") }
}

@JvmInline public value class TaskId(public val value: String) {
  init { requireStableId(value, "TaskId") }
}

@JvmInline public value class SessionId(public val value: String) {
  init { requireStableId(value, "SessionId") }
}

@JvmInline public value class PluginId(public val value: String) {
  init { requireStableId(value, "PluginId") }
}

@JvmInline public value class RequestId(public val value: String) {
  init { requireStableId(value, "RequestId") }
}

@JvmInline public value class FileId(public val value: String) {
  init { requireStableId(value, "FileId") }
}

@JvmInline public value class OperationId(public val value: String) {
  init { requireStableId(value, "OperationId") }
}

@JvmInline public value class WindowId(public val value: String) {
  init { requireStableId(value, "WindowId") }
}

@JvmInline public value class BuildId(public val value: String) {
  init { requireStableId(value, "BuildId") }
}

@JvmInline public value class RepositoryId(public val value: String) {
  init { requireStableId(value, "RepositoryId") }
}

@JvmInline public value class SearchId(public val value: String) {
  init { requireStableId(value, "SearchId") }
}

@JvmInline public value class ConversationId(public val value: String) {
  init { requireStableId(value, "ConversationId") }
}

@JvmInline public value class AgentId(public val value: String) {
  init { requireStableId(value, "AgentId") }
}

@JvmInline public value class ToolCallId(public val value: String) {
  init { requireStableId(value, "ToolCallId") }
}

@JvmInline public value class PreviewId(public val value: String) {
  init { requireStableId(value, "PreviewId") }
}

@JvmInline public value class AccountId(public val value: String) {
  init { requireStableId(value, "AccountId") }
}

@JvmInline public value class PermissionId(public val value: String) {
  init { requireStableId(value, "PermissionId") }
}

@JvmInline public value class ActorId(public val value: String) {
  init { requireStableId(value, "ActorId") }
}

@JvmInline public value class ServerId(public val value: String) {
  init { requireStableId(value, "ServerId") }
}

@JvmInline public value class CapabilityId(public val value: String) {
  init { requireStableId(value, "CapabilityId") }
}

@JvmInline public value class TransferId(public val value: String) {
  init { requireStableId(value, "TransferId") }
}

@JvmInline public value class BreakpointId(public val value: String) {
  init { requireStableId(value, "BreakpointId") }
}

@JvmInline public value class ConflictId(public val value: String) {
  init { requireStableId(value, "ConflictId") }
}

@JvmInline public value class NotificationId(public val value: String) {
  init { requireStableId(value, "NotificationId") }
}

@JvmInline public value class DiagnosticId(public val value: String) {
  init { requireStableId(value, "DiagnosticId") }
}

@JvmInline public value class MessageId(public val value: String) {
  init { requireStableId(value, "MessageId") }
}

@JvmInline public value class ComponentId(public val value: String) {
  init { requireStableId(value, "ComponentId") }
}

@JvmInline public value class SettingKey(public val value: String) {
  init { requireStableId(value, "SettingKey") }
}

/** Path relative to a workspace root; absolute paths and parent traversal are rejected. */
@JvmInline
public value class WorkspacePath(public val value: String) {
  init {
    require(value.isNotBlank()) { "WorkspacePath must not be blank" }
    val normalized = value.replace('\\', '/')
    val hasDrivePrefix = normalized.length >= 2 &&
      (normalized[0] in 'A'..'Z' || normalized[0] in 'a'..'z') &&
      normalized[1] == ':'
    require(!normalized.startsWith('/') && !hasDrivePrefix) {
      "WorkspacePath must be relative"
    }
    require(normalized.none { Character.isISOControl(it) }) {
      "WorkspacePath must not contain control characters"
    }
    require(normalized.split('/').none { it == ".." }) {
      "WorkspacePath must not traverse above its workspace"
    }
    require(value.length <= 4_096) { "WorkspacePath must be at most 4096 characters" }
  }
}

/** Safe stable error category; public contracts never carry Throwable or raw error text. */
public enum class FailureCode {
  INVALID_INPUT,
  NOT_FOUND,
  PERMISSION_DENIED,
  RESOURCE_UNAVAILABLE,
  NETWORK_UNAVAILABLE,
  TIMEOUT,
  CONFLICT,
  CANCELLED,
  INTERNAL,
}

/** Progress counters are monotonic within one operation and never encode a percentage guess. */
public data class ProgressSnapshot(
  public val completedUnits: Long,
  public val totalUnits: Long? = null,
) {
  init {
    require(completedUnits >= 0L) { "completedUnits must be non-negative" }
    require(totalUnits == null || totalUnits >= completedUnits) {
      "totalUnits must be greater than or equal to completedUnits"
    }
  }
}

/** State revisions use Core's domain revision type, never a delivery sequence. */
public typealias ContractRevision = EventVersion
