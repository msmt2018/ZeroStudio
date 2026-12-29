package com.zerostudio.idea.terminal.terminal;

import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import java.io.Closeable;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns one native PTY master descriptor and its child process.
 *
 * The process is created by the same forkpty-compatible JNI implementation used
 * by TerminalSession. The child calls setsid(), therefore its PID is also the
 * process-group/session ID and descendants inherit that group unless they
 * deliberately detach. Call close() from a worker thread, never the main thread.
 */
public final class PtyProcess implements Closeable {
    private static final int DEFAULT_READ_BUFFER_SIZE = 16 * 1024;
    private static final long TERM_GRACE_MILLIS = 1_000L;
    private static final long KILL_WAIT_MILLIS = 3_000L;

    private final Object writeLock = new Object();
    private final AtomicBoolean closing = new AtomicBoolean(false);
    private final AtomicBoolean descriptorClosed = new AtomicBoolean(false);
    private final CountDownLatch exited = new CountDownLatch(1);
    private final PtyProcessListener listener;
    private final int masterFileDescriptor;
    private final int processId;
    private final Thread readerThread;
    private final Thread waiterThread;
    private volatile int exitCode = Integer.MIN_VALUE;

    private PtyProcess(
            int masterFileDescriptor,
            int processId,
            PtyProcessListener listener
    ) {
        if (masterFileDescriptor < 0) {
            throw new IllegalStateException("Native PTY creation returned an invalid file descriptor");
        }
        if (processId <= 0) {
            JNI.close(masterFileDescriptor);
            throw new IllegalStateException("Native PTY creation returned an invalid process id");
        }
        this.masterFileDescriptor = masterFileDescriptor;
        this.processId = processId;
        this.listener = listener;
        try {
            listener.onProcessStarted(processId, processId);
        } catch (Throwable callbackFailure) {
            try {
                Os.kill(-processId, OsConstants.SIGKILL);
            } catch (ErrnoException ignored) {
                try {
                    Os.kill(processId, OsConstants.SIGKILL);
                } catch (ErrnoException ignoredAgain) {
                    // The child may already have exited.
                }
            }
            try {
                JNI.waitFor(processId);
            } finally {
                JNI.close(masterFileDescriptor);
            }
            if (callbackFailure instanceof RuntimeException) throw (RuntimeException) callbackFailure;
            if (callbackFailure instanceof Error) throw (Error) callbackFailure;
            throw new IllegalStateException("PTY start callback failed", callbackFailure);
        }

        readerThread = new Thread(this::readLoop, "ZeroStudio-PTY-Reader-" + processId);
        readerThread.setDaemon(true);
        waiterThread = new Thread(this::waitLoop, "ZeroStudio-PTY-Waiter-" + processId);
        waiterThread.setDaemon(true);
        readerThread.start();
        waiterThread.start();
    }

    public static PtyProcess start(
            String executable,
            String workingDirectory,
            String[] arguments,
            String[] environment,
            int rows,
            int columns,
            PtyProcessListener listener
    ) {
        if (executable == null || executable.isEmpty()) {
            throw new IllegalArgumentException("PTY executable must not be empty");
        }
        if (workingDirectory == null || workingDirectory.isEmpty()) {
            throw new IllegalArgumentException("PTY working directory must not be empty");
        }
        if (rows <= 0 || columns <= 0) {
            throw new IllegalArgumentException("PTY dimensions must be positive");
        }
        if (listener == null) {
            throw new IllegalArgumentException("PTY listener must not be null");
        }
        int[] pid = new int[1];
        String[] suppliedArguments = arguments == null ? new String[0] : arguments;
        String[] argv = new String[suppliedArguments.length + 1];
        argv[0] = executable;
        System.arraycopy(suppliedArguments, 0, argv, 1, suppliedArguments.length);
        int fd = JNI.createSubprocess(
                executable,
                workingDirectory,
                argv,
                environment == null ? new String[0] : environment,
                pid,
                rows,
                columns,
                0,
                0
        );
        return new PtyProcess(fd, pid[0], listener);
    }

    public int getProcessId() {
        return processId;
    }

    public int getProcessGroupId() {
        return processId;
    }

    public boolean isAlive() {
        return exited.getCount() != 0;
    }

