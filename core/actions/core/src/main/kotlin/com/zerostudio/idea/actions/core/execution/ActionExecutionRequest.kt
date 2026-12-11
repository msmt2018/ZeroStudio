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
  companion object { val Empty = ActionParameters() }
}
data class ActionExecutionRequest(
  val actionId: ActionId,
  val taskId: ActionTaskId,
  val context: ActionContext,
  val parameters: ActionParameters = ActionParameters.Empty,
  val source: ActionSource,
  val requestedAt: Instant = Instant.now(),
)
