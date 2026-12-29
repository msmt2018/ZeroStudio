package com.zerostudio.idea.projects

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale

/**
 * NIO-backed implementation owned by core/projects. It is deliberately independent from
 * Java-only source indexes and covers ordinary project files, resources and configuration.
 */
class DefaultWorkspaceFileAccess(
  private val workspace: IWorkspace,
  private val filter: WorkspaceFileFilter = DefaultWorkspaceFileFilter,
) : IWorkspaceFileAccess {
  private val root: Path by lazy(LazyThreadSafetyMode.PUBLICATION) {
    workspace.getProjectDir().canonicalFile.toPath().toRealPath()
  }

  override fun listDirectory(
    relativePath: String,
    limits: WorkspaceFileAccessLimits,
  ): WorkspaceDirectoryListing {
    val directory = resolveExisting(relativePath)
    if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
      throw accessError(WorkspaceFileAccessException.Code.NOT_A_DIRECTORY, "Path is not a directory")
    }
    val entries = ArrayList<WorkspaceFileEntry>(minOf(limits.maxEntries, 128))
    var truncated = false
    val visitor = object : SimpleFileVisitor<Path>() {
      override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
        if (dir != directory && !filter.shouldInclude(root.relativize(dir), true)) {
          return FileVisitResult.SKIP_SUBTREE
        }
        val depth = directory.relativize(dir).nameCount
        if (depth > limits.maxDepth) return FileVisitResult.SKIP_SUBTREE
        if (dir != directory) {
          if (entries.size >= limits.maxEntries) {
            truncated = true
            return FileVisitResult.TERMINATE
          }
          entries += WorkspaceFileEntry(
            name = dir.fileName?.toString() ?: dir.toString(),
            relativePath = relative(dir),
            kind = WorkspaceFileEntry.Kind.DIRECTORY,
            sizeBytes = null,
            modifiedEpochMillis = attrs.lastModifiedTime().toMillis(),
          )
        }
        return FileVisitResult.CONTINUE
      }

      override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
        if (!filter.shouldInclude(root.relativize(file), false)) return FileVisitResult.CONTINUE
        if (entries.size >= limits.maxEntries) {
          truncated = true
          return FileVisitResult.TERMINATE
        }
        val kind = if (attrs.isDirectory) WorkspaceFileEntry.Kind.DIRECTORY else WorkspaceFileEntry.Kind.FILE
        entries += WorkspaceFileEntry(
          name = file.fileName?.toString() ?: file.toString(),
          relativePath = relative(file),
          kind = kind,
          sizeBytes = if (attrs.isRegularFile) attrs.size() else null,
          modifiedEpochMillis = attrs.lastModifiedTime().toMillis(),
        )
        return FileVisitResult.CONTINUE
      }

      override fun visitFileFailed(file: Path, exc: java.io.IOException): FileVisitResult {
        if (exc is java.nio.file.AccessDeniedException) return FileVisitResult.CONTINUE
        throw exc
      }
    }
    try {
      Files.walkFileTree(directory, emptySet(), limits.maxDepth + 1, visitor)
    } catch (failure: java.io.IOException) {
      throw accessError(WorkspaceFileAccessException.Code.ACCESS_DENIED, "Unable to list workspace directory", failure)
    }
    return WorkspaceDirectoryListing(relative(directory), entries.sortedBy { it.relativePath.lowercase(Locale.ROOT) }, truncated)
  }

  override fun readTextFile(relativePath: String, maxBytes: Int): WorkspaceFileContent {
    require(maxBytes in 1..16 * 1024 * 1024)
    val file = resolveExisting(relativePath)
    if (!Files.isRegularFile(file)) {
      throw accessError(WorkspaceFileAccessException.Code.NOT_A_FILE, "Path is not a regular file")
    }
    val active = FileManager.isActive(file)
    val bytes = try {
      FileManager.getInputStream(file).use { input ->
        val output = ByteArrayOutputStream(minOf(maxBytes, 16 * 1024))
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
          val count = input.read(buffer)
          if (count < 0) break
          total += count
          if (total > maxBytes) {
            throw accessError(WorkspaceFileAccessException.Code.FILE_TOO_LARGE, "File exceeds read limit")
          }
          output.write(buffer, 0, count)
        }
        output.toByteArray()
      }
    } catch (failure: WorkspaceFileAccessException) {
      throw failure
    } catch (failure: SecurityException) {
      throw accessError(WorkspaceFileAccessException.Code.ACCESS_DENIED, "Unable to read workspace file", failure)
    } catch (failure: java.io.IOException) {
      throw accessError(WorkspaceFileAccessException.Code.ACCESS_DENIED, "Unable to read workspace file", failure)
    }
    val text = try {
      StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString()
    } catch (failure: CharacterCodingException) {
      throw accessError(WorkspaceFileAccessException.Code.INVALID_UTF8, "File is not valid UTF-8", failure)
    }
    return WorkspaceFileContent(relative(file), text, bytes.size, active)
  }

  override fun searchText(
    query: String,
    relativePath: String,
    limits: WorkspaceFileAccessLimits,
    ignoreCase: Boolean,
  ): WorkspaceTextSearchResult {
    if (query.isBlank() || query.length > 512 || '\u0000' in query) {
      throw accessError(WorkspaceFileAccessException.Code.INVALID_QUERY, "Search query is empty or too long")
    }
    val start = resolveExisting(relativePath)
    if (!Files.isDirectory(start)) {
      throw accessError(WorkspaceFileAccessException.Code.NOT_A_DIRECTORY, "Search path is not a directory")
    }
    val needle = if (ignoreCase) query.lowercase(Locale.ROOT) else query
    val matches = ArrayList<WorkspaceTextMatch>(minOf(limits.maxSearchResults, 128))
    var scannedFiles = 0
    var scannedBytes = 0L
    var truncated = false
    val visitor = object : SimpleFileVisitor<Path>() {
      override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
        if (dir != start && !filter.shouldInclude(root.relativize(dir), true)) return FileVisitResult.SKIP_SUBTREE
        return FileVisitResult.CONTINUE
      }

      override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
        if (!attrs.isRegularFile || !filter.shouldInclude(root.relativize(file), false)) return FileVisitResult.CONTINUE
        if (scannedFiles >= limits.maxSearchFiles || scannedBytes >= limits.maxSearchTotalBytes ||
          matches.size >= limits.maxSearchResults
        ) {
          truncated = true
          return FileVisitResult.TERMINATE
        }
        scannedFiles++
        val budget = minOf(
          limits.maxSearchFileBytes.toLong(),
          limits.maxSearchTotalBytes - scannedBytes,
        ).toInt()
        val content = try {
          readTextFile(relative(file), budget)
        } catch (failure: WorkspaceFileAccessException) {
          if (failure.code == WorkspaceFileAccessException.Code.FILE_TOO_LARGE ||
            failure.code == WorkspaceFileAccessException.Code.INVALID_UTF8
          ) {
            scannedBytes += budget
            truncated = true
            return FileVisitResult.CONTINUE
          }
          throw failure
        }
        scannedBytes += content.byteLength
        content.text.lineSequence().forEachIndexed { index, line ->
          val candidate = if (ignoreCase) line.lowercase(Locale.ROOT) else line
          if (candidate.contains(needle) && matches.size < limits.maxSearchResults) {
            matches += WorkspaceTextMatch(relative(file), index + 1, line.take(1_000))
          }
        }
        return FileVisitResult.CONTINUE
      }
    }
    try {
      Files.walkFileTree(start, emptySet(), limits.maxDepth + 1, visitor)
    } catch (failure: java.io.IOException) {
      throw accessError(WorkspaceFileAccessException.Code.ACCESS_DENIED, "Unable to search workspace files", failure)
    }
    return WorkspaceTextSearchResult(query, matches, scannedFiles, scannedBytes, truncated || matches.size >= limits.maxSearchResults)
  }

  private fun resolveExisting(relativePath: String): Path {
    if (relativePath.length > 4_096 || '\u0000' in relativePath) {
      throw accessError(WorkspaceFileAccessException.Code.INVALID_PATH, "Invalid workspace-relative path")
    }
    val supplied = Paths.get(relativePath.ifEmpty { "." })
    if (supplied.isAbsolute || supplied.any { it.toString() == ".." }) {
      throw accessError(WorkspaceFileAccessException.Code.INVALID_PATH, "Path must be workspace-relative")
    }
    val candidate = root.resolve(supplied).normalize()
    if (!candidate.startsWith(root)) {
      throw accessError(WorkspaceFileAccessException.Code.PATH_OUTSIDE_WORKSPACE, "Path escapes workspace")
    }
    val real = try {
      candidate.toRealPath()
    } catch (failure: java.nio.file.NoSuchFileException) {
      throw accessError(WorkspaceFileAccessException.Code.PATH_NOT_FOUND, "Workspace path does not exist", failure)
    } catch (failure: SecurityException) {
      throw accessError(WorkspaceFileAccessException.Code.ACCESS_DENIED, "Workspace path is inaccessible", failure)
    }
    if (!real.startsWith(root)) {
      throw accessError(WorkspaceFileAccessException.Code.PATH_OUTSIDE_WORKSPACE, "Symlink escapes workspace")
    }
    return real
  }

  private fun relative(path: Path): String =
    root.relativize(path.toAbsolutePath().normalize()).toString().replace(path.fileSystem.separator, "/")

  private fun accessError(
    code: WorkspaceFileAccessException.Code,
    message: String,
    cause: Throwable? = null,
  ) = WorkspaceFileAccessException(code, message, cause)

  private object DefaultWorkspaceFileFilter : WorkspaceFileFilter {
    private val ignored = setOf(
      ".git", ".gradle", ".idea", ".kotlin", "build", "node_modules", "target",
      "dist", ".venv", "venv", "vendor", ".cache",
    )

    override fun shouldInclude(path: Path, isDirectory: Boolean): Boolean =
      path.none { it.toString() in ignored }
  }
}
