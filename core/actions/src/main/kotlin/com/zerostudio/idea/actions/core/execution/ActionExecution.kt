package com.zerostudio.idea.actions.core.execution

import com.zerostudio.idea.actions.core.definition.ActionFailure
import com.zerostudio.idea.actions.core.definition.ActionExecutionRequest
import com.zerostudio.idea.actions.core.definition.ActionResult
import com.zerostudio.idea.actions.core.definition.CancellationReason
import com.zerostudio.idea.actions.core.identity.ActionInvocationId
import com.zerostudio.idea.actions.core.registry.ActionRegistry
import com.zerostudio.idea.actions.core.registry.MissingActionException
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Execution lane selected by the action surface/feature policy, never by a UI-thread Boolean. */
sealed interface ActionExecutionPolicy {
    data object Inherit : ActionExecutionPolicy
    data object Main : ActionExecutionPolicy
    data object Cpu : ActionExecutionPolicy
    data object Io : ActionExecutionPolicy
    data class Serial(val key: String, val lane: Lane = Lane.Cpu) : ActionExecutionPolicy {
        init { require(key.isNotBlank()) { "Serial execution key must not be blank" } }
        enum class Lane { Main, Cpu, Io }
    }
}

/** Dispatchers are injected so the runtime is deterministic in tests and host-configurable. */
data class ActionExecutionDispatchers(
    val main: CoroutineDispatcher,
    val cpu: CoroutineDispatcher = Dispatchers.Default,
    val io: CoroutineDispatcher = Dispatchers.IO,
    val inherit: CoroutineDispatcher = Dispatchers.Default
) {
    internal fun resolve(policy: ActionExecutionPolicy): CoroutineDispatcher = when (policy) {
        ActionExecutionPolicy.Inherit -> inherit
        ActionExecutionPolicy.Main -> main
        ActionExecutionPolicy.Cpu -> cpu
        ActionExecutionPolicy.Io -> io
        is ActionExecutionPolicy.Serial -> when (policy.lane) {
            ActionExecutionPolicy.Serial.Lane.Main -> main
            ActionExecutionPolicy.Serial.Lane.Cpu -> cpu
            ActionExecutionPolicy.Serial.Lane.Io -> io
        }
    }
}

enum class ActionTaskStatus { QUEUED, RUNNING, SUCCEEDED, FAILED, CANCELLED }

data class ActionTaskSnapshot(
    val invocationId: ActionInvocationId,
    val status: ActionTaskStatus,
    val result: ActionResult? = null
)

/** Cancellation exception retains the domain reason through coroutine cancellation propagation. */
class ActionTaskCancellationException(
    val reason: CancellationReason,
    message: String = "Action task cancelled: $reason"
) : CancellationException(message)

/**
 * Explicit owner for action work. Closing the owner cancels every child task; it does not retain
 * Activity/Fragment/View references and must be scoped to Application, Project, Editor or Host.
 */
class ActionTaskOwner(
    ownerId: String,
    parentJob: Job? = null,
    dispatcher: CoroutineDispatcher = Dispatchers.Default
) : Closeable {
    val ownerId: String = ownerId.also {
        require(it.isNotBlank()) { "Action task owner ID must not be blank" }
    }
    private val closed = AtomicBoolean(false)
    private val job = SupervisorJob(parentJob)
    internal val scope = CoroutineScope(job + dispatcher + CoroutineName("ActionOwner:$ownerId"))

    val isClosed: Boolean get() = closed.get()

    internal fun ensureOpen() {
        check(!closed.get()) { "Action task owner '$ownerId' is closed" }
    }

    override fun close() {
        close(CancellationReason.OWNER_CLOSED)
    }

    fun close(reason: CancellationReason) {
        if (closed.compareAndSet(false, true)) {
            scope.cancel(ActionTaskCancellationException(reason))
        }
    }
}

/** Observable handle for one invocation. Terminal completion is delivered exactly once. */
class ActionTask internal constructor(val invocationId: ActionInvocationId) {
    private val mutableState = MutableStateFlow(
        ActionTaskSnapshot(invocationId, ActionTaskStatus.QUEUED)
    )
    private val completion = CompletableDeferred<ActionResult>()
    private val job = AtomicReference<Job?>(null)
    private val cancellation = AtomicReference<CancellationReason?>(null)

