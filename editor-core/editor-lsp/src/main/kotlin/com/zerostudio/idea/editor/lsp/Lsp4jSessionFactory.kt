package com.zerostudio.idea.editor.lsp

import com.zerostudio.idea.editor.api.lsp.LspConnectionFactory
import com.zerostudio.idea.editor.api.lsp.LspServerId
import com.zerostudio.idea.editor.api.lsp.LspServerLaunchSpec
import com.zerostudio.idea.editor.api.lsp.LspSession
import com.zerostudio.idea.editor.api.lsp.LspTransport
import com.zerostudio.idea.editor.lsp.client.Lsp4jClientConnector
import com.zerostudio.idea.editor.lsp.client.ProcessLspTransport
import org.eclipse.lsp4j.ClientCapabilities
import org.eclipse.lsp4j.GeneralClientCapabilities
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.PositionEncodingKind
import org.eclipse.lsp4j.services.LanguageClient

/**
 * Attaches official LSP4J `LSPLauncher` / `Launcher<LanguageServer>` instances to resolved
 * [LspTransport] byte streams. All JSON-RPC framing and dispatching remain strictly inside LSP4J.
 */
class Lsp4jSessionFactory(
  private val connectionFactory: LspConnectionFactory = Lsp4jClientConnector(),
) {
  fun launch(
    spec: LspServerLaunchSpec,
    initializeParams: InitializeParams,
    client: LanguageClient,
    onStderrLine: (String) -> Unit = {},
  ): LspSession {
    val transport = ProcessLspTransport.launch(spec, onStderrLine)
    return connect(spec.id, transport, initializeParams, client)
  }

  fun connect(
    id: LspServerId,
    transport: LspTransport,
    initializeParams: InitializeParams,
    client: LanguageClient,
  ): LspSession {
    val clientCapabilities = initializeParams.capabilities ?: ClientCapabilities()
    val generalCapabilities = clientCapabilities.general ?: GeneralClientCapabilities()
    generalCapabilities.positionEncodings = listOf(
      PositionEncodingKind.UTF16,
      PositionEncodingKind.UTF8,
      PositionEncodingKind.UTF32,
    )
    clientCapabilities.general = generalCapabilities
    initializeParams.capabilities = clientCapabilities

    return try {
      val connection = connectionFactory.connect(transport, client)
      connection.startListening()
      Lsp4jSession(id, connection, initializeParams)
    } catch (failure: Throwable) {
      runCatching { transport.close() }
      throw failure
    }
  }
}