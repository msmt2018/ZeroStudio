package com.zerostudio.idea.editor.language.psi.runtime;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

/** Durable project/file language override state. */
public interface LanguageSubstitutionStateStore {
  String getLanguageId(Project project, VirtualFile file);

  /** Atomically changes the value only when the current value equals expectedLanguageId. */
  boolean compareAndSetLanguageId(
      Project project, VirtualFile file, String expectedLanguageId, String newLanguageId);

  boolean clear(Project project, VirtualFile file, String expectedLanguageId);
}
