package com.zerostudio.idea.editor.language.psi

import java.net.URI

/** Project boundary owned by ZeroStudio; implementations must not wrap an IntelliJ Project. */
interface PsiProject {
  val stableId: String
  val isDisposed: Boolean
  val extensionRegistry: PsiExtensionRegistry
  val navigationService: PsiNavigationService
  val reparseScheduler: PsiReparseScheduler
  val filePropertyStore: PsiFilePropertyStore
}

/** A VFS identity. URI may be content://, file://, or another provider URI; it is not a path. */
interface PsiVirtualFile {
  val stableId: String?
  val uri: URI
  val name: String
  val isValid: Boolean
  val isWritable: Boolean
  val isDirectory: Boolean
  val modificationStamp: Long
  val parent: PsiVirtualFile?
  fun listChildren(): List<PsiVirtualFile>
  fun findChild(name: String): PsiVirtualFile?
  fun createDirectory(name: String): PsiVirtualFile
  fun createFile(name: String, initialText: CharSequence = ""): PsiVirtualFile
  fun delete()
  fun rename(newName: String)
  fun copyTo(targetDirectory: PsiVirtualFile, newName: String): PsiVirtualFile
}

/** Stable language identity, independent of file extension and parser implementation. */
data class PsiLanguage(val id: String, val displayName: String = id, val isAny: Boolean = false) {
  init { require(id.isNotBlank()); require(displayName.isNotBlank()) }
  fun isSameLanguage(other: PsiLanguage): Boolean = id == other.id
  companion object { @JvmField val ANY = PsiLanguage("ANY", "Any", true) }
}

interface PsiFileType {
  val id: String
  val isBinary: Boolean
}

interface PsiManager {
  val project: PsiProject
  fun findFile(file: PsiVirtualFile): PsiFile?
  fun findDirectory(file: PsiVirtualFile): PsiDirectory?
  fun findViewProvider(file: PsiVirtualFile): FileViewProvider?
}

interface PsiElement {
  val project: PsiProject
  val text: CharSequence
  val textRange: PsiTextRange
  val isValid: Boolean
  val parent: PsiElement? get() = null
  val children: List<PsiElement> get() = emptyList()
  val containingFile: PsiFile? get() = parent?.containingFile
  val textOffset: Int get() = textRange.startOffset
  val textLength: Int get() = text.length
  fun getNavigationElement(): PsiElement = this
  fun getReferences(): Array<PsiReference> = EMPTY_REFERENCES
  fun findReferenceAt(offsetInElement: Int): PsiReference? =
    getReferences().firstOrNull { it.rangeInElement.contains(offsetInElement) }
  fun replaceText(range: PsiTextRange, newText: String): PsiElement
  fun accept(visitor: PsiElementVisitor) = visitor.visitElement(this)

  companion object { @JvmField val EMPTY_REFERENCES: Array<PsiReference> = emptyArray() }
}

interface PsiNamedElement : PsiElement {
  val name: String
  fun setName(newName: String): PsiElement
}

interface PsiFileSystemItem : PsiNamedElement {
  val virtualFile: PsiVirtualFile
  val parentDirectory: PsiDirectory?
  val isWritable: Boolean
  override val name: String get() = virtualFile.name
}

interface PsiFile : PsiFileSystemItem {
  val language: PsiLanguage
  val fileType: PsiFileType
  val viewProvider: FileViewProvider?
  override val parentDirectory: PsiDirectory? get() = virtualFile.parent?.let { projectPsiManager().findDirectory(it) }
  fun projectPsiManager(): PsiManager
  override fun setName(newName: String): PsiElement
  companion object { @JvmField val EMPTY_ARRAY: Array<PsiFile> = emptyArray() }
}

interface PsiReference {
  val element: PsiElement
  val rangeInElement: PsiTextRange
  fun resolve(): PsiElement?
  fun isReferenceTo(element: PsiElement): Boolean = resolve() == element
}

interface ResolveResult {
  val element: PsiElement?
  val isValidResult: Boolean
}

interface PsiElementVisitor {
  fun visitElement(element: PsiElement) {}
}

interface PsiLanguageInjectionHost : PsiElement

interface PsiNavigationService {
  fun canNavigate(element: PsiElement): Boolean
  fun navigate(element: PsiElement, offset: Int, requestFocus: Boolean)
}

interface PsiReparseScheduler {
  fun schedule(file: PsiVirtualFile, previousLanguage: PsiLanguage, newLanguage: PsiLanguage)
  fun cancel(file: PsiVirtualFile)
}

interface PsiFilePropertyStore {
  fun read(fileStableId: String, propertyId: String, schemaVersion: Int): ByteArray?
  fun write(fileStableId: String, propertyId: String, schemaVersion: Int, value: ByteArray): Boolean
  fun remove(fileStableId: String, propertyId: String)
}

interface PsiSearchScope {
  fun contains(file: PsiVirtualFile): Boolean
}

interface PsiFileSystemItemProvider {
  fun findFile(file: PsiVirtualFile): PsiFile?
  fun findDirectory(file: PsiVirtualFile): PsiDirectory?
}

/** Explicit checked failure used by PSI mutations; callers can distinguish it from I/O failure. */
class PsiIncorrectOperationException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

class PsiInvalidElementException(message: String) : IllegalStateException(message)
