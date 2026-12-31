package com.zerostudio.idea.editor.lsp

import com.zerostudio.idea.editor.api.lsp.LspClientEventHandler
import com.zerostudio.idea.editor.api.lsp.LspConnectionState
import com.zerostudio.idea.editor.api.lsp.LspServerId
import com.zerostudio.idea.editor.api.lsp.LspSession
import com.zerostudio.idea.editor.lsp.client.ForwardingLanguageClient
import com.zerostudio.idea.editor.lsp.client.LspServerTransportFactory
import com.zerostudio.idea.editor.lsp.model.LspServerDefinition
import org.eclipse.lsp4j.InitializeParams
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Workspace-scoped lifecycle manager for LSP4J sessions.
 *
 * - Deduplicates concurrent startup requests for the same `(serverId, workspaceKey)`.
 * - Isolates sessions per workspace so two projects never share the wrong `rootUri` session.
 * - Executes timeout/close cleanup outside locks.
 */
class LspServerSessionManager(
  private val transportFactory: LspServerTransportFactory,
  private val sessionFactory: Lsp4jSessionFactory = Lsp4jSessionFactory(),
  private val sessions: LspSessionRegistry = LspSessionRegistry(),
  private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { task ->
    Thread(task, "ZeroStudio-LSP-init-timeouts").apply { isDaemon = true }
  },
  private val defaultInitializeTimeoutMillis: Long = DEFAULT_INITIALIZE_TIMEOUT_MILLIS,
) : AutoCloseable {
  init {
    require(defaultInitializeTimeoutMillis > 0L)
  }

  private data class SessionKey(val serverId: String, val workspaceKey: String)

  private val activeByWorkspace = ConcurrentHashMap<SessionKey, LspSession>()
  private val inFlight = ConcurrentHashMap<SessionKey, CompletableFuture<LspSession>>()

  fun start(
    definition: LspServerDefinition,
    initializeParams: InitializeParams,
    eventHandler: LspClientEventHandler,
    workingDirectory: File? = null,
    onStderrLine: (String) -> Unit = {},
  ): CompletableFuture<LspSession> {
    if (!definition.enabled) {
      return failedFuture(IllegalStateException("LSP server ${definition.id} is disabled"))
    }
    val workspaceKey = workingDirectory?.canonicalPath ?: definition.root ?: "<global>"
    val key = SessionKey(definition.id, workspaceKey)

    activeByWorkspace[key]?.let { existing ->
      if (existing.state == LspConnectionState.RUNNING) {
        return CompletableFuture.completedFuture(existing)
      }
      activeByWorkspace.remove(key, existing)
      sessions.unregister(existing.id, close = true)
    }

    val created = CompletableFuture<LspSession>()
    val existingFlight = inFlight.putIfAbsent(key, created)
    if (existingFlight != null) return existingFlight

    val transport = try {
      transportFactory.connect(definition, workingDirectory, onStderrLine)
    } catch (failure: Throwable) {
      inFlight.remove(key, created)
      created.completeExceptionally(failure)
      return created
    }

    val sessionId = if (workspaceKey == "<global>") {
      LspServerId(definition.id)
    } else {
      LspServerId("${definition.id}@${Integer.toHexString(workspaceKey.hashCode())}")
    }
    val session = try {
      sessionFactory.connect(
        id = sessionId,
        transport = transport,
        initializeParams = initializeParams,
        client = ForwardingLanguageClient(eventHandler),
      )
    } catch (failure: Throwable) {
      runCatching { transport.close() }
      inFlight.remove(key, created)
      created.completeExceptionally(failure)
      return created
    }

    val timeoutMillis = definition.initializeTimeoutMillis ?: defaultInitializeTimeoutMillis
    val timeoutTask = scheduler.schedule(
      {
        if (created.completeExceptionally(
            TimeoutException("LSP server ${definition.id} did not initialize within ${timeoutMillis}ms"),
          )
        ) {
          inFlight.remove(key, created)
          runCatching { session.close() }
        }
      },
      timeoutMillis,
      TimeUnit.MILLISECONDS,
    )

    session.initialize().whenComplete { _, failure ->
      timeoutTask.cancel(false)
      if (created.isDone) {
        if (failure == null) runCatching { session.close() }
        return@whenComplete
      }
      if (failure != null) {
        inFlight.remove(key, created)
        created.completeExceptionally(failure)
        runCatching { session.close() }
        return@whenComplete
      }
      try {
        sessions.register(definition.allLanguageIds().ifEmpty { setOf("plaintext") }, session)
        activeByWorkspace[key] = session
        inFlight.remove(key, created)
        created.complete(session)
      } catch (registrationFailure: Throwable) {
        inFlight.remove(key, created)
        created.completeExceptionally(registrationFailure)
        runCatching { session.close() }
      }
    }
    return created
  }

  fun find(id: String, workingDirectory: File? = null): LspSession? {
    val workspaceKey = workingDirectory?.canonicalPath ?: "<global>"
    return activeByWorkspace[SessionKey(id, workspaceKey)]?.takeIf {
      it.state == LspConnectionState.RUNNING
    }
  }

  fun stop(id: String, workingDirectory: File? = null): LspSession? {
    val workspaceKey = workingDirectory?.canonicalPath ?: "<global>"
    val removed = activeByWorkspace.remove(SessionKey(id, workspaceKey)) ?: return null
    sessions.unregister(removed.id, close = true)
    return removed
  }

  fun sessionsForLanguage(languageId: String): List<LspSession> =
    sessions.sessionsForLanguage(languageId.lowercase()).filter {
      it.state == LspConnectionState.RUNNING
    }

  override fun close() {
    inFlight.values.forEach { it.cancel(true) }
    inFlight.clear()
    activeByWorkspace.clear()
    sessions.close()
    scheduler.shutdownNow()
  }

  private fun <T> failedFuture(failure: Throwable): CompletableFuture<T> =
    CompletableFuture<T>().also { it.completeExceptionally(failure) }

  companion object {
    const val DEFAULT_INITIALIZE_TIMEOUT_MILLIS = 30_000L
  }
}