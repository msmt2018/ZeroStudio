package com.zerostudio.idea.flow.event.contracts

import com.zerostudio.idea.flow.event.contracts.common.ByteQuantity
import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.ProgressSnapshot
import com.zerostudio.idea.flow.event.contracts.common.SequenceRange
import com.zerostudio.idea.flow.event.contracts.common.WorkspacePath
import com.zerostudio.idea.flow.event.contracts.common.immutableSetCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommonTypesTest {
  @Test
  fun stableIdentifiersRejectBlankOversizedAndControlValues() {
    assertRejected { DocumentId("  ") }
    assertRejected { DocumentId("x".repeat(257)) }
    assertRejected { DocumentId("valid\u0000invalid") }
    assertEquals("doc:1", DocumentId("doc:1").value)
  }

  @Test
  fun workspacePathRejectsAbsoluteDriveAndParentTraversal() {
    assertRejected { WorkspacePath("/etc/passwd") }
    assertRejected { WorkspacePath("C:/private/file") }
    assertRejected { WorkspacePath("src/../secret") }
    assertRejected { WorkspacePath("a".repeat(4_097)) }
    assertEquals("src/main.kt", WorkspacePath.of("src/main.kt").value)
  }

  @Test
  fun numericSnapshotsValidateBoundariesAndOverflow() {
    assertEquals(ProgressSnapshot(2, 4), ProgressSnapshot(2, 4))
    assertRejected { ProgressSnapshot(-1) }
    assertRejected { ProgressSnapshot(5, 4) }
    assertEquals(SequenceRange(4, 3).lastSequence, 6L)
    assertRejected { SequenceRange(Long.MAX_VALUE, 2) }
    assertRejected { SequenceRange(0, 0) }
    assertEquals(12L, ByteQuantity(12).bytes)
    assertRejected { ByteQuantity(-1) }
  }

  @Test
  fun immutableSetSnapshotDoesNotLeakSourceOrMutableView() {
    val source = linkedSetOf("one", "two")
    val snapshot = immutableSetCopy(source)
    source.add("three")
    assertFalse("three" in snapshot)
    assertTrue("one" in snapshot)
    try {
      @Suppress("UNCHECKED_CAST")
      (snapshot as MutableSet<String>).add("four")
      throw AssertionError("snapshot must be immutable")
    } catch (_: UnsupportedOperationException) {
      // Expected.
    }
  }

  private inline fun assertRejected(block: () -> Unit) {
    try {
      block()
      throw AssertionError("Expected IllegalArgumentException")
    } catch (_: IllegalArgumentException) {
      // Expected.
    }
  }
}
