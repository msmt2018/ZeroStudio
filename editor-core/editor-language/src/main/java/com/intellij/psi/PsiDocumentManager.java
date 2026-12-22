// Copyright 2000-2026 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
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
 * Manages the relationship between editor documents and PSI trees.
 *
 * <p>The manager is a project-scoped service. Implementations must coordinate document versions with
 * the authoritative document engine; they must not maintain an independent mutable copy of document text.
 * A committed PSI snapshot must identify the exact document version from which it was produced.
 * Commits for a stale version must never replace a newer PSI snapshot.</p>
 *
 * <p>Implementations are responsible for dispatching callbacks according to the threading contract
 * documented by each method. Android implementations may provide their own UI dispatcher and modality
 * model; no Swing runtime is required by this API.</p>
 */
public abstract class PsiDocumentManager {
  /**
   * Checks whether the PSI tree for the specified document reflects its latest content.
   *
   * @param document document to check
   * @return true when the document and its PSI representation are committed to the same version
   */
  public abstract boolean isCommitted(@NotNull Document document);

  /**
   * Returns the document manager service belonging to the specified project.
   *
   * @param project project requesting the service
   * @return project-scoped document manager
   */
  public static PsiDocumentManager getInstance(@NotNull Project project) {
    return project.getService(PsiDocumentManager.class);
  }

  /**
   * Returns the PSI file associated with the document.
   *
   * <p>The returned PSI must be read from a committed snapshot. If the document has uncommitted
   * changes, this method may return the PSI corresponding to its last committed version.</p>
   */
  @RequiresBackgroundThread(generateAssertion = false)
  @RequiresReadLock
  public abstract @Nullable PsiFile getPsiFile(@NotNull Document document);

  /**
   * Returns the PSI file associated with the document in the specified code-insight context.
   */
  @ApiStatus.Experimental
  @RequiresBackgroundThread(generateAssertion = false)
  @RequiresReadLock
  public abstract @Nullable PsiFile getPsiFile(
      @NotNull Document document,
      @NotNull CodeInsightContext context
  );

  /**
   * Returns an already cached PSI file, or null when no PSI tree is currently cached.
   */
  @RequiresReadLock
  public abstract @Nullable PsiFile getCachedPsiFile(@NotNull Document document);

  /**
   * Returns an already cached PSI file for the specified code-insight context.
   */
  @ApiStatus.Experimental
  @RequiresReadLock
  public abstract @Nullable PsiFile getCachedPsiFile(
      @NotNull Document document,
      @NotNull CodeInsightContext context
  );

  /**
   * Returns the document associated with a PSI file, or null for files without a text document.
   */
  @RequiresReadLock
  public abstract @Nullable Document getDocument(@NotNull PsiFile psiFile);

  /**
   * Returns the cached document associated with a PSI file, or null when it is not cached.
   */
  @RequiresReadLock
  public abstract @Nullable Document getCachedDocument(@NotNull PsiFile psiFile);

  /**
   * Commits every modified document which has not yet been committed.
   *
   * <p>Implementations must publish PSI snapshots atomically with respect to the document version
   * and must not expose partially updated trees.</p>
   */
  @RequiresEdt
  public abstract void commitAllDocuments();

  /**
   * Commits all uncommitted documents while reporting progress.
   *
   * @return true when all required commits completed; false when the operation was canceled
   */
  public abstract boolean commitAllDocumentsUnderProgress();

  /**
   * Runs the action immediately when the document is committed, otherwise schedules it to run
   * after the document becomes committed. The action is dispatched on the UI thread without a
   * write action.
   */
  public abstract void performForCommittedDocument(
      @NotNull Document document,
      @NotNull Runnable action
  );

