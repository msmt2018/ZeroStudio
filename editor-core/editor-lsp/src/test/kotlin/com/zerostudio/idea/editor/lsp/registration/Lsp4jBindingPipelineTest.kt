package com.zerostudio.idea.editor.lsp.registration

import com.zerostudio.idea.editor.api.lsp.LspClientEventHandler
import com.zerostudio.idea.editor.api.lsp.LspTransport
import com.zerostudio.idea.editor.lsp.LspServerSessionManager
import com.zerostudio.idea.editor.lsp.client.LspExecutableLocator
import com.zerostudio.idea.editor.lsp.client.LspProcessLauncher
import com.zerostudio.idea.editor.lsp.client.LspServerTransportFactory
import com.zerostudio.idea.editor.lsp.model.LspServerDefinition
import org.eclipse.lsp4j.ApplyWorkspaceEditParams
import org.eclipse.lsp4j.ApplyWorkspaceEditResponse
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.InitializeResult
import org.eclipse.lsp4j.MessageParams
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.RegistrationParams
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.TextDocumentSyncKind
import org.eclipse.lsp4j.UnregistrationParams
import org.eclipse.lsp4j.jsonrpc.Launcher
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.eclipse.lsp4j.launch.LSPLauncher
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.LanguageServer
import org.eclipse.lsp4j.services.TextDocumentService
import org.eclipse.lsp4j.services.WorkspaceService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class Lsp4jBindingPipelineTest {

  @Test
  fun registryMatchesByFileNameExtensionAndLanguageWithProjectPriority() {
    val builtin = LspServerDefinition.parse(
      "clangd",
      """
        {
          "enabled": true,
          "extensions": ["c", "cpp"],
          "fileNames": ["compile_commands.json"],
          "languages": ["c", "cpp"],
          "connection": { "type": "process", "command": ["clangd"] }
        }
      """.trimIndent(),
    )
    val projectOverride = LspServerDefinition.parse(
      "clangd",
      """
        {
          "enabled": true,
          "extensions": ["c", "cpp"],
          "fileNames": ["CMakeLists.txt"],
          "connection": { "type": "process", "command": ["/custom/clangd"] }
        }
      """.trimIndent(),
    )

    val registry = LspServerRegistry()
    registry.discoverAndMerge(
      builtInDefinitions = listOf(builtin),
      projectEntries = listOf(
        LspRegisteredServer(
          id = projectOverride.id,
          sourceKind = LspDefinitionSourceKind.PROJECT,
          sourceLocation = "project:clangd.json",
          definition = projectOverride,
          status = LspRegistrationStatus.ENABLED,
        ),
      ),
    )

    val matched = registry.resolve("CMakeLists.txt") as LspServerResolution.Matched
    assertEquals("clangd", matched.definition.id)
    assertEquals(LspDefinitionSourceKind.PROJECT, matched.entry.sourceKind)
  }

  @Test
  fun bindingPipelineConnectsAndInitializesRealLsp4jLauncher() {
    val clientIn = PipedInputStream()
    val serverOut = PipedOutputStream(clientIn)
    val serverIn = PipedInputStream()
    val clientOut = PipedOutputStream(serverIn)

    val serverLauncher: Launcher<LanguageClient> =
      LSPLauncher.createServerLauncher(InProcessFakeLanguageServer(), serverIn, serverOut)
    val serverListening = serverLauncher.startListening()

    val definition = LspServerDefinition.parse(
      "demo-kotlin",
      """
        {
          "enabled": true,
          "extensions": ["kt"],
          "languages": ["kotlin"],
          "connection": { "type": "process", "command": ["demo-kotlin-ls"] }
        }
      """.trimIndent(),
    )
    val registry = LspServerRegistry().apply {
      discoverAndMerge(builtInDefinitions = listOf(definition))
    }
    val transportFactory = LspServerTransportFactory(
      executableLocator = LspExecutableLocator { File("/usr/bin/demo-kotlin-ls") },
      processLauncher = LspProcessLauncher { _, _ ->
        object : LspTransport {
          override val input: InputStream = clientIn
          override val output: OutputStream = clientOut
          override val isOpen: Boolean = true
          override fun close() {
            runCatching { clientOut.close() }
            runCatching { clientIn.close() }
          }
        }
      },
    )
    val manager = LspServerSessionManager(transportFactory)
    val pipeline = Lsp4jBindingPipeline(registry, manager)

    try {
      val bound = pipeline.bindForFile(
        fileName = "Main.kt",
        languageId = "kotlin",
        eventHandler = NoOpClientEventHandler,
      ).get(5, TimeUnit.SECONDS)

      assertTrue(bound is LspBindResult.Bound)
      val success = bound as LspBindResult.Bound
      assertEquals("demo-kotlin", success.serverId)
      assertEquals("kotlin", success.languageId)
      assertEquals(
        TextDocumentSyncKind.Incremental,
        success.session.serverCapabilities?.textDocumentSync?.left,
      )
    } finally {
      manager.close()
      serverListening.cancel(true)
      runCatching { serverOut.close() }
      runCatching { serverIn.close() }
    }
  }

  private class InProcessFakeLanguageServer : LanguageServer {
    override fun initialize(params: InitializeParams): CompletableFuture<InitializeResult> =
      CompletableFuture.completedFuture(
        InitializeResult(
          ServerCapabilities().apply {
            textDocumentSync = Either.forLeft(TextDocumentSyncKind.Incremental)
          },
        ),
      )

    override fun shutdown(): CompletableFuture<Any> = CompletableFuture.completedFuture(null)

    override fun exit() = Unit

    override fun getTextDocumentService(): TextDocumentService = object : TextDocumentService {
      override fun didOpen(params: org.eclipse.lsp4j.DidOpenTextDocumentParams) = Unit
      override fun didChange(params: org.eclipse.lsp4j.DidChangeTextDocumentParams) = Unit
      override fun didClose(params: org.eclipse.lsp4j.DidCloseTextDocumentParams) = Unit
      override fun didSave(params: org.eclipse.lsp4j.DidSaveTextDocumentParams) = Unit
    }

    override fun getWorkspaceService(): WorkspaceService = object : WorkspaceService {
      override fun didChangeConfiguration(params: org.eclipse.lsp4j.DidChangeConfigurationParams) = Unit
      override fun didChangeWatchedFiles(params: org.eclipse.lsp4j.DidChangeWatchedFilesParams) = Unit
    }
  }

  private object NoOpClientEventHandler : LspClientEventHandler {
    override fun onDiagnostics(params: PublishDiagnosticsParams) = Unit
    override fun onMessage(params: MessageParams) = Unit
    override fun onLogMessage(params: MessageParams) = Unit
    override fun onTelemetry(event: Any?) = Unit
    override fun applyWorkspaceEdit(params: ApplyWorkspaceEditParams): CompletableFuture<ApplyWorkspaceEditResponse> =
      CompletableFuture.completedFuture(ApplyWorkspaceEditResponse(false))
    override fun registerCapability(params: RegistrationParams): CompletableFuture<Void> =
      CompletableFuture.completedFuture(null)
    override fun unregisterCapability(params: UnregistrationParams): CompletableFuture<Void> =
      CompletableFuture.completedFuture(null)
  }
}