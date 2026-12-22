package com.intellij.psi;

/**
 * Language-neutral visitor base. Cancellation is observed through thread
 * interruption; hosts may additionally cancel parser/inspection jobs through
 * their coroutine or executor cancellation mechanism.
 */
public abstract class PsiElementVisitor {
  public static final PsiElementVisitor EMPTY_VISITOR = new PsiElementVisitor() { };

  public void visitElement(PsiElement element) {
    if (Thread.currentThread().isInterrupted()) {
      throw new java.util.concurrent.CancellationException("PSI traversal was interrupted");
    }
  }

  public void visitFile(PsiFile file) {
    visitElement(file);
  }

  public void visitDirectory(PsiDirectory directory) {
    visitElement(directory);
  }

  public void visitComment(PsiComment comment) {
    visitElement(comment);
  }

  public void visitBinaryFile(PsiBinaryFile file) {
    visitFile(file);
  }
}
