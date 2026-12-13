package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.document.DocumentChangeListener
import com.zerostudio.idea.editor.api.document.DocumentChangeSubscription
import com.zerostudio.idea.editor.api.document.EditResult
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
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
    requests.clear()
    document.afterVersionRead = { document.emit(2L) }

    val binding = EditorDocumentRenderBinding.bind(document.editorDocument, pipeline, session)

    assertEquals(1, requests.size)
    assertEquals(DocumentVersion(2L), binding.observedVersion)
    binding.close()
  }

  @Test
  fun changesFromAnotherDocumentAreReportedWithoutInvalidating() {
    val document = FakeDocument()
    val requests = mutableListOf<Long>()
    val failures = mutableListOf<Exception>()
    val pipeline = EditorRenderFramePipeline(requestFrame = { generation -> requests.add(generation) })
    val session = pipeline.attach(document.id)
    requests.clear()
    val binding = EditorDocumentRenderBinding.bind(
      document.editorDocument,
      pipeline,
      session,
      onFailure = failures::add,
    )

    document.emit(2L, DocumentId("other-document"))

    assertEquals(0, requests.size)
    assertEquals(1, failures.size)
    assertTrue(failures.single() is IllegalArgumentException)
    assertNotNull(binding.observedVersion)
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

    fun emit(version: Long, eventDocumentId: DocumentId = id) {
      val previous = currentVersion
      val next = DocumentVersion(version)
      currentVersion = next
      listener?.onDocumentChanged(
        EditResult(
          documentId = eventDocumentId,
          previousVersion = previous,
          newVersion = next,
          changedRanges = emptyList(),
        ),
      )
    }
  }
}
