package com.zerostudio.idea.editor.language.psi

/**
 * Supplies contextual folders/files for resolving relative file references in a host file.
 * Providers are evaluated in project extension priority order; the first available provider wins.
 */
abstract class FileContextProvider {
  protected abstract fun isAvailable(hostFile: PsiFile): Boolean
  internal fun isApplicable(hostFile: PsiFile): Boolean = isAvailable(hostFile)
  abstract fun getContextFolders(hostFile: PsiFile): Collection<PsiFileSystemItem>
  abstract fun getContextFile(hostFile: PsiFile): PsiFile?

  companion object {
    const val EXTENSION_ID = "com.zerostudio.idea.editor.language.fileContextProvider"

    @JvmStatic fun register(
      project: PsiProject,
      id: String,
      provider: FileContextProvider,
      priority: Int = 0,
    ): AutoCloseable = project.extensionRegistry.register(id, provider, priority)

    @JvmStatic fun getProvider(hostFile: PsiFile): FileContextProvider? =
      hostFile.project.extensionRegistry.extensions(FileContextProvider::class.java, hostFile.project)
        .firstOrNull { !hostFile.project.isDisposed && it.isApplicable(hostFile) }
  }
}
