package com.zerostudio.idea.editor.lsp

import com.zerostudio.idea.editor.api.lsp.LspConnection
import com.zerostudio.idea.editor.api.lsp.LspConnectionState
import com.zerostudio.idea.editor.api.lsp.LspServerId
import com.zerostudio.idea.editor.api.lsp.LspSession
import org.eclipse.lsp4j.ClientCapabilities
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.InitializeResult
import org.eclipse.lsp4j.InitializedParams
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.PositionEncodingKind
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.atomic.AtomicReference

/** LSP lifecycle coordinator. Protocol operations are delegated to LSP4J's LanguageServer proxy. */
class Lsp4jSession(
  override val id: LspServerId,
  override val connection: LspConnection,
  override val initializeParams: InitializeParams,
) : LspSession {
  private val lifecycle = AtomicReference(LspConnectionState.STARTING)

  @Volatile
  private var result: InitializeResult? = null

  override val clientCapabilities: ClientCapabilities
    get() = initializeParams.capabilities ?: ClientCapabilities()

  override val initializeResult: InitializeResult?
    get() = result

  override val positionEncoding: PositionEncodingKind
    get() = result?.capabilities?.positionEncoding ?: PositionEncodingKind.UTF16

  override val serverCapabilities: ServerCapabilities?
    get() = result?.capabilities

  override val state: LspConnectionState
    get() = if (
      lifecycle.get() == LspConnectionState.RUNNING &&
      connection.state == LspConnectionState.FAILED
    ) LspConnectionState.FAILED else lifecycle.get()

  override fun initialize(): CompletableFuture<InitializeResult> {
    check(lifecycle.compareAndSet(LspConnectionState.STARTING, LspConnectionState.INITIALIZING)) {
      "LSP session can only be initialized once"
    }
    return connection.server.initialize(initializeParams)
      .thenApply { initialized ->
        val selectedEncoding = initialized.capabilities?.positionEncoding
        check(
          selectedEncoding == null ||
            selectedEncoding == PositionEncodingKind.UTF8 ||
            selectedEncoding == PositionEncodingKind.UTF16 ||
            selectedEncoding == PositionEncodingKind.UTF32
        ) {
          "Language server selected unsupported position encoding: $selectedEncoding"
        }
        result = initialized
        connection.server.initialized(InitializedParams())
        lifecycle.set(LspConnectionState.RUNNING)
        initialized
      }
      .whenComplete { _, failure ->
        if (failure != null) {
          lifecycle.set(LspConnectionState.FAILED)
          runCatching { connection.close() }
        }
      }
  }

  override fun shutdown(): CompletableFuture<Void> {
    val current = state
    if (current == LspConnectionState.STOPPED || current == LspConnectionState.STOPPING) {
      return CompletableFuture.completedFuture(null)
    }
    if (current == LspConnectionState.FAILED) {
      connection.close()
      lifecycle.set(LspConnectionState.FAILED)
      return CompletableFuture.completedFuture(null)
    }
    if (!lifecycle.compareAndSet(current, LspConnectionState.STOPPING)) {
      return shutdown()
    }

    if (current != LspConnectionState.RUNNING) {
      runCatching { connection.server.exit() }
      connection.close()
      lifecycle.set(LspConnectionState.STOPPED)
      return CompletableFuture.completedFuture(null)
    }

    return connection.server.shutdown().handle<Void> { _, failure ->
      try {
        connection.server.exit()
      } finally {
        connection.close()
        lifecycle.set(if (failure == null) LspConnectionState.STOPPED else LspConnectionState.FAILED)
      }
      if (failure != null) throw CompletionException(failure)
      null
    }
  }

  override fun close() {
    shutdown()
  }
}
