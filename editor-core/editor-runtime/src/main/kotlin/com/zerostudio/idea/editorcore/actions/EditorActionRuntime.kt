package com.zerostudio.idea.editorcore.actions

import android.content.Context
import com.zerostudio.idea.actions.core.execution.ActionExecutionDispatchers
import com.zerostudio.idea.actions.core.feature.editor.EditorSelectionActionProvider
import com.zerostudio.idea.actions.core.feature.editor.EditorTextClipboardActionProvider
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.runtime.ActionRuntime
import com.zerostudio.idea.editor.api.session.EditorSession
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Production composition root for actions attached to live EditorSession instances.
 *
 * The runtime owns the framework-independent Action services and registers the editor selection
 * and clipboard providers against real session gateways. Android clipboard access is isolated in
 * the host gateway; Core definitions and handlers remain JVM-only.
 *
 * The host must close each [EditorActionSessionHandle] before closing its EditorSession. Closing
 * this runtime closes every remaining handle, unregisters all providers and then closes ActionRuntime.
 */
class EditorActionRuntime(
  context: Context,
  dispatchers: ActionExecutionDispatchers,
  private val taskDispatcher: CoroutineDispatcher = dispatchers.main,
) : Closeable {
  private val closed = AtomicBoolean(false)
  private val lifecycleLock = Any()
  private val runtimeJob = SupervisorJob()
  private val applicationContext = context.applicationContext ?: context
  private val sessions = ConcurrentHashMap<String, EditorActionSessionHandle>()

  val actions: ActionRuntime = ActionRuntime(dispatchers)

  private val selectionProviderRegistration = actions.registerProvider(
    EditorSelectionActionProvider(EditorSessionSelectionGateway(::resolveSession)),
  )
  private val clipboardProviderRegistration = actions.registerProvider(
    EditorTextClipboardActionProvider(
      EditorSessionClipboardGateway(
        context = applicationContext,
        resolveSession = ::resolveSession,
        mainDispatcher = dispatchers.main,
      ),
    ),
  )

  val isClosed: Boolean get() = closed.get()

  /**
   * Attaches one live session under a host-generated stable session ID.
   * Duplicate active IDs are rejected.
   */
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
