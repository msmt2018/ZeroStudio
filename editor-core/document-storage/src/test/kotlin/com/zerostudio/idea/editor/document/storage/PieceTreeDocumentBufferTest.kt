package com.zerostudio.idea.editor.document.storage

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import x.github.module.piecetable.common.Range
import x.github.module.piecetable.common.SingleEditOperation
import java.io.ByteArrayOutputStream

class PieceTreeDocumentBufferTest {
  @Test
  fun readsBoundedWindowsAndTracksPieceTreeVersion() {
    val document = PieceTreeDocumentBuffer.fromText("alpha\nbeta\ngamma")
    val first = document.readWindow(0, 5)
    assertEquals("alpha", first.text)
    assertEquals(document.version, first.documentVersion)
    assertEquals(3, document.lineCount)
    document.close()
  }

  @Test
  fun appliesEditsAndUsesSliceBackedUndoRedo() {
    val document = PieceTreeDocumentBuffer.fromText("abcdef")

    val edit = document.applyEdits(
      listOf(SingleEditOperation(Range(1, 2, 1, 5), "X")),
    )
    assertTrue(edit.version > 0)
    assertEquals("aXef", document.readWindow(0, 16).text)
    assertTrue(document.undo())
    assertEquals("abcdef", document.readWindow(0, 16).text)
    assertTrue(document.redo())
    assertEquals("aXef", document.readWindow(0, 16).text)
    document.close()
  }

  @Test
  fun streamsStableSnapshotWithoutFullDocumentMaterialization() = runBlocking {
    val document = PieceTreeDocumentBuffer.fromText("one\ntwo\nthree")
    val output = ByteArrayOutputStream()

    document.writeTo(output, Charsets.UTF_8, includeBom = false)

    assertEquals("one\ntwo\nthree", output.toString(Charsets.UTF_8.name()))
    document.close()
  }

  @Test
  fun compactsDeletedPieceTreeStorageOnlyWhenThresholdIsReached() {
    val document = PieceTreeDocumentBuffer.fromText("abcdef")
    assertTrue(
      document.applyEdits(listOf(SingleEditOperation(Range(1, 2, 1, 5), ""))).version > 0,
    )
    assertTrue(document.compactIfNeeded(minimumGarbageUtf16Units = 1, maximumPieceCount = Int.MAX_VALUE))
    document.close()
  }
}