    val state: StateFlow<ActionTaskSnapshot> = mutableState.asStateFlow()
    val isCompleted: Boolean get() = completion.isCompleted

    suspend fun await(): ActionResult = completion.await()

    fun cancel(reason: CancellationReason = CancellationReason.USER_REQUEST) {
        cancellation.set(reason)
        job.get()?.cancel(ActionTaskCancellationException(reason))
    }

    internal fun attach(job: Job) {
        this.job.set(job)
        cancellation.get()?.let { job.cancel(ActionTaskCancellationException(it)) }
    }

    internal fun markRunning() {
        if (mutableState.value.status == ActionTaskStatus.QUEUED) {
            mutableState.value = ActionTaskSnapshot(invocationId, ActionTaskStatus.RUNNING)
        }
    }

    internal fun complete(result: ActionResult) {
        if (completion.complete(result)) {
            val status = when (result) {
                is ActionResult.Failure -> ActionTaskStatus.FAILED
                is ActionResult.Cancelled -> ActionTaskStatus.CANCELLED
                else -> ActionTaskStatus.SUCCEEDED
            }
            mutableState.value = ActionTaskSnapshot(invocationId, status, result)
        }
    }
}

/**
 * Production dispatcher. Handler failures are converted to typed failures, cancellation remains
 * cancellation, and one action cannot corrupt another owner's task scope.
 */
class ActionDispatcher(
    private val registry: ActionRegistry,
    private val dispatchers: ActionExecutionDispatchers,
    serialStripeCount: Int = 64
) {
    private val serialLocks: Array<Mutex>

    init {
        require(serialStripeCount > 0) { "serialStripeCount must be greater than zero" }
        serialLocks = Array(serialStripeCount) { Mutex() }
    }

    fun dispatch(
        request: ActionExecutionRequest,
        owner: ActionTaskOwner,
        policy: ActionExecutionPolicy = ActionExecutionPolicy.Cpu
    ): ActionTask {
        owner.ensureOpen()
        val registered = registry.find(request.actionId)
            ?: throw MissingActionException(request.actionId)
        val task = ActionTask(request.invocationId)
        val lane = dispatchers.resolve(policy)

        val job = owner.scope.launch {
            task.markRunning()
            val result = try {
                val evaluatedState = withContext(lane) {
                    registered.handler.evaluate(request.context)
                }
                if (!evaluatedState.visible) {
                    ActionResult.Failure(
                        ActionFailure("action.not.visible", "This action is not available in the current context")
                    )
                } else if (!evaluatedState.enabled) {
                    ActionResult.Failure(
                        ActionFailure(
                            "action.disabled",
                            evaluatedState.disabledReason ?: "This action is currently unavailable"
                        )
                    )
                } else {
                    when (policy) {
                        is ActionExecutionPolicy.Serial -> {
                            val lock = serialLocks[Math.floorMod(policy.key.hashCode(), serialLocks.size)]
                            lock.withLock {
                                withContext(lane) { registered.handler.execute(request) }
                            }
                        }
                        else -> withContext(lane) { registered.handler.execute(request) }
                    }
                }
            } catch (cancelled: CancellationException) {
                val reason = (cancelled as? ActionTaskCancellationException)?.reason
                    ?: CancellationReason.USER_REQUEST
                ActionResult.Cancelled(reason)
            } catch (failure: Exception) {
                ActionResult.Failure(
                    ActionFailure(
                        code = "action.execution.failed",
                        message = failure.message?.takeIf(String::isNotBlank)
                            ?: failure::class.java.simpleName.ifBlank { "Action execution failed" }
                    ),
                    cause = failure
                )
            }
            task.complete(result)
        }
        task.attach(job)
        job.invokeOnCompletion { cause ->
            if (!task.isCompleted && cause != null) {
                val result = if (cause is CancellationException) {
                    val reason = (cause as? ActionTaskCancellationException)?.reason
                        ?: CancellationReason.USER_REQUEST
                    ActionResult.Cancelled(reason)
                } else {
                    ActionResult.Failure(
                        ActionFailure(
                            code = "action.execution.terminated",
                            message = cause.message?.takeIf(String::isNotBlank)
                                ?: cause::class.java.simpleName.ifBlank { "Action execution terminated" }
                        ),
                        cause = cause
                    )
                }
                task.complete(result)
            }
        }
        return task
    }
}
