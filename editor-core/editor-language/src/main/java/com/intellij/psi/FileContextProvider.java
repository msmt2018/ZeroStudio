package com.intellij.psi;

import com.intellij.openapi.project.Project;
import com.zerostudio.idea.editor.language.psi.runtime.PsiExtensionRegistry;

import java.util.Collection;

/**
 * Supplies contextual folders/files for file-reference resolution. Provider
 * discovery uses the ZeroStudio project extension registry.
 */
public abstract class FileContextProvider {
  public static final String EP_NAME = "zerostudio.psi.fileContextProvider";

  public static FileContextProvider getProvider(PsiFile hostFile) {
    if (hostFile == null) throw new NullPointerException("hostFile");
    Project project = hostFile.getProject();
    for (FileContextProvider provider :
        PsiExtensionRegistry.global().extensions(FileContextProvider.class, project)) {
      if (provider.isAvailable(hostFile)) return provider;
    }
    return null;
  }

  public static PsiExtensionRegistry.Registration register(
      Project project, FileContextProvider provider, int priority) {
    return PsiExtensionRegistry.global().registerProject(
        project, FileContextProvider.class, provider, priority);
  }

  public static PsiExtensionRegistry.Registration registerGlobal(
      FileContextProvider provider, int priority) {
    return PsiExtensionRegistry.global().registerGlobal(
        FileContextProvider.class, provider, priority);
  }

  protected abstract boolean isAvailable(PsiFile hostFile);

  public abstract Collection<PsiFileSystemItem> getContextFolders(PsiFile hostFile);

  public abstract PsiFile getContextFile(PsiFile hostFile);
}
