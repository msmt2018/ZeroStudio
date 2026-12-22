package com.zerostudio.idea.editor.language.psi

import java.util.concurrent.ConcurrentHashMap

/**
 * Project-aware language substitution engine. The first non-null candidate wins. Language.ANY
 * is rejected, injected/non-physical files are not reparsed, and a transition from a previously
 * selected language schedules a version-safe host reparse.
 */
class LanguageSubstitutors {
  private data class FileKey(val projectId: String, val fileId: String)
  private val selected = ConcurrentHashMap<FileKey, PsiLanguage>()

  fun register(
    project: PsiProject,
    originalLanguage: PsiLanguage,
    id: String,
    substitutor: LanguageSubstitutor,
    priority: Int = 0,
  ): AutoCloseable = project.extensionRegistry.register(
    id, LanguageSubstitutorRegistration(originalLanguage.id, substitutor), priority,
  )

  fun substituteLanguage(
    originalLanguage: PsiLanguage,
    file: PsiVirtualFile,
    project: PsiProject,
  ): PsiLanguage {
    check(!project.isDisposed) { "Project is disposed" }
    val candidates = project.extensionRegistry.extensions(
      LanguageSubstitutorRegistration::class.java, project,
    )
    for (entry in candidates) {
      if (entry.originalLanguageId != originalLanguage.id) continue
      val candidate = entry.substitutor.getLanguage(file, project) ?: continue
      if (candidate.isAny) continue
      if (candidate.isSameLanguage(originalLanguage)) {
        clearSelection(file, project)
        return originalLanguage
      }
      recordSelection(file, project, originalLanguage, candidate)
      return candidate
    }
    return originalLanguage
  }

  fun cancelReparsing(file: PsiVirtualFile, project: PsiProject) {
    project.reparseScheduler.cancel(file)
  }

  fun clearSelection(file: PsiVirtualFile, project: PsiProject) {
    file.stableId?.let { selected.remove(FileKey(project.stableId, it)) }
  }

  private fun recordSelection(
    file: PsiVirtualFile,
    project: PsiProject,
    original: PsiLanguage,
    candidate: PsiLanguage,
  ) {
    val stableId = file.stableId ?: return
    val key = FileKey(project.stableId, stableId)
    val previous = selected.put(key, candidate)
    // The first substitution is used for initial PSI creation and does not require reparsing.
    if (previous != null && !previous.isSameLanguage(candidate) && file.isValid) {
      project.reparseScheduler.schedule(file, previous, candidate)
    }
  }

  private data class LanguageSubstitutorRegistration(
    val originalLanguageId: String,
    val substitutor: LanguageSubstitutor,
  )
}
