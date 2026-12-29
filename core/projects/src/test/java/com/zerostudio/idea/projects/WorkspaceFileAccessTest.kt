package com.zerostudio.idea.projects

import io.mockk.every
import io.mockk.mockk
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceFileAccessTest {
  @Test
  fun listsDirectoriesAndFilesWhileSkippingGeneratedTrees() {
    val root = Files.createTempDirectory("workspace-access")
    try {
      Files.createDirectories(root.resolve("src/main/kotlin"))
      Files.createDirectories(root.resolve("build/generated"))
      Files.writeString(root.resolve("src/main/kotlin/App.kt"), "class App")
      Files.writeString(root.resolve("build/generated/Generated.kt"), "class Generated")

      val listing = access(root).listDirectory(
        limits = WorkspaceFileAccessLimits(maxDepth = 3, maxEntries = 50),
      )

      assertTrue(listing.entries.any { it.relativePath == "src" && it.kind == WorkspaceFileEntry.Kind.DIRECTORY })
      assertTrue(listing.entries.any { it.relativePath == "src/main/kotlin/App.kt" })
      assertFalse(listing.entries.any { it.relativePath.startsWith("build/") })
      assertFalse(listing.truncated)
    } finally {
      root.toFile().deleteRecursively()
    }
  }

  @Test
  fun readsUtf8TextAndRejectsFilesAboveLimit() {
    val root = Files.createTempDirectory("workspace-access")
    try {
      Files.writeString(root.resolve("README.md"), "ZeroStudio 工作区")
      Files.writeString(root.resolve("large.txt"), "0123456789")

      val result = access(root).readTextFile("README.md", maxBytes = 128)
      assertEquals("ZeroStudio 工作区", result.text)
      assertEquals("README.md", result.relativePath)
      assertFalse(result.fromActiveEditor)

      val failure = assertThrows(WorkspaceFileAccessException::class.java) {
        access(root).readTextFile("large.txt", maxBytes = 4)
      }
      assertEquals(WorkspaceFileAccessException.Code.FILE_TOO_LARGE, failure.code)
    } finally {
      root.toFile().deleteRecursively()
    }
  }

  @Test
  fun searchFindsNonJavaFilesWithinBudgets() {
    val root = Files.createTempDirectory("workspace-access")
    try {
      Files.createDirectories(root.resolve("config"))
      Files.writeString(root.resolve("config/settings.toml"), "theme = \"dark\"\nproject = \"ZeroStudio\"")
      Files.writeString(root.resolve("notes.md"), "ZeroStudio workspace")

      val result = access(root).searchText(
        query = "zerostudio",
        limits = WorkspaceFileAccessLimits(
          maxSearchFiles = 10,
          maxSearchFileBytes = 1_024,
          maxSearchTotalBytes = 4_096,
          maxSearchResults = 10,
        ),
      )

      assertEquals(2, result.matches.size)
      assertTrue(result.matches.any { it.relativePath == "notes.md" })
      assertTrue(result.matches.any { it.relativePath == "config/settings.toml" })
    } finally {
      root.toFile().deleteRecursively()
    }
  }

  @Test
  fun rejectsTraversalAndSymlinksOutsideWorkspace() {
    val root = Files.createTempDirectory("workspace-access")
    val outside = Files.createTempFile("workspace-outside", ".txt")
    try {
      val fileAccess = access(root)
      val traversal = assertThrows(WorkspaceFileAccessException::class.java) {
        fileAccess.readTextFile("../${outside.fileName}")
      }
      assertEquals(WorkspaceFileAccessException.Code.INVALID_PATH, traversal.code)

      try {
        Files.createSymbolicLink(root.resolve("escape.txt"), outside)
        val symlink = assertThrows(WorkspaceFileAccessException::class.java) {
          fileAccess.readTextFile("escape.txt")
        }
        assertEquals(WorkspaceFileAccessException.Code.PATH_OUTSIDE_WORKSPACE, symlink.code)
      } catch (_: UnsupportedOperationException) {
        // The platform does not support symbolic links in this test environment.
      } catch (_: java.nio.file.FileSystemException) {
        // The test user does not have permission to create symbolic links.
      }
    } finally {
      root.toFile().deleteRecursively()
      Files.deleteIfExists(outside)
    }
  }

  private fun access(root: java.nio.file.Path): IWorkspaceFileAccess {
    val workspace = mockk<IWorkspace>()
    every { workspace.getProjectDir() } returns root.toFile()
    return DefaultWorkspaceFileAccess(workspace)
  }
}
