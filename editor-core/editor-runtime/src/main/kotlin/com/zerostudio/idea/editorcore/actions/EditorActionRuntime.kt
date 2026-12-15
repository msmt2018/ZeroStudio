package com.zerostudio.idea.editorcore.actions

import android.content.Context
import com.zerostudio.idea.actions.core.execution.ActionExecutionDispatchers
import com.zerostudio.idea.actions.core.feature.editor.EditorHistoryActionProvider
import com.zerostudio.idea.actions.core.feature.editor.EditorSelectionActionProvider
import com.zerostudio.idea.actions.core.feature.editor.EditorTextClipboardActionProvider
import com.zerostudio.idea.actions.core.runtime.ActionRuntime
import com.zerostudio.idea.editor.api.session.EditorSession
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Production composition root for actions attached to live EditorSession instances.
 *
 * The runtime owns the framework-independent action services, history/selection/clipboard
 * providers and their registrations. The host injects the platform clipboard port; this class
 * never obtains Android services or retains Compose state. Each attached editor session receives
 * an independent task owner and context stream.
 *
 * The host must close each [EditorActionSessionHandle] before closing its EditorSession. Closing
 * this runtime closes every remaining handle, unregisters providers in reverse registration order,
 * and then closes ActionRuntime.
 */
class EditorActionRuntime(
  context: Context,
  dispatchers: ActionExecutionDispatchers,
  clipboard: EditorClipboardPort,
  private val taskDispatcher: CoroutineDispatcher = dispatchers.main,
) : Closeable {
  private val closed = AtomicBoolean(false)
  private val lifecycleLock = Any()
  private val runtimeJob = SupervisorJob()
  private val applicationContext = context.applicationContext ?: context
  private val sessions = ConcurrentHashMap<String, EditorActionSessionHandle>()

  val actions: ActionRuntime = ActionRuntime(dispatchers)
  private val clipboardProviderRegistration =
    actions.registerProvider(
      EditorTextClipboardActionProvider(
        EditorSessionClipboardGateway(::resolveSession, ::isCurrentContext, clipboard),
      ),
    )
  private val historyProviderRegistration =
    actions.registerProvider(
      EditorHistoryActionProvider(
        EditorSessionHistoryGateway(::resolveSession, ::isCurrentContext),
      ),
    )
  private val selectionProviderRegistration =
    actions.registerProvider(
      EditorSelectionActionProvider(
        EditorSessionSelectionGateway(::resolveSession, ::isCurrentContext),
      ),
    )

  val isClosed: Boolean get() = closed.get()

  /**
   * Returns whether [handle] is still attached to this exact runtime generation.
   *
   * Compose hosts use this check to reject a handle accidentally paired with another runtime or
   * retained after detach. Session IDs alone are insufficient because they may be reused after
   * the original handle has closed.
   */
  fun ownsSession(handle: EditorActionSessionHandle): Boolean = synchronized(lifecycleLock) {
    !closed.get() &&
      !handle.isClosed &&
      sessions[handle.sessionId] === handle
  }

  /** Attaches one live session under a host-generated stable session ID. */
  fun attachSession(
    sessionId: String,
    session: EditorSession,
    projectId: String? = null,
    windowId: String? = null,
  ): EditorActionSessionHandle = synchronized(lifecycleLock) {
    check(!closed.get()) { "EditorActionRuntime is closed" }
    require(sessionId.isNotBlank()) { "Editor session ID cannot be blank" }

    val contextId = "editor-session:${UUID.randomUUID()}"
    val handle = EditorActionSessionHandle(
      sessionId = sessionId,
      contextId = contextId,
      session = session,
      contextFactory = EditorActionContextFactory(),
      projectId = projectId,
      windowId = windowId,
      parentJob = runtimeJob,
      taskDispatcher = taskDispatcher,
      onClose = { closing ->
        sessions.remove(sessionId, closing)
        if (!actions.isClosed) actions.invalidateContext(ActionContextId(contextId))
      },
    )
    check(sessions.putIfAbsent(sessionId, handle) == null) {
      handle.close()
      "An EditorSession is already attached with ID '$sessionId'"
    }
    handle.start()
    handle
  }

  private fun resolveSession(sessionId: String): EditorSession? =
    sessions[sessionId]?.takeUnless { it.isClosed }?.session

  private fun isCurrentContext(context: com.zerostudio.idea.actions.core.context.ActionContext): Boolean {
    val sessionId = context.editorSessionId ?: return false
    val handle = sessions[sessionId]?.takeUnless { it.isClosed } ?: return false
    val current = handle.contextState.value as? EditorActionContextState.Ready ?: return false
    return current.context.id == context.id && current.context.revision == context.revision
  }

  override fun close() {
    val toClose = synchronized(lifecycleLock) {
      if (!closed.compareAndSet(false, true)) return
      sessions.values.toList()
    }

    var failure: Throwable? = null
    fun closeResource(resource: AutoCloseable) {
      try {
        resource.close()
      } catch (closeFailure: Throwable) {
        if (failure == null) failure = closeFailure
        else failure?.addSuppressed(closeFailure)
      }
    }

    toClose.forEach(::closeResource)
    closeResource(selectionProviderRegistration)
    closeResource(clipboardProviderRegistration)
    try {
      historyProviderRegistration.close()
    } catch (closeFailure: Throwable) {
      if (failure == null) failure = closeFailure
      else failure?.addSuppressed(closeFailure)
    }
    try {
      clipboardProviderRegistration.close()
    } catch (closeFailure: Throwable) {
      if (failure == null) failure = closeFailure
      else failure?.addSuppressed(closeFailure)
    }
    try {
      actions.close()
    } catch (closeFailure: Throwable) {
      if (failure == null) failure = closeFailure
      else failure?.addSuppressed(closeFailure)
    } finally {
      runtimeJob.cancel()
    }
    failure?.let { throw it }
  }
}
