package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.api.LanguageStructureSnapshot

/** Multi-language view over one physical source document. */
interface PsiFileViewProvider : AutoCloseable {
  val physicalFile: PsiSourceFile?
  val baseLanguageId: String
  val basePsi: PsiFile
  val languages: Set<String>
  val isEventSystemEnabled: Boolean

  fun psi(languageId: String): PsiFile?
  fun snapshot(languageId: String): LanguageStructureSnapshot?
  fun identity(languageId: String): LanguageFileIdentity?

  override fun close()
}

/** Immutable provider for a single parsed language view. */
class SingleLanguagePsiFileViewProvider(
  override val physicalFile: PsiSourceFile?,
  override val baseLanguageId: String,
  override val basePsi: PsiFile,
  override val isEventSystemEnabled: Boolean = true,
) : PsiFileViewProvider {
  private var closed = false

  init {
    require(baseLanguageId.isNotBlank())
    require(basePsi.identity.languageId == baseLanguageId)
  }

  override val languages: Set<String>
    get() {
      check(!closed)
      return setOf(baseLanguageId)
    }

  override fun psi(languageId: String): PsiFile? {
    check(!closed)
    return if (languageId == baseLanguageId) basePsi else null
  }

  override fun snapshot(languageId: String): LanguageStructureSnapshot? =
    psi(languageId)?.snapshot

  override fun identity(languageId: String): LanguageFileIdentity? =
    psi(languageId)?.identity

  override fun close() {
    if (!closed) {
      closed = true
      basePsi.snapshot.close()
    }
  }
}
