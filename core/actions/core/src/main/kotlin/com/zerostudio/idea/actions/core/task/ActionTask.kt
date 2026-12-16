package com.zerostudio.idea.actions.core.task

import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.model.ActionTaskId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.result.ActionCancellation
import com.zerostudio.idea.actions.core.result.ActionResult
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ActionTaskStatus {
  QUEUED,
  RUNNING,
  SUCCEEDED,
  PARTIALLY_SUCCEEDED,
  FAILED,
  CANCELLED,
}

/** Immutable observable state for one invocation. */
data class ActionTaskSnapshot(
  val taskId: ActionTaskId,
  val actionId: com.zerostudio.idea.actions.core.model.ActionId,
  val providerId: ActionProviderId,
  val ownerId: String,
  val status: ActionTaskStatus,
  val progress: Float? = null,
  val progressText: String? = null,
  val result: ActionResult? = null,
  val createdAt: Instant,
  val updatedAt: Instant,
  val startedAt: Instant? = null,
  val completedAt: Instant? = null,
)

/**
 * A single invocation handle. Completion is idempotent and can be awaited independently of the
 * UI surface that initiated it. State publication is immutable and safe for multiple collectors.
 */
class ActionTask internal constructor(
  request: ActionExecutionRequest,
  val providerId: ActionProviderId,
  val ownerId: String,
) {
  val taskId: ActionTaskId = request.taskId
  val actionId = request.actionId

  private val stateLock = Any()
  private val completion = CompletableDeferred<ActionResult>()
  private val job = AtomicReference<Job?>(null)
  private val cancellationReason = AtomicReference<ActionCancellation?>(null)
  private val createdAt = Instant.now()
  private val mutableState = MutableStateFlow(
    ActionTaskSnapshot(
      taskId = taskId,
      actionId = actionId,
      providerId = providerId,
      ownerId = ownerId,
      status = ActionTaskStatus.QUEUED,
      createdAt = createdAt,
      updatedAt = createdAt,
    )
  )

  val state: StateFlow<ActionTaskSnapshot> = mutableState.asStateFlow()
  val isCompleted: Boolean get() = completion.isCompleted
  val requestedCancellation: ActionCancellation? get() = cancellationReason.get()

  suspend fun await(): ActionResult = completion.await()

  /** Requests cooperative coroutine cancellation. Returns false after terminal completion. */
  fun cancel(reason: ActionCancellation = ActionCancellation.USER_REQUEST): Boolean =
    synchronized(stateLock) {
      if (completion.isCompleted) return@synchronized false
      cancellationReason.compareAndSet(null, reason)
      job.get()?.cancel(ActionTaskCancellationException(cancellationReason.get() ?: reason))
      // Cancellation may be requested after admission but before the lazy execution Job is
      // attached. attach() observes this reason and cancels the Job before it can run.
      true
    }

  internal fun attach(job: Job) {
    synchronized(stateLock) {
      check(this.job.compareAndSet(null, job)) { "ActionTask already has an execution Job" }
      cancellationReason.get()?.let { job.cancel(ActionTaskCancellationException(it)) }
    }
  }

  internal fun markRunning() {
    synchronized(stateLock) {
      if (completion.isCompleted) return
      val current = mutableState.value
      if (current.status == ActionTaskStatus.QUEUED) {
        val now = Instant.now()
        mutableState.value = current.copy(
          status = ActionTaskStatus.RUNNING,
          startedAt = now,
          updatedAt = now,
        )
      }
    }
  }

  internal fun reportProgress(progress: Float?, message: String?) {
    require(progress == null || (progress.isFinite() && progress in 0f..1f)) {
      "Action progress must be finite and between 0 and 1"
    }
    require(message == null || message.isNotBlank()) { "Progress message cannot be blank" }
    synchronized(stateLock) {
      if (completion.isCompleted) return
      mutableState.value = mutableState.value.copy(
        progress = progress,
        progressText = message,
        updatedAt = Instant.now(),
      )
    }
  }

  internal fun complete(result: ActionResult): Boolean = synchronized(stateLock) {
    if (completion.isCompleted) return@synchronized false
    val status = when (result) {
      is ActionResult.Failure -> ActionTaskStatus.FAILED
      is ActionResult.Cancelled -> ActionTaskStatus.CANCELLED
      is ActionResult.PartialSuccess -> ActionTaskStatus.PARTIALLY_SUCCEEDED
      else -> ActionTaskStatus.SUCCEEDED
    }
    val now = Instant.now()
    mutableState.value = mutableState.value.copy(
      status = status,
      result = result,
      completedAt = now,
      progress = if (result is ActionResult.Success) 1f else mutableState.value.progress,
      updatedAt = now,
    )
    // Publish terminal state before releasing awaiters; callers that resume from await() always
    // observe the matching terminal StateFlow snapshot.
    check(completion.complete(result))
    true
  }
}

internal class ActionTaskCancellationException(
  val reason: ActionCancellation,
) : CancellationException("Action task cancelled: $reason")
