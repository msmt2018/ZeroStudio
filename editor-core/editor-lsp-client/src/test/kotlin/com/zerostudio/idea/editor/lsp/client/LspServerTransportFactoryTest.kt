package com.zerostudio.idea.editor.lsp.client

import com.zerostudio.idea.editor.api.lsp.LspServerId
import com.zerostudio.idea.editor.api.lsp.LspServerLaunchSpec
import com.zerostudio.idea.editor.api.lsp.LspTransport
import com.zerostudio.idea.editor.lsp.model.LspServerDefinition
import com.zerostudio.idea.editor.lsp.model.TermuxCommandConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class LspServerTransportFactoryTest {
  @Test
  fun autoUsesExistingSocketBeforeAskingTermuxToStartBridge() {
    val server = ServerSocket(0)
    val accepted = Thread {
      server.accept().use { socket ->
        socket.getOutputStream().write(byteArrayOf(1))
      }
    }.apply { isDaemon = true; start() }
    val termuxCalls = AtomicInteger()
    val factory = LspServerTransportFactory(
      executableLocator = LspExecutableLocator { null },
      termuxLauncher = TermuxCommandLauncher { termuxCalls.incrementAndGet() },
      bridgeStartupTimeoutMillis = 2_000,
    )
    val definition = LspServerDefinition.parse(
      "clangd",
      """{"extensions":["c"],"connection":{"type":"auto","command":["clangd"],"port":${server.localPort}}}""",
    )

    val transport = factory.connect(definition)
    assertTrue(transport.isOpen)
    assertEquals(0, termuxCalls.get())
    transport.close()
    accepted.join(2_000)
    server.close()
  }

  @Test
  fun autoStartsTermuxBridgeOnlyAfterLocalCommandLookupFails() {
    val port = ServerSocket(0).use { it.localPort }
    var bridge: ServerSocket? = null
    val termuxCalls = AtomicInteger()
    val factory = LspServerTransportFactory(
      executableLocator = LspExecutableLocator { null },
      termuxLauncher = TermuxCommandLauncher { command ->
        termuxCalls.incrementAndGet()
        assertEquals("socat", command.command)
        bridge = ServerSocket(port)
        thread(isDaemon = true) {
          runCatching { bridge?.accept()?.close() }
        }
      },
      bridgeStartupTimeoutMillis = 3_000,
    )
    val definition = LspServerDefinition.parse(
      "clangd",
      """{"extensions":["c"],"connection":{"type":"auto","command":["clangd","--background-index"],"port":$port}}""",
    )

    val transport = factory.connect(definition)
    assertTrue(transport.isOpen)
    assertEquals(1, termuxCalls.get())
    transport.close()
    bridge?.close()
  }

  @Test
  fun processModeUsesOnlyLocalExecutableAndInjectedLauncher() {
    val launcherCalls = AtomicInteger()
    val fakeTransport = FakeTransport()
    val factory = LspServerTransportFactory(
      executableLocator = LspExecutableLocator { File("/usr/bin/clangd") },
      termuxLauncher = TermuxCommandLauncher { error("process mode must not use Termux") },
      processLauncher = LspProcessLauncher { spec, _ ->
        launcherCalls.incrementAndGet()
        assertEquals("clangd", spec.id.value)
        assertEquals("/usr/bin/clangd", spec.command)
        fakeTransport
      },
    )
    val definition = LspServerDefinition.parse(
      "clangd",
      """{"extensions":["c"],"connection":{"type":"process","command":["clangd","--background-index"]}}""",
    )

    val transport = factory.connect(definition)
    assertTrue(transport.isOpen)
    assertEquals(1, launcherCalls.get())
    transport.close()
  }

  private class FakeTransport : LspTransport {
    private var open = true
    override val input: InputStream = ByteArrayInputStream(byteArrayOf())
    override val output: OutputStream = ByteArrayOutputStream()
    override val isOpen: Boolean get() = open
    override fun close() { open = false }
  }
}
