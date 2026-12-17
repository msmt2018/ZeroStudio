package com.zerostudio.idea.actions.core.execution

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.context.ActionValue
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionTaskId
import java.time.Instant
import java.util.Collections

enum class ActionSource {
  TOOLBAR, SELECTION_TOOLBAR, MENU, CONTEXT_MENU, COMMAND_PALETTE, SHORTCUT, NAVIGATION, AUTOMATION, PROGRAMMATIC,
}
class ActionParameters(
  values: Map<String, ActionValue> = emptyMap(),
  val schemaId: String? = null,
  val schemaVersion: Int? = null,
) {
  val values: Map<String, ActionValue> = Collections.unmodifiableMap(LinkedHashMap(values))
  init {
    require(this.values.keys.none(String::isBlank))
    require((schemaId == null) == (schemaVersion == null)) {
      "Parameter schema ID and version must be supplied together"
    }
    require(schemaId == null || schemaId.isNotBlank())
    require(schemaVersion == null || schemaVersion > 0)
  }
  operator fun get(key: String): ActionValue? = values[key]

  fun validate(schema: com.zerostudio.idea.actions.core.model.ActionParameterSchema):
    List<com.zerostudio.idea.actions.core.model.ActionParameterViolation> =
    schema.validate(values)

  fun withDefaults(
    schema: com.zerostudio.idea.actions.core.model.ActionParameterSchema,
  ): ActionParameters {
    if (schemaId != null && (schemaId != schema.id || schemaVersion != schema.version)) {
      throw ActionParameterSchemaMismatchException(
        expectedSchemaId = schema.id,
        expectedVersion = schema.version,
        actualSchemaId = schemaId,
        actualVersion = schemaVersion!!,
      )
    }
    val completed = schema.applyDefaults(values)
    val violations = schema.validate(completed)
    if (violations.isNotEmpty()) {
      throw ActionParameterValidationException(schema.id, violations)
    }
    return ActionParameters(completed, schema.id, schema.version)
  }

  companion object {
    val Empty = ActionParameters()

    fun from(
      schema: com.zerostudio.idea.actions.core.model.ActionParameterSchema,
      values: Map<String, ActionValue>,
    ): ActionParameters = ActionParameters(values).withDefaults(schema)
  }
}

class ActionParameterSchemaMismatchException(
  val expectedSchemaId: String,
  val expectedVersion: Int,
  val actualSchemaId: String,
  val actualVersion: Int,
) : IllegalArgumentException(
  "Action parameter schema mismatch: expected '$expectedSchemaId' v$expectedVersion, " +
    "received '$actualSchemaId' v$actualVersion"
)

class ActionParameterValidationException(
  val schemaId: String,
  val violations: List<com.zerostudio.idea.actions.core.model.ActionParameterViolation>,
) : IllegalArgumentException(
  "Action parameter validation failed for schema '$schemaId': " +
    violations.joinToString { "${it.key}: ${it.message}" }
) {
  init {
    require(schemaId.isNotBlank())
    require(violations.isNotEmpty())
  }
}
data class ActionExecutionRequest(
  val actionId: ActionId,
  val taskId: ActionTaskId,
  val context: ActionContext,
  val parameters: ActionParameters = ActionParameters.Empty,
  val source: ActionSource,
  val requestedAt: Instant = Instant.now(),
)
