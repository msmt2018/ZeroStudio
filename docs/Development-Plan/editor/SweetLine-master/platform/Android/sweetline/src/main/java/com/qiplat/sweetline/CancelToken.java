package com.qiplat.sweetline;

/**
 * Lock-free cooperative cancellation token backed by a native atomic boolean flag.
 * Pass a {@link CancelToken} inside a {@link Budget} to cancel long-running incremental
 * analysis from another thread (for example the UI thread on a new keystroke).
 */
public final class CancelToken implements AutoCloseable {
    private volatile long nativeHandle;

    /**
     * Create a new uncancelled {@link CancelToken}.
     */
    public CancelToken() {
        NativeLibrary.ensureLoaded();
        this.nativeHandle = nativeCreate();
    }

    /**
     * Signal cancellation. Safe to invoke from any thread.
     */
    public void cancel() {
        long handle = nativeHandle;
        if (handle != 0L) {
            nativeCancel(handle);
        }
    }

    /**
     * Reset the cancellation flag back to {@code false} for reuse.
     */
    public void reset() {
        long handle = nativeHandle;
        if (handle != 0L) {
            nativeReset(handle);
        }
    }

    /**
     * @return {@code true} if {@link #cancel()} has been called and not subsequently reset.
     */
    public boolean isCancelled() {
        long handle = nativeHandle;
        return handle != 0L && nativeIsCancelled(handle);
    }

    long getNativeHandle() {
        return nativeHandle;
    }

    /**
     * Release the underlying native atomic flag. Safe to call more than once.
     */
    @Override
    public synchronized void close() {
        long handle = nativeHandle;
        if (handle != 0L) {
            nativeHandle = 0L;
            nativeDestroy(handle);
        }
    }

    @Override
    protected void finalize() throws Throwable {
        try {
            close();
        } finally {
            super.finalize();
        }
    }

    private static native long nativeCreate();

    private static native void nativeDestroy(long handle);

    private static native void nativeCancel(long handle);

    private static native void nativeReset(long handle);

    private static native boolean nativeIsCancelled(long handle);
}
