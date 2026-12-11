package com.zerostudio.idea.actions.core.execution

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.context.ActionValue
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionTaskId
import java.time.Instant
import java.util.Collections

enum class ActionSource {
  TOOLBAR, MENU, CONTEXT_MENU, COMMAND_PALETTE, SHORTCUT, NAVIGATION, AUTOMATION, PROGRAMMATIC,
}
class ActionParameters(values: Map<String, ActionValue> = emptyMap()) {
  val values: Map<String, ActionValue> = Collections.unmodifiableMap(LinkedHashMap(values))
  init { require(this.values.keys.none(String::isBlank)) }
  operator fun get(key: String): ActionValue? = values[key]

  fun validate(schema: com.zerostudio.idea.actions.core.model.ActionParameterSchema):
    List<com.zerostudio.idea.actions.core.model.ActionParameterViolation> =
    schema.validate(values)

  fun withDefaults(
    schema: com.zerostudio.idea.actions.core.model.ActionParameterSchema,
  ): ActionParameters {
    val completed = schema.applyDefaults(values)
    val violations = schema.validate(completed)
    if (violations.isNotEmpty()) {
      throw ActionParameterValidationException(schema.id, violations)
    }
    return ActionParameters(completed)
  }

  companion object { val Empty = ActionParameters() }
}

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
