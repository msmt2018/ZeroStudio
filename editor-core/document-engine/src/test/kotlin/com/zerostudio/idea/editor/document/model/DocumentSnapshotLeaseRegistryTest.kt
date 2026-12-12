package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentSnapshotLeaseRegistryTest {

  @Test
  fun existingLeaseRemainsReadableAfterOwnerAndStorageClose() = runBlocking {
    val documentId = DocumentId("lease:owner-close")
    val storage = PieceTreeDocumentBuffer.fromText("snapshot remains stable")
    val registry = DocumentSnapshotLeaseRegistry(documentId)
    val lease = registry.acquire { storage.createEditorSnapshot(documentId) }

    registry.closeOwner()
    storage.close()

    assertTrue(registry.isOwnerClosed)
    assertEquals(1, registry.activeLeaseCount)
    assertEquals(
      "snapshot remains stable",
      lease.read(TextRange(TextOffset(0L), TextOffset(23L))).text,
    )

    lease.close()
    lease.close()
    assertEquals(0, registry.activeLeaseCount)
  }

  @Test
  fun ownerCloseRejectsNewLeasesWithoutClosingExistingOnes() {
    val documentId = DocumentId("lease:admission")
    val storage = PieceTreeDocumentBuffer.fromText("abc")
    val registry = DocumentSnapshotLeaseRegistry(documentId)
    val lease = registry.acquire { storage.createEditorSnapshot(documentId) }

    registry.close()
    try {
      registry.acquire { storage.createEditorSnapshot(documentId) }
      throw AssertionError("Expected closed owner to reject snapshot acquisition")
    } catch (_: IllegalStateException) {
      // Expected.
    }

    assertEquals(1, registry.activeLeaseCount)
    assertFalse(lease.byteLength == 0L)
    lease.close()
    storage.close()
  }

  @Test
  fun closingLeaseDefersDelegateCloseUntilSuspendingReadCompletes() = runBlocking {
    val documentId = DocumentId("lease:read-race")
    val enteredRead = CompletableDeferred<Unit>()
    val finishRead = CompletableDeferred<Unit>()
    val delegate = BlockingSnapshot(documentId, enteredRead, finishRead)
    val registry = DocumentSnapshotLeaseRegistry(documentId)
    val lease = registry.acquire { delegate }

    val read = async { lease.readBounded(TextRange(TextOffset(0L), TextOffset(1L)), 1) }
    enteredRead.await()
    lease.close()

    assertEquals(0, registry.activeLeaseCount)
    assertFalse(delegate.isClosed)

    finishRead.complete(Unit)
    assertEquals("x", read.await().text)
    assertTrue(delegate.isClosed)
  }

  private class BlockingSnapshot(
    override val documentId: DocumentId,
    private val enteredRead: CompletableDeferred<Unit>,
    private val finishRead: CompletableDeferred<Unit>,
  ) : DocumentSnapshot {
    private var closed = false
    override val version = DocumentVersion(0L)
    override val byteLength = 1L
    override val lineCount = 1L
    override val metadata = DocumentMetadata()
    val isClosed: Boolean get() = closed

    override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk {
      enteredRead.complete(Unit)
      finishRead.await()
      check(!closed) { "Delegate was closed during an active read" }
      return TextChunk(TextRange(TextOffset(0L), TextOffset(1L)), "x", true)
    }

    override suspend fun offsetAt(coordinate: TextCoordinate): TextOffset =
      TextOffset(0L)

    override suspend fun coordinateAt(
      offset: TextOffset,
      encoding: TextCoordinateEncoding,
    ): TextCoordinate = TextCoordinate(0L, 0L, encoding)

    override fun close() {
      closed = true
    }
  }
}
