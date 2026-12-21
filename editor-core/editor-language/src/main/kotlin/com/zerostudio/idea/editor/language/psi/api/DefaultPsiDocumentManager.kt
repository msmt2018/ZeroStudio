package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.language.api.LanguageFile
import com.zerostudio.idea.editor.language.api.LanguageStructureSnapshot
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Production document-to-PSI coordinator.
 *
 * The input [DocumentSnapshot] is borrowed for the duration of the call and is never closed here.
 * Parsed [LanguageStructureSnapshot] instances are owned by this manager until replacement,
 * invalidation, document close, or manager close. Calls for the same document are serialized while
 * unrelated documents can parse concurrently.
 */
class DefaultPsiDocumentManager(
  private val structureFactory: PsiStructureFactory,
  private val treeChangePublisher: PsiTreeChangePublisher,
  private val listenerFailureHandler: (Throwable) -> Unit = {},
  private val cleanupFailureHandler: (Throwable) -> Unit = {},
  private val stubLifecycle: PsiDocumentStubLifecycle? = null,
) : PsiDocumentManager {
  private class Entry {
    val mutex = Mutex()
    @Volatile var status: PsiDocumentStatus? = null
    @Volatile var file: PsiFile? = null
    @Volatile var snapshot: LanguageStructureSnapshot? = null
  }

  private class ListenerEntry(
    val documentId: DocumentId?,
    val listener: (PsiDocumentSyncEvent) -> Unit,
  ) {
    val active = AtomicBoolean(true)
  }

  private val lock = Any()
  private val entries = LinkedHashMap<DocumentId, Entry>()
  private val listeners = CopyOnWriteArrayList<ListenerEntry>()
  @Volatile private var closed = false

  override fun status(documentId: DocumentId): PsiDocumentStatus? =
    synchronized(lock) { entries[documentId]?.status }

  override fun cachedFile(documentId: DocumentId): PsiFile? {
    val entry = synchronized(lock) { entries[documentId] } ?: return null
    val status = entry.status ?: return null
    if (!status.isCommitted) return null
    val file = entry.file ?: return null
    return file.takeIf {
      it.identity.documentId == status.documentId &&
        it.identity.documentVersion == status.documentVersion
    }
  }

  override suspend fun getFile(
    document: DocumentSnapshot,
    languageFile: LanguageFile,
    forceRefresh: Boolean,
  ): PsiFile {
    checkActive()
    require(document.documentId == languageFile.snapshot.documentId) {
      "Document and language input identities do not match"
    }
    require(document.version == languageFile.snapshot.version) {
      "Document and language input versions do not match"
    }
    val documentId = document.documentId
    val entry = synchronized(lock) {
      checkActive()
      val current = entries[documentId]
      if (current == null || current.status?.state == PsiDocumentSyncState.CLOSED) {
        Entry().also { entries[documentId] = it }
      } else {
        current
      }
    }

    return entry.mutex.withLock {
      checkActive()
      val previousStatus = entry.status
      val existing = entry.file
      if (!forceRefresh && previousStatus?.isCommitted == true &&
        previousStatus.documentVersion == document.version &&
        existing?.identity?.languageId == languageFile.language.id.value
      ) {
        return@withLock existing
      }

      val parsingStatus = PsiDocumentStatus(
        documentId = documentId,
        documentVersion = document.version,
        parsedVersion = previousStatus?.parsedVersion,
        state = PsiDocumentSyncState.PARSING,
      )
      entry.status = parsingStatus
      notifyStatus(PsiDocumentSyncEvent(previousStatus, parsingStatus))

      var parsed: LanguageStructureSnapshot? = null
      try {
        parsed = structureFactory.parse(languageFile)
        validateSnapshot(parsed, document, languageFile)
        val newFile = parsed.asPsiFile()
        stubLifecycle?.onCommitted(newFile)
        val previousSnapshot = synchronized(lock) {
          checkActive()
          check(entries[documentId] === entry) {
            "Document entry was replaced while parsing"
          }
          val old = entry.snapshot
          entry.snapshot = parsed
          entry.file = newFile
          entry.status = PsiDocumentStatus(
            documentId = documentId,
            documentVersion = document.version,
            parsedVersion = parsed.identity.documentVersion,
            state = PsiDocumentSyncState.COMMITTED,
          )
          old
        }
        parsed = null
        notifyStatus(PsiDocumentSyncEvent(parsingStatus, checkNotNull(entry.status)))
        if (previousSnapshot != null && previousSnapshot.identity != newFile.identity) {
          try {
            stubLifecycle?.onInvalidated(previousSnapshot.identity)
          } catch (error: Throwable) {
            reportCleanupFailure(error)
          }
        }
        try {
          previousSnapshot?.close()
        } catch (error: Throwable) {
          reportCleanupFailure(error)
        }
        try {
          treeChangePublisher.publish(
            PsiTreeChangeEvent(
              kind = PsiTreeChangeKind.STRUCTURE_REPLACED,
              fileIdentity = newFile.identity,
              previousVersion = previousSnapshot?.identity?.documentVersion,
              currentVersion = newFile.identity.documentVersion,
            ),
          )
        } catch (error: Throwable) {
          reportCleanupFailure(error)
        }
        newFile
      } catch (cancelled: CancellationException) {
        parsed?.let { snapshot ->
          invalidateStubSafely(snapshot.identity)
          closeSnapshotSafely(snapshot)
        }
        restoreAfterCancellation(entry, parsingStatus, previousStatus)
        throw cancelled
      } catch (error: Throwable) {
        parsed?.let { snapshot ->
          invalidateStubSafely(snapshot.identity)
          closeSnapshotSafely(snapshot)
        }
        val previousSnapshot = synchronized(lock) {
          check(!closed && entries[documentId] === entry) {
            "PSI document manager closed while parsing"
          }
          val old = entry.snapshot
          entry.snapshot = null
          entry.file = null
          entry.status = PsiDocumentStatus(
            documentId = documentId,
            documentVersion = document.version,
            parsedVersion = null,
            state = PsiDocumentSyncState.FAILED,
            failureMessage = error.message ?: error.javaClass.simpleName,
          )
          old
        }
        notifyStatus(PsiDocumentSyncEvent(parsingStatus, checkNotNull(entry.status)))
        previousSnapshot?.let { old ->
          try {
            stubLifecycle?.onInvalidated(old.identity)
          } catch (cleanupError: Throwable) {
            reportCleanupFailure(cleanupError)
          }
          closeSnapshotSafely(old)
        }
        throw error
      }
    }
  }

  override fun subscribe(
    documentId: DocumentId?,
    listener: (PsiDocumentSyncEvent) -> Unit,
  ): PsiDocumentSubscription {
    val entry = ListenerEntry(documentId, listener)
    synchronized(lock) {
      checkActive()
      listeners += entry
    }
    return PsiDocumentSubscription {
      if (entry.active.compareAndSet(true, false)) listeners.remove(entry)
    }
  }

  override suspend fun invalidate(
    documentId: DocumentId,
    currentVersion: DocumentVersion,
  ) {
    checkActive()
    val entry = synchronized(lock) {
      checkActive()
      entries.getOrPut(documentId) { Entry() }
    }
    entry.mutex.withLock {
      checkActive()
      var oldSnapshot: LanguageStructureSnapshot? = null
      var oldStatus: PsiDocumentStatus? = null
      val nextStatus = synchronized(lock) {
        checkActive()
        oldStatus = entry.status
        oldSnapshot = entry.snapshot
        entry.snapshot = null
        entry.file = null
        PsiDocumentStatus(
          documentId = documentId,
          documentVersion = currentVersion,
          parsedVersion = null,
          state = PsiDocumentSyncState.DIRTY,
        ).also { entry.status = it }
      }
      notifyStatus(PsiDocumentSyncEvent(oldStatus, nextStatus))
      oldSnapshot?.let { old ->
        try {
          stubLifecycle?.onInvalidated(old.identity)
        } catch (error: Throwable) {
          reportCleanupFailure(error)
        }
        try {
          treeChangePublisher.publish(
            PsiTreeChangeEvent(
              kind = PsiTreeChangeKind.DOCUMENT_INVALIDATED,
              fileIdentity = old.identity,
              previousVersion = old.identity.documentVersion,
              currentVersion = currentVersion,
            ),
          )
        } catch (error: Throwable) {
          reportCleanupFailure(error)
        } finally {
          closeSnapshotSafely(old)
        }
      }
    }
  }

  override suspend fun closeDocument(documentId: DocumentId) {
    val entry = synchronized(lock) {
      if (closed) return
      entries[documentId]
    } ?: return
    entry.mutex.withLock {
      var oldSnapshot: LanguageStructureSnapshot? = null
      val previous = entry.status
      val next = synchronized(lock) {
        if (closed || entries[documentId] !== entry) {
          null
        } else {
          oldSnapshot = entry.snapshot
          entry.snapshot = null
          entry.file = null
          PsiDocumentStatus(
            documentId = documentId,
            documentVersion = previous?.documentVersion
              ?: oldSnapshot?.identity?.documentVersion
              ?: DocumentVersion(0L),
            parsedVersion = null,
            state = PsiDocumentSyncState.CLOSED,
          ).also { entry.status = it }
        }
      } ?: return@withLock
      notifyStatus(PsiDocumentSyncEvent(previous, next))
      oldSnapshot?.let { old ->
        try {
          stubLifecycle?.onInvalidated(old.identity)
        } catch (error: Throwable) {
          reportCleanupFailure(error)
        }
        closeSnapshotSafely(old)
      }
    }
  }

  override fun close() {
    val disposal = synchronized(lock) {
      if (closed) return
      closed = true
      val owned = ArrayList<LanguageStructureSnapshot>()
      val events = ArrayList<PsiDocumentSyncEvent>()
      entries.forEach { (documentId, entry) ->
        entry.snapshot?.let(owned::add)
        val previous = entry.status
        entry.snapshot = null
        entry.file = null
        val version = previous?.documentVersion
          ?: owned.lastOrNull()?.takeIf {
            it.identity.documentId == documentId
          }?.identity?.documentVersion
          ?: DocumentVersion(0L)
        val next = PsiDocumentStatus(
          documentId = documentId,
          documentVersion = version,
          parsedVersion = null,
          state = PsiDocumentSyncState.CLOSED,
        )
        entry.status = next
        events += PsiDocumentSyncEvent(previous, next)
      }
      owned to events
    }
    disposal.second.forEach(::notifyStatus)
    synchronized(lock) {
      listeners.forEach { it.active.set(false) }
      listeners.clear()
    }
    disposal.first.forEach(::closeSnapshotSafely)
  }

  private fun validateSnapshot(
    snapshot: LanguageStructureSnapshot,
    document: DocumentSnapshot,
    languageFile: LanguageFile,
  ) {
    require(snapshot.identity.documentId == document.documentId) {
      "Parsed PSI snapshot document identity does not match input"
    }
    require(snapshot.identity.documentVersion == document.version) {
      "Parsed PSI snapshot version does not match input"
    }
    require(snapshot.identity.languageId == languageFile.language.id.value) {
      "Parsed PSI snapshot language does not match input"
    }
  }

  private fun restoreAfterCancellation(
    entry: Entry,
    parsingStatus: PsiDocumentStatus,
    previousStatus: PsiDocumentStatus?,
  ) {
    val restored = synchronized(lock) {
      if (closed || entry.status !== parsingStatus) return
      val next = previousStatus?.takeIf {
        it.isCommitted && entry.file?.identity?.documentVersion == it.documentVersion
      } ?: PsiDocumentStatus(
        documentId = parsingStatus.documentId,
        documentVersion = parsingStatus.documentVersion,
        parsedVersion = null,
        state = PsiDocumentSyncState.DIRTY,
      )
      entry.status = next
      next
    }
    notifyStatus(PsiDocumentSyncEvent(parsingStatus, restored))
  }

  private fun notifyStatus(event: PsiDocumentSyncEvent) {
    listeners.forEach { entry ->
      if (!entry.active.get()) return@forEach
      if (entry.documentId != null && entry.documentId != event.current.documentId) return@forEach
      try {
        entry.listener(event)
      } catch (error: Throwable) {
        try {
          listenerFailureHandler(error)
        } catch (_: Throwable) {
          // Listener error reporting is isolated from other subscribers.
        }
      }
    }
  }

  /**
   * A stub lifecycle callback may persist or index a candidate revision before the document
   * commit is published. If a later step aborts that commit, remove the candidate revision too.
   * Cleanup is non-cancellable so cancellation cannot strand an unpublished stub generation.
   */
  private suspend fun invalidateStubSafely(
    identity: com.zerostudio.idea.editor.language.api.LanguageFileIdentity,
  ) {
    val lifecycle = stubLifecycle ?: return
    try {
      withContext(NonCancellable) {
        lifecycle.onInvalidated(identity)
      }
    } catch (error: Throwable) {
      reportCleanupFailure(error)
    }
  }

  private fun closeSnapshotSafely(snapshot: LanguageStructureSnapshot) {
    try {
      snapshot.close()
    } catch (error: Throwable) {
      reportCleanupFailure(error)
    }
  }

  private fun reportCleanupFailure(error: Throwable) {
    try {
      cleanupFailureHandler(error)
    } catch (_: Throwable) {
      // Cleanup reporting must not prevent other owned resources from being released.
    }
  }

  private fun checkActive() {
    check(!closed) { "PSI document manager is closed" }
  }
}
