package com.qiplat.sweetline;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.VarHandle;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Thread-safe cooperative cancellation token backed by a 4-byte native {@code int32_t} flag.
 * <p>
 * Any thread may invoke {@link #cancel()} while another thread executes a native SweetLine
 * analysis call referencing this token through a {@link Budget}. Close this token only after
 * no native calls are referencing it.
 */
public final class CancelToken implements AutoCloseable {

    private static final VarHandle INT_HANDLE = ValueLayout.JAVA_INT.varHandle();

    private final Arena arena;
    private final MemorySegment flagSegment;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    /**
     * Creates a new uncancelled token backed by native off-heap memory.
     */
    public CancelToken() {
        this.arena = Arena.ofShared();
        this.flagSegment = arena.allocate(ValueLayout.JAVA_INT);
        INT_HANDLE.setVolatile(flagSegment, 0L, 0);
    }

    /**
     * Signals cancellation to any ongoing native call observing this token.
     */
    public void cancel() {
        ensureOpen();
        INT_HANDLE.setVolatile(flagSegment, 0L, 1);
    }

    /**
     * Resets the cancellation flag so this token can be reused for subsequent operations.
     */
    public void reset() {
        ensureOpen();
        INT_HANDLE.setVolatile(flagSegment, 0L, 0);
    }

    /**
     * Returns {@code true} if {@link #cancel()} has been invoked since construction or the last {@link #reset()}.
     */
    public boolean isCancelled() {
        ensureOpen();
        return ((int) INT_HANDLE.getVolatile(flagSegment, 0L)) != 0;
    }

    /**
     * Returns {@code true} if this token's native memory has been released.
     */
    public boolean isClosed() {
        return closed.get();
    }

    MemorySegment segment() {
        ensureOpen();
        return flagSegment;
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            arena.close();
        }
    }

    private void ensureOpen() {
        if (closed.get()) {
            throw new IllegalStateException("CancelToken is already closed");
        }
    }
}
