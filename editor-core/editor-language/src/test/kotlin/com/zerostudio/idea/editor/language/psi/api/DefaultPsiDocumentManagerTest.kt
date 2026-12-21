package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.language.LanguageDescriptor
import com.zerostudio.idea.editor.api.language.LanguageId
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.ElementPage
import com.zerostudio.idea.editor.language.api.FrontendId
import com.zerostudio.idea.editor.language.api.LanguageElement
import com.zerostudio.idea.editor.language.api.LanguageFile
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.api.LanguageStructureSnapshot
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class DefaultPsiDocumentManagerTest {
  @Test
  fun cachesCommittedFileAndReplacesOwnedSnapshotOnRefresh() = runBlocking {
    val parsed = ArrayList<TrackingStructureSnapshot>()
    val events = ArrayList<PsiDocumentSyncEvent>()
    val treeEvents = ArrayList<PsiTreeChangeEvent>()
    val publisher = DefaultPsiTreeChangePublisher()
    publisher.subscribe(listener = PsiTreeChangeListener(treeEvents::add))
    val manager = DefaultPsiDocumentManager(
      structureFactory = PsiStructureFactory {
        TrackingStructureSnapshot(it.snapshot.documentId, it.snapshot.version).also(parsed::add)
      },
      treeChangePublisher = publisher,
    )
    val document = documentSnapshot(DocumentId("doc-manager"), DocumentVersion(1L))
    val input = languageFile(document)
    val subscription = manager.subscribe(document.documentId) { events += it }

    val first = manager.getFile(document, input)
    val cached = manager.getFile(document, input)

    assertSame(first, cached)
    assertEquals(1, parsed.size)
    assertEquals(PsiDocumentSyncState.COMMITTED, manager.status(document.documentId)?.state)
    assertSame(first, manager.cachedFile(document.documentId))

    val refreshed = manager.getFile(document, input, forceRefresh = true)

    assertFalse(first === refreshed)
    assertEquals(2, parsed.size)
    assertEquals(1, parsed[0].closeCount)
    assertEquals(0, parsed[1].closeCount)
    assertEquals(
      listOf(PsiDocumentSyncState.PARSING, PsiDocumentSyncState.COMMITTED,
        PsiDocumentSyncState.PARSING, PsiDocumentSyncState.COMMITTED),
      events.map { it.current.state },
    )
    assertEquals(2, treeEvents.count { it.kind == PsiTreeChangeKind.STRUCTURE_REPLACED })

    subscription.close()
    manager.close()
    assertEquals(1, parsed[1].closeCount)
    publisher.close()
  }

  @Test
  fun invalidationAndDocumentCloseReleaseSnapshotsAndUpdateStatus() = runBlocking {
    val snapshots = ArrayList<TrackingStructureSnapshot>()
    val treeEvents = ArrayList<PsiTreeChangeEvent>()
    val publisher = DefaultPsiTreeChangePublisher()
    publisher.subscribe(listener = PsiTreeChangeListener(treeEvents::add))
    val manager = DefaultPsiDocumentManager(
      structureFactory = PsiStructureFactory {
        TrackingStructureSnapshot(it.snapshot.documentId, it.snapshot.version).also(snapshots::add)
      },
      treeChangePublisher = publisher,
    )
    val document = documentSnapshot(DocumentId("doc-invalidate"), DocumentVersion(4L))

    manager.getFile(document, languageFile(document))
    manager.invalidate(document.documentId, DocumentVersion(5L))

    assertEquals(1, snapshots.single().closeCount)
    assertNull(manager.cachedFile(document.documentId))
    assertEquals(PsiDocumentSyncState.DIRTY, manager.status(document.documentId)?.state)
    assertEquals(PsiTreeChangeKind.DOCUMENT_INVALIDATED, treeEvents.last().kind)

    val nextDocument = documentSnapshot(document.documentId, DocumentVersion(5L))
    manager.getFile(nextDocument, languageFile(nextDocument))
    manager.closeDocument(document.documentId)

    assertEquals(1, snapshots.last().closeCount)
    assertEquals(PsiDocumentSyncState.CLOSED, manager.status(document.documentId)?.state)
    assertNull(manager.cachedFile(document.documentId))
    manager.close()
    publisher.close()
  }

  @Test
  fun concurrentRequestsForSameRevisionShareOneParse() = runBlocking {
    val count = AtomicInteger()
    val manager = DefaultPsiDocumentManager(
      structureFactory = PsiStructureFactory {
        count.incrementAndGet()
        delay(20)
        TrackingStructureSnapshot(it.snapshot.documentId, it.snapshot.version)
      },
      treeChangePublisher = DefaultPsiTreeChangePublisher(),
    )
    val document = documentSnapshot(DocumentId("doc-concurrent"), DocumentVersion(1L))
    val input = languageFile(document)

    val first = async { manager.getFile(document, input) }
    val second = async { manager.getFile(document, input) }

    assertSame(first.await(), second.await())
    assertEquals(1, count.get())
    manager.close()
  }

  @Test
  fun parserCancellationRestoresDirtyStateAndDoesNotPoisonManager() = runBlocking {
    var fail = true
    val manager = DefaultPsiDocumentManager(
      structureFactory = PsiStructureFactory {
        if (fail) throw kotlinx.coroutines.CancellationException("cancel parse")
        TrackingStructureSnapshot(it.snapshot.documentId, it.snapshot.version)
      },
      treeChangePublisher = DefaultPsiTreeChangePublisher(),
    )
    val document = documentSnapshot(DocumentId("doc-cancel"), DocumentVersion(1L))
    val input = languageFile(document)

    assertThrows(kotlinx.coroutines.CancellationException::class.java) {
      runBlocking { manager.getFile(document, input) }
    }
    assertEquals(PsiDocumentSyncState.DIRTY, manager.status(document.documentId)?.state)
    assertNull(manager.cachedFile(document.documentId))

    fail = false
    assertEquals(document.documentId, manager.getFile(document, input).identity.documentId)
    assertEquals(PsiDocumentSyncState.COMMITTED, manager.status(document.documentId)?.state)
    manager.close()
  }

  @Test
  fun rejectsSnapshotWithMismatchedRevisionAndClosesIt() = runBlocking {
    lateinit var invalid: TrackingStructureSnapshot
    val manager = DefaultPsiDocumentManager(
      structureFactory = PsiStructureFactory {
        TrackingStructureSnapshot(it.snapshot.documentId, DocumentVersion(99L)).also { value ->
          invalid = value
        }
      },
      treeChangePublisher = DefaultPsiTreeChangePublisher(),
    )
    val document = documentSnapshot(DocumentId("doc-invalid"), DocumentVersion(1L))

    assertThrows(IllegalArgumentException::class.java) {
      runBlocking { manager.getFile(document, languageFile(document)) }
    }
    assertEquals(1, invalid.closeCount)
    assertEquals(PsiDocumentSyncState.FAILED, manager.status(document.documentId)?.state)
    manager.close()
  }

  private fun languageFile(document: DocumentSnapshot): LanguageFile =
    LanguageFile(document, LanguageDescriptor(LanguageId("kotlin"), "Kotlin"))

  private fun documentSnapshot(
    id: DocumentId,
    version: DocumentVersion,
  ): DocumentSnapshot =
    Proxy.newProxyInstance(
      DocumentSnapshot::class.java.classLoader,
      arrayOf(DocumentSnapshot::class.java),
    ) { _, method, _ ->
      when (method.name) {
        "getDocumentId" -> id
        "getVersion" -> version
        "getByteLength" -> 0L
        "getLineCount" -> 1L
        "close" -> null
        "toString" -> "TestDocumentSnapshot($id,$version)"
        "hashCode" -> System.identityHashCode(id)
        "equals" -> false
        else -> null
      }
    } as DocumentSnapshot

  private class TrackingStructureSnapshot(
    documentId: DocumentId,
    documentVersion: DocumentVersion,
  ) : LanguageStructureSnapshot {
    override val identity = LanguageFileIdentity(
      documentId = documentId,
      documentVersion = documentVersion,
      languageId = "kotlin",
      frontendId = FrontendId("manager-test.frontend"),
      frontendRevision = "1",
    )
    override val rootId = ElementId("root")
    override val isComplete = true
    var closeCount = 0
      private set

    override fun find(id: ElementId): LanguageElement? =
      if (id == rootId) LanguageElement(
        id = rootId,
        kind = com.zerostudio.idea.editor.language.api.ElementKindId("file"),
        category = com.zerostudio.idea.editor.language.api.ElementCategory.FILE,
        range = com.zerostudio.idea.editor.api.model.TextRange(
          com.zerostudio.idea.editor.api.model.TextOffset(0L),
          com.zerostudio.idea.editor.api.model.TextOffset(0L),
        ),
      ) else null

    override fun children(parentId: ElementId, offset: Long, limit: Int): ElementPage {
      require(limit > 0)
      return ElementPage(parentId, offset, emptyList(), null, true)
    }

    override fun close() {
      closeCount++
    }
  }
  @Test
  fun documentManagerCommitsAndInvalidatesStubLifecycleWithThePsiRevision() = runBlocking {
    val committed = ArrayList<com.zerostudio.idea.editor.language.api.LanguageFileIdentity>()
    val invalidated = ArrayList<com.zerostudio.idea.editor.language.api.LanguageFileIdentity>()
    val manager = DefaultPsiDocumentManager(
      structureFactory = PsiStructureFactory {
        TrackingStructureSnapshot(it.snapshot.documentId, it.snapshot.version)
      },
      treeChangePublisher = DefaultPsiTreeChangePublisher(),
      stubLifecycle = object : PsiDocumentStubLifecycle {
        override suspend fun onCommitted(file: PsiFile) {
          committed += file.identity
        }

        override suspend fun onInvalidated(
          identity: com.zerostudio.idea.editor.language.api.LanguageFileIdentity,
        ) {
          invalidated += identity
        }
      },
    )
    val document = documentSnapshot(DocumentId("doc-stub-lifecycle"), DocumentVersion(1L))
    manager.getFile(document, languageFile(document))
    manager.invalidate(document.documentId, DocumentVersion(2L))

    assertEquals(1, committed.size)
    assertEquals(1, invalidated.size)
    assertEquals(committed.single(), invalidated.single())
    manager.close()
  }

}
