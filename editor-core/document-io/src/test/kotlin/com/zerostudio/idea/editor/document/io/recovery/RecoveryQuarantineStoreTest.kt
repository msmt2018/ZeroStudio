package com.zerostudio.idea.editor.document.io.recovery

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

class RecoveryQuarantineStoreTest {
  @Test fun preservesOnlyCorruptTailWithoutChangingSource() = runBlocking {
    val directory = Files.createTempDirectory("recovery-quarantine-test")
    val source = directory.resolve("session.journal")
    val original = byteArrayOf(1, 2, 3, 4, 5, 6)
    Files.write(source, original)
    val quarantine = FileRecoveryQuarantineStore(directory.resolve("quarantine"))
    val result = quarantine.preserveTail(source, 3L)
    assertEquals(3L, result.bytesPreserved)
    assertArrayEquals(original, Files.readAllBytes(source))
    assertArrayEquals(byteArrayOf(4, 5, 6), Files.readAllBytes(result.quarantinePath))
  }
}