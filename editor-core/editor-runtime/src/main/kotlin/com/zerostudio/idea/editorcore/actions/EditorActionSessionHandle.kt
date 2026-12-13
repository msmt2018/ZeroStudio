package com.zerostudio.idea.editorcore.actions

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.task.ActionTaskOwner
import com.zerostudio.idea.editor.api.session.EditorSession
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** Current context publication for one attached editor session. */
sealed interface EditorActionContextState {
  data object Loading : EditorActionContextState
  data class Ready(val context: ActionContext) : EditorActionContextState
  data class Failed(val message: String, val failureType: String) : EditorActionContextState {
    init {
      require(message.isNotBlank())
      require(failureType.isNotBlank())
    }
  }
}

/**
 * Lifecycle handle for one EditorSession's Actions context and task owner.
 *
 * The handle never closes the EditorSession itself. Its owner is cancelled before the session is
 * removed from gateway lookup, so no new selection action can resolve a detaching session.
 */
class EditorActionSessionHandle internal constructor(
  val sessionId: String,
  contextId: String,
  val session: EditorSession,
  private val contextFactory: EditorActionContextFactory,
  private val projectId: String?,
  private val windowId: String?,
  parentJob: Job,
  taskDispatcher: CoroutineDispatcher,
  private val onClose: (EditorActionSessionHandle) -> Unit,
) : Closeable {
  private val closed = AtomicBoolean(false)
  private val revision = AtomicLong(0L)
  private val contextIdentity = ActionContextId(contextId)
  private val collectionJob = SupervisorJob(parentJob)
  private val scope = CoroutineScope(collectionJob + taskDispatcher)
  private val mutableContext = MutableStateFlow<EditorActionContextState>(EditorActionContextState.Loading)

  val contextState: StateFlow<EditorActionContextState> = mutableContext.asStateFlow()
  val owner = ActionTaskOwner(
    ownerId = "editor-action:$sessionId",
    parentJob = collectionJob,
    dispatcher = taskDispatcher,
  )

  val isClosed: Boolean get() = closed.get() || owner.isClosed

  internal fun start() {
    check(!closed.get()) { "Cannot start a closed editor action session" }
    scope.launch {
      session.stateFlow.collect { emittedState ->
        if (closed.get()) return@collect
        mutableContext.value = EditorActionContextState.Loading
        val nextRevision = nextRevision()
        try {
          val context = contextFactory.capture(
            sessionId = sessionId,
            contextId = contextIdentity,
            revision = nextRevision,
            session = session,
            projectId = projectId,
            windowId = windowId,
          )
          // StateFlow may have advanced while the document snapshot was being captured. Never
          // publish a context built for an older publication over a newer editor state.
          if (!closed.get() && session.stateFlow.value == emittedState) {
            mutableContext.value = EditorActionContextState.Ready(context)
          }
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (failure: Exception) {
          if (!closed.get() && session.stateFlow.value == emittedState) {
            mutableContext.value = EditorActionContextState.Failed(
              message = failure.message?.takeIf(String::isNotBlank)
                ?: "Editor action context could not be captured",
              failureType = failure::class.java.name,
            )
          }
        }
      }
    }
  }

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    // Remove first: a concurrent gateway lookup must not acquire a session being detached.
    onClose(this)
    owner.close()
    scope.cancel()
  }

  private fun nextRevision(): ActionRevision {
    while (true) {
      val current = revision.get()
      check(current != Long.MAX_VALUE) { "Editor action context revision exhausted" }
      if (revision.compareAndSet(current, current + 1L)) {
        return ActionRevision(current)
      }
    }
  }
}
