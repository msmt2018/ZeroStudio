package com.zerostudio.idea.editor.lsp.client

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.zerostudio.idea.editor.api.lsp.LspServerId
import com.zerostudio.idea.editor.api.lsp.LspServerLaunchSpec
import com.zerostudio.idea.editor.api.lsp.LspTransport
import com.zerostudio.idea.editor.lsp.model.LspServerConnectionConfig
import com.zerostudio.idea.editor.lsp.model.LspServerDefinition
import com.zerostudio.idea.editor.lsp.model.TermuxCommandConfig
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

/** Starts background commands through Termux's documented RUN_COMMAND service. */
class AndroidTermuxCommandLauncher(
  context: Context,
) : TermuxCommandLauncher {
  private val appContext = context.applicationContext

  override fun launch(command: TermuxCommandConfig) {
    if (!isInstalled()) throw IOException("Termux is not installed")
    if (appContext.checkSelfPermission(RUN_COMMAND_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
      throw IOException("Termux RUN_COMMAND permission is not granted")
    }
    val executable = if (command.command.startsWith("/")) command.command else "$TERMUX_BIN/${command.command}"
    val intent = Intent(RUN_COMMAND_ACTION).apply {
      component = ComponentName(TERMUX_PACKAGE, RUN_COMMAND_SERVICE)
      putExtra(EXTRA_PATH, executable)
      putExtra(EXTRA_ARGUMENTS, command.arguments.toTypedArray())
      putExtra(EXTRA_WORKDIR, command.workingDirectory ?: TERMUX_HOME)
      putExtra(EXTRA_BACKGROUND, true)
    }
    try {
      @Suppress("DEPRECATION")
      appContext.startService(intent)
    } catch (failure: SecurityException) {
      throw IOException("Termux refused to start ${command.command}: ${failure.message}", failure)
    } catch (failure: IllegalStateException) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        try {
          appContext.startForegroundService(intent)
        } catch (foregroundFailure: Throwable) {
          throw IOException("Cannot start Termux while the app is in the background", foregroundFailure)
        }
      } else {
        throw IOException("Cannot start Termux command service", failure)
      }
    }
  }

  private fun isInstalled(): Boolean = try {
    @Suppress("DEPRECATION")
    appContext.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
    true
  } catch (_: PackageManager.NameNotFoundException) {
    false
  }

  private companion object {
    const val TERMUX_PACKAGE = "com.termux"
    const val TERMUX_BIN = "/data/data/com.termux/files/usr/bin"
    const val TERMUX_HOME = "/data/data/com.termux/files/home"
    const val RUN_COMMAND_PERMISSION = "com.termux.permission.RUN_COMMAND"
    const val RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND"
    const val RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
    const val EXTRA_PATH = "com.termux.RUN_COMMAND_PATH"
    const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
    const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
    const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
  }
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
      val command = resolveLocalCommand(connection.command, allowMissingPath = false)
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
        val bridge = connection.termuxBridge()
        termuxLauncher.launch(bridge)
        connectSocket(connection.host, connection.port, null)
      }
    }
  }

  private fun resolveLocalCommand(
    command: List<String>,
    allowMissingPath: Boolean,
  ): List<String> {
    require(command.isNotEmpty())
    val executable = executableLocator.locate(command.first())
      ?: if (allowMissingPath) File(command.first()) else
        throw IOException("Local LSP executable not found: ${command.first()}")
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
