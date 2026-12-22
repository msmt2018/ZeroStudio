package com.intellij.psi;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;
import com.zerostudio.idea.editor.language.psi.runtime.PsiDocumentEventBus;

import java.util.concurrent.Executor;

/**
 * Receives lifecycle events for the association between a ZeroStudio
 * EditorDocument and its PSI file. Registration is explicit and project-scoped;
 * there is no IntelliJ message bus or Topic runtime.
 */
public interface PsiDocumentListener {
  void documentCreated(Document document, PsiFile psiFile);

  default void documentCreated(Document document, PsiFile psiFile, Project project) {
    documentCreated(document, psiFile);
  }

  default void fileCreated(PsiFile psiFile, Document document) {
  }

  static PsiDocumentEventBus.Registration register(
      PsiDocumentEventBus eventBus,
      Project project,
      PsiDocumentListener listener,
      Executor callbackExecutor) {
    return eventBus.register(project, listener, callbackExecutor);
  }
}
