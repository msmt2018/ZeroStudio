package com.zerostudio.idea.flow.event.contracts.common

import com.zerostudio.idea.flow.event.core.model.EventVersion

/** Enforces the shared non-blank and bounded representation for contract identifiers. */
internal fun requireStableId(value: String, name: String) {
  require(value.isNotBlank()) { "$name must not be blank" }
  require(value.length <= 256) { "$name must be at most 256 characters" }
  require(value.none { Character.isISOControl(it) }) {
    "$name must not contain control characters"
  }
}

/**
 * Stable opaque identifier for a workspace. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class WorkspaceId(public val value: String) {
  init { requireStableId(value, "WorkspaceId") }
}

/**
 * Stable opaque identifier for a project. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class ProjectId(public val value: String) {
  init { requireStableId(value, "ProjectId") }
}

/**
 * Stable opaque identifier for a document. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class DocumentId(public val value: String) {
  init { requireStableId(value, "DocumentId") }
}

/**
 * Stable opaque identifier for a editor instance. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class EditorInstanceId(public val value: String) {
  init { requireStableId(value, "EditorInstanceId") }
}

/**
 * Stable opaque identifier for a resource. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class ResourceId(public val value: String) {
  init { requireStableId(value, "ResourceId") }
}

/**
 * Stable opaque identifier for a task. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class TaskId(public val value: String) {
  init { requireStableId(value, "TaskId") }
}

/**
 * Stable opaque identifier for a session. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class SessionId(public val value: String) {
  init { requireStableId(value, "SessionId") }
}

/**
 * Stable opaque identifier for a plugin. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class PluginId(public val value: String) {
  init { requireStableId(value, "PluginId") }
}

/**
 * Stable opaque identifier for a request correlation. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class RequestId(public val value: String) {
  init { requireStableId(value, "RequestId") }
}

/**
 * Stable opaque identifier for a file. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class FileId(public val value: String) {
  init { requireStableId(value, "FileId") }
}

/**
 * Stable opaque identifier for a operation. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class OperationId(public val value: String) {
  init { requireStableId(value, "OperationId") }
}

/**
 * Stable opaque identifier for a window. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class WindowId(public val value: String) {
  init { requireStableId(value, "WindowId") }
}

/**
 * Stable opaque identifier for a build. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class BuildId(public val value: String) {
  init { requireStableId(value, "BuildId") }
}

/**
 * Stable opaque identifier for a repository. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class RepositoryId(public val value: String) {
  init { requireStableId(value, "RepositoryId") }
}

/**
 * Stable opaque identifier for a search. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class SearchId(public val value: String) {
  init { requireStableId(value, "SearchId") }
}

/**
 * Stable opaque identifier for a assistant conversation. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class ConversationId(public val value: String) {
  init { requireStableId(value, "ConversationId") }
}

/**
 * Stable opaque identifier for a agent. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class AgentId(public val value: String) {
  init { requireStableId(value, "AgentId") }
}

/**
 * Stable opaque identifier for a tool call. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class ToolCallId(public val value: String) {
  init { requireStableId(value, "ToolCallId") }
}

/**
 * Stable opaque identifier for a preview. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class PreviewId(public val value: String) {
  init { requireStableId(value, "PreviewId") }
}

/**
 * Stable opaque identifier for a account. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class AccountId(public val value: String) {
  init { requireStableId(value, "AccountId") }
}

/**
 * Stable opaque identifier for a permission. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class PermissionId(public val value: String) {
  init { requireStableId(value, "PermissionId") }
}

/**
 * Stable opaque identifier for a collaboration actor. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class ActorId(public val value: String) {
  init { requireStableId(value, "ActorId") }
}

/**
 * Stable opaque identifier for a language server. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class ServerId(public val value: String) {
  init { requireStableId(value, "ServerId") }
}

/**
 * Stable opaque identifier for a capability. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class CapabilityId(public val value: String) {
  init { requireStableId(value, "CapabilityId") }
}

/**
 * Stable opaque identifier for a transfer. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class TransferId(public val value: String) {
  init { requireStableId(value, "TransferId") }
}

/**
 * Stable opaque identifier for a breakpoint. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class BreakpointId(public val value: String) {
  init { requireStableId(value, "BreakpointId") }
}

/**
 * Stable opaque identifier for a conflict. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class ConflictId(public val value: String) {
  init { requireStableId(value, "ConflictId") }
}

/**
 * Stable opaque identifier for a notification. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class NotificationId(public val value: String) {
  init { requireStableId(value, "NotificationId") }
}

/**
 * Stable opaque identifier for a diagnostic. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class DiagnosticId(public val value: String) {
  init { requireStableId(value, "DiagnosticId") }
}

/**
 * Stable opaque identifier for a message. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class MessageId(public val value: String) {
  init { requireStableId(value, "MessageId") }
}

/**
 * Stable opaque identifier for a component. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
@JvmInline public value class ComponentId(public val value: String) {
  init { requireStableId(value, "ComponentId") }
}

/**
 * Stable opaque identifier for a setting key. Validation enforces a non-blank, bounded value;
 * the identifier itself does not grant access or confer authorization.
 */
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
