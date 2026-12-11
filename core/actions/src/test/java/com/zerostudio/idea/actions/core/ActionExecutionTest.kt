package com.zerostudio.idea.actions.core

import com.zerostudio.idea.actions.core.context.ActionContextSnapshot
import com.zerostudio.idea.actions.core.definition.ActionDefinition
import com.zerostudio.idea.actions.core.definition.ActionExecutionRequest
import com.zerostudio.idea.actions.core.definition.ActionHandler
import com.zerostudio.idea.actions.core.definition.ActionResult
import com.zerostudio.idea.actions.core.definition.ActionText
import com.zerostudio.idea.actions.core.definition.CancellationReason
import com.zerostudio.idea.actions.core.execution.ActionDispatcher
import com.zerostudio.idea.actions.core.execution.ActionExecutionDispatchers
import com.zerostudio.idea.actions.core.execution.ActionExecutionPolicy
import com.zerostudio.idea.actions.core.execution.ActionTaskOwner
import com.zerostudio.idea.actions.core.identity.ActionContextId
import com.zerostudio.idea.actions.core.identity.ActionId
import com.zerostudio.idea.actions.core.identity.ActionInvocationId
import com.zerostudio.idea.actions.core.identity.ActionProviderId
import com.zerostudio.idea.actions.core.registry.DefaultActionRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionExecutionTest {
    private val actionId = ActionId("editor.selection.selectAll")
    private val providerId = ActionProviderId("editor.selection")
    private val context = ActionContextSnapshot(applicationId = "zerostudio", contextId = ActionContextId("editor.main"))

    private fun registry(handler: ActionHandler): DefaultActionRegistry =
        DefaultActionRegistry().also {
            it.register(
                ActionDefinition(
                    id = actionId,
                    providerId = providerId,
                    title = ActionText("editor.selectAll", "Select all")
                ),
                handler
            )
        }

    private fun dispatcher(registry: DefaultActionRegistry) = ActionDispatcher(
        registry = registry,
        dispatchers = ActionExecutionDispatchers(
            main = Dispatchers.Unconfined,
            cpu = Dispatchers.Unconfined,
            io = Dispatchers.Unconfined,
            inherit = Dispatchers.Unconfined
        )
    )

    @Test
    fun successfulHandlerProducesTerminalSuccessState() = runBlocking {
        val registry = registry(object : ActionHandler {
            override suspend fun execute(request: ActionExecutionRequest) = ActionResult.Success()
        })
        val owner = ActionTaskOwner("test-success", dispatcher = Dispatchers.Unconfined)
        val task = dispatcher(registry).dispatch(
            ActionExecutionRequest(actionId, context, invocationId = ActionInvocationId("invoke.success")),
            owner,
            ActionExecutionPolicy.Cpu
        )

        assertEquals(ActionResult.Success(), task.await())
        assertEquals("SUCCEEDED", task.state.value.status.name)
        owner.close()
    }

    @Test
    fun handlerExceptionBecomesTypedFailureWithoutEscapingTaskScope() = runBlocking {
        val registry = registry(object : ActionHandler {
            override suspend fun execute(request: ActionExecutionRequest): ActionResult {
                throw IllegalStateException("storage unavailable")
            }
        })
        val owner = ActionTaskOwner("test-failure", dispatcher = Dispatchers.Unconfined)
        val task = dispatcher(registry).dispatch(
            ActionExecutionRequest(actionId, context, invocationId = ActionInvocationId("invoke.failure")),
            owner
        )

        val result = task.await()
        assertTrue(result is ActionResult.Failure)
        assertEquals("FAILED", task.state.value.status.name)
        owner.close()
    }

    @Test
    fun disabledActionIsRejectedBeforeHandlerExecution() = runBlocking {
        var executed = false
        val registry = registry(object : ActionHandler {
            override suspend fun evaluate(context: ActionContextSnapshot) =
                com.zerostudio.idea.actions.core.definition.ActionState(
                    enabled = false,
                    disabledReason = "No writable document"
                )

            override suspend fun execute(request: ActionExecutionRequest): ActionResult {
                executed = true
                return ActionResult.Success()
            }
        })
        val owner = ActionTaskOwner("test-disabled", dispatcher = Dispatchers.Unconfined)
        val task = dispatcher(registry).dispatch(
            ActionExecutionRequest(actionId, context, invocationId = ActionInvocationId("invoke.disabled")),
            owner
        )

        val result = task.await()
        assertTrue(result is ActionResult.Failure)
        assertEquals(false, executed)
        owner.close()
    }

    @Test
    fun closingOwnerCancelsItsRunningActionWithDomainReason() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val registry = registry(object : ActionHandler {
            override suspend fun execute(request: ActionExecutionRequest): ActionResult {
                started.complete(Unit)
                awaitCancellation()
            }
        })
        val owner = ActionTaskOwner("test-owner-close", dispatcher = Dispatchers.Unconfined)
        val task = dispatcher(registry).dispatch(
            ActionExecutionRequest(actionId, context, invocationId = ActionInvocationId("invoke.cancel")),
            owner
        )
        started.await()
        owner.close(CancellationReason.OWNER_CLOSED)

        val result = task.await()
        assertEquals(ActionResult.Cancelled(CancellationReason.OWNER_CLOSED), result)
        assertEquals("CANCELLED", task.state.value.status.name)
    }
}
