// Copyright 2000-2026 JetBrains s.r.o. and contributors.
// This independently authored compatibility API is distributed under the Apache License, Version 2.0.
package com.intellij.psi;

import com.intellij.codeInsight.multiverse.CodeInsightContext;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.concurrency.annotations.RequiresBackgroundThread;
import com.intellij.util.concurrency.annotations.RequiresEdt;
import com.intellij.util.concurrency.annotations.RequiresReadLock;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.EventListener;
import java.util.function.Supplier;

/**
 * Coordinates the association between editor documents and their PSI representations.
 *
 * <p>This type defines the project-level contract only. A concrete implementation owns document
 * registration, parsing, commit scheduling, PSI publication, and listener dispatch. The document
 * engine remains the sole authority for text and document versions; an implementation must not
 * introduce a second mutable text store.</p>
 *
 * <p>A PSI tree is committed only for the exact document version from which it was parsed.
 * Implementations must not publish a parse result after its source version has been superseded.
 * A committed-text view must remain immutable for the lifetime of the PSI snapshot that uses it.</p>
 *
 * <p>Threading annotations describe the expected calling context. Implementations on Android may
 * map the UI-thread and modality requirements to the host application's dispatcher and lifecycle
 * facilities; they must still preserve the ordering and write-safety guarantees expressed here.</p>
 */
public abstract class PsiDocumentManager {

  /**
   * Returns whether the PSI currently associated with {@code document} represents its latest
   * document version.
   */
  public abstract boolean isCommitted(@NotNull Document document);

  /**
   * Obtains the document manager registered as a service of {@code project}.
   */
  public static PsiDocumentManager getInstance(@NotNull Project project) {
    return project.getService(PsiDocumentManager.class);
  }

  /**
   * Resolves the PSI file for a document. The result may represent the last committed version
   * when the live document contains edits that have not yet been committed.
   */
  @RequiresBackgroundThread(generateAssertion = false)
  @RequiresReadLock
  public abstract @Nullable PsiFile getPsiFile(@NotNull Document document);

  /**
   * Resolves the PSI file in the requested code-insight context.
   */
  @ApiStatus.Experimental
  @RequiresBackgroundThread(generateAssertion = false)
  @RequiresReadLock
  public abstract @Nullable PsiFile getPsiFile(
      @NotNull Document document,
      @NotNull CodeInsightContext context
  );

  /**
   * Returns a PSI file already present in the manager's cache, without forcing PSI creation.
   */
  @RequiresReadLock
  public abstract @Nullable PsiFile getCachedPsiFile(@NotNull Document document);

  /**
   * Returns a cached PSI file for the requested code-insight context, or {@code null} if absent.
   */
  @ApiStatus.Experimental
  @RequiresReadLock
  public abstract @Nullable PsiFile getCachedPsiFile(
      @NotNull Document document,
      @NotNull CodeInsightContext context
  );

  /**
   * Returns the document associated with {@code psiFile}, or {@code null} when the file has no
   * text document (for example, a binary file).
   */
  @RequiresReadLock
  public abstract @Nullable Document getDocument(@NotNull PsiFile psiFile);

  /**
   * Returns an already cached document for {@code psiFile}, without creating one.
   */
  @RequiresReadLock
  public abstract @Nullable Document getCachedDocument(@NotNull PsiFile psiFile);

  /**
   * Commits all modified documents. The operation must run on the UI thread in a write-safe
   * context; implementations publish each PSI update atomically.
   */
  @RequiresEdt
  public abstract void commitAllDocuments();

  /**
   * Commits all pending documents while exposing progress and allowing cancellation.
   *
   * @return {@code true} if all commits completed, or {@code false} if the operation was canceled
   */
  public abstract boolean commitAllDocumentsUnderProgress();

  /**
   * Runs {@code action} on the UI thread without a write action when the document is committed.
   * If it is not committed yet, the action is deferred until the commit completes.
   */
  public abstract void performForCommittedDocument(
      @NotNull Document document,
      @NotNull Runnable action
  );

  /**
   * Commits the current version of {@code document} to PSI.
   *
   * <p>For event-system-enabled files, callers must use the UI thread and a write-safe context.
   * Other files may be committed under a background read context, provided the caller ensures
   * exclusive synchronization for the affected PSI. An implementation must capture a stable
   * document snapshot, parse that snapshot, and publish only if its version is still eligible.
   * A superseded or canceled parse must never overwrite a newer committed PSI state.</p>
   *
   * <p>When invoked in an isolated versioning timeline, the commit is local to that timeline:
   * it does not dispatch global PSI tree events or update global smart-pointer state.</p>
   */
  public abstract void commitDocument(@NotNull Document document);

