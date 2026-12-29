package com.zerostudio.idea.terminal.terminal;

import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Runtime-owned process handle backed by the terminal emulator's existing forkpty JNI.
 *
 * <p>The PTY descriptor, reader and native waiter are owned by this object. The object
 * must be closed from a background thread after its process group has been terminated.
 */
public final class PtyProcess implements AutoCloseable {
    private static final long CLOSE_TIMEOUT_MILLIS = 5000L;
    private static final int READ_BUFFER_SIZE = 16 * 1024;

    private final int fileDescriptor;
    private final int processId;
    private final int processGroupId;
    private final PtyProcessListener listener;
    private final FileDescriptor descriptor;
    private final FileInputStream input;
    private final FileOutputStream output;
    private final AtomicBoolean alive = new AtomicBoolean(true);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicInteger exitCode = new AtomicInteger(Integer.MIN_VALUE);
    private final CountDownLatch waiterFinished = new CountDownLatch(1);
    private final Thread readerThread;
    private final Thread waiterThread;

    private PtyProcess(
            int fileDescriptor,
            int processId,
            int processGroupId,
            PtyProcessListener listener
    ) throws ReflectiveOperationException {
        this.fileDescriptor = fileDescriptor;
        this.processId = processId;
        this.processGroupId = processGroupId;
        this.listener = listener;
        this.descriptor = wrapFileDescriptor(fileDescriptor);
        this.input = new FileInputStream(descriptor);
        this.output = new FileOutputStream(descriptor);

        this.readerThread = new Thread(this::readOutput, "ZeroStudio-PtyReader-" + processId);
        this.readerThread.setDaemon(true);
        this.waiterThread = new Thread(this::waitForExit, "ZeroStudio-PtyWaiter-" + processId);
        this.waiterThread.setDaemon(true);
    }

    public static PtyProcess start(
            String executable,
            String workingDirectory,
            String[] arguments,
            String[] environment,
            int rows,
            int columns,
            PtyProcessListener listener
    ) throws IOException {
        if (executable == null || executable.isEmpty()) {
            throw new IllegalArgumentException("Executable must not be empty");
        }
        if (listener == null) throw new IllegalArgumentException("Listener must not be null");
        if (rows < 2 || columns < 2) throw new IllegalArgumentException("Invalid PTY dimensions");

        int[] pid = new int[1];
        int fd = JNI.createSubprocess(
                executable,
                workingDirectory,
                arguments,
                environment,
                pid,
                rows,
                columns,
                0,
                0
        );
        if (fd < 0 || pid[0] <= 0) {
            if (fd >= 0) JNI.close(fd);
            throw new IOException("Unable to create PTY subprocess");
        }

        final int pgid;
        try {
            pgid = Os.getpgid(pid[0]);
            if (pgid <= 0) throw new IOException("PTY process has an invalid process group");
        } catch (ErrnoException error) {
            JNI.close(fd);
            throw new IOException("Unable to identify PTY process group", error);
        }

        PtyProcess process;
        try {
            process = new PtyProcess(fd, pid[0], pgid, listener);
        } catch (ReflectiveOperationException | RuntimeException error) {
            try {
                Os.kill(-pgid, OsConstants.SIGKILL);
            } catch (ErrnoException ignored) {
            }
            JNI.close(fd);
            throw new IOException("Unable to initialize PTY descriptor streams", error);
        }

        try {
            process.readerThread.start();
            process.waiterThread.start();
            listener.onProcessStarted(pid[0], pgid);
            return process;
        } catch (Throwable error) {
            process.terminate(false);
            process.close();
            if (error instanceof RuntimeException) throw (RuntimeException) error;
            if (error instanceof Error) throw (Error) error;
            throw new IOException("Unable to start PTY process observers", error);
        }
    }

