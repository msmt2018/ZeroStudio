package com.zerostudio.idea.actions.core.model

import com.zerostudio.idea.actions.core.context.ActionValue
import java.util.Collections

enum class ActionParameterType {
  TEXT,
  BOOLEAN,
  INTEGER,
  DECIMAL,
  TEXT_LIST,
}

/** A single typed input admitted by an action's versioned parameter contract. */
data class ActionParameterField(
  val key: String,
  val type: ActionParameterType,
  val required: Boolean = false,
  val defaultValue: ActionValue? = null,
) {
  init {
    require(key.isNotBlank()) { "Action parameter key cannot be blank" }
    require(defaultValue == null || defaultValue.matches(type)) {
      "Default value for parameter '$key' does not match $type"
    }
    require(!required || defaultValue == null) {
      "Required parameter '$key' cannot also declare a default value"
    }
  }
}

class ActionParameterSchema(
  val id: String,
  val version: Int,
  fields: Collection<ActionParameterField>,
  val allowUnknownParameters: Boolean = false,
) {
  val fields: List<ActionParameterField> = Collections.unmodifiableList(fields.toList())
  private val fieldsByKey: Map<String, ActionParameterField> =
    Collections.unmodifiableMap(this.fields.associateBy(ActionParameterField::key))

  init {
    require(id.isNotBlank()) { "Action parameter schema ID cannot be blank" }
    require(version > 0) { "Action parameter schema version must be positive" }
    require(fieldsByKey.size == this.fields.size) { "Action parameter schema contains duplicate keys" }
  }

  operator fun get(key: String): ActionParameterField? = fieldsByKey[key]

  fun validate(values: Map<String, ActionValue>): List<ActionParameterViolation> {
    val violations = ArrayList<ActionParameterViolation>()
    fields.forEach { field ->
      val value = values[field.key]
      when {
        value == null && field.required ->
          violations += ActionParameterViolation(field.key, "Required parameter is missing")
        value != null && !value.matches(field.type) ->
          violations += ActionParameterViolation(
            field.key,
            "Expected ${field.type} but received ${value.typeName()}",
          )
      }
    }
    if (!allowUnknownParameters) {
      values.keys.asSequence()
        .filter { it !in fieldsByKey }
        .sorted()
        .forEach { key ->
          violations += ActionParameterViolation(key, "Parameter is not declared by schema '$id'")
        }
    }
    return Collections.unmodifiableList(violations)
  }

  fun applyDefaults(values: Map<String, ActionValue>): Map<String, ActionValue> {
    val merged = LinkedHashMap(values)
    fields.forEach { field ->
      if (field.key !in merged) field.defaultValue?.let { merged[field.key] = it }
    }
    return Collections.unmodifiableMap(merged)
  }
}

data class ActionParameterViolation(
  val key: String,
  val message: String,
) {
  init { require(key.isNotBlank() && message.isNotBlank()) }
}

private fun ActionValue.matches(type: ActionParameterType): Boolean = when (type) {
  ActionParameterType.TEXT -> this is ActionValue.Text
  ActionParameterType.BOOLEAN -> this is ActionValue.Flag
  ActionParameterType.INTEGER -> this is ActionValue.Integer
  ActionParameterType.DECIMAL -> this is ActionValue.Decimal
  ActionParameterType.TEXT_LIST -> this is ActionValue.TextList
}

private fun ActionValue.typeName(): String = when (this) {
  is ActionValue.Text -> "TEXT"
  is ActionValue.Flag -> "BOOLEAN"
  is ActionValue.Integer -> "INTEGER"
  is ActionValue.Decimal -> "DECIMAL"
  is ActionValue.TextList -> "TEXT_LIST"
}