  /**
   * Returns the immutable text sequence used as the basis of the currently committed PSI.
   * For an uncommitted document, this is the text from before its pending edits.
   */
  public abstract @NotNull CharSequence getLastCommittedText(@NotNull Document document);

  /**
   * Returns the modification stamp belonging to the currently committed PSI version.
   */
  public abstract long getLastCommittedStamp(@NotNull Document document);

  /**
   * Returns a document view whose content and modification stamp correspond to the PSI version
   * represented by {@code psiFile}. For uncommitted live documents, this is an immutable view of
   * the last committed content rather than the current edited content.
   */
  public abstract @Nullable Document getLastCommittedDocument(@NotNull PsiFile psiFile);

  /**
   * Returns a snapshot of all documents that have edits not yet reflected in committed PSI.
   */
  @RequiresReadLock
  public abstract @NotNull Document @NotNull [] getUncommittedDocuments();

  /**
   * Compatibility spelling retained by the IntelliJ PSI API.
   */
  public final boolean isUncommited(@NotNull Document document) {
    return !isCommitted(document);
  }

  /**
   * Returns whether at least one document remains uncommitted.
   */
  public abstract boolean hasUncommitedDocuments();

  /**
   * Returns whether any uncommitted document belongs to a file whose PSI event system is enabled.
   */
  @ApiStatus.Experimental
  public boolean hasEventSystemEnabledUncommittedDocuments() {
    return hasUncommitedDocuments();
  }

  /**
   * Commits pending documents and runs {@code runnable} in a non-blocking read action.
   */
  public abstract void commitAndRunReadAction(@NotNull Runnable runnable);

  /**
   * Commits pending documents and evaluates {@code computation} in a non-blocking read action.
   */
  public abstract <T> T commitAndRunReadAction(@NotNull Computable<T> computation);

  /**
   * Reparses the supplied virtual files after a change to parsing configuration. When
   * {@code includeOpenFiles} is true, files currently open in editor tabs are included as well.
   */
  public abstract void reparseFiles(
      final @NotNull Collection<? extends VirtualFile> files,
      final boolean includeOpenFiles
  );

  /**
   * Receives notifications when a document instance is created and associated with a PSI file.
   */
  public interface Listener extends EventListener {
    /**
     * Called after the document has been created for its file.
     *
     * @param document the newly created document
     * @param psiFile the associated PSI file, or {@code null} when unavailable
     */
    void documentCreated(@NotNull Document document, @Nullable PsiFile psiFile);
  }

  /**
   * Returns whether PSI-originated changes are waiting to be applied to the document. While this
   * condition holds, direct document edits would conflict with the pending PSI changes.
   */
  public abstract boolean isDocumentBlockedByPsi(@NotNull Document document);

  /**
   * Applies pending PSI-originated changes to the document and clears its blocked state.
   */
  public abstract void doPostponedOperationsAndUnblockDocument(@NotNull Document document);

  /**
   * Runs {@code action} immediately when all event-system-enabled documents are committed;
   * otherwise arranges for it to run after that condition is reached. This method is UI-thread
   * confined.
   *
   * @return {@code true} if the action ran immediately, or {@code false} if it was deferred
   */
  public abstract boolean performWhenAllCommitted(@NotNull Runnable action);

  /**
   * Defers {@code runnable} until all event-system-enabled documents are committed, using the
   * default modality state.
   */
  public abstract void performLaterWhenAllCommitted(@NotNull Runnable runnable);

  /**
   * Defers {@code runnable} until all event-system-enabled documents are committed in the supplied
   * modality state. The callback must not execute inside a write action, and must be discarded if
   * the owning project is disposed before execution.
   */
  public abstract void performLaterWhenAllCommitted(
      @NotNull ModalityState modalityState,
      @NotNull Runnable runnable
  );

  /**
   * Runs {@code action} against an isolated committed-document timeline.
   *
   * <p>Commits performed inside this call are visible only to the isolated execution. They do not
   * publish global PSI events or update global smart-pointer state. Consecutive nested executions
   * may reuse the isolated commit while the document version remains unchanged. If the caller
   * already holds the required lock, the action may execute directly.</p>
   */
  @ApiStatus.Experimental
  public abstract <T> T allowIsolatedCommits(
      @NotNull Document document,
      @NotNull Supplier<? extends T> action
  );
}
