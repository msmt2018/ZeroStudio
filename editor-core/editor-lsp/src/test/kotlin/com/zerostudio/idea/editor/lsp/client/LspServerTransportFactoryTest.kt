package com.zerostudio.idea.editor.lsp.client

import com.zerostudio.idea.editor.api.lsp.LspTransport
import com.zerostudio.idea.editor.lsp.model.LspServerDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

class LspServerTransportFactoryTest {
  @Test
  fun autoPrefersLocalExecutableBeforeFallbackSocket() {
    val launcherCalls = AtomicInteger()
    val factory = LspServerTransportFactory(
      executableLocator = LspExecutableLocator { File("/usr/bin/clangd") },
      processLauncher = LspProcessLauncher { spec, _ ->
        launcherCalls.incrementAndGet()
        assertEquals("clangd", spec.id.value)
        FakeTransport()
      },
    )
    val definition = LspServerDefinition.parse(
      "clangd",
      """{"extensions":["c"],"connection":{"type":"auto","command":["clangd"],"port":59999}}""",
    )
    val transport = factory.connect(definition)
    assertTrue(transport.isOpen)
    assertEquals(1, launcherCalls.get())
    transport.close()
  }

  @Test
  fun autoFallsBackToLoopbackSocketWhenExecutableMissing() {
    val server = ServerSocket(0)
    val accepted = Thread {
      server.accept().use { socket -> socket.getOutputStream().write(byteArrayOf(1)) }
    }.apply { isDaemon = true; start() }

    val factory = LspServerTransportFactory(
      executableLocator = LspExecutableLocator { null },
    )
    val definition = LspServerDefinition.parse(
      "clangd",
      """{"extensions":["c"],"connection":{"type":"auto","command":["clangd"],"port":${server.localPort}}}""",
    )
    val transport = factory.connect(definition)
    assertTrue(transport.isOpen)
    transport.close()
    accepted.join(2_000)
    server.close()
  }

  @Test
  fun socketRejectsNonLoopbackByDefault() {
    val factory = LspServerTransportFactory(executableLocator = LspExecutableLocator { null })
    val definition = LspServerDefinition.parse(
      "remote",
      """{"extensions":["rs"],"connection":{"type":"socket","host":"8.8.8.8","port":6001}}""",
    )
    assertThrows(SecurityException::class.java) {
      factory.connect(definition)
    }
  }

  private class FakeTransport : LspTransport {
    private var open = true
    override val input: InputStream = ByteArrayInputStream(byteArrayOf())
    override val output: OutputStream = ByteArrayOutputStream()
    override val isOpen: Boolean get() = open
    override fun close() { open = false }
  }
}