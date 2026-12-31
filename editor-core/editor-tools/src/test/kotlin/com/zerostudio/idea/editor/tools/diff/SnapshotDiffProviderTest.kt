package com.zerostudio.idea.editor.tools.diff

import com.zerostudio.idea.editor.api.document.DocumentSaveHandler
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.features.DiffKind
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer
import com.zerostudio.idea.editor.document.storage.PieceTreeEditorDocument
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotDiffProviderTest {
  @Test
  fun identicalDocumentsProduceNoHunks() = runBlocking {
    val a = newDocument("a", "line1\nline2\nline3")
    val b = newDocument("b", "line1\nline2\nline3")
    try {
      val diff = SnapshotDiffProvider { id ->
        when (id) {
          a.id -> a.snapshot()
          b.id -> b.snapshot()
          else -> null
        }
      }.compare(a.id, b.id)
      assertTrue(diff.hunks.isEmpty())
    } finally {
      a.close()
      b.close()
    }
  }

  @Test
  fun detectsInsertDeleteAndMultipleModifyHunksWithByteRanges() = runBlocking {
    val original = newDocument("orig", "a\nb\nc\nd\ne")
    val modified = newDocument("mod", "a\nB\nc\nd\nE")
    try {
      val diff = SnapshotDiffProvider { id ->
        if (id == original.id) original.snapshot() else modified.snapshot()
      }.compare(original.id, modified.id)

      assertEquals(2, diff.hunks.size)
      assertEquals(DiffKind.MODIFY, diff.hunks[0].kind)
      assertEquals(2L, diff.hunks[0].originalRange.start.byteOffset)
      assertEquals(4L, diff.hunks[0].originalRange.end.byteOffset)
      assertEquals(DiffKind.MODIFY, diff.hunks[1].kind)
    } finally {
      original.close()
      modified.close()
    }
  }

  @Test
  fun detectsPureInsertionHunk() = runBlocking {
    val original = newDocument("o2", "a\nb")
    val modified = newDocument("m2", "a\nx\nb")
    try {
      val diff = SnapshotDiffProvider { id ->
        if (id == original.id) original.snapshot() else modified.snapshot()
      }.compare(original.id, modified.id)
      assertEquals(1, diff.hunks.size)
      assertEquals(DiffKind.INSERT, diff.hunks.single().kind)
      assertTrue(diff.hunks.single().originalRange.isEmpty)
      assertEquals(2L, diff.hunks.single().modifiedRange.length)
    } finally {
      original.close()
      modified.close()
    }
  }

  private fun newDocument(id: String, text: String) = PieceTreeEditorDocument(
    id = DocumentId(id),
    storage = PieceTreeDocumentBuffer.fromText(text),
    saveHandler = DocumentSaveHandler { SaveResult.Saved(it.version) },
  )
}