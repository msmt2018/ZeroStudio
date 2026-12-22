package com.zerostudio.idea.editor.language.psi

import java.util.Collection
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Supplier

/**
 * ZeroStudio-native document/PSI synchronization contract. All document text remains owned by
 * EditorDocument; this manager stores version metadata and PSI references, never a mutable text copy.
 */
abstract class PsiDocumentManager protected constructor(protected val project: Project) : AutoCloseable {
  abstract fun isCommitted(document: Document): Boolean
  abstract fun getPsiFile(document: Document): PsiFile?
  abstract fun getPsiFile(document: Document, context: CodeInsightContext): PsiFile?
  abstract fun getCachedPsiFile(document: Document): PsiFile?
  abstract fun getCachedPsiFile(document: Document, context: CodeInsightContext): PsiFile?
  abstract fun getDocument(psiFile: PsiFile): Document?
  abstract fun getCachedDocument(psiFile: PsiFile): Document?
  abstract fun commitAllDocuments()
  abstract fun commitAllDocumentsUnderProgress(): Boolean
  abstract fun performForCommittedDocument(document: Document, action: Runnable)
  abstract fun commitDocument(document: Document)
  abstract fun getLastCommittedText(document: Document): CharSequence
  abstract fun getLastCommittedStamp(document: Document): Long
  abstract fun getLastCommittedDocument(psiFile: PsiFile): Document?
  abstract fun getUncommittedDocuments(): Array<Document>
  abstract fun hasUncommitedDocuments(): Boolean
  abstract fun commitAndRunReadAction(runnable: Runnable)
  abstract fun <T> commitAndRunReadAction(computation: Computable<T>): T
  abstract fun reparseFiles(files: Collection<VirtualFile>, includeOpenFiles: Boolean)
  abstract fun isDocumentBlockedByPsi(document: Document): Boolean
  abstract fun doPostponedOperationsAndUnblockDocument(document: Document)
  abstract fun performWhenAllCommitted(action: Runnable): Boolean
  abstract fun performLaterWhenAllCommitted(runnable: Runnable)
  abstract fun performLaterWhenAllCommitted(modalityState: ModalityState, runnable: Runnable)
  abstract fun <T> allowIsolatedCommits(document: Document, action: Supplier<out T>): T
  fun isUncommited(document: Document) = !isCommitted(document)
  open fun hasEventSystemEnabledUncommittedDocuments() =
    getUncommittedDocuments().any { getPsiFile(it)?.viewProvider?.supportsSendingPsiEvents() == true }
  protected abstract fun addDocumentCreatedListener(listener: Listener): AutoCloseable
  fun addListener(listener: Listener): AutoCloseable = addDocumentCreatedListener(listener)

  interface Listener : java.util.EventListener {
    fun documentCreated(document: Document, psiFile: PsiFile?)
  }

  companion object {
    private val instances = ConcurrentHashMap<String, PsiDocumentManager>()
    @JvmStatic fun getInstance(project: Project): PsiDocumentManager {
      project.requireActive()
      return instances.computeIfAbsent(project.stableId) { project.documentManager }
    }
    internal fun unregister(project: Project) { instances.remove(project.stableId) }
  }
}

fun interface PsiDocumentCommitter {
  /** Must not publish a result for a document version newer or older than the captured version. */
  fun commit(document: Document, psiFile: PsiFile?, context: CodeInsightContext)
}
fun interface PsiFileReparser { fun reparse(file: VirtualFile, includeOpenFiles: Boolean) }

/**
 * Concrete manager. Commits are synchronous host operations; asynchronous parsers must publish
 * through VersionedPsiParseCoordinator before the committer returns successfully.
 */
