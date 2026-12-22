// Copyright 2026 ZeroStudio contributors.
// SPDX-License-Identifier: Apache-2.0
package com.intellij.openapi.progress;

import java.util.Objects;

/**
 * Cooperative cancellation bridge used by PSI traversal and language tasks.
 *
 * <p>Android code can bind a task-specific cancellation probe for the duration
 * of an operation. Java thread interruption is also observed, and its
 * interrupt flag is never cleared by this class.</p>
 */
public final class ProgressIndicatorProvider {
  @FunctionalInterface
  public interface CancellationProbe {
    boolean isCanceled();
  }

  private static final ThreadLocal<CancellationProbe> CURRENT_PROBE = new ThreadLocal<>();

  private ProgressIndicatorProvider() {
  }

  /**
   * Throws when the current thread is interrupted or its bound task reports
   * cancellation.
   */
  public static void checkCanceled() {
    if (Thread.currentThread().isInterrupted()) {
      throw new ProcessCanceledException("Thread was interrupted");
    }
    CancellationProbe probe = CURRENT_PROBE.get();
    if (probe != null && probe.isCanceled()) {
      throw new ProcessCanceledException();
    }
  }

  /**
   * Binds a cancellation probe to the current thread until the returned scope
   * is closed. Nested scopes restore the previous probe.
   */
  public static CancellationScope withCancellationProbe(CancellationProbe probe) {
    Objects.requireNonNull(probe, "probe");
    CancellationProbe previous = CURRENT_PROBE.get();
    CURRENT_PROBE.set(probe);
    return new CancellationScope(previous, Thread.currentThread());
  }

  public static final class CancellationScope implements AutoCloseable {
    private final CancellationProbe previous;
    private final Thread owner;
    private boolean closed;

    private CancellationScope(CancellationProbe previous, Thread owner) {
      this.previous = previous;
      this.owner = owner;
    }

    @Override
    public void close() {
      if (closed) {
        return;
      }
      if (Thread.currentThread() != owner) {
        throw new IllegalStateException("Cancellation scope must be closed by its creating thread");
      }
      closed = true;
      if (previous == null) {
        CURRENT_PROBE.remove();
      } else {
        CURRENT_PROBE.set(previous);
      }
    }
  }
}
