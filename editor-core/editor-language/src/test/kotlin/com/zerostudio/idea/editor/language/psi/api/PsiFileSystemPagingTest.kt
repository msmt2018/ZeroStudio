package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.language.api.LanguageFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PsiFileSystemPagingTest {
  @Test
  fun listingStopsOnlyWhenPageIsComplete() = runBlocking {
    val first = sourceFile("first")
    val second = sourceFile("second")
    val directory = TestDirectory(
      pages = mapOf(
        null to PsiDirectoryPage(listOf(first), nextOffset = "page-2", isComplete = false),
        "page-2" to PsiDirectoryPage(listOf(second), nextOffset = null, isComplete = true),
      ),
    )

    val files = directory.listFiles()

    assertEquals(listOf("first", "second"), files.map { it.name })
  }

  @Test
  fun listingRejectsRepeatedContinuationTokens() = runBlocking {
    val directory = TestDirectory(
      pages = mapOf(
        null to PsiDirectoryPage(emptyList(), nextOffset = "same", isComplete = false),
        "same" to PsiDirectoryPage(emptyList(), nextOffset = "same", isComplete = false),
      ),
    )

    assertThrows(IllegalStateException::class.java) {
      runBlocking { directory.listFiles() }
    }
  }

  @Test
  fun listingEnforcesPageBudget() = runBlocking {
    val directory = TestDirectory(
      pages = mapOf(
        null to PsiDirectoryPage(emptyList(), nextOffset = "page-2", isComplete = false),
        "page-2" to PsiDirectoryPage(emptyList(), nextOffset = "page-3", isComplete = false),
      ),
    )

    assertThrows(IllegalStateException::class.java) {
      runBlocking { directory.listFiles(maxPages = 1) }
    }
  }

  @Test
  fun pageRejectsContradictoryCompletionState() {
    assertThrows(IllegalArgumentException::class.java) {
      PsiDirectoryPage(emptyList(), nextOffset = "next", isComplete = true)
    }
    assertThrows(IllegalArgumentException::class.java) {
      PsiDirectoryPage(emptyList(), nextOffset = null, isComplete = false)
    }
  }

  private fun sourceFile(id: String): PsiSourceFile = object : PsiSourceFile {
    override val metadata = PsiFileMetadata(
      id = PsiFileId(id),
      name = id,
      path = "/$id",
      isDirectory = false,
      isWritable = true,
    )
    override val parent: PsiDirectory? = null
    override suspend fun openLanguageFile(): LanguageFile =
      error("Not used by directory listing tests")
  }

  private class TestDirectory(
    private val pages: Map<String?, PsiDirectoryPage>,
  ) : PsiDirectory {
    override val metadata = PsiFileMetadata(
      id = PsiFileId("root"),
      name = "root",
      path = "/",
      isDirectory = true,
      isWritable = false,
    )
    override val parent: PsiDirectory? = null

    override suspend fun listChildren(
      continuation: String?,
      pageSize: Int,
    ): PsiDirectoryPage = pages[continuation]
      ?: error("Unexpected continuation token: $continuation")

    override suspend fun findFile(name: String): PsiSourceFile? = null
    override suspend fun findDirectory(name: String): PsiDirectory? = null
  }
}