class DefaultPsiDocumentManager(
  project: Project,
  private val committer: PsiDocumentCommitter = PsiDocumentCommitter { _, _, _ -> },
  private val reparser: PsiFileReparser = PsiFileReparser { file, _ ->
    project.psiProject.reparseScheduler.schedule(file.psiVirtualFile, PsiLanguage.ANY, PsiLanguage.ANY)
  },
) : PsiDocumentManager(project) {
  private data class Key(val id: String, val context: CodeInsightContext)
  private data class State(val version: Long, val text: CharSequence, val stamp: Long)
  private val lock = Any()
  private val documents = ConcurrentHashMap<String, Document>()
  private val psiFiles = ConcurrentHashMap<Key, PsiFile>()
  private val states = ConcurrentHashMap<Key, State>()
  private val blocked = ConcurrentHashMap<String, AtomicBoolean>()
  private val listeners = CopyOnWriteArrayList<Listener>()
  private val pendingDocument = ConcurrentHashMap<String, CopyOnWriteArrayList<Runnable>>()
  private val pendingAll = CopyOnWriteArrayList<Pair<ModalityState, Runnable>>()
  private val closed = AtomicBoolean(false)

  private fun checkOpen() { check(!closed.get() && !project.isDisposed) { "PSI manager is closed" } }

  fun register(document: Document, psiFile: PsiFile? = null) {
    checkOpen(); document.requireOpen()
    val old = documents.putIfAbsent(document.id, document)
    require(old == null || old === document) { "Document identity is already registered" }
    if (psiFile != null) bindPsiFile(document, document.context, psiFile)
    listeners.forEach { listener -> try { listener.documentCreated(document, psiFile) } catch (_: Exception) { } }
  }

  fun bindPsiFile(document: Document, context: CodeInsightContext, psiFile: PsiFile) {
    checkOpen()
    require(documents[document.id] === document)
    require(psiFile.project.stableId == project.stableId)
    psiFiles[Key(document.id, context)] = psiFile
  }

  fun unregister(document: Document) {
    documents.remove(document.id, document)
    psiFiles.keys.removeIf { it.id == document.id }
    states.keys.removeIf { it.id == document.id }
    blocked.remove(document.id)
    pendingDocument.remove(document.id)
  }

  override fun isCommitted(document: Document) =
    states[Key(document.id, document.context)]?.version == document.version

  override fun getPsiFile(document: Document) = getPsiFile(document, document.context)

  @RequiresBackgroundThread(generateAssertion = false)
  @RequiresReadLock
  override fun getPsiFile(document: Document, context: CodeInsightContext): PsiFile? {
    checkOpen(); document.requireOpen()
    val file = psiFiles[Key(document.id, context)] ?: return null
    if (states[Key(document.id, context)]?.version != document.version) commit(document, context, file)
    return file.takeIf { it.isValid }
  }

  override fun getCachedPsiFile(document: Document) = getCachedPsiFile(document, document.context)

  @RequiresReadLock
  override fun getCachedPsiFile(document: Document, context: CodeInsightContext): PsiFile? {
    checkOpen()
    return psiFiles[Key(document.id, context)]?.takeIf {
      it.isValid && states[Key(document.id, context)]?.version == document.version
    }
  }

  @RequiresReadLock
  override fun getDocument(psiFile: PsiFile): Document? =
    documents.values.firstOrNull { psiFiles[Key(it.id, it.context)] === psiFile }

  @RequiresReadLock
  override fun getCachedDocument(psiFile: PsiFile): Document? =
    getDocument(psiFile)?.takeIf(::isCommitted)

  override fun commitAllDocuments() {
    checkOpen()
    requireDispatchThread()
    getUncommittedDocuments().forEach(::commitDocument)
    drainAll()
  }

  override fun commitAllDocumentsUnderProgress(): Boolean = try {
    checkOpen()
    project.executionScheduler.computeWriteSafeAction { commitAllDocuments() }
    true
  } catch (_: CancellationException) { false }

  override fun performForCommittedDocument(document: Document, action: Runnable) {
    checkOpen()
    if (isCommitted(document)) dispatchWhenAlive(ModalityState.NON_MODAL) {
      if (isCommitted(document)) action.run()
    } else {
      pendingDocument.computeIfAbsent(document.id) { CopyOnWriteArrayList() }.add(action)
      if (isCommitted(document)) drainDocument(document.id)
    }
  }

  override fun commitDocument(document: Document) {
    checkOpen(); document.requireOpen()
    val key = Key(document.id, document.context)
    val file = psiFiles[key] ?: return
    commit(document, document.context, file)
  }

  private fun commit(document: Document, context: CodeInsightContext, file: PsiFile) {
    val key = Key(document.id, context)
    val targetVersion = document.version
    synchronized(lock) {
      if ((states[key]?.version ?: -1L) >= targetVersion) return
      committer.commit(document, file, context)
      if (document.version != targetVersion) return
      val text = try { document.committedText() } catch (_: IllegalStateException) {
        throw IllegalStateException(
          "Committed text projection is unavailable. Large documents must use snapshot-backed PSI access.",
        )
      }
      states[key] = State(targetVersion, text, targetVersion)
    }
    drainDocument(document.id)
    drainAll()
  }

  override fun getLastCommittedText(document: Document): CharSequence {
    checkOpen()
    return states[Key(document.id, document.context)]?.text
      ?: throw IllegalStateException("Document has no committed PSI version")
  }

  override fun getLastCommittedStamp(document: Document): Long =
    states[Key(document.id, document.context)]?.stamp ?: -1L

  override fun getLastCommittedDocument(psiFile: PsiFile): Document? =
    getDocument(psiFile)?.takeIf(::isCommitted)

  @RequiresReadLock
  override fun getUncommittedDocuments(): Array<Document> =
    documents.values.filterNot(::isCommitted).toTypedArray()

  override fun hasUncommitedDocuments() = getUncommittedDocuments().isNotEmpty()

  override fun commitAndRunReadAction(runnable: Runnable) {
    commitAndRunReadAction(Computable { runnable.run(); Unit })
  }

  override fun <T> commitAndRunReadAction(computation: Computable<T>): T {
    checkOpen()
    return project.executionScheduler.computeReadAction {
      getUncommittedDocuments().forEach { document ->
        val provider = psiFiles[Key(document.id, document.context)]?.viewProvider
        if (provider?.supportsSendingPsiEvents() == true && !project.executionScheduler.isDispatchThread()) {
          throw IllegalStateException("Event-system PSI must be committed on the dispatch thread")
        }
        commitDocument(document)
      }
      computation.compute()
    }
  }

  override fun reparseFiles(files: Collection<VirtualFile>, includeOpenFiles: Boolean) {
    checkOpen()
    files.forEach { file ->
      if (file.isValid) {
        reparser.reparse(file, includeOpenFiles)
        project.psiProject.reparseScheduler.cancel(file.psiVirtualFile)
        project.psiProject.reparseScheduler.schedule(file.psiVirtualFile, PsiLanguage.ANY, PsiLanguage.ANY)
      }
    }
  }

  override fun isDocumentBlockedByPsi(document: Document) = blocked[document.id]?.get() == true

  fun setDocumentBlockedByPsi(document: Document, value: Boolean) {
    checkOpen()
    if (value) blocked.computeIfAbsent(document.id) { AtomicBoolean() }.set(true)
    else blocked.remove(document.id)
  }

  override fun doPostponedOperationsAndUnblockDocument(document: Document) { blocked.remove(document.id) }

  override fun performWhenAllCommitted(action: Runnable): Boolean {
    checkOpen(); requireDispatchThread()
    if (!hasEventSystemEnabledUncommittedDocuments()) { action.run(); return true }
    pendingAll += ModalityState.NON_MODAL to action
    return false
  }

  override fun performLaterWhenAllCommitted(runnable: Runnable) =
    performLaterWhenAllCommitted(ModalityState.DEFAULT, runnable)

  override fun performLaterWhenAllCommitted(modalityState: ModalityState, runnable: Runnable) {
    checkOpen()
    pendingAll += modalityState to runnable
    drainAll()
  }

  override fun <T> allowIsolatedCommits(document: Document, action: Supplier<out T>): T {
    checkOpen()
    if (!project.executionScheduler.isWriteActionActive()) {
      throw UnsupportedOperationException("Isolated commits require a host timeline implementation")
    }
    return action.get()
  }

  override fun addDocumentCreatedListener(listener: Listener): AutoCloseable {
    checkOpen(); listeners += listener
    val active = AtomicBoolean(true)
    return AutoCloseable { if (active.compareAndSet(true, false)) listeners.remove(listener) }
  }

  private fun drainDocument(id: String) {
    val document = documents[id] ?: return
    if (!isCommitted(document)) return
    val actions = pendingDocument.remove(id) ?: return
    actions.forEach { action -> dispatchWhenAlive(ModalityState.NON_MODAL) {
      if (isCommitted(document)) action.run()
    } }
  }

  private fun drainAll() {
    if (project.isDisposed || hasEventSystemEnabledUncommittedDocuments()) return
    val ready = pendingAll.toList()
    pendingAll.removeAll(ready.toSet())
    ready.forEach { (modality, action) ->
      dispatchWhenAlive(modality) {
        if (!hasEventSystemEnabledUncommittedDocuments()) action.run()
      }
    }
  }

  private fun dispatchWhenAlive(modality: ModalityState, action: () -> Unit) {
    project.executionScheduler.executeOnDispatchThread(modality) {
      if (!project.isDisposed && !closed.get()) action()
    }
  }

  private fun requireDispatchThread() {
    check(project.executionScheduler.isDispatchThread()) { "Operation requires the host dispatch thread" }
  }

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    documents.clear(); psiFiles.clear(); states.clear(); blocked.clear()
    listeners.clear(); pendingDocument.clear(); pendingAll.clear()
  }
}
