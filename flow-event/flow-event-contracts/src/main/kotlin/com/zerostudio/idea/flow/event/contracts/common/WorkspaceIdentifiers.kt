package com.zerostudio.idea.flow.event.contracts.common

/** Stable opaque WorkspaceId identity; it does not grant access or authorization. */
@JvmInline
public value class WorkspaceId(public val value: String) {
  init { requireStableId(value, "WorkspaceId") }
}

/** Stable opaque ProjectId identity; it does not grant access or authorization. */
@JvmInline
public value class ProjectId(public val value: String) {
  init { requireStableId(value, "ProjectId") }
}

/** Stable opaque ModuleId identity; it does not grant access or authorization. */
@JvmInline
public value class ModuleId(public val value: String) {
  init { requireStableId(value, "ModuleId") }
}

/** Stable opaque DocumentId identity; it does not grant access or authorization. */
@JvmInline
public value class DocumentId(public val value: String) {
  init { requireStableId(value, "DocumentId") }
}

/** Stable opaque EditorInstanceId identity; it does not grant access or authorization. */
@JvmInline
public value class EditorInstanceId(public val value: String) {
  init { requireStableId(value, "EditorInstanceId") }
}

/** Stable opaque FileId identity; it does not grant access or authorization. */
@JvmInline
public value class FileId(public val value: String) {
  init { requireStableId(value, "FileId") }
}

/** Stable opaque RepositoryId identity; it does not grant access or authorization. */
@JvmInline
public value class RepositoryId(public val value: String) {
  init { requireStableId(value, "RepositoryId") }
}

/** Stable opaque WindowId identity; it does not grant access or authorization. */
@JvmInline
public value class WindowId(public val value: String) {
  init { requireStableId(value, "WindowId") }
}

/** Stable opaque PreviewId identity; it does not grant access or authorization. */
@JvmInline
public value class PreviewId(public val value: String) {
  init { requireStableId(value, "PreviewId") }
}

/** Stable opaque PluginId identity; it does not grant access or authorization. */
@JvmInline
public value class PluginId(public val value: String) {
  init { requireStableId(value, "PluginId") }
}

/** Stable opaque ExtensionId identity; it does not grant access or authorization. */
@JvmInline
public value class ExtensionId(public val value: String) {
  init { requireStableId(value, "ExtensionId") }
}

/** Stable opaque ServerId identity; it does not grant access or authorization. */
@JvmInline
public value class ServerId(public val value: String) {
  init { requireStableId(value, "ServerId") }
}

/** Stable opaque AccountId identity; it does not grant access or authorization. */
@JvmInline
public value class AccountId(public val value: String) {
  init { requireStableId(value, "AccountId") }
}

/** Stable opaque ActorId identity; it does not grant access or authorization. */
@JvmInline
public value class ActorId(public val value: String) {
  init { requireStableId(value, "ActorId") }
}

/** Stable opaque DeviceId identity; it does not grant access or authorization. */
@JvmInline
public value class DeviceId(public val value: String) {
  init { requireStableId(value, "DeviceId") }
}

/** Stable opaque InstallId identity; it does not grant access or authorization. */
@JvmInline
public value class InstallId(public val value: String) {
  init { requireStableId(value, "InstallId") }
}
