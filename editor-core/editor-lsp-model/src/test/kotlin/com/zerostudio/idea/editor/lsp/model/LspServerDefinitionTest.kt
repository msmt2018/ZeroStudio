package com.zerostudio.idea.editor.lsp.model

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LspServerDefinitionTest {
  @get:Rule
  val temporaryFolder = TemporaryFolder()

  @Test
  fun parsesJsoncAutoDefinitionAndKeepsItDisabledByDefault() {
    val definition = LspServerDefinition.parse(
      "clangd",
      """
        {
          // clangd runs locally when installed, otherwise via Termux socat.
          "extensions": ["c", "h", ".cpp"],
          "connection": {
            "type": "auto",
            "command": ["clangd", "--background-index"],
            "port": 5001,
          },
        }
      """.trimIndent(),
    )

    assertFalse(definition.enabled)
    assertEquals(setOf("c", "h", "cpp"), definition.extensions)
    assertEquals("cpp", definition.languageIdForExtension("cpp"))
    val connection = definition.connection as LspServerConnectionConfig.Auto
    assertEquals(5001, connection.port)
    assertEquals("socat", connection.termuxBridge().command)
    assertTrue(connection.termuxBridge().arguments[1].contains("clangd"))
  }

  @Test
  fun parsesProcessAndSocketConnections() {
    val process = LspServerDefinition.parse(
      "pyright",
      """{"enabled":true,"extensions":["py"],"connection":{"type":"process","command":["pyright-langserver","--stdio"],"env":{"PYTHONPATH":"lib"}}}""",
    )
    assertTrue(process.enabled)
    assertEquals("python", process.languageIdForExtension("py"))
    assertEquals(
      mapOf("PYTHONPATH" to "lib"),
      (process.connection as LspServerConnectionConfig.Process).environment,
    )

    val socket = LspServerDefinition.parse(
      "remote",
      """{"extensions":["rs"],"connection":{"type":"socket","host":"127.0.0.1","port":6001,"termux":{"command":"socat","arguments":["TCP-LISTEN:6001","EXEC:rust-analyzer"}}}""",
    )
    val connection = socket.connection as LspServerConnectionConfig.Socket
    assertEquals(6001, connection.port)
    assertEquals("socat", connection.termux?.command)
  }

  @Test
  fun rejectsInvalidConnectionAndUnsafeIds() {
    val invalidPort = runCatching {
      LspServerDefinition.parse(
        "bad",
        """{"extensions":["kt"],"connection":{"type":"socket","port":70000}}""",
      )
    }
    assertTrue(invalidPort.isFailure)
    assertFalse(LspServerDefinition.isValidServerId("../escape"))
  }

  @Test
  fun storeUsesPresetOrReturnsUnsavedTemplateDraftThenPersistsOnlyOnSave() = runBlocking {
    val directory = temporaryFolder.newFolder("servers")
    val store = LspServerDefinitionStore(
      directory = directory,
      presetProvider = LspServerPresetProvider { id ->
        if (id == "clangd") {
          """{"extensions":["c"],"connection":{"type":"auto","command":["clangd"]}}"""
        } else null
      },
    )

    val presetDraft = store.createDraft("clangd", "c", "{}")
    assertTrue(presetDraft.contains("\"extensions\""))
    assertEquals(0, directory.listFiles()?.size ?: 0)

    val template = """
      {
        "enabled": false,
        "extensions": ["{{extension}}"],
        "connection": { "type": "process", "command": ["{{name}}"] }
      }
    """.trimIndent()
    val genericDraft = store.createDraft("custom-lsp", "kt", template)
    assertTrue(genericDraft.contains("\"kt\""))
    assertTrue(genericDraft.contains("\"custom-lsp\""))
    assertEquals(0, directory.listFiles()?.size ?: 0)

    val saved = store.save("clangd", presetDraft)
    assertEquals("clangd", saved.id)
    assertNotNull(directory.resolve("clangd.json").takeIf { it.isFile })
    assertEquals(LspServerDefinitionStatus.DISABLED, store.get("clangd")?.status)
    assertEquals(1, store.list().size)
    assertTrue(store.delete("clangd"))
    assertNull(store.get("clangd"))
  }
}
