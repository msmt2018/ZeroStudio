package com.intellij.psi;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.util.IncorrectOperationException;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Directory PSI backed by a storage-neutral VirtualFile provider. */
public interface PsiDirectory extends PsiFileSystemItem {
  PsiDirectory[] EMPTY_ARRAY = new PsiDirectory[0];

  @Override
  VirtualFile getVirtualFile();

  @Override
  PsiDirectory getParent();

  PsiDirectory getParentDirectory();

  PsiDirectory[] getSubdirectories();

  PsiFile[] getFiles();

  default PsiFile[] getFiles(GlobalSearchScope scope) {
    Objects.requireNonNull(scope, "scope");
    List<PsiFile> result = new ArrayList<>();
    for (PsiFile file : getFiles()) {
      if (scope.contains(file.getVirtualFile())) result.add(file);
    }
    return result.isEmpty() ? PsiFile.EMPTY_ARRAY : result.toArray(new PsiFile[0]);
  }

  PsiDirectory findSubdirectory(String name);

  PsiFile findFile(String name);

  default PsiFile findFile(String name, GlobalSearchScope scope) {
    PsiFile file = findFile(name);
    return file != null && scope.contains(file.getVirtualFile()) ? file : null;
  }

  PsiDirectory createSubdirectory(String name) throws IncorrectOperationException;

  void checkCreateSubdirectory(String name) throws IncorrectOperationException;

  PsiFile createFile(String name) throws IncorrectOperationException;

  PsiFile copyFileFrom(String newName, PsiFile originalFile) throws IncorrectOperationException;

  void checkCreateFile(String name) throws IncorrectOperationException;
}
