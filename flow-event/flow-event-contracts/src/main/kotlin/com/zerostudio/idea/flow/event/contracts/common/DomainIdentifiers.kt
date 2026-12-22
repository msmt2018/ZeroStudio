package com.zerostudio.idea.flow.event.contracts.common

/** Stable opaque identity for a runtime resource referenced by domain events. */
@JvmInline
public value class ResourceId(public val value: String) {
  init { requireStableId(value, "ResourceId") }
}

/** Stable opaque identity for a permission referenced by security events. */
@JvmInline
public value class PermissionId(public val value: String) {
  init { requireStableId(value, "PermissionId") }
}

/** Stable opaque identity for a notification referenced by security events. */
@JvmInline
public value class NotificationId(public val value: String) {
  init { requireStableId(value, "NotificationId") }
}

/** Stable opaque identity for an action referenced by interaction events. */
@JvmInline
public value class ActionId(public val value: String) {
  init { requireStableId(value, "ActionId") }
}

/** Stable opaque identity for a navigation route referenced by interaction events. */
@JvmInline
public value class RouteId(public val value: String) {
  init { requireStableId(value, "RouteId") }
}

/** Stable opaque identity for a capability referenced by capability events. */
@JvmInline
public value class CapabilityId(public val value: String) {
  init { requireStableId(value, "CapabilityId") }
}

/** Stable opaque identity for a diagnostic referenced by debugger events. */
@JvmInline
public value class DiagnosticId(public val value: String) {
  init { requireStableId(value, "DiagnosticId") }
}

/** Stable key for a settings entry. */
@JvmInline
public value class SettingKey(public val value: String) {
  init { requireStableId(value, "SettingKey") }
}

/** Stable opaque identity for an assistant message. */
@JvmInline
public value class MessageId(public val value: String) {
  init { requireStableId(value, "MessageId") }
}

/** Stable opaque identity for a collaboration or Git conflict record. */
@JvmInline
public value class ConflictId(public val value: String) {
  init { requireStableId(value, "ConflictId") }
}

/** Stable opaque identity for a debugger breakpoint. */
@JvmInline
public value class BreakpointId(public val value: String) {
  init { requireStableId(value, "BreakpointId") }
}

/** Stable opaque identity for a Git branch within a repository. */
@JvmInline
public value class BranchId(public val value: String) {
  init { requireStableId(value, "BranchId") }
}

/** Stable opaque identity for a Git stash within a repository. */
@JvmInline
public value class StashId(public val value: String) {
  init { requireStableId(value, "StashId") }
}

/** Stable opaque identity for an interactive or preview component. */
@JvmInline
public value class ComponentId(public val value: String) {
  init { requireStableId(value, "ComponentId") }
}

/** Stable opaque identity for a symbol in an indexed code model. */
@JvmInline
public value class SymbolId(public val value: String) {
  init { requireStableId(value, "SymbolId") }
}

/** Stable opaque identity for a persisted storage snapshot. */
@JvmInline
public value class SnapshotId(public val value: String) {
  init { requireStableId(value, "SnapshotId") }
}
