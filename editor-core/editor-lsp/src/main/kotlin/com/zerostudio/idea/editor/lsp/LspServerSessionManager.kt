package com.zerostudio.idea.editor.lsp

import com.zerostudio.idea.editor.api.lsp.LspClientEventHandler
import com.zerostudio.idea.editor.api.lsp.LspServerId
import com.zerostudio.idea.editor.api.lsp.LspSession
import com.zerostudio.idea.editor.lsp.client.ForwardingLanguageClient
import com.zerostudio.idea.editor.lsp.client.LspServerTransportFactory
import com.zerostudio.idea.editor.lsp.model.LspServerDefinition
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException

/**
 * Starts enabled, user-registered language servers and owns their initialized LSP4J sessions.
 *
 * The supplied InitializeParams are passed unchanged except for the required UTF-16 position
 * encoding declaration. Call start() from an IO executor because socket/Termux startup may wait
 * for a server process to become available.
 */
class LspServerSessionManager(
  private val transportFactory: LspServerTransportFactory,
  private val sessionFactory: Lsp4jSessionFactory = Lsp4jSessionFactory(),
  private val sessions: LspSessionRegistry = LspSessionRegistry(),
) : AutoCloseable {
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
      if (existing.state == com.zerostudio.idea.editor.api.lsp.LspConnectionState.RUNNING) {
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

    return session.initialize().thenApply {
      val languageIds = definition.extensions
        .map(definition::languageIdForExtension)
        .toSet()
      try {
        sessions.register(languageIds, session)
      } catch (failure: Throwable) {
        session.close()
        throw CompletionException(failure)
      }
      session
    }.whenComplete { _, failure ->
      if (failure != null) session.close()
    }
  }

  fun find(id: String): LspSession? = sessions.find(LspServerId(id))

  fun stop(id: String): LspSession? = sessions.unregister(LspServerId(id), close = true)

  fun sessionsForLanguage(languageId: String): List<LspSession> =
    sessions.sessionsForLanguage(languageId)

  override fun close() = sessions.close()

  private fun <T> failedFuture(failure: Throwable): CompletableFuture<T> =
    CompletableFuture<T>().also { it.completeExceptionally(failure) }
}
