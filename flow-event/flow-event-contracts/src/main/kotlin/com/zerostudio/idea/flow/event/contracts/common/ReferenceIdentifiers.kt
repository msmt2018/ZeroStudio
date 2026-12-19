package com.zerostudio.idea.flow.event.contracts.common

/** Stable opaque ResourceId identity; it does not grant access or authorization. */
@JvmInline
public value class ResourceId(public val value: String) {
  init { requireStableId(value, "ResourceId") }
}

/** Stable opaque CapabilityId identity; it does not grant access or authorization. */
@JvmInline
public value class CapabilityId(public val value: String) {
  init { requireStableId(value, "CapabilityId") }
}

/** Stable opaque PermissionId identity; it does not grant access or authorization. */
@JvmInline
public value class PermissionId(public val value: String) {
  init { requireStableId(value, "PermissionId") }
}

/** Stable opaque BreakpointId identity; it does not grant access or authorization. */
@JvmInline
public value class BreakpointId(public val value: String) {
  init { requireStableId(value, "BreakpointId") }
}

/** Stable opaque ConflictId identity; it does not grant access or authorization. */
@JvmInline
public value class ConflictId(public val value: String) {
  init { requireStableId(value, "ConflictId") }
}

/** Stable opaque NotificationId identity; it does not grant access or authorization. */
@JvmInline
public value class NotificationId(public val value: String) {
  init { requireStableId(value, "NotificationId") }
}

/** Stable opaque DiagnosticId identity; it does not grant access or authorization. */
@JvmInline
public value class DiagnosticId(public val value: String) {
  init { requireStableId(value, "DiagnosticId") }
}

/** Stable opaque MessageId identity; it does not grant access or authorization. */
@JvmInline
public value class MessageId(public val value: String) {
  init { requireStableId(value, "MessageId") }
}

/** Stable opaque ComponentId identity; it does not grant access or authorization. */
@JvmInline
public value class ComponentId(public val value: String) {
  init { requireStableId(value, "ComponentId") }
}

/** Stable opaque SettingKey identity; it does not grant access or authorization. */
@JvmInline
public value class SettingKey(public val value: String) {
  init { requireStableId(value, "SettingKey") }
}

/** Stable opaque ActionId identity; it does not grant access or authorization. */
@JvmInline
public value class ActionId(public val value: String) {
  init { requireStableId(value, "ActionId") }
}

/** Stable opaque RouteId identity; it does not grant access or authorization. */
@JvmInline
public value class RouteId(public val value: String) {
  init { requireStableId(value, "RouteId") }
}

/** Stable opaque ShortcutId identity; it does not grant access or authorization. */
@JvmInline
public value class ShortcutId(public val value: String) {
  init { requireStableId(value, "ShortcutId") }
}

/** Stable opaque TemplateId identity; it does not grant access or authorization. */
@JvmInline
public value class TemplateId(public val value: String) {
  init { requireStableId(value, "TemplateId") }
}

/** Stable opaque LicenseId identity; it does not grant access or authorization. */
@JvmInline
public value class LicenseId(public val value: String) {
  init { requireStableId(value, "LicenseId") }
}

/** Stable opaque SnapshotId identity; it does not grant access or authorization. */
@JvmInline
public value class SnapshotId(public val value: String) {
  init { requireStableId(value, "SnapshotId") }
}

/** Stable opaque BranchId identity; it does not grant access or authorization. */
@JvmInline
public value class BranchId(public val value: String) {
  init { requireStableId(value, "BranchId") }
}

/** Stable opaque StashId identity; it does not grant access or authorization. */
@JvmInline
public value class StashId(public val value: String) {
  init { requireStableId(value, "StashId") }
}

/** Stable opaque CheckpointId identity; it does not grant access or authorization. */
@JvmInline
public value class CheckpointId(public val value: String) {
  init { requireStableId(value, "CheckpointId") }
}

/** Stable opaque SymbolId identity; it does not grant access or authorization. */
@JvmInline
public value class SymbolId(public val value: String) {
  init { requireStableId(value, "SymbolId") }
}

/** Stable opaque CommandId identity; it does not grant access or authorization. */
@JvmInline
public value class CommandId(public val value: String) {
  init { requireStableId(value, "CommandId") }
}

/** Stable opaque WarningCode identity; it does not grant access or authorization. */
@JvmInline
public value class WarningCode(public val value: String) {
  init { requireStableId(value, "WarningCode") }
}

/** Stable opaque MetricId identity; it does not grant access or authorization. */
@JvmInline
public value class MetricId(public val value: String) {
  init { requireStableId(value, "MetricId") }
}

/** Stable opaque DiffResourceId identity; it does not grant access or authorization. */
@JvmInline
public value class DiffResourceId(public val value: String) {
  init { requireStableId(value, "DiffResourceId") }
}
