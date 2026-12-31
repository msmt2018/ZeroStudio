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
  fun parsesDeclarativeJsoncDefinitionWithFileNamesAndLanguages() {
    val definition = LspServerDefinition.parse(
      "clangd",
      """
        {
          // Declarative C/C++ registration
          "extensions": ["c", "h", ".cpp"],
          "fileNames": ["compile_commands.json"],
          "languages": ["c", "cpp"],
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
    assertEquals(setOf("compile_commands.json"), definition.fileNames)
    assertTrue("cpp" in definition.allLanguageIds())
    val connection = definition.connection as LspServerConnectionConfig.Auto
    assertEquals(5001, connection.port)
  }

  @Test
  fun rejectsWrongJsonTypesAndUnsafeIds() {
    assertTrue(
      runCatching {
        LspServerDefinition.parse(
          "bad-port",
          """{"extensions":["kt"],"connection":{"type":"socket","port":"6001"}}""",
        )
      }.isFailure,
    )
    assertTrue(
      runCatching {
        LspServerDefinition.parse(
          "bad-timeout",
          """{"extensions":["kt"],"initializeTimeout":1e999,"connection":{"type":"process","command":["kotlin-ls"]}}""",
        )
      }.isFailure,
    )
    assertFalse(LspServerDefinition.isValidServerId("../escape"))
  }

  @Test
  fun storeUsesPresetOrTemplateDraftThenPersistsAtomically() = runBlocking {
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