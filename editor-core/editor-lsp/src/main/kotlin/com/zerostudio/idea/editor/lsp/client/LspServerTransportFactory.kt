package com.zerostudio.idea.editor.lsp.client

import com.zerostudio.idea.editor.api.lsp.LspServerId
import com.zerostudio.idea.editor.api.lsp.LspServerLaunchSpec
import com.zerostudio.idea.editor.api.lsp.LspTransport
import com.zerostudio.idea.editor.lsp.model.LspServerConnectionConfig
import com.zerostudio.idea.editor.lsp.model.LspServerDefinition
import com.zerostudio.idea.editor.lsp.model.TermuxCommandConfig
import com.zerostudio.idea.editor.lsp.model.termuxBridge
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

fun interface LspExecutableLocator {
  /** Returns an executable file for [command], or null when it is not installed locally. */
  fun locate(command: String): File?
}

class DirectoryLspExecutableLocator(
  private val searchDirectories: List<File>,
) : LspExecutableLocator {
  override fun locate(command: String): File? {
    val candidate = File(command)
    if (candidate.isAbsolute) return candidate.takeIf { it.isFile && it.canExecute() }
    return searchDirectories.asSequence()
      .map { File(it, command) }
      .firstOrNull { it.isFile && it.canExecute() }
  }
}

fun interface TermuxCommandLauncher {
  @Throws(IOException::class)
  fun launch(command: TermuxCommandConfig)
}

/** Host hook for Android toolchain/linker-aware local process startup. */
fun interface LspProcessLauncher {
  @Throws(IOException::class)
  fun launch(spec: LspServerLaunchSpec, onStderrLine: (String) -> Unit): LspTransport
}

class DirectLspProcessLauncher : LspProcessLauncher {
  override fun launch(
    spec: LspServerLaunchSpec,
    onStderrLine: (String) -> Unit,
  ): LspTransport = ProcessLspTransport.launch(spec, onStderrLine)
}

/**
 * Resolves the three supported registration modes into byte streams consumed by LSP4J.
 *
 * AUTO starts the app-local executable when found; otherwise it asks Termux to start a socat
 * bridge and connects to the configured loopback port. PROCESS never falls back to Termux.
 * SOCKET connects to an existing endpoint and optionally starts its configured Termux command.
 */
class LspServerTransportFactory(
  private val executableLocator: LspExecutableLocator,
  private val termuxLauncher: TermuxCommandLauncher,
  private val processLauncher: LspProcessLauncher = DirectLspProcessLauncher(),
  private val socketConnectTimeoutMillis: Int = 1_000,
  private val bridgeStartupTimeoutMillis: Long = 15_000,
) {
  init {
    require(socketConnectTimeoutMillis > 0)
    require(bridgeStartupTimeoutMillis > 0L)
  }

  fun connect(
    definition: LspServerDefinition,
    workingDirectory: File? = null,
    onStderrLine: (String) -> Unit = {},
  ): LspTransport = when (val connection = definition.connection) {
    is LspServerConnectionConfig.Process -> {
      val command = resolveLocalCommand(connection.command)
      processLauncher.launch(
        launchSpec(definition, command, connection.environment, workingDirectory),
        onStderrLine,
      )
    }
    is LspServerConnectionConfig.Socket -> connectSocket(
      connection.host,
      connection.port,
      connection.termux,
    )
    is LspServerConnectionConfig.Auto -> {
      val local = executableLocator.locate(connection.command.first())
      if (local != null) {
        val command = listOf(local.absolutePath) + connection.command.drop(1)
        processLauncher.launch(
          launchSpec(definition, command, connection.environment, workingDirectory),
          onStderrLine,
        )
      } else {
        connectSocket(connection.host, connection.port, connection.termuxBridge())
      }
    }
  }

  private fun resolveLocalCommand(command: List<String>): List<String> {
    require(command.isNotEmpty())
    val executable = executableLocator.locate(command.first())
      ?: throw IOException("Local LSP executable not found: ${command.first()}")
    return listOf(executable.absolutePath) + command.drop(1)
  }

  private fun launchSpec(
    definition: LspServerDefinition,
    command: List<String>,
    environment: Map<String, String>,
    workingDirectory: File?,
  ) = LspServerLaunchSpec(
    id = LspServerId(definition.id),
    command = command.first(),
    arguments = command.drop(1),
    workingDirectory = workingDirectory?.absolutePath ?: definition.root,
    environment = environment,
    languageIds = definition.extensions.map(definition::languageIdForExtension).toSet(),
  )

  private fun connectSocket(
    host: String,
    port: Int,
    termuxCommand: TermuxCommandConfig?,
  ): LspTransport {
    val deadline = System.nanoTime() + bridgeStartupTimeoutMillis * 1_000_000L
    var lastFailure: IOException? = null
    var startedTermux = false
    while (System.nanoTime() < deadline) {
      val socket = Socket()
      try {
        socket.tcpNoDelay = true
        socket.connect(InetSocketAddress(host, port), socketConnectTimeoutMillis)
        return SocketLspTransport(socket)
      } catch (failure: IOException) {
        lastFailure = failure
        runCatching { socket.close() }
        if (!startedTermux && termuxCommand != null) {
          termuxLauncher.launch(termuxCommand)
          startedTermux = true
        }
        try {
          Thread.sleep(SOCKET_RETRY_DELAY_MILLIS)
        } catch (interrupted: InterruptedException) {
          Thread.currentThread().interrupt()
          throw IOException("Interrupted while connecting to LSP server at $host:$port", interrupted)
        }
      }
    }
    throw IOException(
      "Could not connect to LSP server at $host:$port within ${bridgeStartupTimeoutMillis}ms",
      lastFailure,
    )
  }

  private class SocketLspTransport(
    private val socket: Socket,
  ) : LspTransport {
    private val closed = AtomicBoolean(false)
    override val input get() = socket.getInputStream()
    override val output get() = socket.getOutputStream()
    override val isOpen: Boolean get() = !closed.get() && socket.isConnected && !socket.isClosed

    override fun close() {
      if (closed.compareAndSet(false, true)) runCatching { socket.close() }
    }
  }

  private companion object {
    const val SOCKET_RETRY_DELAY_MILLIS = 250L
  }
}
