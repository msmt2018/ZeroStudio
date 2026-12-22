package com.zerostudio.idea.editor.language.platform.project

import com.zerostudio.idea.editor.language.platform.application.PsiExecutionScheduler
import com.zerostudio.idea.editor.language.psi.PsiDocumentEvents
import com.zerostudio.idea.editor.language.psi.PsiDocumentManager
import com.zerostudio.idea.editor.language.psi.PsiProject
import com.zerostudio.idea.editor.language.psi.DefaultPsiDocumentManager
import java.util.concurrent.atomic.AtomicBoolean

/** Project lifecycle facade backed exclusively by ZeroStudio project services. */
class Project(
  val psiProject: PsiProject,
  val executionScheduler: PsiExecutionScheduler,
  documentManagerFactory: (Project) -> PsiDocumentManager = { DefaultPsiDocumentManager(it) },
) : AutoCloseable {
  private val disposed = AtomicBoolean(false)
  private val managerDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    requireActive()
    documentManagerFactory(this)
  }
  val stableId: String get() = psiProject.stableId
  val isDisposed: Boolean get() = disposed.get() || psiProject.isDisposed
  val documentManager: PsiDocumentManager get() = managerDelegate.value
  fun requireActive() { check(!isDisposed) { "Project is disposed: $stableId" } }

  override fun close() {
    if (!disposed.compareAndSet(false, true)) return
    if (managerDelegate.isInitialized()) managerDelegate.value.close()
    PsiDocumentManager.unregister(this)
    PsiDocumentEvents.disposeProject(psiProject)
  }
}
