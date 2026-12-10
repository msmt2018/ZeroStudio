package com.zerostudio.idea.editor.lsp.client

import com.zerostudio.idea.editor.api.lsp.LspClientEventHandler
import org.eclipse.lsp4j.*
import org.eclipse.lsp4j.services.LanguageClient
import java.util.concurrent.CompletableFuture

/**
 * LSP4J LanguageClient implementation that forwards protocol events to editor-owned handlers.
 * Protocol payloads remain the official LSP4J classes, including dynamic capability registration.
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
  ): CompletableFuture<MessageActionItem> {
    val result = CompletableFuture<MessageActionItem>()
    result.complete(onShowMessageRequest(requestParams))
    return result
  }

  override fun applyEdit(
    params: ApplyWorkspaceEditParams,
  ): CompletableFuture<ApplyWorkspaceEditResponse> = handler.applyWorkspaceEdit(params)

  override fun registerCapability(params: RegistrationParams): CompletableFuture<Void> =
    handler.registerCapability(params)

  override fun unregisterCapability(params: UnregistrationParams): CompletableFuture<Void> =
    handler.unregisterCapability(params)

  override fun configuration(params: ConfigurationParams): CompletableFuture<List<Any>> =
    handler.configuration(params)

  override fun workspaceFolders(): CompletableFuture<List<WorkspaceFolder>> =
    handler.workspaceFolders()

  override fun notifyProgress(params: ProgressParams) = handler.onProgress(params)

  override fun createProgress(params: WorkDoneProgressCreateParams): CompletableFuture<Void> =
    handler.createProgress(params)

  override fun showDocument(params: ShowDocumentParams): CompletableFuture<ShowDocumentResult> =
    handler.showDocument(params)

  override fun logTrace(params: LogTraceParams) = handler.onLogTrace(params)

  override fun refreshSemanticTokens(): CompletableFuture<Void> = handler.refreshSemanticTokens()

  override fun refreshCodeLenses(): CompletableFuture<Void> = handler.refreshCodeLenses()

  override fun refreshInlayHints(): CompletableFuture<Void> = handler.refreshInlayHints()

  override fun refreshDiagnostics(): CompletableFuture<Void> = handler.refreshDiagnostics()

  override fun refreshFoldingRanges(): CompletableFuture<Void> = handler.refreshFoldingRanges()

  override fun refreshInlineValues(): CompletableFuture<Void> = handler.refreshInlineValues()

  override fun refreshTextDocumentContent(
    params: TextDocumentContentRefreshParams,
  ): CompletableFuture<Void> = handler.refreshTextDocumentContent(params)
}
