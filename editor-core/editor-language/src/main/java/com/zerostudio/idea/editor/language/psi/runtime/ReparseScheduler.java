package com.zerostudio.idea.editor.language.psi.runtime;

import com.intellij.lang.Language;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

/**
 * Schedules a background reparse for a language transition. Implementations
 * must discard work if the file modification stamp no longer matches the
 * expected stamp and must never publish an older parse generation.
 */
public interface ReparseScheduler {
  void schedule(
      Project project,
      VirtualFile file,
      long expectedModificationStamp,
      Language previousLanguage,
      Language nextLanguage);

  void cancel(VirtualFile file);
}
