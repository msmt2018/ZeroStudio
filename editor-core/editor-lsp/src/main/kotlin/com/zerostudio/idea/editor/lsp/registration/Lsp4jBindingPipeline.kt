package com.zerostudio.idea.editor.lsp.registration

import com.zerostudio.idea.editor.api.lsp.LspClientEventHandler
import com.zerostudio.idea.editor.api.lsp.LspServerId
import com.zerostudio.idea.editor.api.lsp.LspSession
import com.zerostudio.idea.editor.api.lsp.LspTransport
import com.zerostudio.idea.editor.lsp.Lsp4jSession
import com.zerostudio.idea.editor.lsp.LspInitializeParamsFactory
import com.zerostudio.idea.editor.lsp.LspServerSessionManager
import com.zerostudio.idea.editor.lsp.client.ForwardingLanguageClient
import org.eclipse.lsp4j.ClientCapabilities
import org.eclipse.lsp4j.GeneralClientCapabilities
import org.eclipse.lsp4j.PositionEncodingKind
import org.eclipse.lsp4j.jsonrpc.Launcher
import org.eclipse.lsp4j.launch.LSPLauncher
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.LanguageServer
import java.io.File
import java.util.concurrent.CompletableFuture

sealed interface LspBindResult {
  data class Bound(
    val serverId: String,
    val languageId: String,
    val workspaceRoot: File?,
    val session: LspSession,
    val remoteServer: LanguageServer,
  ) : LspBindResult

  data class Ambiguous(
    val fileName: String,
    val candidateIds: List<String>,
  ) : LspBindResult

  data class NoMatchingServer(
    val fileName: String,
    val languageId: String?,
  ) : LspBindResult

  data class Failed(
    val serverId: String?,
    val cause: Throwable,
  ) : LspBindResult
}

/**
 * End-to-end declarative LSP auto-discovery & LSP4J binding pipeline:
 * 1. Resolve matching registration in [LspServerRegistry] using `(fileName, languageId, rootMarkers)`.
 * 2. Open raw stream transport via [LspServerSessionManager] (process argv or loopback TCP socket).
 * 3. Bind `LanguageClient` <-> `Launcher<LanguageServer>` strictly via `LSPLauncher`.
 * 4. Complete `initialize` / `initialized` handshake and return the live [LanguageServer] proxy.
 */
class Lsp4jBindingPipeline(
  private val registry: LspServerRegistry,
  private val sessionManager: LspServerSessionManager,
  private val clientCapabilitiesFactory: () -> ClientCapabilities = { defaultClientCapabilities() },
) {
  fun bindForFile(
    fileName: String,
    languageId: String? = null,
    documentDirectory: File? = null,
    projectRoot: File? = null,
    eventHandler: LspClientEventHandler,
    onStderrLine: (String) -> Unit = {},
  ): CompletableFuture<LspBindResult> {
    return when (
      val resolution = registry.resolve(
        fileName = fileName,
        languageId = languageId,
        documentDirectory = documentDirectory,
        projectRoot = projectRoot,
      )
    ) {
      is LspServerResolution.NotFound -> CompletableFuture.completedFuture(
        LspBindResult.NoMatchingServer(fileName, languageId),
      )
      is LspServerResolution.Ambiguous -> CompletableFuture.completedFuture(
        LspBindResult.Ambiguous(fileName, resolution.candidates.map { it.id }),
      )
      is LspServerResolution.Matched -> {
        val rootUri = resolution.workspaceRoot?.toURI()?.toString()
        val params = LspInitializeParamsFactory.create(
          definition = resolution.definition,
          rootUri = rootUri,
          capabilities = clientCapabilitiesFactory(),
        )
        sessionManager.start(
          definition = resolution.definition,
          initializeParams = params,
          eventHandler = eventHandler,
          workingDirectory = resolution.workspaceRoot,
          onStderrLine = onStderrLine,
        ).handle { session, failure ->
          if (failure != null) {
            LspBindResult.Failed(resolution.definition.id, failure)
          } else {
            LspBindResult.Bound(
              serverId = resolution.definition.id,
              languageId = resolution.languageId,
              workspaceRoot = resolution.workspaceRoot,
              session = session,
              remoteServer = session.connection.server,
            )
          }
        }
      }
    }
  }

  companion object {
    /**
     * Direct helper exposing the official LSP4J `LSPLauncher` binding step for any raw
     * [LspTransport] and [LanguageClient].
     */
    fun createClientLauncher(
      transport: LspTransport,
      client: LanguageClient,
    ): Launcher<LanguageServer> {
      check(transport.isOpen) { "LSP transport is closed" }
      return LSPLauncher.createClientLauncher(client, transport.input, transport.output)
    }

    /** Convenience binding for unit tests and host-provided custom transports. */
    fun bindDirect(
      serverId: LspServerId,
      transport: LspTransport,
      eventHandler: LspClientEventHandler,
      initializeParams: org.eclipse.lsp4j.InitializeParams,
    ): LspSession {
      val client: LanguageClient = ForwardingLanguageClient(eventHandler)
      val launcher: Launcher<LanguageServer> = createClientLauncher(transport, client)
      val future = launcher.startListening()
      val connection = object : com.zerostudio.idea.editor.api.lsp.LspConnection {
        override val server: LanguageServer = launcher.remoteProxy
        override val state: com.zerostudio.idea.editor.api.lsp.LspConnectionState
          get() = if (future.isDone || !transport.isOpen) {
            com.zerostudio.idea.editor.api.lsp.LspConnectionState.STOPPED
          } else {
            com.zerostudio.idea.editor.api.lsp.LspConnectionState.RUNNING
          }
        override fun startListening() = Unit
        override fun close() {
          runCatching { future.cancel(true) }
          runCatching { transport.close() }
        }
      }
      return Lsp4jSession(serverId, connection, initializeParams)
    }

    fun defaultClientCapabilities(): ClientCapabilities = ClientCapabilities().apply {
      general = GeneralClientCapabilities().apply {
        positionEncodings = listOf(
          PositionEncodingKind.UTF16,
          PositionEncodingKind.UTF8,
          PositionEncodingKind.UTF32,
        )
      }
    }
  }
}