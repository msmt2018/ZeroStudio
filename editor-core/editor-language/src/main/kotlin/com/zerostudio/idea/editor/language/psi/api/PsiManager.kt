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
  private val languageSubstitutionService: PsiLanguageSubstitutionService? = null,
  fileContextProvider: PsiFileContextProvider? = null,
) : PsiManager {
  private val disposed = AtomicBoolean(false)
  private val resolvedFileContextProvider: PsiFileContextProvider =
    fileContextProvider ?: DefaultPsiFileContextProvider(
      workspaceId = workspaceId,
      projectIds = PsiProjectIdResolver { null },
    )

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
    val substitution = languageSubstitutionService?.substitute(
      context = resolvedFileContextProvider.contextFor(item),
      baseLanguage = languageFile.language,
    )
    val effectiveLanguageFile = substitution?.let { languageFile.copy(language = it.language) }
      ?: languageFile
    return documentManager.getFile(effectiveLanguageFile.snapshot, effectiveLanguageFile)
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
