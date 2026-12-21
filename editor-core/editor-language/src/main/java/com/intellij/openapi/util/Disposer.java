// Copyright 2000-2025 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi.util;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.objectTree.ReferenceDelegatingDisposableInternal;
import com.intellij.util.IncorrectOperationException;

import java.util.Objects;
import java.util.function.Predicate;

/**
 * Manages parent-child relationships between objects that require cleanup.
 *
 * Disposing a parent disposes its registered descendants before disposing the
 * parent itself. A child can be registered under only one parent at a time.
 */
public final class Disposer {

    private static final ObjectTree TREE = new ObjectTree();
    private static volatile boolean debugMode;

    private Disposer() {
    }

    /**
     * Android builds do not read JVM system properties for global debug state.
     * Configure diagnostics explicitly with {@link #setDebugMode(boolean)}.
     */
    public static boolean isDebugDisposerOn() {
        return debugMode;
    }

    public static Disposable newDisposable() {
        return new Disposable() {
            @Override
            public void dispose() {
            }

            @Override
            public String toString() {
                return "newDisposable";
            }
        };
    }

    public static Disposable newDisposable(String debugName) {
        Objects.requireNonNull(debugName, "debugName");
        return new Disposable() {
            @Override
            public void dispose() {
            }

            @Override
            public String toString() {
                return debugName;
            }
        };
    }

    public static CheckedDisposable newCheckedDisposable() {
        return new CheckedDisposableImpl();
    }

    public static CheckedDisposable newCheckedDisposable(String debugName) {
        return new NamedCheckedDisposable(debugName);
    }

    public static Disposable newDisposable(Disposable parentDisposable) {
        Disposable disposable = newDisposable();
        register(parentDisposable, disposable);
        return disposable;
    }

    public static Disposable newDisposable(
            Disposable parentDisposable,
            String debugName
    ) {
        Disposable disposable = newDisposable(debugName);
        register(parentDisposable, disposable);
        return disposable;
    }

    public static CheckedDisposable newCheckedDisposable(
            Disposable parentDisposable
    ) {
        CheckedDisposable disposable = newCheckedDisposable();
        register(parentDisposable, disposable);
        return disposable;
    }

    public static CheckedDisposable newCheckedDisposable(
            Disposable parentDisposable,
            String debugName
    ) {
        CheckedDisposable disposable = newCheckedDisposable(debugName);
        register(parentDisposable, disposable);
        return disposable;
    }

    private static Disposable dereferenceIfNeeded(Disposable disposable) {
        Objects.requireNonNull(disposable, "disposable");
        if (disposable instanceof ReferenceDelegatingDisposableInternal) {
            return Objects.requireNonNull(
                    ((ReferenceDelegatingDisposableInternal) disposable)
                            .getDisposableDelegate(),
                    "disposable delegate"
            );
        }
        return disposable;
    }

    public static void register(Disposable parent, Disposable child)
            throws IncorrectOperationException {
        TREE.register(
                dereferenceIfNeeded(parent),
                dereferenceIfNeeded(child)
        );
    }

    public static boolean tryRegister(Disposable parent, Disposable child) {
        return TREE.tryRegister(
                dereferenceIfNeeded(parent),
                dereferenceIfNeeded(child)
        );
    }

    /**
     * Diagnostic state can be cleared; production code should normally use
     * an object's own lifecycle state or a CheckedDisposable.
     */
    @Deprecated
    public static boolean isDisposed(Disposable disposable) {
        return TREE.isDisposed(dereferenceIfNeeded(disposable));
    }

    public static void dispose(Disposable disposable) {
        dispose(disposable, true);
    }

    public static void dispose(
            Disposable disposable,
            boolean processUnregistered
    ) {
        TREE.executeAll(
                dereferenceIfNeeded(disposable),
                processUnregistered
        );
    }

    public static void disposeChildren(
            Disposable disposable,
            Predicate<? super Disposable> predicate
    ) {
        TREE.executeAllChildren(
                dereferenceIfNeeded(disposable),
                Objects.requireNonNull(predicate, "predicate")
        );
    }

    public static ObjectTree getTree() {
        return TREE;
    }

    public static void assertIsEmpty() {
        assertIsEmpty(false);
    }

    public static void assertIsEmpty(boolean throwError) {
        if (debugMode) {
            TREE.assertIsEmpty(throwError);
        }
    }

    public static boolean setDebugMode(boolean enabled) {
        boolean previous = debugMode;
        debugMode = enabled;
        return previous;
    }

    public static boolean isDebugMode() {
        return debugMode;
    }

    public static Throwable getDisposalTrace(Disposable disposable) {
        return TREE.getDisposalTrace(dereferenceIfNeeded(disposable));
    }

    public static Throwable getRegistrationTrace(Disposable disposable) {
        return TREE.getRegistrationTrace(dereferenceIfNeeded(disposable));
    }

    public static void clearDisposalTraces() {
        TREE.clearDisposedObjectTraces();
    }

    static class CheckedDisposableImpl implements CheckedDisposable {

        private volatile boolean disposed;

        @Override
        public boolean isDisposed() {
            return disposed;
        }

        @Override
        public void dispose() {
            disposed = true;
        }

        void setDisposed(boolean value) {
            disposed = value;
        }

        @Override
        public String toString() {
            return "CheckedDisposableImpl{isDisposed=" + disposed + "}";
        }
    }

    private static final class NamedCheckedDisposable
            extends CheckedDisposableImpl {

        private final String debugName;

        private NamedCheckedDisposable(String debugName) {
            this.debugName = Objects.requireNonNull(
                    debugName,
                    "debugName"
            );
        }

        @Override
        public String toString() {
            return debugName + "{isDisposed=" + isDisposed() + "}";
        }
    }
}
