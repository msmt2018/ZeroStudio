package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.language.psi.stubs.DefaultPsiDocumentStubLifecycle
import com.zerostudio.idea.editor.language.psi.stubs.DefaultPsiStubIndex
import com.zerostudio.idea.editor.language.psi.stubs.PsiStubIndexCoordinator
import com.zerostudio.idea.editor.language.psi.stubs.PsiStubPersistenceStore
import com.zerostudio.idea.editor.language.psi.stubs.PsiStubTreeFactory
import com.zerostudio.idea.editor.language.psi.stubs.DefaultPsiStubTreeMaterializer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Workspace-scoped composition root for the language-neutral PSI services.
 *
 * This container owns its registrars, modification tracker and search registry. The persistence
 * store is borrowed because its filesystem location and lifetime belong to the workspace host.
 * The stub index is in-memory and is rebuilt from [stubCoordinator] when a workspace is opened.
 */
class DefaultPsiRuntimeServices(
  textProvider: (PsiFile) -> PsiTextProvider?,
  fileSystemItem: (PsiFile) -> PsiFileSystemItem? = { null },
  persistenceStore: PsiStubPersistenceStore,
  resolveCandidateProvider: PsiResolveCandidateProvider? = null,
  onReferenceProviderFailure: (providerId: String, error: Throwable) -> Unit = { _, _ -> },
  maxVisitedElementsPerSearch: Int = 1_000_000,
  injectionTextProvider: (PsiLanguageInjectionHost) -> PsiTextProvider? = { null },
) : AutoCloseable {
  val referenceRegistrar = DefaultPsiReferenceRegistrar()
  val referenceService = DefaultPsiReferenceService(
    registrar = referenceRegistrar,
    onFailure = onReferenceProviderFailure,
  )
  val resolveHelper = DefaultPsiResolveHelper(resolveCandidateProvider)
  val packageManager = DefaultPsiPackageManager()
  val modificationTracker = DefaultPsiModificationTracker()
  val searchService = DefaultPsiSearchService(
    referenceService = referenceService,
    textProvider = textProvider,
    fileSystemItem = fileSystemItem,
    maxVisitedElementsPerSearch = maxVisitedElementsPerSearch,
  )
  val stubElementTypes = DefaultPsiStubElementTypeRegistry()
  val stubMaterializer = DefaultPsiStubTreeMaterializer(stubElementTypes)
  val stubIndex = DefaultPsiStubIndex()
  val stubCoordinator = PsiStubIndexCoordinator(stubIndex, persistenceStore)

  val languageInjectionProviders = DefaultPsiLanguageInjectionProviderRegistry()
  val languageInjectionService = DefaultPsiLanguageInjectionService(
    registry = languageInjectionProviders,
    textProvider = injectionTextProvider,
  )

  private val closed = AtomicBoolean(false)

  fun checkActive() {
    check(!closed.get()) { "PSI runtime services are closed" }
  }

  fun createDocumentStubLifecycle(
    treeFactory: PsiStubTreeFactory,
  ): PsiDocumentStubLifecycle {
    checkActive()
    return DefaultPsiDocumentStubLifecycle(treeFactory, stubCoordinator)
  }

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    var failure: Throwable? = null

    fun closeService(action: () -> Unit) {
      try {
        action()
      } catch (error: Throwable) {
        val first = failure
        if (first == null) failure = error
        else if (first !== error) first.addSuppressed(error)
      }
    }

    closeService(languageInjectionProviders::close)
    closeService(searchService::close)
    closeService(modificationTracker::close)
    closeService(packageManager::close)
    closeService(referenceRegistrar::close)
    failure?.let { throw it }
  }
}
