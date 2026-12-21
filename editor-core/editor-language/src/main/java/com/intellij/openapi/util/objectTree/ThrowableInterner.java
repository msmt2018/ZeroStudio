// Copyright 2000-2025 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi.util.objectTree;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.lang.ref.WeakReference;

/**
 * Android-compatible throwable trace interner.
 *
 * The cache uses strong, bounded trace keys and weak throwable values. This
 * avoids both reflective access to private Throwable fields and the ineffective
 * weak-key/weak-value arrangement where keys can disappear immediately.
 */
public final class ThrowableInterner {

    private static final int MAX_ENTRIES = 256;
    private static final Object LOCK = new Object();

    private static final LinkedHashMap<TraceKey, WeakReference<Throwable>>
            INTERNED = new LinkedHashMap<TraceKey, WeakReference<Throwable>>(
                    32,
                    0.75f,
                    true
            ) {
                @Override
                protected boolean removeEldestEntry(
                        Map.Entry<TraceKey, WeakReference<Throwable>> eldest
                ) {
                    return size() > MAX_ENTRIES;
                }
            };

    private ThrowableInterner() {
    }

    public static int computeTraceHashCode(Throwable throwable) {
        return throwable == null
                ? 0
                : Arrays.hashCode(throwable.getStackTrace());
    }

    public static int computeAccurateTraceHashCode(Throwable throwable) {
        return computeAccurateTraceHashCode(
                throwable,
                new java.util.IdentityHashMap<Throwable, Boolean>()
        );
    }

    private static int computeAccurateTraceHashCode(
            Throwable throwable,
            java.util.IdentityHashMap<Throwable, Boolean> visited
    ) {
        if (throwable == null) {
            return 0;
        }
        if (visited.put(throwable, Boolean.TRUE) != null) {
            return System.identityHashCode(throwable);
        }

        int result = 31 * throwable.getClass().hashCode();
        String message = throwable.getMessage();
        result += message == null ? 0 : message.hashCode();
        result = 31 * result + Arrays.hashCode(throwable.getStackTrace());

        Throwable cause = throwable.getCause();
        if (cause != null) {
            result = 31 * result
                    + computeAccurateTraceHashCode(cause, visited);
        }
        return result;
    }

    public static Throwable intern(Throwable throwable) {
        if (throwable == null) {
            return null;
        }

        TraceKey key = new TraceKey(throwable);

        synchronized (LOCK) {
            WeakReference<Throwable> reference = INTERNED.get(key);
            Throwable existing = reference == null ? null : reference.get();

            if (existing != null) {
                return existing;
            }

            INTERNED.put(key, new WeakReference<>(throwable));
            return throwable;
        }
    }

    public static void clearBacktrace(Throwable throwable) {
        if (throwable != null) {
            throwable.setStackTrace(new StackTraceElement[0]);
        }
    }

    public static void clearInternedBacktraces() {
        synchronized (LOCK) {
            for (WeakReference<Throwable> reference : INTERNED.values()) {
                Throwable throwable = reference.get();
                if (throwable != null) {
                    clearBacktrace(throwable);
                }
            }
            INTERNED.clear();
        }
    }

    private static final class TraceKey {

        private final Class<?> type;
        private final String message;
        private final StackTraceElement[] stackTrace;
        private final int hash;

        private TraceKey(Throwable throwable) {
            type = throwable.getClass();
            message = throwable.getMessage();
            stackTrace = throwable.getStackTrace();

            int value = type.hashCode();
            value = 31 * value
                    + (message == null ? 0 : message.hashCode());
            hash = 31 * value + Arrays.hashCode(stackTrace);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof TraceKey)) {
                return false;
            }

            TraceKey that = (TraceKey) other;
            return type == that.type
                    && java.util.Objects.equals(message, that.message)
                    && Arrays.equals(stackTrace, that.stackTrace);
        }
    }
}