  /**
   * Updates the PSI tree for the specified document.
   *
   * <p>The implementation must capture a stable document snapshot, parse that snapshot away from
   * latency-sensitive UI work where possible, and publish the resulting PSI only if the captured
   * document version is still current. Cancellation and superseded parse results must not publish
   * stale PSI. Event-system-enabled PSI commits must preserve the caller's write-safe synchronization
   * contract; non-event-system commits may be performed in a background read context.</p>
   */
  public abstract void commitDocument(@NotNull Document document);

  /**
   * Returns the immutable text sequence on which the currently published PSI is based.
   */
  public abstract @NotNull CharSequence getLastCommittedText(@NotNull Document document);

  /**
   * Returns the modification stamp of the last committed document version.
   */
  public abstract long getLastCommittedStamp(@NotNull Document document);

  /**
   * Returns an immutable document view corresponding exactly to the current PSI version.
   *
   * <p>For an uncommitted document, the returned document represents the last committed text and
   * stamp, not the live uncommitted content.</p>
   */
  public abstract @Nullable Document getLastCommittedDocument(@NotNull PsiFile psiFile);

  /**
   * Returns all documents whose current content has not yet been committed to PSI.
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
   * Returns whether at least one document is uncommitted.
   */
  public abstract boolean hasUncommitedDocuments();

  /**
   * Returns whether any uncommitted document has event-system-enabled PSI.
   */
  @ApiStatus.Experimental
  public boolean hasEventSystemEnabledUncommittedDocuments() {
    return hasUncommitedDocuments();
  }

  /**
   * Commits pending documents and runs the operation in a non-blocking read action.
   */
  public abstract void commitAndRunReadAction(@NotNull Runnable runnable);

  /**
   * Commits pending documents and evaluates the computation in a non-blocking read action.
   */
  public abstract <T> T commitAndRunReadAction(@NotNull Computable<T> computation);

  /**
   * Reparses the specified files after an external configuration change.
   *
   * @param files files whose PSI must be reparsed
   * @param includeOpenFiles whether open editor files must also be reparsed
   */
  public abstract void reparseFiles(
      @NotNull Collection<? extends VirtualFile> files,
      boolean includeOpenFiles
  );

  /**
   * Listener notified when a document instance is created for a file.
   */
  public interface Listener extends EventListener {
    /**
     * Called after the document instance has been created and associated with its PSI file.
     *
     * @param document created document
     * @param psiFile associated PSI file, if available
     */
    void documentCreated(@NotNull Document document, @Nullable PsiFile psiFile);
  }

  /**
   * Returns whether pending PSI-originated changes currently prevent direct document modification.
   */
  public abstract boolean isDocumentBlockedByPsi(@NotNull Document document);

  /**
   * Applies pending PSI-originated changes to the document and removes the block on direct edits.
   */
  public abstract void doPostponedOperationsAndUnblockDocument(@NotNull Document document);

  /**
   * Runs the action immediately when all event-system-enabled documents are committed, or defers
   * it until that condition becomes true.
   *
   * @return true when the action was run immediately
   */
  public abstract boolean performWhenAllCommitted(@NotNull Runnable action);

  /**
   * Defers the action using the default modality state until all event-system-enabled documents
   * are committed.
   */
  public abstract void performLaterWhenAllCommitted(@NotNull Runnable runnable);

  /**
   * Defers the action using the supplied modality state. The action must not run inside a write
   * action and must not run after the project has been disposed.
   */
  public abstract void performLaterWhenAllCommitted(
      @NotNull ModalityState modalityState,
      @NotNull Runnable runnable
  );

  /**
   * Executes an operation with an isolated committed-document timeline.
   *
   * <p>Commits performed inside the operation are visible only to that isolated execution and
   * must not publish global PSI events or update global smart-pointer state. Nested consecutive
   * calls may reuse the isolated result while the document version remains unchanged.</p>
   */
  @ApiStatus.Experimental
  public abstract <T> T allowIsolatedCommits(
      @NotNull Document document,
      @NotNull Supplier<? extends T> action
  );
}
