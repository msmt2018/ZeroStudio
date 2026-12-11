package com.zerostudio.idea.actions.core.model

@JvmInline
value class ActionTreeId(val value: String) {
  init { require(value.isNotBlank()) { "ActionTreeId cannot be blank" } }
}

@JvmInline
value class ActionNodeId(val value: String) {
  init { require(value.isNotBlank()) { "ActionNodeId cannot be blank" } }
}
