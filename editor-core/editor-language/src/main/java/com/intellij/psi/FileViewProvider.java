package com.intellij.psi;

import com.intellij.lang.Language;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.util.UserDataHolderEx;

import java.util.List;
import java.util.Set;

/**
 * Versioned collection of language roots backed by one file identity and one
 * source snapshot. Implementations must not duplicate mutable document text
 * for each language root.
 */
public interface FileViewProvider extends Cloneable, UserDataHolderEx {
  PsiManager getManager();

  Document getDocument();

  CharSequence getContents();

  VirtualFile getVirtualFile();

  Language getBaseLanguage();

  Set<Language> getLanguages();

  default boolean hasLanguage(Language language) {
    return getLanguages().contains(language);
  }

  PsiFile getPsi(Language target);

  List<PsiFile> getAllFiles();

  /** @deprecated use supportsSendingPsiEvents(). */
  @Deprecated
  boolean isEventSystemEnabled();

  /** @deprecated use correspondsToRealFile(). */
  @Deprecated
  boolean isPhysical();

  default boolean supportsSendingPsiEvents() {
    return isEventSystemEnabled();
  }

  default boolean correspondsToRealFile() {
    return isPhysical();
  }

  long getModificationStamp();

  boolean supportsIncrementalReparse(Language rootLanguage);

  void rootChanged(PsiFile psiFile);

  void beforeContentsSynchronized();

  void contentsSynchronized();

  FileViewProvider clone();

  PsiElement findElementAt(int offset);

  PsiReference findReferenceAt(int offset);

  PsiElement findElementAt(int offset, Language language);

  PsiElement findElementAt(int offset, Class<? extends Language> languageType);

  PsiReference findReferenceAt(int offset, Language language);

  FileViewProvider createCopy(VirtualFile copy);

  PsiFile getStubBindingRoot();

  FileType getFileType();
}
