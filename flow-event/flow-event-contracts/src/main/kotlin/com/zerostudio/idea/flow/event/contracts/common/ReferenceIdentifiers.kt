package com.zerostudio.idea.flow.event.contracts.common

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

/** Stable key for a preview component property; the property's value is never embedded. */
@JvmInline
public value class PropertyKey(public val value: String) {
  init { requireStableId(value, "PropertyKey") }
}
