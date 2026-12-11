package com.zerostudio.idea.actions.core.task

import com.zerostudio.idea.actions.core.result.ActionCancellation
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Explicit lifetime boundary for action tasks. Create owners at Application, Project, Editor
 * Session, or visible Host scope; never pass Activity/View references into the owner.
 */
class ActionTaskOwner(
  ownerId: String,
  parentJob: Job? = null,
  dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : Closeable {
  val id: String = ownerId.also {
    require(it.isNotBlank()) { "ActionTaskOwner ID cannot be blank" }
  }

  private val closed = AtomicBoolean(false)
  private val closeReason = AtomicReference<ActionCancellation?>(null)
  private val ownerJob = SupervisorJob(parentJob)

  internal val scope = CoroutineScope(
    ownerJob + dispatcher + CoroutineName("ActionTaskOwner:$id")
  )

  init {
    ownerJob.invokeOnCompletion { cause ->
      if (cause is CancellationException) {
        closeReason.compareAndSet(null, ActionCancellation.OWNER_CLOSED)
      }
    }
  }

  val isClosed: Boolean get() = closed.get() || !ownerJob.isActive
  internal val cancellationReason: ActionCancellation? get() = closeReason.get()

  internal fun ensureOpen() {
    check(!isClosed) { "ActionTaskOwner '$id' is closed" }
  }

  override fun close() = close(ActionCancellation.OWNER_CLOSED)

  fun close(reason: ActionCancellation) {
    if (closed.compareAndSet(false, true)) {
      closeReason.set(reason)
      scope.cancel(ActionTaskCancellationException(reason))
    }
  }
}
