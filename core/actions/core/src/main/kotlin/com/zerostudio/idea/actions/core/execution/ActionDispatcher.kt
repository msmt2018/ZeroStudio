package com.zerostudio.idea.actions.core.execution

import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.registry.ActionRegistry
import com.zerostudio.idea.actions.core.result.ActionCancellation
import com.zerostudio.idea.actions.core.result.ActionFailure
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.actions.core.task.ActionExecutionKey
import com.zerostudio.idea.actions.core.task.ActionTask
import com.zerostudio.idea.actions.core.task.ActionTaskAdmission
import com.zerostudio.idea.actions.core.task.ActionTaskCancellationException
import com.zerostudio.idea.actions.core.task.ActionTaskOwner
import com.zerostudio.idea.actions.core.task.ActionTaskRegistry
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.channels.BufferOverflow

sealed interface ActionDispatchResult {
  data class Started(val task: ActionTask) : ActionDispatchResult
  data class Joined(val task: ActionTask) : ActionDispatchResult
  data class Dropped(val activeTask: ActionTask) : ActionDispatchResult
  data class Rejected(val reason: String) : ActionDispatchResult
  data class Replaced(val task: ActionTask, val previous: List<ActionTask>) : ActionDispatchResult
}

class ActionNotRegisteredException(actionId: ActionId) :
  NoSuchElementException("Action '$actionId' is not registered")

/**
 * Executes registered actions with explicit dispatcher selection, owner cancellation, timeout,
 * duplicate-invocation policy, bounded serial lanes and observable task/event state.
 *
 * The registry remains the source of truth for action availability. Each invocation re-evaluates
 * its handler immediately before execute; a queued invocation cannot execute a stale registration.
 */
