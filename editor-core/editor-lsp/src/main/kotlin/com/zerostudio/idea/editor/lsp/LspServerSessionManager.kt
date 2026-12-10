package com.zerostudio.idea.editor.lsp

import com.zerostudio.idea.editor.api.lsp.LspClientEventHandler
import com.zerostudio.idea.editor.api.lsp.LspConnectionState
import com.zerostudio.idea.editor.api.lsp.LspServerId
import com.zerostudio.idea.editor.api.lsp.LspSession
import com.zerostudio.idea.editor.lsp.client.ForwardingLanguageClient
import com.zerostudio.idea.editor.lsp.client.LspServerTransportFactory
import com.zerostudio.idea.editor.lsp.model.LspServerDefinition
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Starts enabled registered language servers and owns their initialized LSP4J sessions.
 *
 * Call start() from an IO executor because process/socket/Termux startup can block while waiting
 * for a server. Initialization is bounded by the server definition's initializeTimeoutMillis.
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

  fun start(
    definition: LspServerDefinition,
    initializeParams: org.eclipse.lsp4j.InitializeParams,
    eventHandler: LspClientEventHandler,
    workingDirectory: File? = null,
    onStderrLine: (String) -> Unit = {},
  ): CompletableFuture<LspSession> {
    if (!definition.enabled) {
      return failedFuture(IllegalStateException("LSP server ${definition.id} is disabled"))
    }

    val id = LspServerId(definition.id)
    sessions.find(id)?.let { existing ->
      if (existing.state == LspConnectionState.RUNNING) {
        return CompletableFuture.completedFuture(existing)
      }
      sessions.unregister(id, close = true)
    }

    val transport = try {
      transportFactory.connect(definition, workingDirectory, onStderrLine)
    } catch (failure: Throwable) {
      return failedFuture(failure)
    }

    val session = try {
      sessionFactory.connect(
        id = id,
        transport = transport,
        initializeParams = initializeParams,
        client = ForwardingLanguageClient(eventHandler),
      )
    } catch (failure: Throwable) {
      runCatching { transport.close() }
      return failedFuture(failure)
    }

    val result = CompletableFuture<LspSession>()
    val timeoutMillis = definition.initializeTimeoutMillis ?: defaultInitializeTimeoutMillis
    val timeoutTask = scheduler.schedule(
      {
        synchronized(result) {
          if (!result.isDone) {
            result.completeExceptionally(
              TimeoutException("LSP server ${definition.id} did not initialize within ${timeoutMillis}ms"),
            )
            session.close()
          }
        }
      },
      timeoutMillis,
      TimeUnit.MILLISECONDS,
    )

    session.initialize().whenComplete { _, failure ->
      synchronized(result) {
        if (!result.isDone) {
          if (failure != null) {
            result.completeExceptionally(failure)
            session.close()
          } else {
            val languageIds = definition.extensions
              .map(definition::languageIdForExtension)
              .toSet()
            try {
              sessions.register(languageIds, session)
              result.complete(session)
            } catch (registrationFailure: Throwable) {
              result.completeExceptionally(registrationFailure)
              session.close()
            }
          }
        }
      }
    }
    result.whenComplete { _, _ -> timeoutTask.cancel(false) }
    return result
  }

  fun find(id: String): LspSession? = sessions.find(LspServerId(id))

  fun stop(id: String): LspSession? = sessions.unregister(LspServerId(id), close = true)

  fun sessionsForLanguage(languageId: String): List<LspSession> =
    sessions.sessionsForLanguage(languageId)

  override fun close() {
    sessions.close()
    scheduler.shutdownNow()
  }

  private fun <T> failedFuture(failure: Throwable): CompletableFuture<T> =
    CompletableFuture<T>().also { it.completeExceptionally(failure) }

  companion object {
    const val DEFAULT_INITIALIZE_TIMEOUT_MILLIS = 30_000L
  }
}
