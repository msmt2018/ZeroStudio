package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.document.DocumentChangeListener
import com.zerostudio.idea.editor.api.document.DocumentChangeSubscription
import com.zerostudio.idea.editor.api.document.EditResult
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.presentation.layout.EditorViewportLayoutCoordinator
import com.zerostudio.idea.editor.presentation.layout.LayoutInvalidationReason
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorDocumentRenderBindingTest {
  @Test
  fun committedChangesInvalidateOnlyTheMatchingActiveSession() {
    val document = FakeDocument()
    val requests = mutableListOf<Long>()
    val pipeline = EditorRenderFramePipeline(requestFrame = { generation -> requests.add(generation) })
    val session = pipeline.attach(document.id)
    renderInitialFrame(pipeline, session)
    requests.clear()

    val binding = EditorDocumentRenderBinding.bind(document.editorDocument, pipeline, session)
    assertEquals(DocumentVersion(1L), binding.observedVersion)

    document.emit(2L)
    assertEquals(1, requests.size)
    assertEquals(DocumentVersion(2L), binding.observedVersion)

    binding.close()
    document.emit(3L)
    assertEquals("closed bindings must not admit later listener callbacks", 1, requests.size)
    assertEquals(DocumentVersion(2L), binding.observedVersion)
  }

  @Test
  fun duplicateAndRegressingCommitNotificationsAreIgnored() {
    val document = FakeDocument()
    val requests = mutableListOf<Long>()
    val pipeline = EditorRenderFramePipeline(requestFrame = { generation -> requests.add(generation) })
    val session = pipeline.attach(document.id)
    renderInitialFrame(pipeline, session)
    requests.clear()
    val binding = EditorDocumentRenderBinding.bind(document.editorDocument, pipeline, session)

    document.emit(2L)
    document.emit(2L)
    document.emit(1L)

    assertEquals(1, requests.size)
    assertEquals(DocumentVersion(2L), binding.observedVersion)
    binding.close()
  }

  @Test
  fun commitBetweenListenerRegistrationAndBaselineReadIsNotLost() {
    val document = FakeDocument()
    val requests = mutableListOf<Long>()
    val pipeline = EditorRenderFramePipeline(requestFrame = { generation -> requests.add(generation) })
    val session = pipeline.attach(document.id)
    renderInitialFrame(pipeline, session)
    requests.clear()
    document.afterVersionRead = { document.emit(2L) }

    val binding = EditorDocumentRenderBinding.bind(document.editorDocument, pipeline, session)

    assertEquals(1, requests.size)
    assertEquals(DocumentVersion(2L), binding.observedVersion)
    binding.close()
  }

  @Test
  fun bindingAfterAnUnobservedCommitInvalidatesAnOlderRetainedFrame() {
    val document = FakeDocument()
    val requests = mutableListOf<Long>()
    val pipeline = EditorRenderFramePipeline(
      requestFrame = { generation -> requests.add(generation) },
    )
    val session = pipeline.attach(document.id)
    renderInitialFrame(pipeline, session)
    requests.clear()

    // The document listener is not installed yet, so this commit is represented only
    // by the version baseline read when the binding starts.
    document.emit(2L)
    val binding = EditorDocumentRenderBinding.bind(document.editorDocument, pipeline, session)

    assertEquals(DocumentVersion(2L), binding.observedVersion)
    assertEquals("A retained frame behind the captured document version must be invalidated", 1, requests.size)
    binding.close()
  }

  @Test
  fun changesFromAnotherDocumentAreReportedWithoutInvalidating() {
    val document = FakeDocument()
    val requests = mutableListOf<Long>()
    val failures = mutableListOf<Exception>()
    val pipeline = EditorRenderFramePipeline(requestFrame = { generation -> requests.add(generation) })
    val session = pipeline.attach(document.id)
    renderInitialFrame(pipeline, session)
    requests.clear()
    val binding = EditorDocumentRenderBinding.bind(
      document.editorDocument,
      pipeline,
      session,
      onFailure = failures::add,
    )

    val requestsAfterBinding = requests.size
    document.emit(2L, DocumentId("other-document"))

    assertEquals(requestsAfterBinding, requests.size)
    assertEquals(1, failures.size)
    assertTrue(failures.single() is IllegalArgumentException)
    assertNotNull(binding.observedVersion)
    binding.close()
  }

  @Test
  fun committedChangesFeedViewportCoordinatorAndExposeReusableGeometry() {
    val document = FakeDocument()
    val requests = mutableListOf<Long>()
    val decisions = mutableListOf<EditorViewportLayoutCoordinator.Decision>()
    val pipeline = EditorRenderFramePipeline(
      requestFrame = { generation -> requests.add(generation) },
    )
    val session = pipeline.attach(document.id)
    renderInitialFrame(pipeline, session)
    requests.clear()
    val coordinator = EditorViewportLayoutCoordinator(
      documentId = document.id,
      initialDocumentVersion = DocumentVersion(1L),
    )
    assertTrue(
      coordinator.installLayout(
        EditorLayoutSnapshot(
          documentVersion = DocumentVersion(1L),
          visibleRange = TextRange(TextOffset(0L), TextOffset(10L)),
          visualLines = emptyList(),
          contentWidthPx = 320f,
          contentHeightPx = 640f,
          hasMoreAbove = false,
          hasMoreBelow = false,
        ),
      ),
    )

    val binding = EditorDocumentRenderBinding.bind(
      document = document.editorDocument,
      pipeline = pipeline,
      session = session,
      viewportLayoutCoordinator = coordinator,
      onLayoutInvalidation = { decisions.add(it) },
    )
    document.emit(2L, ranges = listOf(TextRange(TextOffset(20L), TextOffset(24L))))

    assertEquals(1, decisions.size)
    assertEquals(LayoutInvalidationReason.CHANGES_AFTER_VIEWPORT, decisions.single().plan.reason)
    assertEquals(DocumentVersion(2L), decisions.single().reusableLayout?.documentVersion)
    assertEquals(DocumentVersion(2L), binding.observedVersion)
    assertEquals(1, requests.size)
    binding.close()
  }

  @Test
  fun attachingBindingToDifferentDocumentIsRejectedBeforeRegistration() {
    val document = FakeDocument()
    val pipeline = EditorRenderFramePipeline(requestFrame = {})
    val session = pipeline.attach(DocumentId("different-document"))

    val failure = runCatching {
      EditorDocumentRenderBinding.bind(document.editorDocument, pipeline, session)
    }.exceptionOrNull()

    assertTrue(failure is IllegalArgumentException)
    assertFalse(document.listenerRegistered)
  }

  private fun renderInitialFrame(
    pipeline: EditorRenderFramePipeline,
    session: EditorRenderSession,
  ) {
    val outcome = pipeline.renderNextFrame(session) { invalidation, _ ->
      EditorDrawFrame(
        documentId = session.documentId,
        documentVersion = DocumentVersion(1L),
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
        generation = invalidation.generation,
      )
    }
    assertTrue(outcome?.published == true)
  }

  private class FakeDocument(
    val id: DocumentId = DocumentId("render-binding-document"),
  ) {
    var currentVersion = DocumentVersion(1L)
      private set
    var listener: DocumentChangeListener? = null
      private set
    var listenerRegistered = false
      private set
    var afterVersionRead: (() -> Unit)? = null

    val editorDocument: EditorDocument = Proxy.newProxyInstance(
      EditorDocument::class.java.classLoader,
      arrayOf(EditorDocument::class.java),
    ) { proxy, method, arguments ->
      when (method.name) {
        "getId" -> id
        "getVersion" -> {
          val captured = currentVersion
          val callback = afterVersionRead
          afterVersionRead = null
          callback?.invoke()
          captured
        }
        "addChangeListener" -> {
          listenerRegistered = true
          listener = arguments!![0] as DocumentChangeListener
          object : DocumentChangeSubscription {
            override fun close() {
              listener = null
            }
          }
        }
        "toString" -> "FakeEditorDocument($id)"
        "hashCode" -> System.identityHashCode(proxy)
        "equals" -> proxy === arguments?.get(0)
        else -> throw UnsupportedOperationException("Unexpected EditorDocument call: ${method.name}")
      }
    } as EditorDocument

    fun emit(
      version: Long,
      eventDocumentId: DocumentId = id,
      ranges: List<TextRange> = emptyList(),
    ) {
      val previous = currentVersion
      val next = DocumentVersion(version)
      currentVersion = next
      listener?.onDocumentChanged(
        EditResult(
          documentId = eventDocumentId,
          previousVersion = previous,
          newVersion = next,
          changedRanges = ranges,
        ),
      )
    }
  }
}
