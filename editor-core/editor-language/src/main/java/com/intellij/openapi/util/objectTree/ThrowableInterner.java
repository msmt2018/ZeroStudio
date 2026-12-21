package com.intellij.openapi.util.objectTree;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Iterator;
import java.util.WeakHashMap;

/**
 * Android-compatible throwable trace interner.
 *
 * This implementation deliberately avoids reflective access to private
 * Throwable fields, which is not reliable on Android runtimes.
 */
public final class ThrowableInterner {

    private static final Object LOCK = new Object();

    private static final WeakHashMap<TraceKey, WeakReference<Throwable>>
            INTERNED = new WeakHashMap<>();

    private ThrowableInterner() {
    }

    public static int computeTraceHashCode(Throwable throwable) {
        if (throwable == null) {
            return 0;
        }

        return Arrays.hashCode(throwable.getStackTrace());
    }

    public static int computeAccurateTraceHashCode(Throwable throwable) {
        if (throwable == null) {
            return 0;
        }

        int result = 31 * throwable.getClass().hashCode();
        result += throwable.getMessage() == null
                ? 0
                : throwable.getMessage().hashCode();

        result = 31 * result + Arrays.hashCode(throwable.getStackTrace());

        Throwable cause = throwable.getCause();

        if (cause != null && cause != throwable) {
            result = 31 * result + computeAccurateTraceHashCode(cause);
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
            Iterator<WeakReference<Throwable>> iterator =
                    INTERNED.values().iterator();

            while (iterator.hasNext()) {
                WeakReference<Throwable> reference = iterator.next();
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

        TraceKey(Throwable throwable) {
            type = throwable.getClass();
            message = throwable.getMessage();
            stackTrace = throwable.getStackTrace();

            int value = type.hashCode();
            value = 31 * value
                    + (message == null ? 0 : message.hashCode());
            value = 31 * value + Arrays.hashCode(stackTrace);

            hash = value;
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
