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

/** Creates LSP4J sessions over process, socket, Termux bridge or injected transports. */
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

  /**
   * Attaches LSP4J to an already-resolved transport. The transport resolver owns process/socket/
   * Termux selection; the protocol implementation remains exclusively LSP4J.
   */
  fun connect(
    id: LspServerId,
    transport: LspTransport,
    initializeParams: InitializeParams,
    client: LanguageClient,
  ): LspSession {
    // The editor's canonical mapper currently supports LSP UTF-16 positions only.
    val clientCapabilities = initializeParams.capabilities ?: ClientCapabilities()
    val generalCapabilities = clientCapabilities.general ?: GeneralClientCapabilities()
    generalCapabilities.positionEncodings = listOf(PositionEncodingKind.UTF16)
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
