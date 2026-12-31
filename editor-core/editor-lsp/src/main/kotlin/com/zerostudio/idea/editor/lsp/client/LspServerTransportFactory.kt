package com.zerostudio.idea.editor.lsp.client

import com.zerostudio.idea.editor.api.lsp.LspServerId
import com.zerostudio.idea.editor.api.lsp.LspServerLaunchSpec
import com.zerostudio.idea.editor.api.lsp.LspTransport
import com.zerostudio.idea.editor.lsp.model.LspServerConnectionConfig
import com.zerostudio.idea.editor.lsp.model.LspServerDefinition
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

fun interface LspExecutableLocator {
  /** Returns an executable file for [command], or null when unavailable. */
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

/** Host hook for toolchain/sandbox-aware local process startup. */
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
 * Resolves declarative [LspServerConnectionConfig] entries into raw [LspTransport] streams
 * consumed directly by `org.eclipse.lsp4j.launch.LSPLauncher`.
 *
 * - `Process`: launches the approved executable strictly as argv (never through a shell).
 * - `Socket`: connects over TCP; non-loopback hosts require explicit opt-in.
 * - `Auto`: prefers local executable via [executableLocator], falling back to the explicit
 *   TCP endpoint only when a `port` is declared.
 */
class LspServerTransportFactory(
  private val executableLocator: LspExecutableLocator,
  private val processLauncher: LspProcessLauncher = DirectLspProcessLauncher(),
  private val socketConnectTimeoutMillis: Int = 1_500,
) {
  init {
    require(socketConnectTimeoutMillis > 0)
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
      host = connection.host,
      port = connection.port,
      allowNonLoopback = connection.allowNonLoopback,
    )
    is LspServerConnectionConfig.Auto -> {
      val local = executableLocator.locate(connection.command.first())
      if (local != null) {
        val command = listOf(local.absolutePath) + connection.command.drop(1)
        processLauncher.launch(
          launchSpec(definition, command, connection.environment, workingDirectory),
          onStderrLine,
        )
      } else if (connection.port != null) {
        connectSocket(
          host = connection.host,
          port = connection.port,
          allowNonLoopback = connection.allowNonLoopback,
        )
      } else {
        throw IOException(
          "LSP server '${definition.id}' executable '${connection.command.first()}' was not found " +
            "and no fallback socket port is configured",
        )
      }
    }
  }

  private fun resolveLocalCommand(command: List<String>): List<String> {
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
    languageIds = definition.allLanguageIds(),
  )

  private fun connectSocket(
    host: String,
    port: Int,
    allowNonLoopback: Boolean,
  ): LspTransport {
    val address = InetAddress.getByName(host)
    if (!allowNonLoopback && !address.isLoopbackAddress) {
      throw SecurityException(
        "Refusing non-loopback LSP socket connection to $host:$port without allowNonLoopback=true",
      )
    }
    val socket = Socket()
    try {
      socket.tcpNoDelay = true
      socket.connect(InetSocketAddress(address, port), socketConnectTimeoutMillis)
      return SocketLspTransport(socket)
    } catch (failure: IOException) {
      runCatching { socket.close() }
      throw failure
    }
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
}