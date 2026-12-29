package com.zerostudio.idea.projects

/**
 * Bounded file access for the currently opened Gradle workspace.
 *
 * This is the authoritative project-model file-access API. Consumers such as AI tools must
 * adapt this API rather than maintaining independent project scanners or path policies.
 */
interface IWorkspaceFileAccess {
  fun listDirectory(
    relativePath: String = "",
    limits: WorkspaceFileAccessLimits = WorkspaceFileAccessLimits(),
  ): WorkspaceDirectoryListing

  fun readTextFile(
    relativePath: String,
    maxBytes: Int = WorkspaceFileAccessLimits().maxFileBytes,
  ): WorkspaceFileContent

  fun searchText(
    query: String,
    relativePath: String = "",
    limits: WorkspaceFileAccessLimits = WorkspaceFileAccessLimits(),
    ignoreCase: Boolean = true,
  ): WorkspaceTextSearchResult
}
