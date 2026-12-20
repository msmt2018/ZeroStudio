package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.language.api.LanguageFile

/** Stable project-independent file identity. Paths are normalized by the owning workspace provider. */
@JvmInline
value class PsiFileId(val value: String) {
  init { require(value.isNotBlank()) }
}

data class PsiFileMetadata(
  val id: PsiFileId,
  val name: String,
  val path: String,
  val isDirectory: Boolean,
  val isWritable: Boolean,
  val byteLength: Long? = null,
  val contentRevision: String? = null,
) {
  init {
    require(name.isNotBlank())
    require(path.isNotBlank())
    require(byteLength == null || byteLength >= 0L)
  }
}

/** File and directory abstraction replacing VirtualFile/PsiFileSystemItem. */
interface PsiFileSystemItem {
  val metadata: PsiFileMetadata
  val parent: PsiDirectory?
  val isDirectory: Boolean get() = metadata.isDirectory
  val name: String get() = metadata.name
  val path: String get() = metadata.path
  val isWritable: Boolean get() = metadata.isWritable
}

/** A source file can be opened as a versioned language input. */
interface PsiSourceFile : PsiFileSystemItem {
  suspend fun openLanguageFile(): LanguageFile
}

/** Bounded directory listing; implementations must not materialize an entire large tree. */
data class PsiDirectoryPage(
  val items: List<PsiFileSystemItem>,
  val nextOffset: String?,
  val isComplete: Boolean,
) {
  init {
    require(items.map { it.metadata.id }.distinct().size == items.size)
    require(isComplete || nextOffset != null)
  }
}

interface PsiDirectory : PsiFileSystemItem {
  suspend fun listChildren(
    continuation: String? = null,
    pageSize: Int = DEFAULT_PAGE_SIZE,
  ): PsiDirectoryPage

  suspend fun findFile(name: String): PsiSourceFile?
  suspend fun findDirectory(name: String): PsiDirectory?

  companion object {
    const val DEFAULT_PAGE_SIZE: Int = 128
  }
}

/** Resolves paths and stable file IDs within a workspace/project boundary. */
interface PsiFileSystem {
  suspend fun findByPath(path: String): PsiFileSystemItem?
  suspend fun findById(id: PsiFileId): PsiFileSystemItem?
  suspend fun rootDirectories(): List<PsiDirectory>
}

/** File scope is an explicit predicate instead of an IntelliJ GlobalSearchScope dependency. */
fun interface PsiFileScope {
  fun contains(file: PsiFileSystemItem): Boolean
}

suspend fun PsiDirectory.listFiles(
  scope: PsiFileScope? = null,
  pageSize: Int = PsiDirectory.DEFAULT_PAGE_SIZE,
  maxFiles: Int = 10_000,
): List<PsiSourceFile> {
  require(pageSize > 0)
  require(maxFiles > 0)
  val result = ArrayList<PsiSourceFile>()
  var continuation: String? = null
  do {
    val page = listChildren(continuation, pageSize)
    page.items.forEach { item ->
      if (item is PsiSourceFile && (scope == null || scope.contains(item))) {
        check(result.size < maxFiles) { "Directory file listing exceeded maxFiles=$maxFiles" }
        result += item
      }
    }
    continuation = page.nextOffset
  } while (continuation != null)
  return result
}