    private static FileDescriptor wrapFileDescriptor(int fd) throws ReflectiveOperationException {
        FileDescriptor result = new FileDescriptor();
        Field field;
        try {
            field = FileDescriptor.class.getDeclaredField("descriptor");
        } catch (NoSuchFieldException ignored) {
            field = FileDescriptor.class.getDeclaredField("fd");
        }
        field.setAccessible(true);
        field.setInt(result, fd);
        return result;
    }

    private void readOutput() {
        byte[] buffer = new byte[READ_BUFFER_SIZE];
        try {
            while (!closed.get()) {
                int count = input.read(buffer);
                if (count < 0) break;
                if (count > 0) listener.onOutput(buffer, count);
            }
        } catch (IOException error) {
            if (!closed.get() && alive.get()) {
                listener.onProcessError(processId, "PTY output reader failed", error);
            }
        } catch (RuntimeException error) {
            if (!closed.get()) listener.onProcessError(processId, "PTY output callback failed", error);
        }
    }

    private void waitForExit() {
        try {
            int status = JNI.waitFor(processId);
            exitCode.set(status);
            alive.set(false);
            listener.onProcessExited(processId, status);
        } catch (Throwable error) {
            alive.set(false);
            listener.onProcessError(processId, "Unable to wait for PTY process", error);
        } finally {
            waiterFinished.countDown();
        }
    }

    public boolean isAlive() {
        return alive.get();
    }

    public boolean signal(int signal) {
        if (!alive.get()) return false;
        try {
            Os.kill(-processGroupId, signal);
            return true;
        } catch (ErrnoException error) {
            return error.errno == OsConstants.ESRCH;
        }
    }

    public void write(byte[] bytes, int offset, int length) throws IOException {
        if (closed.get()) throw new IOException("PTY process is closed");
        if (!alive.get()) throw new IOException("PTY process is not running");
        if (bytes == null) throw new NullPointerException("bytes");
        if (offset < 0 || length < 0 || offset > bytes.length - length) {
            throw new IndexOutOfBoundsException("Invalid input range");
        }
        synchronized (output) {
            if (closed.get()) throw new IOException("PTY process is closed");
            output.write(bytes, offset, length);
            output.flush();
        }
    }

    public void resize(int rows, int columns, int pixelWidth, int pixelHeight) throws IOException {
        if (closed.get()) throw new IOException("PTY process is closed");
        if (!alive.get()) throw new IOException("PTY process is not running");
        if (rows < 2 || columns < 2 || pixelWidth < 0 || pixelHeight < 0) {
            throw new IllegalArgumentException("Invalid PTY dimensions");
        }
        try {
            JNI.setPtyWindowSize(fileDescriptor, rows, columns, pixelWidth, pixelHeight);
        } catch (RuntimeException error) {
            throw new IOException("Unable to resize PTY", error);
        }
    }

    public void terminate(boolean graceful) {
        signal(graceful ? OsConstants.SIGTERM : OsConstants.SIGKILL);
    }

    public int getExitCode() {
        return exitCode.get();
    }

    public boolean areResourcesClosed() {
        return closed.get()
                && !readerThread.isAlive()
                && !waiterThread.isAlive();
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;

        if (alive.get()) {
            try {
                Os.kill(-processGroupId, OsConstants.SIGKILL);
            } catch (ErrnoException ignored) {
            }
        }

        try {
            output.close();
        } catch (IOException ignored) {
            // FileOutputStream owns and invalidates the shared FileDescriptor.
        }

        join(readerThread, CLOSE_TIMEOUT_MILLIS);
        try {
            if (!waiterFinished.await(CLOSE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)) {
                throw new IllegalStateException("PTY native waiter did not terminate");
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while closing PTY process", error);
        }
        join(waiterThread, CLOSE_TIMEOUT_MILLIS);

        if (readerThread.isAlive() || waiterThread.isAlive()) {
            throw new IllegalStateException("PTY reader or waiter thread remains active");
        }
    }

    private static void join(Thread thread, long timeoutMillis) {
        try {
            thread.join(timeoutMillis);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while joining PTY thread", error);
        }
    }
}
