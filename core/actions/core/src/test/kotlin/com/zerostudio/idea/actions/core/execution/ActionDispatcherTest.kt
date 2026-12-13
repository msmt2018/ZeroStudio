package com.zerostudio.idea.actions.core.execution

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionConcurrencyPolicy
import com.zerostudio.idea.actions.core.execution.ActionDispatchResult
import com.zerostudio.idea.actions.core.execution.ActionDispatcher
import com.zerostudio.idea.actions.core.execution.ActionExecutionDispatchers
import com.zerostudio.idea.actions.core.execution.ActionExecutionPolicy
import com.zerostudio.idea.actions.core.execution.ActionSource
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionParameterField
import com.zerostudio.idea.actions.core.model.ActionParameterSchema
import com.zerostudio.idea.actions.core.model.ActionParameterType
import com.zerostudio.idea.actions.core.context.ActionValue
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionTaskId
import com.zerostudio.idea.actions.core.registry.DefaultActionRegistry
import com.zerostudio.idea.actions.core.result.ActionCancellation
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.task.ActionTaskOwner
import com.zerostudio.idea.actions.core.task.ActionTaskRegistry
import com.zerostudio.idea.actions.core.task.ActionTaskStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ActionDispatcherTest {
  private val actionId = ActionId("editor.action")
  private val context = ActionContext(
    id = ActionContextId("editor.session"),
    revision = ActionRevision(1L),
    editorSessionId = "editor.session",
  )

  private fun request(taskId: String) = ActionExecutionRequest(
    actionId = actionId,
    taskId = ActionTaskId(taskId),
    context = context,
    source = ActionSource.PROGRAMMATIC,
  )

  private fun dispatcher(handler: ActionHandler): ActionDispatcher {
    val registry = DefaultActionRegistry()
    registry.register(handler)
    return ActionDispatcher(
      registry = registry,
      dispatchers = ActionExecutionDispatchers(
        main = Dispatchers.Unconfined,
        cpu = Dispatchers.Unconfined,
        io = Dispatchers.Unconfined,
        inherit = Dispatchers.Unconfined,
      ),
    )
  }

  private fun handler(
    state: ActionState = ActionState(),
    evaluate: (suspend (ActionContext) -> ActionState)? = null,
    executeBlock: suspend (ActionExecutionRequest, ActionExecutionContext?) -> ActionResult =
      { _, _ -> ActionResult.Success() },
  ): ActionHandler {
    val definition = ActionDefinition(
      id = actionId,
      providerId = ActionProviderId("editor.core"),
      title = "Editor action",
    )
    return object : ActionHandler {
      override val definition = definition
      override suspend fun evaluate(context: ActionContext): ActionState =
        evaluate?.invoke(context) ?: state
      override suspend fun execute(request: ActionExecutionRequest): ActionResult =
        executeBlock(request, null)
      override suspend fun execute(
        request: ActionExecutionRequest,
        execution: ActionExecutionContext,
      ): ActionResult = executeBlock(request, execution)
    }
  }

  private fun owner(id: String) =
    ActionTaskOwner(id, dispatcher = Dispatchers.Unconfined)

  @Test
  fun dispatchAppliesSchemaDefaultsBeforeHandlerExecution() = runBlocking {
    val schema = ActionParameterSchema(
      id = "editor.replace",
      version = 2,
      fields = listOf(
        ActionParameterField("search", ActionParameterType.TEXT, required = true),
        ActionParameterField(
          "replaceAll",
          ActionParameterType.BOOLEAN,
          defaultValue = ActionValue.Flag(false),
        ),
      ),
    )
    val definition = ActionDefinition(
      id = actionId,
      providerId = ActionProviderId("editor.core"),
      title = "Replace",
      parameterSchema = schema,
    )
    var received: com.zerostudio.idea.actions.core.execution.ActionParameters? = null
    val handler = object : ActionHandler {
      override val definition = definition
      override suspend fun evaluate(context: ActionContext) = ActionState()
      override suspend fun execute(request: ActionExecutionRequest): ActionResult {
        received = request.parameters
        return ActionResult.Success()
      }
    }
    val registry = DefaultActionRegistry()
    registry.register(handler)
    val actionDispatcher = ActionDispatcher(
      registry,
      ActionExecutionDispatchers(
        main = Dispatchers.Unconfined,
        cpu = Dispatchers.Unconfined,
        io = Dispatchers.Unconfined,
        inherit = Dispatchers.Unconfined,
      ),
    )
    val owner = owner("owner.parameter-defaults")
    val task = (actionDispatcher.dispatch(
      request("task.parameter-defaults").copy(
        parameters = com.zerostudio.idea.actions.core.execution.ActionParameters(
          mapOf("search" to ActionValue.Text("needle"))
        )
      ),
      owner,
    ) as ActionDispatchResult.Started).task

    assertEquals(ActionResult.Success(), task.await())
    assertEquals(ActionValue.Flag(false), received?.get("replaceAll"))
    assertEquals("editor.replace", received?.schemaId)
    assertEquals(2, received?.schemaVersion)
    owner.close()
  }

  @Test
  fun invalidParametersAreRejectedBeforeTaskAdmission() {
    val schema = ActionParameterSchema(
      id = "editor.required",
      version = 1,
      fields = listOf(ActionParameterField("value", ActionParameterType.TEXT, required = true)),
    )
    val definition = ActionDefinition(
      id = actionId,
      providerId = ActionProviderId("editor.core"),
      title = "Requires input",
      parameterSchema = schema,
    )
    val registry = DefaultActionRegistry()
    registry.register(object : ActionHandler {
      override val definition = definition
      override suspend fun evaluate(context: ActionContext) = ActionState()
      override suspend fun execute(request: ActionExecutionRequest) = ActionResult.Success()
    })
    val actionDispatcher = ActionDispatcher(
      registry,
      ActionExecutionDispatchers(
        main = Dispatchers.Unconfined,
        cpu = Dispatchers.Unconfined,
        io = Dispatchers.Unconfined,
        inherit = Dispatchers.Unconfined,
      ),
    )
    val owner = owner("owner.invalid-parameters")

    assertThrows(ActionParameterValidationException::class.java) {
      actionDispatcher.dispatch(request("task.invalid-parameters"), owner)
    }
    assertTrue(actionDispatcher.tasks.tasks.value.isEmpty())
    owner.close()
  }

  @Test
  fun rejectsParametersWhenActionHasNoDeclaredSchema() {
    val actionDispatcher = dispatcher(handler())
    val owner = owner("owner.undeclared-parameters")

    assertThrows(ActionParameterValidationException::class.java) {
      actionDispatcher.dispatch(
        request("task.undeclared-parameters").copy(
          parameters = ActionParameters(
            mapOf("path" to ActionValue.Text("project/main.kt"))
          )
        ),
        owner,
      )
    }
    assertTrue(actionDispatcher.tasks.tasks.value.isEmpty())
    owner.close()
  }

  @Test
  fun rejectsSchemaTaggedParametersWhenActionHasNoSchema() {
    val actionDispatcher = dispatcher(handler())
    val owner = owner("owner.unknown-schema")

    assertThrows(ActionParameterSchemaMismatchException::class.java) {
      actionDispatcher.dispatch(
        request("task.unknown-schema").copy(
          parameters = ActionParameters(
            mapOf("path" to ActionValue.Text("project/main.kt")),
            schemaId = "file.open",
            schemaVersion = 1,
          )
        ),
        owner,
      )
    }
    assertTrue(actionDispatcher.tasks.tasks.value.isEmpty())
    owner.close()
  }

  @Test
  fun successfulExecutionPublishesTerminalState() = runBlocking {
    val owner = owner("owner.success")
    val task = (dispatcher(handler()).dispatch(request("task.success"), owner) as
      ActionDispatchResult.Started).task

    assertEquals(ActionResult.Success(), task.await())
    assertEquals(ActionTaskStatus.SUCCEEDED, task.state.value.status)
    assertEquals(1f, task.state.value.progress)
    owner.close()
  }

  @Test
  fun disabledActionIsRejectedBeforeExecute() = runBlocking {
    var executed = false
    val owner = owner("owner.disabled")
    val actionDispatcher = dispatcher(handler(
      state = ActionState(enabled = false, disabledReason = "Document is read-only"),
      executeBlock = { _, _ -> executed = true; ActionResult.Success() },
    ))
    val task = (actionDispatcher.dispatch(request("task.disabled"), owner) as
      ActionDispatchResult.Started).task

    val result = task.await()
    assertTrue(result is ActionResult.Failure)
    assertFalse(executed)
    assertEquals(ActionTaskStatus.FAILED, task.state.value.status)
    owner.close()
  }

  @Test
  fun hiddenActionIsRejectedBeforeExecute() = runBlocking {
    var executed = false
    val owner = owner("owner.hidden")
    val task = (dispatcher(handler(
      state = ActionState(visible = false),
      executeBlock = { _, _ -> executed = true; ActionResult.Success() },
    )).dispatch(request("task.hidden"), owner) as ActionDispatchResult.Started).task

    assertTrue(task.await() is ActionResult.Failure)
    assertFalse(executed)
    owner.close()
  }

  @Test
  fun handlerExceptionBecomesTypedFailure() = runBlocking {
    val owner = owner("owner.failure")
    val task = (dispatcher(handler(
      executeBlock = { _, _ -> throw IllegalStateException("storage unavailable") },
    )).dispatch(request("task.failure"), owner) as ActionDispatchResult.Started).task

    val result = task.await()
    assertTrue(result is ActionResult.Failure)
    assertEquals(ActionTaskStatus.FAILED, task.state.value.status)
    owner.close()
  }

  @Test
  fun ownerCloseCancelsRunningTaskWithOwnerReason() = runBlocking {
    val started = CompletableDeferred<Unit>()
    val owner = owner("owner.close")
    val task = (dispatcher(handler(
      executeBlock = { _, _ -> started.complete(Unit); awaitCancellation() },
    )).dispatch(request("task.owner-close"), owner) as ActionDispatchResult.Started).task

    started.await()
    owner.close(ActionCancellation.OWNER_CLOSED)
    assertEquals(ActionResult.Cancelled(ActionCancellation.OWNER_CLOSED), task.await())
    assertEquals(ActionTaskStatus.CANCELLED, task.state.value.status)
  }

  @Test
  fun parentJobCancellationIsReportedAsOwnerClosure() = runBlocking {
    val started = CompletableDeferred<Unit>()
    val parent = Job()
    val owner = ActionTaskOwner(
      "owner.parent-cancel",
      parentJob = parent,
      dispatcher = Dispatchers.Unconfined,
    )
    val task = (dispatcher(handler(
      executeBlock = { _, _ -> started.complete(Unit); awaitCancellation() },
    )).dispatch(request("task.parent-cancel"), owner) as ActionDispatchResult.Started).task

    started.await()
    parent.cancel()

    assertEquals(ActionResult.Cancelled(ActionCancellation.OWNER_CLOSED), task.await())
    assertEquals(ActionTaskStatus.CANCELLED, task.state.value.status)
  }

  @Test
  fun explicitCancellationRetainsItsDomainReason() = runBlocking {
    val started = CompletableDeferred<Unit>()
    val owner = owner("owner.explicit-cancel")
    val task = (dispatcher(handler(
      executeBlock = { _, _ -> started.complete(Unit); awaitCancellation() },
    )).dispatch(request("task.explicit-cancel"), owner) as ActionDispatchResult.Started).task

    started.await()
    task.cancel(ActionCancellation.USER_REQUEST)
    assertEquals(ActionResult.Cancelled(ActionCancellation.USER_REQUEST), task.await())
    owner.close()
  }

  @Test
  fun timeoutProducesTimeoutCancellationResult() = runBlocking {
    val owner = owner("owner.timeout")
    val task = (dispatcher(handler(
      executeBlock = { _, _ -> delay(1_000); ActionResult.Success() },
    )).dispatch(request("task.timeout"), owner, timeoutMillis = 10L) as
      ActionDispatchResult.Started).task

    assertEquals(ActionResult.Cancelled(ActionCancellation.TIMEOUT), task.await())
    owner.close()
  }

  @Test
  fun joinReturnsTheExistingInvocation() = runBlocking {
    val started = CompletableDeferred<Unit>()
    val owner = owner("owner.join")
    val actionDispatcher = dispatcher(handler(
      executeBlock = { _, _ -> started.complete(Unit); awaitCancellation() },
    ))
    val first = (actionDispatcher.dispatch(request("task.join.first"), owner) as
      ActionDispatchResult.Started).task
    started.await()
    val second = actionDispatcher.dispatch(
      request("task.join.second"), owner, concurrency = ActionConcurrencyPolicy.JOIN,
    )

    assertTrue(second is ActionDispatchResult.Joined)
    assertEquals(first.taskId, (second as ActionDispatchResult.Joined).task.taskId)
    owner.close()
  }

  @Test
  fun dropRejectsAnInvocationWhileOneIsActive() = runBlocking {
    val started = CompletableDeferred<Unit>()
    val owner = owner("owner.drop")
    val actionDispatcher = dispatcher(handler(
      executeBlock = { _, _ -> started.complete(Unit); awaitCancellation() },
    ))
    val first = (actionDispatcher.dispatch(request("task.drop.first"), owner) as
      ActionDispatchResult.Started).task
    started.await()
    val second = actionDispatcher.dispatch(
      request("task.drop.second"), owner, concurrency = ActionConcurrencyPolicy.DROP,
    )

    assertTrue(second is ActionDispatchResult.Dropped)
    assertEquals(first.taskId, (second as ActionDispatchResult.Dropped).activeTask.taskId)
    owner.close()
  }

  @Test
  fun replaceCancelsPreviousInvocationBeforeStartingNewOne() = runBlocking {
    val firstStarted = CompletableDeferred<Unit>()
    val owner = owner("owner.replace")
    val actionDispatcher = dispatcher(handler(
      executeBlock = { request, _ ->
        if (request.taskId.value == "task.replace.first") {
          firstStarted.complete(Unit)
          awaitCancellation()
        }
        ActionResult.Success()
      },
    ))
    val first = (actionDispatcher.dispatch(request("task.replace.first"), owner) as
      ActionDispatchResult.Started).task
    firstStarted.await()
    val replacement = actionDispatcher.dispatch(
      request("task.replace.second"), owner, concurrency = ActionConcurrencyPolicy.REPLACE,
    )

    assertTrue(replacement is ActionDispatchResult.Replaced)
    assertEquals(
      ActionResult.Cancelled(ActionCancellation.SUPERSEDED),
      first.await(),
    )
    assertEquals(ActionResult.Success(), (replacement as ActionDispatchResult.Replaced).task.await())
    owner.close()
  }

  @Test
  fun queueKeepsWaitingTasksQueuedAndExecutesInOrder() = runBlocking {
    val firstStarted = CompletableDeferred<Unit>()
    val releaseFirst = CompletableDeferred<Unit>()
    val executionOrder = mutableListOf<String>()
    val owner = owner("owner.queue")
    val actionDispatcher = dispatcher(handler(
      executeBlock = { request, _ ->
        executionOrder += request.taskId.value
        if (request.taskId.value == "task.queue.first") {
          firstStarted.complete(Unit)
          releaseFirst.await()
        }
        ActionResult.Success()
      },
    ))
    val first = (actionDispatcher.dispatch(
      request("task.queue.first"), owner, concurrency = ActionConcurrencyPolicy.QUEUE,
    ) as ActionDispatchResult.Started).task
    firstStarted.await()
    val second = (actionDispatcher.dispatch(
      request("task.queue.second"), owner, concurrency = ActionConcurrencyPolicy.QUEUE,
    ) as ActionDispatchResult.Started).task

    assertEquals(ActionTaskStatus.QUEUED, second.state.value.status)
    assertEquals(listOf("task.queue.first"), executionOrder)
    releaseFirst.complete(Unit)
    assertEquals(ActionResult.Success(), first.await())
    assertEquals(ActionResult.Success(), second.await())
    assertEquals(listOf("task.queue.first", "task.queue.second"), executionOrder)
    owner.close()
  }

  @Test
  fun serialAndQueuePoliciesRemainIndependentAcrossContexts() = runBlocking {
    val firstStarted = CompletableDeferred<Unit>()
    val secondStarted = CompletableDeferred<Unit>()
    val releaseFirst = CompletableDeferred<Unit>()
    val owner = owner("owner.serial-queue")
    val actionDispatcher = dispatcher(handler(
      executeBlock = { request, _ ->
        when (request.taskId.value) {
          "task.serial-queue.first" -> {
            firstStarted.complete(Unit)
            releaseFirst.await()
          }
          "task.serial-queue.second" -> secondStarted.complete(Unit)
        }
        ActionResult.Success()
      },
    ))
    val serialPolicy = ActionExecutionPolicy.Serial("workspace.mutations")
    val first = (actionDispatcher.dispatch(
      request("task.serial-queue.first"),
      owner,
      policy = serialPolicy,
      concurrency = ActionConcurrencyPolicy.QUEUE,
    ) as ActionDispatchResult.Started).task
    firstStarted.await()

    val secondContext = ActionContext(
      id = ActionContextId("editor.session.other"),
      revision = ActionRevision(1L),
      editorSessionId = "editor.session.other",
    )
    val second = (actionDispatcher.dispatch(
      request("task.serial-queue.second").copy(context = secondContext),
      owner,
      policy = serialPolicy,
      concurrency = ActionConcurrencyPolicy.QUEUE,
    ) as ActionDispatchResult.Started).task

    delay(20)
    assertFalse("A shared Serial key must serialize work across contexts", secondStarted.isCompleted)
    assertEquals(ActionTaskStatus.QUEUED, second.state.value.status)

    releaseFirst.complete(Unit)
    assertEquals(ActionResult.Success(), first.await())
    assertEquals(ActionResult.Success(), second.await())
    assertTrue(secondStarted.isCompleted)
    owner.close()
  }

  @Test
  fun limitedParallelismNeverExceedsConfiguredConcurrentExecutionCount() = runBlocking {
    val running = AtomicInteger()
    val peak = AtomicInteger()
    val owner = owner("owner.limited")
    val actionDispatcher = dispatcher(handler(
      executeBlock = { _, _ ->
        val active = running.incrementAndGet()
        peak.updateAndGet { previous -> maxOf(previous, active) }
        try {
          delay(25)
          ActionResult.Success()
        } finally {
          running.decrementAndGet()
        }
      },
    ))
    val tasks = (0 until 8).map { index ->
      (actionDispatcher.dispatch(
        request("task.limited.$index"),
        owner,
        policy = ActionExecutionPolicy.LimitedParallelism(2),
      ) as ActionDispatchResult.Started).task
    }

    tasks.forEach { assertEquals(ActionResult.Success(), it.await()) }
    assertEquals(2, peak.get())
    owner.close()
  }

  @Test
  fun activeTaskCapacityRejectsOverflowAndReleasesSlotsOnCompletion() = runBlocking {
    val started = CompletableDeferred<Unit>()
    val owner = owner("owner.capacity")
    val registry = DefaultActionRegistry().also {
      it.register(handler(executeBlock = { _, _ -> started.complete(Unit); awaitCancellation() }))
    }
    val taskRegistry = ActionTaskRegistry(maxActiveTasks = 1)
    val actionDispatcher = ActionDispatcher(
      registry = registry,
      dispatchers = ActionExecutionDispatchers(
        main = Dispatchers.Unconfined,
        cpu = Dispatchers.Unconfined,
        io = Dispatchers.Unconfined,
        inherit = Dispatchers.Unconfined,
      ),
      taskRegistry = taskRegistry,
    )
    val first = (actionDispatcher.dispatch(request("task.capacity.first"), owner) as
      ActionDispatchResult.Started).task
    started.await()
    val second = actionDispatcher.dispatch(
      request("task.capacity.second"),
      owner,
      concurrency = ActionConcurrencyPolicy.PARALLEL,
    )

    assertTrue(second is ActionDispatchResult.Rejected)
    assertEquals(1, taskRegistry.activeCount)
    owner.close()
    first.await()
    assertEquals(0, taskRegistry.activeCount)
  }

  @Test
  fun progressAwareHandlerUpdatesTaskState() = runBlocking {
    val owner = owner("owner.progress")
    val task = (dispatcher(handler(
      executeBlock = { _, execution ->
        execution?.reportProgress(0.4f, "Reading")
        execution?.reportProgress(0.8f, "Applying")
        ActionResult.Success()
      },
    )).dispatch(request("task.progress"), owner) as ActionDispatchResult.Started).task

    assertEquals(ActionResult.Success(), task.await())
    assertEquals(1f, task.state.value.progress)
    assertEquals("Applying", task.state.value.progressText)
    owner.close()
  }
}
