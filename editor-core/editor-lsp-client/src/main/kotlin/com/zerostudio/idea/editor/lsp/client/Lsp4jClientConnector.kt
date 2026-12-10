package com.zerostudio.idea.editor.lsp.client

import com.zerostudio.idea.editor.api.lsp.LspConnection
import com.zerostudio.idea.editor.api.lsp.LspConnectionFactory
import com.zerostudio.idea.editor.api.lsp.LspConnectionState
import com.zerostudio.idea.editor.api.lsp.LspTransport
import org.eclipse.lsp4j.jsonrpc.Launcher
import org.eclipse.lsp4j.launch.LSPLauncher
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.LanguageServer
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicReference

/** Creates the remote LanguageServer proxy using the official LSP4J launcher. */
class Lsp4jClientConnector : LspConnectionFactory {
  override fun connect(transport: LspTransport, client: LanguageClient): LspConnection {
    check(transport.isOpen) { "LSP transport is closed" }
    val launcher = LSPLauncher.createClientLauncher(
      client,
      transport.input,
      transport.output,
    )
    return Lsp4jClientConnection(launcher, launcher.remoteProxy, transport)
  }
}

private class Lsp4jClientConnection(
  private val launcher: Launcher<LanguageServer>,
  override val server: LanguageServer,
  private val transport: LspTransport,
) : LspConnection {
  private val connectionState = AtomicReference(LspConnectionState.CREATED)
  private var listening: Future<Void>? = null

  override val state: LspConnectionState
    get() = connectionState.get()

  @Synchronized
  override fun startListening() {
    check(connectionState.compareAndSet(LspConnectionState.CREATED, LspConnectionState.STARTING)) {
      "LSP4J listener can only be started once"
    }
    try {
      listening = launcher.startListening()
      connectionState.set(LspConnectionState.RUNNING)
    } catch (failure: Throwable) {
      connectionState.set(LspConnectionState.FAILED)
      runCatching { transport.close() }
      throw failure
    }
  }

  @Synchronized
  override fun close() {
    val previous = connectionState.getAndSet(LspConnectionState.STOPPING)
    if (previous == LspConnectionState.STOPPED || previous == LspConnectionState.STOPPING) return
    runCatching { listening?.cancel(true) }
    runCatching { transport.close() }
    connectionState.set(LspConnectionState.STOPPED)
  }
}
