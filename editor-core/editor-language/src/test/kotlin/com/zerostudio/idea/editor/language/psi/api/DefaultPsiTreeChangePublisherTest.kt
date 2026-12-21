package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.language.api.FrontendId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DefaultPsiTreeChangePublisherTest {
  @Test
  fun filtersByDocumentAndClosesSubscriptionsIdempotently() {
    val publisher = DefaultPsiTreeChangePublisher()
    val firstDocument = DocumentId("tree-first")
    val secondDocument = DocumentId("tree-second")
    val all = ArrayList<DocumentId>()
    val filtered = ArrayList<DocumentId>()
    val allSubscription = publisher.subscribe(listener = PsiTreeChangeListener { all += it.documentId })
    val filteredSubscription = publisher.subscribe(secondDocument) {
      filtered += it.documentId
    }

    publisher.publish(event(firstDocument))
    publisher.publish(event(secondDocument))
    filteredSubscription.close()
    filteredSubscription.close()
    publisher.publish(event(secondDocument))

    assertEquals(listOf(firstDocument, secondDocument, secondDocument), all)
    assertEquals(listOf(secondDocument), filtered)

    allSubscription.close()
    publisher.close()
    assertThrows(IllegalStateException::class.java) { publisher.publish(event(firstDocument)) }
    assertThrows(IllegalStateException::class.java) {
      publisher.subscribe(listener = PsiTreeChangeListener { })
    }
  }

  @Test
  fun reentrantPublishIsQueuedAfterCurrentEventReachesAllListeners() {
    val publisher = DefaultPsiTreeChangePublisher()
    val first = DocumentId("tree-reentrant-first")
    val second = DocumentId("tree-reentrant-second")
    val events = ArrayList<String>()
    publisher.subscribe(listener = PsiTreeChangeListener {
      events += "A:${it.documentId.value}"
      if (it.documentId == first) publisher.publish(event(second))
    })
    publisher.subscribe(listener = PsiTreeChangeListener {
      events += "B:${it.documentId.value}"
    })

    publisher.publish(event(first))

    assertEquals(
      listOf(
        "A:tree-reentrant-first",
        "B:tree-reentrant-first",
        "A:tree-reentrant-second",
        "B:tree-reentrant-second",
      ),
      events,
    )
    publisher.close()
  }

  @Test
  fun listenerFailureDoesNotPreventOtherListeners() {
    val failures = ArrayList<Throwable>()
    val delivered = ArrayList<DocumentId>()
    val publisher = DefaultPsiTreeChangePublisher(failures::add)
    publisher.subscribe(listener = PsiTreeChangeListener { error("listener failed") })
    publisher.subscribe(listener = PsiTreeChangeListener { delivered += it.documentId })

    publisher.publish(event(DocumentId("tree-failure")))

    assertEquals(1, failures.size)
    assertEquals(listOf(DocumentId("tree-failure")), delivered)
    publisher.close()
  }

  private fun event(documentId: DocumentId) = PsiTreeChangeEvent(
    kind = PsiTreeChangeKind.STRUCTURE_REPLACED,
    fileIdentity = LanguageFileIdentity(
      documentId = documentId,
      documentVersion = DocumentVersion(1L),
      languageId = "kotlin",
      frontendId = FrontendId("tree-test.frontend"),
      frontendRevision = "1",
    ),
    previousVersion = null,
    currentVersion = DocumentVersion(1L),
  )
}