class ActionDispatcher(
  private val registry: ActionRegistry,
  private val dispatchers: ActionExecutionDispatchers,
  private val taskRegistry: ActionTaskRegistry = ActionTaskRegistry(),
  serialStripeCount: Int = 128,
  eventBufferCapacity: Int = 128,
) {
  private val serialLocks: Array<Mutex>
  private val limitedSemaphores: Array<Semaphore> =
    Array(ActionExecutionPolicy.LimitedParallelism.Lane.entries.size * 64) { index ->
      Semaphore(index % 64 + 1)
    }
  private val mutableEvents = MutableSharedFlow<ActionExecutionEvent>(
    replay = 0,
    extraBufferCapacity = eventBufferCapacity,
    onBufferOverflow = BufferOverflow.DROP_OLDEST,
  )

  val events: SharedFlow<ActionExecutionEvent> = mutableEvents.asSharedFlow()
  val tasks: ActionTaskRegistry get() = taskRegistry

  init {
    require(serialStripeCount > 0) { "serialStripeCount must be greater than zero" }
    require(eventBufferCapacity > 0) { "eventBufferCapacity must be greater than zero" }
    serialLocks = Array(serialStripeCount) { Mutex() }
  }

  fun dispatch(
    request: com.zerostudio.idea.actions.core.execution.ActionExecutionRequest,
    owner: ActionTaskOwner,
    policy: ActionExecutionPolicy = ActionExecutionPolicy.Cpu,
    concurrency: ActionConcurrencyPolicy = ActionConcurrencyPolicy.PARALLEL,
    timeoutMillis: Long? = null,
  ): ActionDispatchResult {
    owner.ensureOpen()
    require(timeoutMillis == null || timeoutMillis > 0L) {
      "timeoutMillis must be positive when supplied"
    }
    val handler = registry.find(request.actionId) ?: throw ActionNotRegisteredException(request.actionId)
    val parameterSchema = handler.definition.parameterSchema
    val effectiveRequest = when {
      parameterSchema != null -> request.copy(
        parameters = request.parameters.withDefaults(parameterSchema)
      )
      request.parameters.schemaId != null -> throw ActionParameterSchemaMismatchException(
        expectedSchemaId = "<no-schema>",
        expectedVersion = 0,
        actualSchemaId = request.parameters.schemaId,
        actualVersion = request.parameters.schemaVersion!!,
      )
      request.parameters.values.isNotEmpty() -> throw ActionParameterValidationException(
        schemaId = "<no-schema>",
        violations = request.parameters.values.keys.sorted().map { key ->
          com.zerostudio.idea.actions.core.model.ActionParameterViolation(
            key,
            "The action does not declare a parameter schema",
          )
        },
      )
      else -> request
    }
    val task = ActionTask(effectiveRequest, handler.definition.providerId, owner.id)
    val key = ActionExecutionKey(
      effectiveRequest.actionId,
      effectiveRequest.context.id,
      owner.id,
    )
    val admission = taskRegistry.admit(task, key, concurrency)

    when (admission) {
      is ActionTaskAdmission.Join -> return ActionDispatchResult.Joined(admission.existing)
      is ActionTaskAdmission.Drop -> return ActionDispatchResult.Dropped(admission.existing)
      is ActionTaskAdmission.Reject -> return ActionDispatchResult.Rejected(admission.reason)
      is ActionTaskAdmission.Start -> {
        admission.replaced.forEach { it.cancel(ActionCancellation.SUPERSEDED) }
        mutableEvents.tryEmit(ActionExecutionEvent.Queued(task.taskId, task.actionId))
        startTask(task, effectiveRequest, handler, owner, key, policy, concurrency, timeoutMillis)
        return if (admission.replaced.isEmpty()) {
          ActionDispatchResult.Started(task)
        } else {
          ActionDispatchResult.Replaced(task, admission.replaced)
        }
      }
    }
  }

  private fun startTask(
    task: ActionTask,
    request: com.zerostudio.idea.actions.core.execution.ActionExecutionRequest,
    initialHandler: ActionHandler,
    owner: ActionTaskOwner,
    key: ActionExecutionKey,
    policy: ActionExecutionPolicy,
    concurrency: ActionConcurrencyPolicy,
    timeoutMillis: Long?,
  ) {
    val lane = buildString {
      if (policy is ActionExecutionPolicy.Serial) append("serial:").append(policy.key)
      if (concurrency == ActionConcurrencyPolicy.QUEUE) {
        if (isNotEmpty()) append('|')
        append("queue:").append(request.actionId.value)
          .append(':').append(request.context.id.value)
          .append(':').append(owner.id)
      }
    }.takeIf(String::isNotEmpty)
    val laneLock = lane?.let { serialLocks[Math.floorMod(it.hashCode(), serialLocks.size)] }
    val dispatcher = dispatchers.resolve(policy)

    val job = owner.scope.launch(dispatcher, start = CoroutineStart.LAZY) {
      try {
        val execute: suspend () -> ActionResult = {
          task.markRunning()
          mutableEvents.tryEmit(ActionExecutionEvent.Started(task.taskId, task.actionId))
          val currentHandler = registry.find(request.actionId)
          if (currentHandler == null) {
            ActionResult.Failure(
              ActionFailure("action.unregistered", "The action was unregistered before execution")
            )
          } else if (currentHandler !== initialHandler) {
            ActionResult.Failure(
              ActionFailure("action.replaced", "The action registration changed before execution")
            )
          } else {
            val state = currentHandler.evaluate(request.context)
            when {
              !state.visible -> ActionResult.Failure(
                ActionFailure("action.not.visible", "The action is not available in the current context")
              )
              !state.enabled -> ActionResult.Failure(
                ActionFailure(
                  "action.disabled",
                  state.disabledReason ?: "The action is currently unavailable",
                )
              )
              state.loading -> ActionResult.Failure(
                ActionFailure("action.loading", "The action is already performing work")
              )
              else -> {
                val executionContext = ActionExecutionContext(
                  taskId = task.taskId,
                  ownerId = owner.id,
                ) { progress, message ->
                  task.reportProgress(progress, message)
                  mutableEvents.tryEmit(
                    ActionExecutionEvent.Progress(task.taskId, task.actionId, progress, message)
                  )
                }
                currentHandler.execute(request, executionContext)
              }
            }
          }
        }

        val limitedSemaphore =
          (policy as? ActionExecutionPolicy.LimitedParallelism)?.let {
            limitedSemaphores[it.lane.ordinal * 64 + it.permits - 1]
          }
        val executeWithLimit: suspend () -> ActionResult = {
          if (limitedSemaphore == null) execute()
          else limitedSemaphore.withPermit { execute() }
        }
        val executeWithLane: suspend () -> ActionResult = {
          if (laneLock == null) executeWithLimit()
          else laneLock.withLock { executeWithLimit() }
        }
        val completed = if (timeoutMillis == null) {
          executeWithLane()
        } else {
          withTimeout(timeoutMillis) { executeWithLane() }
        }
        complete(task, completed)
      } catch (cancelled: CancellationException) {
        val reason = when {
          cancelled is TimeoutCancellationException -> ActionCancellation.TIMEOUT
          cancelled is ActionTaskCancellationException -> cancelled.reason
          task.requestedCancellation != null -> task.requestedCancellation!!
          owner.cancellationReason != null -> owner.cancellationReason!!
          owner.isClosed -> ActionCancellation.OWNER_CLOSED
          else -> ActionCancellation.USER_REQUEST
        }
        complete(task, ActionResult.Cancelled(reason))
      } catch (failure: Exception) {
        complete(
          task,
          ActionResult.Failure(
            ActionFailure(
              code = "action.execution.failed",
              message = failure.message?.takeIf(String::isNotBlank)
                ?: failure::class.java.simpleName.ifBlank { "Action execution failed" },
              cause = failure,
            )
          )
        )
      } finally {
        taskRegistry.finish(task, key)
      }
    }

    task.attach(job)
    job.invokeOnCompletion { cause ->
      if (cause != null) {
        val result = if (cause is CancellationException) {
          val reason = task.requestedCancellation
            ?: owner.cancellationReason
            ?: if (owner.isClosed) ActionCancellation.OWNER_CLOSED
            else ActionCancellation.USER_REQUEST
          ActionResult.Cancelled(reason)
        } else {
          ActionResult.Failure(
            ActionFailure(
              code = "action.execution.terminated",
              message = cause.message?.takeIf(String::isNotBlank)
                ?: cause::class.java.simpleName.ifBlank { "Action execution terminated" },
              cause = cause,
            )
          )
        }
        complete(task, result)
        taskRegistry.finish(task, key)
      }
    }
    job.start()
  }

  private fun complete(task: ActionTask, result: ActionResult) {
    if (task.complete(result)) {
      mutableEvents.tryEmit(ActionExecutionEvent.Completed(task.taskId, task.actionId, result))
    }
  }
}
