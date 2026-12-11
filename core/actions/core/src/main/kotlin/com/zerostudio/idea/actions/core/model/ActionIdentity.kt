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
@JvmInline
value class ActionRevision(val value: Long) {
  init { require(value >= 0L) { "ActionRevision cannot be negative" } }
}
