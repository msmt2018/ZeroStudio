package com.zerostudio.idea.editor.lsp.client

import com.zerostudio.idea.editor.api.lsp.LspServerLaunchSpec
import com.zerostudio.idea.editor.api.lsp.LspTransport
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Stdio transport for a language-server subprocess.
 *
 * stdout is reserved exclusively for LSP4J JSON-RPC frames. stderr is drained separately so a
 * verbose server cannot block because its error pipe filled up.
 */
class ProcessLspTransport private constructor(
  private val process: Process,
  private val onStderrLine: (String) -> Unit,
) : LspTransport {
  private val closed = AtomicBoolean(false)
  private val stderrThread = Thread(
    {
      runCatching {
        BufferedReader(InputStreamReader(process.errorStream, Charsets.UTF_8)).use { reader ->
          while (!closed.get()) {
            val line = reader.readLine() ?: break
            runCatching { onStderrLine(line) }
          }
        }
      }
    },
    "ZeroStudio-LSP-stderr",
  ).apply {
    isDaemon = true
    start()
  }

  override val input: InputStream
    get() = process.inputStream

  override val output: OutputStream
    get() = process.outputStream

  override val isOpen: Boolean
    get() = !closed.get() && process.isAlive

  val exitCode: Int?
    get() = if (process.isAlive) null else runCatching { process.exitValue() }.getOrNull()

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    runCatching { process.outputStream.close() }
    runCatching { process.inputStream.close() }
    runCatching { process.errorStream.close() }
    if (process.isAlive) runCatching { process.destroy() }
    stderrThread.interrupt()
  }

  companion object {
    /** Launches a process. Call only after workspace trust and executable policy checks. */
    fun launch(
      spec: LspServerLaunchSpec,
      onStderrLine: (String) -> Unit = {},
    ): ProcessLspTransport {
      val builder = ProcessBuilder(spec.commandLine)
      spec.workingDirectory?.let { builder.directory(java.io.File(it)) }
      if (spec.environment.isNotEmpty()) builder.environment().putAll(spec.environment)
      return ProcessLspTransport(builder.start(), onStderrLine)
    }
  }
}
