package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorRenderFrameStoreTest {
  @Test
  fun publishesAndReadsFrameForCurrentSession() {
    val store = EditorRenderFrameStore()
    val session = store.attach(DocumentId("document-A"))
    val frame = frame(version = 1L, generation = 1L)

    assertTrue(store.publish(session, frame))
    assertSame(frame, store.snapshot(session))
    assertEquals(1L, store.statistics().documentVersion?.value)
    assertTrue(store.statistics().hasFrame)
  }

  @Test
  fun replacingDocumentFencesOldProducerAndReleasesOldFrame() {
    val store = EditorRenderFrameStore()
    val first = store.attach(DocumentId("document-A"))
    assertTrue(store.publish(first, frame(version = 1L, generation = 1L)))

    val second = store.attach(DocumentId("document-B"))
    assertNull(store.snapshot(first))
    assertNull(store.snapshot(second))
    assertFalse(store.publish(first, frame(version = 2L, generation = 2L)))
    assertFalse(store.detach(first))
    assertTrue(store.publish(second, frame(documentId = second.documentId, version = 1L, generation = 1L)))
    assertEquals(DocumentId("document-B"), store.statistics().documentId)
  }

  @Test
  fun rejectsFrameFromAnotherDocumentEvenWhenTheSessionIsCurrent() {
    val store = EditorRenderFrameStore()
    val session = store.attach(DocumentId("document-A"))

    assertFalse(
      store.publish(
        session,
        frame(documentId = DocumentId("document-B"), version = 1L, generation = 1L),
      ),
    )
    assertNull(store.snapshot(session))
    assertTrue(store.publish(session, frame(documentId = session.documentId, version = 1L, generation = 1L)))
  }

  @Test
  fun rejectsVersionRegressionAndNonIncreasingFrameGeneration() {
    val store = EditorRenderFrameStore()
    val session = store.attach(DocumentId("document-A"))

    assertTrue(store.publish(session, frame(version = 3L, generation = 7L)))
    assertFalse(store.publish(session, frame(version = 2L, generation = 8L)))
    assertFalse(store.publish(session, frame(version = 3L, generation = 7L)))
    assertFalse(store.publish(session, frame(version = 3L, generation = 6L)))
    assertTrue(store.publish(session, frame(version = 3L, generation = 8L)))
    assertTrue(store.publish(session, frame(version = 4L, generation = 1L)))
    assertEquals(4L, store.snapshot(session)?.documentVersion?.value)
  }

  @Test
  fun detachClearsRetainedFrameAndCannotBeRepeatedAsAnotherSession() {
    val store = EditorRenderFrameStore()
    val session = store.attach(DocumentId("document-A"))
    store.publish(session, frame(version = 1L, generation = 1L))

    assertTrue(store.detach(session))
    assertFalse(store.detach(session))
    assertNull(store.snapshot(session))
    assertFalse(store.statistics().isAttached)
    assertFalse(store.statistics().hasFrame)
  }

  private fun frame(
    version: Long,
    generation: Long,
    documentId: DocumentId = DocumentId("document-A"),
  ) = EditorDrawFrame(
    documentId = documentId,
    documentVersion = DocumentVersion(version),
    visibleRange = TextRange(TextOffset(0L), TextOffset(0L)),
    viewportWidthPx = 320f,
    viewportHeightPx = 640f,
    gutterWidthPx = 48f,
    backgroundArgb = 0xff101010.toInt(),
    gutterBackgroundArgb = 0xff181818.toInt(),
    lineNumberArgb = 0xffaaaaaa.toInt(),
    gutterFontSizePx = 12f,
    gutterHorizontalPaddingPx = 4f,
    gutterMarkerRadiusPx = 3f,
    gutterMarkerGapPx = 2f,
    lines = emptyList(),
    generation = generation,
  )
}
