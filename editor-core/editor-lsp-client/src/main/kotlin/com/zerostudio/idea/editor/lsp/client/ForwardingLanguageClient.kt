package com.zerostudio.idea.editor.lsp.client

import com.zerostudio.idea.editor.api.lsp.LspClientEventHandler
import org.eclipse.lsp4j.ApplyWorkspaceEditParams
import org.eclipse.lsp4j.ApplyWorkspaceEditResponse
import org.eclipse.lsp4j.MessageActionItem
import org.eclipse.lsp4j.MessageParams
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.ShowMessageRequestParams
import org.eclipse.lsp4j.services.LanguageClient
import java.util.concurrent.CompletableFuture

/**
 * LSP4J LanguageClient implementation that forwards protocol events to editor-owned handlers.
 * Protocol payloads remain the official LSP4J classes.
 */
class ForwardingLanguageClient(
  private val handler: LspClientEventHandler,
  private val onShowMessageRequest: (ShowMessageRequestParams) -> MessageActionItem? = { null },
) : LanguageClient {
  override fun telemetryEvent(event: Any?) = handler.onTelemetry(event)

  override fun publishDiagnostics(diagnostics: PublishDiagnosticsParams) {
    handler.onDiagnostics(diagnostics)
  }

  override fun showMessage(messageParams: MessageParams) {
    handler.onMessage(messageParams)
  }

  override fun logMessage(message: MessageParams) {
    handler.onLogMessage(message)
  }

  override fun showMessageRequest(
    requestParams: ShowMessageRequestParams,
  ): CompletableFuture<MessageActionItem> =
    CompletableFuture.completedFuture(onShowMessageRequest(requestParams))

  override fun applyEdit(
    params: ApplyWorkspaceEditParams,
  ): CompletableFuture<ApplyWorkspaceEditResponse> = handler.applyWorkspaceEdit(params)
}
