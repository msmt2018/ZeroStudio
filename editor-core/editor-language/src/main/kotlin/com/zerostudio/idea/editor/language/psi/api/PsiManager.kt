package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Workspace-scoped entry point for PSI-like services.
 *
 * A manager is an ownership boundary, not a global singleton. Implementations must reject
 * operations after close and must not retain parser-native objects beyond snapshot ownership.
 */
interface PsiManager : AutoCloseable {
  val workspaceId: String
  val fileSystem: PsiFileSystem
  val documentManager: PsiDocumentManager
  val referenceService: PsiReferenceService
  val treeChangePublisher: PsiTreeChangePublisher
  val elementFactory: PsiElementFactory
  val fileFactory: PsiFileFactory
  val parserFacade: PsiParserFacade

  fun isDisposed(): Boolean

  suspend fun findFile(path: String): PsiFileSystemItem?

  suspend fun findPsiFile(path: String): PsiFile?

  suspend fun findPsiFile(documentId: DocumentId): PsiFile?

  fun subscribeTreeChanges(
    documentId: DocumentId? = null,
    listener: PsiTreeChangeListener,
  ): PsiTreeChangeSubscription

  override fun close()
}

/** Optional common lifecycle guard for concrete workspace managers. */
abstract class AbstractPsiManager(
  final override val workspaceId: String,
  final override val fileSystem: PsiFileSystem,
  final override val documentManager: PsiDocumentManager,
  final override val referenceService: PsiReferenceService,
  final override val treeChangePublisher: PsiTreeChangePublisher,
  final override val elementFactory: PsiElementFactory,
  final override val fileFactory: PsiFileFactory,
  final override val parserFacade: PsiParserFacade,
) : PsiManager {
  private val disposed = AtomicBoolean(false)

  init {
    require(workspaceId.isNotBlank())
  }

  final override fun isDisposed(): Boolean = disposed.get()

  protected fun checkActive() {
    check(!isDisposed()) { "PSI manager for workspace $workspaceId is disposed" }
  }

  final override suspend fun findFile(path: String): PsiFileSystemItem? {
    checkActive()
    require(path.isNotBlank())
    return fileSystem.findByPath(path)
  }

  final override suspend fun findPsiFile(path: String): PsiFile? {
    checkActive()
    val item = fileSystem.findByPath(path) as? PsiSourceFile ?: return null
    val languageFile = item.openLanguageFile()
    return documentManager.getFile(languageFile.snapshot, languageFile)
  }

  final override suspend fun findPsiFile(documentId: DocumentId): PsiFile? {
    checkActive()
    return documentManager.cachedFile(documentId)
  }

  final override fun subscribeTreeChanges(
    documentId: DocumentId?,
    listener: PsiTreeChangeListener,
  ): PsiTreeChangeSubscription {
    checkActive()
    return treeChangePublisher.subscribe(documentId, listener)
  }

  final override fun close() {
    if (disposed.compareAndSet(false, true)) {
      onDispose()
    }
  }

  protected abstract fun onDispose()
}

/** Immutable key for caches that must be invalidated on frontend or document revision changes. */
data class PsiManagerCacheKey(
  val workspaceId: String,
  val fileIdentity: LanguageFileIdentity,
) {
  init {
    require(workspaceId.isNotBlank())
  }
}
