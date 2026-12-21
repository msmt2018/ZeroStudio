package com.zerostudio.idea.editor.language.psi.stubs

import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.psi.api.PsiDocumentStubLifecycle
import com.zerostudio.idea.editor.language.psi.api.PsiFile

/** Builds compact declarations for one committed PSI file; null means no stub representation. */
fun interface PsiStubTreeFactory {
  suspend fun create(file: PsiFile): PsiStubTree?
}

/** Production bridge used by PsiDocumentManager to keep the live and durable stub index aligned. */
class DefaultPsiDocumentStubLifecycle(
  private val treeFactory: PsiStubTreeFactory,
  private val coordinator: PsiStubIndexCoordinator,
) : PsiDocumentStubLifecycle {
  override suspend fun onCommitted(file: PsiFile) {
    val tree = treeFactory.create(file)
    if (tree == null) {
      coordinator.remove(file.identity)
      return
    }
    require(tree.fileIdentity == file.identity) {
      "Stub tree factory returned a tree for a different PSI file revision"
    }
    coordinator.replace(tree)
  }

  override suspend fun onInvalidated(identity: LanguageFileIdentity) {
    coordinator.remove(identity)
  }
}
