package com.intellij.psi;

import com.intellij.lang.Language;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

/** Selects an alternate parser language for one file in one project. */
public abstract class LanguageSubstitutor {
  public abstract Language getLanguage(VirtualFile file, Project project);
}
