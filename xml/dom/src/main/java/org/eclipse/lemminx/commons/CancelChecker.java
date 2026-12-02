package org.eclipse.lemminx.commons;

/**
 * Lightweight cancellation hook for XML parsing and DOM operations.
 *
 * <p>This interface deliberately has no dependency on the Language Server Protocol so the XML
 * DOM module can be reused by standalone Android tooling and layout-editor code.</p>
 */
@FunctionalInterface
public interface CancelChecker {
  /** Throws a cancellation exception when the current operation should stop. */
  void checkCanceled();
}
