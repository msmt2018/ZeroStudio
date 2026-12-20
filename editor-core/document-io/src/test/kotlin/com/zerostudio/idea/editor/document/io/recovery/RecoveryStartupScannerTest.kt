package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata
import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

class RecoveryStartupScannerTest {
  @Test
  fun discoversAndQuarantinesJournalWithNoValidIdentityRecord() = runBlocking {
    val directory = Files.createTempDirectory("recovery-startup-corrupt")
    val journal = directory.resolve("unreadable.journal")
    val corruptBytes = byteArrayOf(0x5A, 0x52, 0x01, 0x02, 0x03)
    Files.write(journal, corruptBytes)
    val quarantineDirectory = directory.resolve("quarantine")
    val catalog = object : RecoverySessionCatalog {
      override suspend fun listSessions(): List<RecoverySessionDescriptor> = emptyList()
      override suspend fun find(sessionId: String): RecoverySessionDescriptor? = null
    }
    val checkpointStore = object : RecoveryCheckpointStore {
      override suspend fun write(
        snapshot: DocumentSnapshot,
        metadata: DocumentInitialMetadata,
        journalSequence: Long,
      ): RecoveryCheckpoint = error("Not used by startup scanner")
      override suspend fun openContent(checkpoint: RecoveryCheckpoint): java.io.InputStream =
        error("Not used by startup scanner")
      override suspend fun verify(checkpoint: RecoveryCheckpoint): Boolean = false
      override suspend fun delete(checkpoint: RecoveryCheckpoint) = Unit
      override suspend fun readMetadata(contentPath: String): RecoveryCheckpoint? = null
    }

    val scanner = RecoveryStartupScanner(
      directory = directory,
      storeFactory = { FileRecoveryJournalStore(it) },
      catalog = catalog,
      checkpointStore = checkpointStore,
      quarantineStore = FileRecoveryQuarantineStore(quarantineDirectory),
    )
    val entries = scanner.scan()

    assertEquals(1, entries.size)
    val entry = entries.single()
    assertNull(entry.session)
    assertEquals(journal, entry.journalPath)
    assertFalse(entry.recoverable)
    assertNotNull(entry.reason)
    assertNotNull(entry.quarantinedTail)
    assertEquals(corruptBytes.size.toLong(), entry.quarantinedTail!!.bytesPreserved)
    assertEquals(0L, Files.size(journal))
    assertEquals(corruptBytes.size.toLong(), Files.size(entry.quarantinedTail!!.quarantinePath))
  }
}
