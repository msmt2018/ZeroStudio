package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.layout.EditorHitTestResult
import com.zerostudio.idea.editor.api.layout.EditorLayoutConstraints
import com.zerostudio.idea.editor.api.layout.EditorLayoutEngine
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewportLayoutCoordinatorTest {
  private val id = DocumentId("doc")
  private val constraints = EditorLayoutConstraints(100f, 100f, 1f, 14f, 18f, 4, false)

  private fun layout(version: Long) = EditorLayoutSnapshot(
    DocumentVersion(version), TextRange(TextOffset(0), TextOffset(100)), emptyList(),
    100f, 100f, false, false)

  private class Snapshot(
    override val documentId: DocumentId,
    override val version: DocumentVersion,
  ) : DocumentSnapshot {
    override val byteLength = 1_000L
    override val lineCount = 1L
    override val metadata = DocumentMetadata()
    override suspend fun readBounded(range: TextRange, maxBytes: Int) = TextChunk(range, "", true)
    override suspend fun offsetAt(coordinate: TextCoordinate) = TextOffset(0)
    override suspend fun coordinateAt(offset: TextOffset, encoding: TextCoordinateEncoding) =
      TextCoordinate(0, 0, encoding)
    override fun close() = Unit
  }

  private class Engine : EditorLayoutEngine {
    var calls = 0
    var range: TextRange? = null
    override suspend fun layout(snapshot: DocumentSnapshot, visibleRange: TextRange,
      constraints: EditorLayoutConstraints): EditorLayoutSnapshot {
      calls++
      range = visibleRange
      return EditorLayoutSnapshot(snapshot.version, visibleRange, emptyList(), 100f, 100f, false, false)
    }
    override fun hitTest(layout: EditorLayoutSnapshot, xPx: Float, yPx: Float): EditorHitTestResult? = null
    override fun horizontalPosition(layout: EditorLayoutSnapshot, offset: TextOffset): Float? = null
    override fun verticalPosition(layout: EditorLayoutSnapshot, offset: TextOffset): Float? = null
  }

  @Test fun reusesGeometryOnlyForSameDocumentAndChangesAfterViewport() {
    val engine = Engine()
    val result = kotlinx.coroutines.runBlocking {
      ViewportLayoutCoordinator(engine).layout(
        Snapshot(id, DocumentVersion(2)), TextRange(TextOffset(0), TextOffset(100)), constraints,
        previousDocumentId = id, previousLayout = layout(1),
        changedRanges = listOf(TextRange(TextOffset(200), TextOffset(220))))
    }
    assertTrue(result.reusedGeometry)
    assertEquals(DocumentVersion(2), result.layout.documentVersion)
    assertEquals(0, engine.calls)
  }

  @Test fun foreignDocumentForcesFreshMeasuredLayout() {
    val engine = Engine()
    val result = kotlinx.coroutines.runBlocking {
      ViewportLayoutCoordinator(engine).layout(
        Snapshot(id, DocumentVersion(2)), TextRange(TextOffset(0), TextOffset(100)), constraints,
        previousDocumentId = DocumentId("other"), previousLayout = layout(1))
    }
    assertFalse(result.reusedGeometry)
    assertEquals(1, engine.calls)
    assertEquals(TextRange(TextOffset(0), TextOffset(100)), engine.range)
  }

  @Test fun movedViewportDoesNotReusePreviousWindowEvenWhenEditsAreAfterIt() {
    val engine = Engine()
    val requested = TextRange(TextOffset(400), TextOffset(500))
    val result = kotlinx.coroutines.runBlocking {
      ViewportLayoutCoordinator(engine).layout(
        Snapshot(id, DocumentVersion(2)), requested, constraints,
        previousDocumentId = id, previousLayout = layout(1),
        changedRanges = listOf(TextRange(TextOffset(200), TextOffset(220))))
    }
    assertFalse(result.reusedGeometry)
    assertEquals(requested, engine.range)
  }

  @Test fun visibleChangeUsesPostCommitInvalidationRange() {
    val engine = Engine()
    kotlinx.coroutines.runBlocking {
      ViewportLayoutCoordinator(engine).layout(
        Snapshot(id, DocumentVersion(2)), TextRange(TextOffset(0), TextOffset(100)), constraints,
        previousDocumentId = id, previousLayout = layout(1),
        changedRanges = listOf(TextRange(TextOffset(20), TextOffset(22))))
    }
    assertEquals(TextRange(TextOffset(0), TextOffset(100)), engine.range)
  }
}
