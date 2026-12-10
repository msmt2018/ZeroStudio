package com.zerostudio.idea.editor.api.lsp

import org.eclipse.lsp4j.ClientCapabilities
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.InitializeResult
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.LanguageServer
import org.eclipse.lsp4j.services.TextDocumentService
import org.eclipse.lsp4j.services.WorkspaceService
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CompletableFuture

@JvmInline
value class LspServerId(val value: String) {
  init { require(value.isNotBlank()) }
}

enum class LspConnectionState {
  CREATED, STARTING, INITIALIZING, RUNNING, STOPPING, STOPPED, FAILED,
}

/** Launch description only. Process creation and security policy belong to the runtime module. */
data class LspServerLaunchSpec(
  val id: LspServerId,
  val command: String,
  val arguments: List<String> = emptyList(),
  val workingDirectory: String? = null,
  val environment: Map<String, String> = emptyMap(),
  val languageIds: Set<String> = emptySet(),
  val maxDocumentSyncBytes: Long = 8L * 1024L * 1024L,
) {
  init {
    require(command.isNotBlank())
    require(maxDocumentSyncBytes > 0L)
  }

  val commandLine: List<String>
    get() = buildList { add(command); addAll(arguments) }
}

/** Byte-stream transport consumed directly by the LSP4J JSON-RPC launcher. */
interface LspTransport : AutoCloseable {
  val input: InputStream
  val output: OutputStream
  val isOpen: Boolean
}

/** The remote service is the official LSP4J LanguageServer proxy. */
interface LspConnection : AutoCloseable {
  val server: LanguageServer
  val state: LspConnectionState
  fun startListening()
}

fun interface LspConnectionFactory {
  fun connect(transport: LspTransport, client: LanguageClient): LspConnection
}

/**
 * Initialized session state retains the original LSP4J protocol objects and service interfaces.
 * LSP features must be requested through these LSP4J services, not through duplicate DTOs.
 */
interface LspSession : AutoCloseable {
  val id: LspServerId
  val state: LspConnectionState
  val connection: LspConnection
  val clientCapabilities: ClientCapabilities
  val initializeParams: InitializeParams
  val initializeResult: InitializeResult?
  /** Position encoding selected by the server, defaulting to UTF-16 when omitted by LSP. */
  val positionEncoding: org.eclipse.lsp4j.PositionEncodingKind
  val serverCapabilities: ServerCapabilities?
  val textDocumentService: TextDocumentService
    get() = connection.server.textDocumentService
  val workspaceService: WorkspaceService
    get() = connection.server.workspaceService

  fun initialize(): CompletableFuture<InitializeResult>
  fun shutdown(): CompletableFuture<Void>
}

/** Receives protocol events using the official LSP4J payload classes. */
interface LspClientEventHandler {
  fun onDiagnostics(params: org.eclipse.lsp4j.PublishDiagnosticsParams)
  fun onMessage(params: org.eclipse.lsp4j.MessageParams)
  fun onLogMessage(params: org.eclipse.lsp4j.MessageParams)
  fun onTelemetry(event: Any?)
  fun applyWorkspaceEdit(params: org.eclipse.lsp4j.ApplyWorkspaceEditParams):
    CompletableFuture<org.eclipse.lsp4j.ApplyWorkspaceEditResponse>

  fun registerCapability(params: org.eclipse.lsp4j.RegistrationParams): CompletableFuture<Void>
  fun unregisterCapability(params: org.eclipse.lsp4j.UnregistrationParams): CompletableFuture<Void>
  fun configuration(params: org.eclipse.lsp4j.ConfigurationParams): CompletableFuture<List<Any>> =
    CompletableFuture.completedFuture(emptyList())
  fun workspaceFolders(): CompletableFuture<List<org.eclipse.lsp4j.WorkspaceFolder>> =
    CompletableFuture.completedFuture(emptyList())
  fun onProgress(params: org.eclipse.lsp4j.ProgressParams) = Unit
  fun createProgress(params: org.eclipse.lsp4j.WorkDoneProgressCreateParams): CompletableFuture<Void> =
    CompletableFuture.completedFuture(null)
  fun showDocument(params: org.eclipse.lsp4j.ShowDocumentParams):
    CompletableFuture<org.eclipse.lsp4j.ShowDocumentResult> =
    CompletableFuture.completedFuture(org.eclipse.lsp4j.ShowDocumentResult(false))
  fun onLogTrace(params: org.eclipse.lsp4j.LogTraceParams) = Unit
  fun refreshSemanticTokens(): CompletableFuture<Void> = CompletableFuture.completedFuture(null)
  fun refreshCodeLenses(): CompletableFuture<Void> = CompletableFuture.completedFuture(null)
  fun refreshInlayHints(): CompletableFuture<Void> = CompletableFuture.completedFuture(null)
  fun refreshDiagnostics(): CompletableFuture<Void> = CompletableFuture.completedFuture(null)
  fun refreshFoldingRanges(): CompletableFuture<Void> = CompletableFuture.completedFuture(null)
  fun refreshInlineValues(): CompletableFuture<Void> = CompletableFuture.completedFuture(null)
  fun refreshTextDocumentContent(params: org.eclipse.lsp4j.TextDocumentContentRefreshParams):
    CompletableFuture<Void> = CompletableFuture.completedFuture(null)
}
