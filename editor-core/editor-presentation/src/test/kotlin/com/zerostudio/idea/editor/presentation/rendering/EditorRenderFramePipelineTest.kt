package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield

class EditorRenderFramePipelineTest {
  @Test
  fun attachRequestsFrameAndPublishesOnlyMatchingGeneration() {
    val requestedGenerations = mutableListOf<Long>()
    val pipeline = EditorRenderFramePipeline(requestFrame = { generation -> requestedGenerations.add(generation) })
    val session = pipeline.attach(DocumentId("pipeline-document"))

    assertEquals(1, requestedGenerations.size)
    val outcome = pipeline.renderNextFrame(session) { invalidation, _ ->
      frame(version = 1L, generation = invalidation.generation)
    }

    assertNotNull(outcome)
    assertTrue(outcome!!.published)
    assertFalse(outcome.anotherFrameRequested)
    assertEquals(outcome.invalidationGeneration, pipeline.snapshot(session)!!.generation)
    assertNull(pipeline.renderNextFrame(session) { _, _ -> error("No invalidation is pending") })
  }

  @Test
  fun deferredWorkRequestsAnotherFrameAfterPublishingCurrentFrame() {
    var now = 0L
    val requestedGenerations = mutableListOf<Long>()
    val budget = EditorFrameWorkBudget(budgetNanos = 5L, nanoTime = { now })
    val pipeline = EditorRenderFramePipeline(
      requestFrame = { generation -> requestedGenerations.add(generation) },
      frameBudget = budget,
    )
    val session = pipeline.attach(DocumentId("pipeline-document"))

    val outcome = pipeline.renderNextFrame(session) { invalidation, workBudget ->
      workBudget.runRequired { now += 10L }
      assertNull(workBudget.runDeferred { "deferred syntax styling" })
      frame(version = 1L, generation = invalidation.generation)
    }

    assertTrue(outcome!!.published)
    assertTrue(outcome.anotherFrameRequested)
    assertEquals(2, requestedGenerations.size)
    assertNotNull(pipeline.snapshot(session))
  }

  @Test
  fun documentSwitchRejectsOldSessionAndDropsItsFrame() {
    val pipeline = EditorRenderFramePipeline(requestFrame = {})
    val first = pipeline.attach(DocumentId("first"))
    pipeline.renderNextFrame(first) { invalidation, _ ->
      frame(documentId = first.documentId, version = 1L, generation = invalidation.generation)
    }

    val second = pipeline.attach(DocumentId("second"))
    assertNull(pipeline.snapshot(first))
    assertNull(pipeline.renderNextFrame(first) { _, _ -> error("Stale session must not render") })
    assertTrue(
      pipeline.renderNextFrame(second) { invalidation, _ ->
        frame(documentId = second.documentId, version = 1L, generation = invalidation.generation)
      }!!.published,
    )
    assertFalse(pipeline.detach(first))
    assertTrue(pipeline.detach(second))
  }

  @Test
  fun documentSwitchDuringBuildCannotPublishStaleFrameOrConsumeNewInvalidation() {
    val pipeline = EditorRenderFramePipeline(requestFrame = {})
    val first = pipeline.attach(DocumentId("first"))
    var second: EditorRenderSession? = null

    val outcome = pipeline.renderNextFrame(first) { invalidation, _ ->
      val switch = Thread {
        second = pipeline.attach(DocumentId("second"))
      }
      switch.start()
      switch.join()
      frame(documentId = first.documentId, version = 1L, generation = invalidation.generation)
    }

    assertFalse(outcome!!.published)
    val current = requireNotNull(second)
    assertNull(pipeline.snapshot(first))
    assertTrue(
      pipeline.renderNextFrame(current) { invalidation, _ ->
        frame(documentId = current.documentId, version = 1L, generation = invalidation.generation)
      }!!.published,
    )
  }


  @Test
  fun failedFrameBuildRequeuesDirtyWorkForTheCurrentSession() {
    val requestedGenerations = mutableListOf<Long>()
    val pipeline = EditorRenderFramePipeline(
      requestFrame = { generation -> requestedGenerations.add(generation) },
    )
    val session = pipeline.attach(DocumentId("pipeline-document"))

    try {
      pipeline.renderNextFrame(session) { _, _ ->
        throw IllegalStateException("temporary frame assembly failure")
      }
      throw AssertionError("Frame build failure must be propagated")
    } catch (expected: IllegalStateException) {
      assertEquals("temporary frame assembly failure", expected.message)
    }

    assertEquals("A failed frame must schedule one retry", 2, requestedGenerations.size)
    assertTrue(requestedGenerations[1] > requestedGenerations[0])
    assertNull(pipeline.snapshot(session))

    val retry = pipeline.renderNextFrame(session) { invalidation, _ ->
      frame(version = 1L, generation = invalidation.generation)
    }
    assertNotNull(retry)
    assertTrue(retry!!.published)
    assertEquals(requestedGenerations[1], retry.invalidationGeneration)
    assertNull(pipeline.renderNextFrame(session) { _, _ -> error("Retry must consume pending work") })
  }

  @Test
  fun suspendablePreparationPublishesAfterItsAsyncWorkCompletes() = runBlocking {
    val requestedGenerations = mutableListOf<Long>()
    val pipeline = EditorRenderFramePipeline(
      requestFrame = { generation -> requestedGenerations.add(generation) },
    )
    val session = pipeline.attach(DocumentId("pipeline-document"))
    val gate = CompletableDeferred<Unit>()

    val preparation = async {
      pipeline.prepareNextFrame(session) { invalidation ->
        gate.await()
        frame(version = 1L, generation = invalidation.generation)
      }
    }
    yield()
    assertFalse("Preparation must remain suspended until its inputs are ready", preparation.isCompleted)
    assertNull(pipeline.snapshot(session))

    gate.complete(Unit)
    val outcome = preparation.await()
    assertNotNull(outcome)
    assertTrue(outcome!!.published)
    assertEquals(requestedGenerations.single(), outcome.invalidationGeneration)
    assertEquals(outcome.invalidationGeneration, pipeline.snapshot(session)!!.generation)
  }

  @Test
  fun failedSuspendablePreparationRequeuesTheConsumedInvalidation() = runBlocking {
    val requestedGenerations = mutableListOf<Long>()
    val pipeline = EditorRenderFramePipeline(
      requestFrame = { generation -> requestedGenerations.add(generation) },
    )
    val session = pipeline.attach(DocumentId("pipeline-document"))

    try {
      pipeline.prepareNextFrame(session) {
        throw IllegalStateException("suspendable frame preparation failed")
      }
      throw AssertionError("Preparation failure must be propagated")
    } catch (expected: IllegalStateException) {
      assertEquals("suspendable frame preparation failed", expected.message)
    }

    assertEquals(2, requestedGenerations.size)
    assertTrue(requestedGenerations[1] > requestedGenerations[0])
    val retry = pipeline.prepareNextFrame(session) { invalidation ->
      frame(version = 1L, generation = invalidation.generation)
    }
    assertNotNull(retry)
    assertTrue(retry!!.published)
  }

  @Test(expected = IllegalArgumentException::class)
  fun frameMustCarryTheConsumedInvalidationGeneration() {
    val pipeline = EditorRenderFramePipeline(requestFrame = {})
    val session = pipeline.attach(DocumentId("pipeline-document"))

    pipeline.renderNextFrame(session) { _, _ ->
      frame(version = 1L, generation = 99L)
    }
  }

  private fun frame(
    version: Long,
    generation: Long,
    documentId: DocumentId = DocumentId("pipeline-document"),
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
