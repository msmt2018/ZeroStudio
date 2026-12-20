package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorDrawFrameGenerationGateTest {
  @Test
  fun acceptsFirstFrameAndStrictlyIncreasingGenerations() {
    val gate = EditorDrawFrameGenerationGate()

    assertTrue(gate.accept(frame(0L)))
    assertTrue(gate.accept(frame(1L)))
    assertTrue(gate.accept(frame(8L)))
    assertEquals(8L, gate.lastAcceptedGeneration())
  }

  @Test
  fun rejectsDuplicateAndOutOfOrderGenerationsWithoutChangingWatermark() {
    val gate = EditorDrawFrameGenerationGate()
    assertTrue(gate.accept(frame(10L)))

    assertFalse(gate.accept(frame(10L)))
    assertFalse(gate.accept(frame(9L)))
    assertEquals(10L, gate.lastAcceptedGeneration())
    assertTrue(gate.accept(frame(11L)))
  }

  @Test
  fun resetAllowsNewSessionGenerationSequence() {
    val gate = EditorDrawFrameGenerationGate()
    assertTrue(gate.accept(frame(100L)))

    gate.reset()

    assertEquals(null, gate.lastAcceptedGeneration())
    assertTrue(gate.accept(frame(0L)))
    assertEquals(0L, gate.lastAcceptedGeneration())
  }

  @Test
  fun concurrentDuplicatePublicationAcceptsExactlyOneGeneration() {
    val gate = EditorDrawFrameGenerationGate()
    val acceptedCount = java.util.concurrent.atomic.AtomicInteger()
    val start = java.util.concurrent.CountDownLatch(1)
    val workers = List(16) {
      Thread {
        start.await()
        if (gate.accept(frame(42L))) acceptedCount.incrementAndGet()
      }.apply { start() }
    }

    start.countDown()
    workers.forEach(Thread::join)

    assertEquals(1, acceptedCount.get())
    assertEquals(42L, gate.lastAcceptedGeneration())
  }

  private fun frame(generation: Long) = EditorDrawFrame(
    documentId = DocumentId("generation-gate-test"),
    documentVersion = DocumentVersion(1L),
    visibleRange = TextRange(TextOffset(0L), TextOffset(0L)),
    viewportWidthPx = 320f,
    viewportHeightPx = 240f,
    gutterWidthPx = 48f,
    backgroundArgb = 0xff101010.toInt(),
    gutterBackgroundArgb = 0xff181818.toInt(),
    lineNumberArgb = 0xff888888.toInt(),
    gutterFontSizePx = 12f,
    gutterHorizontalPaddingPx = 6f,
    gutterMarkerRadiusPx = 4f,
    gutterMarkerGapPx = 3f,
    lines = emptyList(),
    generation = generation,
  )
}
