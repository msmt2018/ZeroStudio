package com.zerostudio.idea.editor.language.psi

/**
 * Coordinates one physical/logical VFS file with its language-specific PSI roots.
 * Implementations must not own a second authoritative text copy: contents are a view over the
 * ZeroStudio document snapshot/parse window supplied by the host runtime.
 */
interface FileViewProvider {
  val manager: PsiManager
  val document: com.zerostudio.idea.editor.api.document.EditorDocument?
  val contents: CharSequence
  val virtualFile: PsiVirtualFile
  val baseLanguage: PsiLanguage
  val languages: Set<PsiLanguage>
  val modificationStamp: Long
  val fileType: PsiFileType

  /** Latest bounded parse result, if the provider has published one for its current document version. */
  val latestParseResult: VersionedPsiParseCoordinator.ParseResult? get() = null

  /** Lazily creates an AST-backed PSI root without materializing the complete document. */
  fun getAstRoot(language: PsiLanguage = baseLanguage): PsiAstElement? {
    val result = latestParseResult ?: return null
    if (result.documentId != virtualFile.stableId && result.documentId != virtualFile.uri.toString()) return null
    if (result.sourceWindow == null) return null
    if (result.documentVersion < 0L) return null
    val definition = languages.firstOrNull { it.isSameLanguage(language) } ?: return null
    if (!definition.isSameLanguage(language)) return null
    return PsiAstElement.create(
      project = manager.project,
      tree = PsiAstTree(result.root, result.sourceWindow),
      validity = { !manager.project.isDisposed && virtualFile.isValid && modificationStamp >= 0L },
    )
  }

  fun hasLanguage(language: PsiLanguage): Boolean = language in languages
  fun getPsi(language: PsiLanguage): PsiFile?
  fun getAllFiles(): List<PsiFile>
  fun isEventSystemEnabled(): Boolean
  fun isPhysical(): Boolean
  fun supportsSendingPsiEvents(): Boolean = isEventSystemEnabled()
  fun correspondsToRealFile(): Boolean = isPhysical()
  fun supportsIncrementalReparse(rootLanguage: PsiLanguage): Boolean
  fun rootChanged(psiFile: PsiFile)
  fun beforeContentsSynchronized()
  fun contentsSynchronized()
  fun findElementAt(offset: Int): PsiElement?
  fun findReferenceAt(offset: Int): PsiReference?
  fun findElementAt(offset: Int, language: PsiLanguage): PsiElement?
  fun findReferenceAt(offset: Int, language: PsiLanguage): PsiReference?
  fun createCopy(copy: PsiVirtualFile): FileViewProvider
  fun getStubBindingRoot(): PsiFile
  fun clone(): FileViewProvider = createCopy(virtualFile)
}
