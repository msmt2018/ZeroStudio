// Copyright 2026 ZeroStudio contributors.
// SPDX-License-Identifier: Apache-2.0
package com.intellij.openapi.progress;

/**
 * Signals cooperative cancellation of a language or PSI operation.
 *
 * <p>The exception is intentionally unchecked so cancellation can propagate
 * through visitor and processor callbacks without being converted into an
 * ordinary analysis failure.</p>
 */
public class ProcessCanceledException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  public ProcessCanceledException() {
    super("Operation was canceled");
  }

  public ProcessCanceledException(String message) {
    super(message);
  }

  public ProcessCanceledException(String message, Throwable cause) {
    super(message, cause);
  }

  public ProcessCanceledException(Throwable cause) {
    super("Operation was canceled", cause);
  }
}
