package com.zerostudio.idea.actions.core.handler

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.actions.core.state.ActionState

/** Handler implementations must not retain Activity, Fragment, View or Compose host instances. */
interface ActionHandler {
  val definition: ActionDefinition
  suspend fun evaluate(context: ActionContext): ActionState
  suspend fun execute(request: ActionExecutionRequest): ActionResult
}
