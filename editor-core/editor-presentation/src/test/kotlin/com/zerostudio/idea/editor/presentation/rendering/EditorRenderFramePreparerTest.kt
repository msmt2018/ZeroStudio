package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.features.DecorationKind
import com.zerostudio.idea.editor.api.features.EditorDecoration
import com.zerostudio.idea.editor.api.layout.EditorLayoutConstraints
import com.zerostudio.idea.editor.api.layout.EditorLayoutEngine
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import com.zerostudio.idea.editor.api.layout.TextCaretStopLayout
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.presentation.layout.EditorViewportLayoutCoordinator
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorRenderFramePreparerTest {
  @Test
  fun preparesFromOneSnapshotAndAlwaysClosesItsLease() = runBlocking {
    val documentId = DocumentId("frame-preparer-document")
    var liveVersion = DocumentVersion(1L)
    val snapshotState = FakeSnapshot(documentId, DocumentVersion(1L))
    val document = fakeDocument(documentId, { liveVersion }, snapshotState.snapshot)
    val layout = emptyLayout(DocumentVersion(1L))
    val layoutEngine = fakeLayoutEngine(layout)
    val pipeline = EditorRenderFramePipeline(requestFrame = {})
    val session = pipeline.attach(documentId)
    val preparer = EditorRenderFramePreparer(
      document = document,
      layoutEngine = layoutEngine,
      frameAssembler = assembler(),
      pipeline = pipeline,
    )

    var installedLayout: EditorLayoutSnapshot? = null
    val outcome = preparer.prepare(
      session = session,
      visibleRange = emptyRange(),
      constraints = constraints(),
      viewport = viewport(),
      onLayoutPrepared = { installedLayout = it },
    )

    assertNotNull(outcome)
    assertTrue(outcome!!.published)
    assertEquals(DocumentVersion(1L), pipeline.snapshot(session)!!.documentVersion)
    assertEquals(layout, installedLayout)
    assertTrue("Snapshot lease must be closed after assembly", snapshotState.closed)
  }

  @Test
  fun discardsFrameWhenDocumentCommitsDuringLayoutAndQueuesAnotherFrame() = runBlocking {
    val documentId = DocumentId("frame-preparer-race")
    var liveVersion = DocumentVersion(1L)
    val snapshotState = FakeSnapshot(documentId, DocumentVersion(1L))
    val document = fakeDocument(documentId, { liveVersion }, snapshotState.snapshot)
    val layoutEngine = fakeLayoutEngine(emptyLayout(DocumentVersion(1L))) {
      liveVersion = DocumentVersion(2L)
    }
    val requested = mutableListOf<Long>()
    val pipeline = EditorRenderFramePipeline(requestFrame = { generation -> requested.add(generation) })
    val session = pipeline.attach(documentId)
    val preparer = EditorRenderFramePreparer(
      document = document,
      layoutEngine = layoutEngine,
      frameAssembler = assembler(),
      pipeline = pipeline,
    )

    val outcome = preparer.prepare(
      session = session,
      visibleRange = emptyRange(),
      constraints = constraints(),
      viewport = viewport(),
    )

    assertNotNull(outcome)
    assertFalse(outcome!!.published)
    assertTrue(outcome.anotherFrameRequested)
    assertEquals(2, requested.size)
    assertTrue(snapshotState.closed)
    assertEquals(null, pipeline.snapshot(session))
  }

  @Test
  fun obtainsVersionMatchedDecorationSnapshotAndPublishesDecoratedFrame() = runBlocking {
    val documentId = DocumentId("frame-preparer-decoration")
    val version = DocumentVersion(1L)
    val snapshotState = FakeSnapshot(documentId, version, byteLength = 3L)
    val document = fakeDocument(documentId, { version }, snapshotState.snapshot)
    val layout = EditorLayoutSnapshot(
      documentVersion = version,
      visibleRange = TextRange(TextOffset(0L), TextOffset(3L)),
      visualLines = listOf(
        VisualLineLayout(
          logicalLine = 0L,
          fragmentIndex = 0,
          documentRange = TextRange(TextOffset(0L), TextOffset(3L)),
          topPx = 0f,
          bottomPx = 24f,
          baselinePx = 18f,
          caretStops = listOf(
            TextCaretStopLayout(TextOffset(0L), 48f, HitTestAffinity.AFTER),
            TextCaretStopLayout(TextOffset(3L), 72f, HitTestAffinity.BEFORE),
          ),
        ),
      ),
      contentWidthPx = 72f,
      contentHeightPx = 24f,
      hasMoreAbove = false,
      hasMoreBelow = false,
    )
    val store = DecorationStore(documentId, version).apply {
      replace(
        DecorationSourceSnapshot(
          sourceId = "diagnostics",
          documentId = documentId,
          documentVersion = version,
          generation = 1L,
          decorations = listOf(
            EditorDecoration(
              id = "diagnostic",
              kind = DecorationKind.DIAGNOSTIC,
              range = TextRange(TextOffset(0L), TextOffset(3L)),
              documentVersion = version,
              priority = 50,
            ),
          ),
        ),
      )
    }
    val pipeline = EditorRenderFramePipeline(requestFrame = {})
    val session = pipeline.attach(documentId)
    val preparer = EditorRenderFramePreparer(
      document = document,
      layoutEngine = fakeLayoutEngine(layout),
      frameAssembler = EditorDrawFrameAssembler(
        textStyleResolver = { EditorDrawTextStyle(0xffeeeeee.toInt(), 14f) },
        decorationFrameAssembler = EditorDecorationFrameAssembler(
          styleResolver = {
            EditorDecorationPaintStyle(
              style = EditorDecorationStyle.WAVY_UNDERLINE,
              colorArgb = 0xffff5555.toInt(),
            )
          },
        ),
      ),
      pipeline = pipeline,
      decorationSnapshotProvider = { requestedDocumentId, requestedVersion ->
        assertEquals(documentId, requestedDocumentId)
        assertEquals(version, requestedVersion)
        store.snapshot()
      },
    )

    val outcome = preparer.prepare(
      session = session,
      visibleRange = TextRange(TextOffset(0L), TextOffset(3L)),
      constraints = constraints(),
      viewport = viewport(),
    )

    assertNotNull(outcome)
    assertTrue(outcome!!.published)
    assertEquals(1, pipeline.snapshot(session)!!.decorations.size)
    assertEquals("diagnostic", pipeline.snapshot(session)!!.decorations.single().decoration.id)
    assertTrue(snapshotState.closed)
  }

  @Test
  fun reusesVersionReboundLayoutWithoutRunningLayoutEngineAgain() = runBlocking {
    val documentId = DocumentId("frame-preparer-reuse")
    var liveVersion = DocumentVersion(2L)
    val snapshotState = FakeSnapshot(documentId, DocumentVersion(2L))
    val document = fakeDocument(documentId, { liveVersion }, snapshotState.snapshot)
    var layoutCalls = 0
    val cachedLayout = emptyLayout(DocumentVersion(1L))
    val layoutEngine = fakeLayoutEngine(cachedLayout) { layoutCalls++ }
    val pipeline = EditorRenderFramePipeline(requestFrame = {})
    val session = pipeline.attach(documentId)
    val viewportCoordinator = EditorViewportLayoutCoordinator(
      documentId = documentId,
      initialDocumentVersion = DocumentVersion(1L),
    )
    assertTrue(viewportCoordinator.installLayout(cachedLayout))
    val decision = requireNotNull(
      viewportCoordinator.onDocumentChanged(
        com.zerostudio.idea.editor.api.document.EditResult(
          documentId = documentId,
          previousVersion = DocumentVersion(1L),
          newVersion = DocumentVersion(2L),
          changedRanges = listOf(
            TextRange(TextOffset(20L), TextOffset(24L)),
          ),
        ),
      ),
    )
    val reusableLayout = requireNotNull(decision.reusableLayout)
    val preparer = EditorRenderFramePreparer(
      document = document,
      layoutEngine = layoutEngine,
      frameAssembler = assembler(),
      pipeline = pipeline,
    )

    val outcome = preparer.prepare(
      session = session,
      visibleRange = emptyRange(),
      constraints = constraints(),
      viewport = viewport(),
      reusableLayout = reusableLayout,
    )

    assertNotNull(outcome)
    assertTrue(outcome!!.published)
    assertEquals(0, layoutCalls)
    assertEquals(DocumentVersion(2L), pipeline.snapshot(session)!!.documentVersion)
    assertTrue(snapshotState.closed)
  }

  private fun assembler() = EditorDrawFrameAssembler(
    textStyleResolver = {
      EditorDrawTextStyle(colorArgb = 0xffeeeeee.toInt(), fontSizePx = 14f)
    },
  )

  private fun fakeDocument(
    id: DocumentId,
    version: () -> DocumentVersion,
    snapshot: DocumentSnapshot,
  ): EditorDocument = Proxy.newProxyInstance(
    EditorDocument::class.java.classLoader,
    arrayOf(EditorDocument::class.java),
  ) { proxy, method, arguments ->
    when (method.name) {
      "getId" -> id
      "getVersion" -> version()
      "snapshot" -> snapshot
      "toString" -> "FakeEditorDocument($id)"
      "hashCode" -> System.identityHashCode(proxy)
      "equals" -> proxy === arguments?.get(0)
      else -> throw UnsupportedOperationException("Unexpected EditorDocument call: ${method.name}")
    }
  } as EditorDocument

  private fun fakeLayoutEngine(
    layout: EditorLayoutSnapshot,
    afterLayout: () -> Unit = {},
  ): EditorLayoutEngine = Proxy.newProxyInstance(
    EditorLayoutEngine::class.java.classLoader,
    arrayOf(EditorLayoutEngine::class.java),
  ) { proxy, method, arguments ->
    when (method.name) {
      "layout" -> layout.also { afterLayout() }
      "toString" -> "FakeEditorLayoutEngine"
      "hashCode" -> System.identityHashCode(proxy)
      "equals" -> proxy === arguments?.get(0)
      else -> throw UnsupportedOperationException("Unexpected EditorLayoutEngine call: ${method.name}")
    }
  } as EditorLayoutEngine

  private class FakeSnapshot(
    documentId: DocumentId,
    version: DocumentVersion,
    byteLength: Long = 0L,
  ) {
    var closed = false
      private set

    val snapshot: DocumentSnapshot = Proxy.newProxyInstance(
      DocumentSnapshot::class.java.classLoader,
      arrayOf(DocumentSnapshot::class.java),
    ) { proxy, method, arguments ->
      when (method.name) {
        "getDocumentId" -> documentId
        "getVersion" -> version
        "getByteLength" -> byteLength
        "getLineCount" -> 1L
        "close" -> {
          closed = true
          null
        }
        "toString" -> "FakeDocumentSnapshot($documentId@$version)"
        "hashCode" -> System.identityHashCode(proxy)
        "equals" -> proxy === arguments?.get(0)
        else -> throw UnsupportedOperationException("Unexpected DocumentSnapshot call: ${method.name}")
      }
    } as DocumentSnapshot
  }

  private fun emptyLayout(version: DocumentVersion) = EditorLayoutSnapshot(
    documentVersion = version,
    visibleRange = emptyRange(),
    visualLines = emptyList(),
    contentWidthPx = 272f,
    contentHeightPx = 640f,
    hasMoreAbove = false,
    hasMoreBelow = false,
  )

  private fun emptyRange() = TextRange(TextOffset(0L), TextOffset(0L))

  private fun constraints() = EditorLayoutConstraints(
    widthPx = 272f,
    heightPx = 640f,
    density = 1f,
    fontSizePx = 14f,
    lineHeightPx = 18f,
    tabWidth = 4,
    wordWrap = true,
  )

  private fun viewport() = EditorRenderViewport(
    widthPx = 320f,
    heightPx = 640f,
    gutterWidthPx = 48f,
    backgroundArgb = 0xff101010.toInt(),
    gutterBackgroundArgb = 0xff181818.toInt(),
    lineNumberArgb = 0xffaaaaaa.toInt(),
    gutterFontSizePx = 12f,
    gutterHorizontalPaddingPx = 4f,
    gutterMarkerRadiusPx = 3f,
    gutterMarkerGapPx = 2f,
  )
}