    /** True only after the native descriptor is closed and the output reader has exited. */
    public boolean areResourcesClosed() {
        return descriptorClosed.get() && exited.getCount() == 0 && !readerThread.isAlive() && !waiterThread.isAlive();
    }

    public int getExitCode() {
        return exitCode;
    }

    /** Writes raw UTF-8 or terminal control bytes without character conversion. */
    public void write(byte[] data, int offset, int length) throws IOException {
        if (data == null) throw new NullPointerException("data");
        if (offset < 0 || length < 0 || offset + length > data.length) {
            throw new IndexOutOfBoundsException("Invalid PTY write range");
        }
        if (length == 0) return;
        synchronized (writeLock) {
            if (closing.get() || descriptorClosed.get()) {
                throw new IOException("PTY is closing");
            }
            int written = 0;
            while (written < length) {
                int count = JNI.writeBytes(masterFileDescriptor, data, offset + written, length - written);
                if (count <= 0) throw new IOException("PTY write failed or returned zero bytes");
                written += count;
            }
        }
    }

    public void resize(int rows, int columns, int cellWidthPixels, int cellHeightPixels) {
        if (rows <= 0 || columns <= 0) {
            throw new IllegalArgumentException("PTY dimensions must be positive");
        }
        synchronized (writeLock) {
            if (descriptorClosed.get()) return;
            JNI.setPtyWindowSize(
                    masterFileDescriptor,
                    rows,
                    columns,
                    Math.max(0, cellWidthPixels),
                    Math.max(0, cellHeightPixels)
            );
        }
    }

    public boolean signal(int signal) {
        if (!isAlive()) return false;
        try {
            Os.kill(-processId, signal);
            return true;
        } catch (ErrnoException groupError) {
            try {
                Os.kill(processId, signal);
                return true;
            } catch (ErrnoException processError) {
                if (processError.errno != OsConstants.ESRCH) {
                    listener.onProcessError(processId, "Unable to signal PTY process", processError);
                }
                return false;
            }
        }
    }

    private void readLoop() {
        byte[] buffer = new byte[DEFAULT_READ_BUFFER_SIZE];
        try {
            while (!closing.get() && !descriptorClosed.get()) {
                int count = JNI.readBytes(masterFileDescriptor, buffer, buffer.length);
                if (count < 0) break;
                if (count == 0) continue;
                listener.onOutput(Arrays.copyOf(buffer, count), count);
            }
        } catch (Throwable error) {
            if (!closing.get()) {
                listener.onProcessError(processId, "PTY output reader failed", error);
            }
        }
    }

    private void waitLoop() {
        try {
            int status = JNI.waitFor(processId);
            exitCode = status;
        } catch (Throwable error) {
            listener.onProcessError(processId, "PTY process waiter failed", error);
        } finally {
            closeDescriptor();
            exited.countDown();
            joinReader();
            if (readerThread.isAlive()) {
                listener.onProcessError(
                        processId,
                        "PTY output reader did not terminate after the master descriptor was closed; retain Rootfs ownership",
                        null
                );
            } else {
                listener.onProcessExited(processId, exitCode);
            }
        }
    }

    private void closeDescriptor() {
        synchronized (writeLock) {
            if (descriptorClosed.compareAndSet(false, true)) {
                JNI.close(masterFileDescriptor);
            }
        }
    }

    @Override
    public void close() {
        boolean firstClose = closing.compareAndSet(false, true);
        if (isAlive()) {
            signal(firstClose ? OsConstants.SIGTERM : OsConstants.SIGKILL);
            try {
                if (!exited.await(TERM_GRACE_MILLIS, TimeUnit.MILLISECONDS)) {
                    signal(OsConstants.SIGKILL);
                    if (!exited.await(KILL_WAIT_MILLIS, TimeUnit.MILLISECONDS)) {
                        listener.onProcessError(
                                processId,
                                "PTY process did not exit after SIGKILL; descriptor and owner must remain retained",
                                null
                        );
                        return;
                    }
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                signal(OsConstants.SIGKILL);
                return;
            }
        }
        closeDescriptor();
        joinReader();
        joinWaiter();
    }

    private void joinReader() {
        if (Thread.currentThread() == readerThread) return;
        try {
            readerThread.join(1_000L);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void joinWaiter() {
        if (Thread.currentThread() == waiterThread) return;
        try {
            waiterThread.join(1_000L);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
