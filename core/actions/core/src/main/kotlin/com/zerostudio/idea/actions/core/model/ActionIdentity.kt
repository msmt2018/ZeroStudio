package com.zerostudio.idea.actions.core.model

/** Stable domain-qualified action identity. Never derive it from a hash code or UI resource ID. */
@JvmInline
value class ActionId(val value: String) {
  init { require(ID_PATTERN.matches(value)) { "Invalid ActionId: " + value } }
  override fun toString(): String = value
  private companion object { val ID_PATTERN = Regex("[a-z][a-z0-9]*(?:[._-][A-Za-z0-9]+)+") }
}
@JvmInline
value class ActionProviderId(val value: String) {
  init { require(ID_PATTERN.matches(value)) { "Invalid ActionProviderId: " + value } }
  override fun toString(): String = value
  private companion object { val ID_PATTERN = Regex("[a-z][a-z0-9]*(?:[._-][A-Za-z0-9]+)+") }
}
@JvmInline
value class ActionGroupId(val value: String) {
  init { require(ID_PATTERN.matches(value)) { "Invalid ActionGroupId: " + value } }
  override fun toString(): String = value
  private companion object { val ID_PATTERN = Regex("[a-z][a-z0-9]*(?:[._-][A-Za-z0-9]+)+") }
}
@JvmInline
value class ActionContextId(val value: String) {
  init { require(value.isNotBlank()) { "ActionContextId cannot be blank" } }
  override fun toString(): String = value
}
@JvmInline
value class ActionTaskId(val value: String) {
  init { require(value.isNotBlank()) { "ActionTaskId cannot be blank" } }
  override fun toString(): String = value
}

/** Monotonic, non-negative revision used to reject stale action-context updates. */
@JvmInline
value class ActionRevision(val value: Long) : Comparable<ActionRevision> {
  init { require(value >= 0L) { "ActionRevision cannot be negative" } }

  override fun compareTo(other: ActionRevision): Int = value.compareTo(other.value)

  fun next(): ActionRevision {
    check(value < Long.MAX_VALUE) { "ActionRevision cannot advance beyond Long.MAX_VALUE" }
    return ActionRevision(value + 1L)
  }

  fun isNewerThan(other: ActionRevision): Boolean = value > other.value

  fun isOlderThan(other: ActionRevision): Boolean = value < other.value

  companion object {
    val ZERO: ActionRevision = ActionRevision(0L)

    fun of(value: Long): ActionRevision = ActionRevision(value)
  }
}
