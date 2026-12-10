package com.zerostudio.idea.editor.lsp.model

import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.TextDocumentSyncKind
import org.eclipse.lsp4j.TextDocumentSyncOptions
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LspDocumentSyncSettingsResolverTest {
  @Test
  fun resolvesLegacyIncrementalSync() {
    val capabilities = ServerCapabilities().apply {
      textDocumentSync = Either.forLeft(TextDocumentSyncKind.Incremental)
    }

    val settings = LspDocumentSyncSettingsResolver.resolve(capabilities)

    assertEquals(LspDocumentSyncMode.INCREMENTAL, settings.mode)
    assertTrue(settings.openClose)
    assertFalse(settings.supportsSaveNotification)
  }

  @Test
  fun resolvesFullSyncAndOptionalNotifications() {
    val options = TextDocumentSyncOptions().apply {
      openClose = true
      change = TextDocumentSyncKind.Full
      save = Either.forLeft(true)
    }
    val capabilities = ServerCapabilities().apply {
      textDocumentSync = Either.forRight(options)
    }

    val settings = LspDocumentSyncSettingsResolver.resolve(capabilities)

    assertEquals(LspDocumentSyncMode.FULL, settings.mode)
    assertTrue(settings.openClose)
    assertTrue(settings.supportsSaveNotification)
  }

  @Test
  fun absentCapabilitiesDisableSync() {
    val settings = LspDocumentSyncSettingsResolver.resolve(ServerCapabilities())

    assertEquals(LspDocumentSyncMode.NONE, settings.mode)
    assertFalse(settings.openClose)
    assertFalse(settings.supportsSaveNotification)
  }
}
