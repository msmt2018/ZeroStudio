package com.intellij.psi;

import com.intellij.lang.Language;
import com.intellij.openapi.vfs.VirtualFile;

/** Creates a multi-language view over one ZeroStudio file/document identity. */
public interface FileViewProviderFactory {
  FileViewProvider createFileViewProvider(
      VirtualFile file, Language language, PsiManager manager, boolean eventSystemEnabled);
}
