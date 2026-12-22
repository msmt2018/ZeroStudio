package com.zerostudio.idea.editor.language.psi

/**
 * Concrete directory PSI backed exclusively by the ZeroStudio VFS abstraction. It works with
 * file://, content:// and provider-backed identities without converting a URI to java.io.File.
 */
class VfsPsiDirectory(
  override val project: PsiProject,
  override val virtualFile: PsiVirtualFile,
  private val manager: PsiManager,
) : PsiDirectory {
  init {
    require(virtualFile.isDirectory) { "VfsPsiDirectory requires a directory VFS node" }
    require(manager.project.stableId == project.stableId) { "Manager belongs to another project" }
  }

  override val text: CharSequence get() = virtualFile.name
  override val textRange: PsiTextRange get() = PsiTextRange.from(0, text.length)
  override val isValid: Boolean get() = virtualFile.isValid && virtualFile.isDirectory
  override val parentDirectory: PsiDirectory?
    get() = virtualFile.parent?.let(manager::findDirectory)
  override val parentDirectory: PsiDirectory?
    get() = virtualFile.parent?.let(manager::findDirectory)
  override val isWritable: Boolean get() = isValid && virtualFile.isWritable

  override fun setName(newName: String): PsiElement {
    checkCreateName(newName)
    ensureWritable()
    virtualFile.rename(newName)
    return this
  }

  override fun replaceText(range: PsiTextRange, newText: String): PsiElement =
    throw PsiIncorrectOperationException("A directory has no replaceable text")

  override fun getSubdirectories(): Array<PsiDirectory> {
    ensureValid()
    return virtualFile.listChildren()
      .asSequence()
      .filter { it.isDirectory && it.isValid }
      .mapNotNull(manager::findDirectory)
      .toList()
      .toTypedArray()
      .ifEmpty { PsiDirectory.EMPTY_ARRAY }
  }

  override fun getFiles(): Array<PsiFile> {
    ensureValid()
    return virtualFile.listChildren()
      .asSequence()
      .filter { !it.isDirectory && it.isValid }
      .mapNotNull(manager::findFile)
      .toList()
      .toTypedArray()
      .ifEmpty { PsiFile.EMPTY_ARRAY }
  }

  override fun findSubdirectory(name: String): PsiDirectory? {
    checkCreateName(name)
    ensureValid()
    val child = virtualFile.findChild(name) ?: return null
    if (!child.isValid || !child.isDirectory) return null
    return manager.findDirectory(child)
  }

  override fun findFile(name: String): PsiFile? {
    checkCreateName(name)
    ensureValid()
    val child = virtualFile.findChild(name) ?: return null
    if (!child.isValid || child.isDirectory) return null
    return manager.findFile(child)
  }

  override fun createSubdirectory(name: String): PsiDirectory {
    checkCreateSubdirectory(name)
    val created = virtualFile.createDirectory(name)
    return manager.findDirectory(created)
      ?: throw PsiIncorrectOperationException("VFS created directory but PSI manager could not resolve it")
  }

  override fun checkCreateSubdirectory(name: String) {
    checkCreateName(name)
    ensureWritable()
    if (virtualFile.findChild(name) != null) {
      throw PsiIncorrectOperationException("A child named '$name' already exists")
    }
  }

  override fun createFile(name: String): PsiFile {
    checkCreateFile(name)
    val created = virtualFile.createFile(name)
    return manager.findFile(created)
      ?: throw PsiIncorrectOperationException("VFS created file but PSI manager could not resolve it")
  }

  override fun copyFileFrom(newName: String, originalFile: PsiFile): PsiFile {
    checkCreateFile(newName)
    require(originalFile.isValid) { "Cannot copy an invalid PSI file" }
    val created = originalFile.virtualFile.copyTo(virtualFile, newName)
    return manager.findFile(created)
      ?: throw PsiIncorrectOperationException("VFS copied file but PSI manager could not resolve it")
  }

  override fun checkCreateFile(name: String) {
    checkCreateName(name)
    ensureWritable()
    if (virtualFile.findChild(name) != null) {
      throw PsiIncorrectOperationException("A child named '$name' already exists")
    }
  }

  private fun ensureValid() {
    if (!isValid) throw PsiInvalidElementException("Directory is no longer valid: ${virtualFile.uri}")
  }

  private fun ensureWritable() {
    ensureValid()
    if (!isWritable) throw PsiIncorrectOperationException("Directory is not writable: ${virtualFile.uri}")
  }

  private fun checkCreateName(name: String) {
    require(name.isNotBlank()) { "Name must not be blank" }
    require(name != "." && name != "..") { "Relative directory segments are not valid names" }
    require('/' !in name && '\\' !in name) { "Name must be one VFS path segment" }
  }

  override fun toString(): String = "VfsPsiDirectory(${virtualFile.uri})"
}
