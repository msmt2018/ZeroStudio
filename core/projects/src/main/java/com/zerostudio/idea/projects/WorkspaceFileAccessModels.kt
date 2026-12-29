package com.zerostudio.idea.projects

import java.nio.file.Path

/** Limits applied to a single workspace file-access operation. */
data class WorkspaceFileAccessLimits(
  val maxDepth: Int = 4,
  val maxEntries: Int = 200,
  val maxFileBytes: Int = 256 * 1024,
  val maxSearchFiles: Int = 500,
  val maxSearchFileBytes: Int = 64 * 1024,
  val maxSearchTotalBytes: Long = 8L * 1024L * 1024L,
  val maxSearchResults: Int = 100,
) {
  init {
    require(maxDepth in 0..32)
    require(maxEntries in 1..10_000)
    require(maxFileBytes in 1..16 * 1024 * 1024)
    require(maxSearchFiles in 1..20_000)
    require(maxSearchFileBytes in 1..4 * 1024 * 1024)
    require(maxSearchTotalBytes in 1L..256L * 1024L * 1024L)
    require(maxSearchResults in 1..10_000)
  }
}

data class WorkspaceFileEntry(
  val name: String,
  val relativePath: String,
  val kind: Kind,
  val sizeBytes: Long?,
  val modifiedEpochMillis: Long?,
) {
  enum class Kind { DIRECTORY, FILE }
}

data class WorkspaceDirectoryListing(
  val relativePath: String,
  val entries: List<WorkspaceFileEntry>,
  val truncated: Boolean,
)

data class WorkspaceFileContent(
  val relativePath: String,
  val text: String,
  val byteLength: Int,
  val fromActiveEditor: Boolean,
)

data class WorkspaceTextMatch(
  val relativePath: String,
  val lineNumber: Int,
  val preview: String,
)

data class WorkspaceTextSearchResult(
  val query: String,
  val matches: List<WorkspaceTextMatch>,
  val scannedFiles: Int,
  val scannedBytes: Long,
  val truncated: Boolean,
)

/** Allows hosts to add or remove workspace-relative directory/file exclusions. */
fun interface WorkspaceFileFilter {
  fun shouldInclude(path: Path, isDirectory: Boolean): Boolean
}

class WorkspaceFileAccessException(
  val code: Code,
  message: String,
  cause: Throwable? = null,
) : IOExceptionWithCode(message, cause) {
  enum class Code {
    INVALID_PATH,
    PATH_OUTSIDE_WORKSPACE,
    PATH_NOT_FOUND,
    NOT_A_DIRECTORY,
    NOT_A_FILE,
    ACCESS_DENIED,
    FILE_TOO_LARGE,
    INVALID_UTF8,
    INVALID_QUERY,
  }
}

open class IOExceptionWithCode(message: String, cause: Throwable?) :
  java.io.IOException(message, cause)
