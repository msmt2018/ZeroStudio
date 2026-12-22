package com.zerostudio.idea.editor.language.psi

/** VFS-backed directory PSI. Operations are delegated to the project's VFS provider, including SAF. */
interface PsiDirectory : PsiFileSystemItem {
  fun getParentDirectory(): PsiDirectory? = parentDirectory
  fun getSubdirectories(): Array<PsiDirectory>
  fun getFiles(): Array<PsiFile>

  fun getFiles(scope: PsiSearchScope): Array<PsiFile> =
    getFiles().filter { scope.contains(it.virtualFile) }.toTypedArray().ifEmpty { PsiFile.EMPTY_ARRAY }

  fun findSubdirectory(name: String): PsiDirectory?
  fun findFile(name: String): PsiFile?

  fun findFile(name: String, scope: PsiSearchScope): PsiFile? =
    findFile(name)?.takeIf { scope.contains(it.virtualFile) }

  fun createSubdirectory(name: String): PsiDirectory
  fun checkCreateSubdirectory(name: String)
  fun createFile(name: String): PsiFile
  fun copyFileFrom(newName: String, originalFile: PsiFile): PsiFile
  fun checkCreateFile(name: String)

  companion object { @JvmField val EMPTY_ARRAY: Array<PsiDirectory> = emptyArray() }
}
