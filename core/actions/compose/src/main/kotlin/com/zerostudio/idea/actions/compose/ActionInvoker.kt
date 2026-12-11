package com.zerostudio.idea.actions.compose

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionConcurrencyPolicy
import com.zerostudio.idea.actions.core.execution.ActionDispatchResult
import com.zerostudio.idea.actions.core.execution.ActionDispatcher
import com.zerostudio.idea.actions.core.execution.ActionExecutionPolicy
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.execution.ActionParameters
import com.zerostudio.idea.actions.core.execution.ActionSource
import com.zerostudio.idea.actions.core.model.ActionTaskId
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.task.ActionTaskOwner
import java.util.UUID

/**
 * Host-owned invocation facade shared by Compose surfaces.
 *
 * It deliberately receives an immutable domain context supplier and an explicit task owner.
 * The renderer does not retain Activity/Fragment/View objects, call handlers directly, or choose
 * a global lifecycle. A host should create one invoker per stable owner scope and close that owner
 * when its Project, Editor Session, or visible navigation entry ends.
 */
class ActionInvoker(
    private val dispatcher: ActionDispatcher,
    private val owner: ActionTaskOwner,
    private val context: () -> ActionContext,
    private val parameters: (ActionDefinition) -> ActionParameters = { ActionParameters.Empty },
    private val executionPolicy: (ActionDefinition) -> ActionExecutionPolicy = {
        ActionExecutionPolicy.Cpu
    },
    private val concurrencyPolicy: (ActionDefinition) -> ActionConcurrencyPolicy = {
        ActionConcurrencyPolicy.PARALLEL
    },
    private val timeoutMillis: (ActionDefinition) -> Long? = { null },
) {
    fun invoke(
        definition: ActionDefinition,
        source: ActionSource,
    ): ActionDispatchResult {
        val request = ActionExecutionRequest(
            actionId = definition.id,
            taskId = ActionTaskId(UUID.randomUUID().toString()),
            context = context(),
            parameters = parameters(definition),
            source = source,
        )
        return dispatcher.dispatch(
            request = request,
            owner = owner,
            policy = executionPolicy(definition),
            concurrency = concurrencyPolicy(definition),
            timeoutMillis = timeoutMillis(definition),
        )
    }
}
