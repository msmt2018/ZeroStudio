package com.zerostudio.idea.editor.lsp

import com.zerostudio.idea.editor.api.lsp.LspConnectionFactory
import com.zerostudio.idea.editor.api.lsp.LspServerLaunchSpec
import com.zerostudio.idea.editor.api.lsp.LspSession
import com.zerostudio.idea.editor.lsp.client.Lsp4jClientConnector
import com.zerostudio.idea.editor.lsp.client.ProcessLspTransport
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.services.LanguageClient

/** Creates a stdio-backed LSP4J session. Workspace trust checks must happen before this call. */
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
    return try {
      val connection = connectionFactory.connect(transport, client)
      connection.startListening()
      Lsp4jSession(spec.id, connection, initializeParams)
    } catch (failure: Throwable) {
      runCatching { transport.close() }
      throw failure
    }
  }
}
