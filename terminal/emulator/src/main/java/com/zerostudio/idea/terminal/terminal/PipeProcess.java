package com.zerostudio.idea.terminal.terminal;

import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import java.io.Closeable;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns a non-interactive child process with independent stdin, stdout and
 * stderr pipes. The child is launched directly and placed in its own process
 * group; no shell command string is constructed.
 */
public final class PipeProcess implements Closeable {
    public enum Stream { STDOUT, STDERR }

    public interface Listener {
        void onOutput(Stream stream, byte[] bytes, int length);
        void onStarted(int processId, int processGroupId);
        void onExited(int processId, int exitCode);
        void onError(int processId, String message, Throwable cause);
    }

    private static final int BUFFER_SIZE = 16 * 1024;
    private static final long TERM_GRACE_MILLIS = 1_000L;
    private static final long KILL_WAIT_MILLIS = 5_000L;

    private final int processId;
    private final int processGroupId;
    private final Listener listener;
    private final Object stdinLock = new Object();
    private final AtomicBoolean stdinClosed = new AtomicBoolean(false);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final CountDownLatch exited = new CountDownLatch(1);
    private final Thread stdoutReader;
    private final Thread stderrReader;
    private final Thread waiter;
    private volatile int stdinFd;
    private volatile int stdoutFd;
    private volatile int stderrFd;
    private volatile int exitCode = Integer.MIN_VALUE;

    private PipeProcess(int[] descriptors, Listener listener) {
        if (descriptors == null || descriptors.length != 4 ||
                descriptors[0] <= 0 || descriptors[1] < 0 ||
                descriptors[2] < 0 || descriptors[3] < 0) {
            throw new IllegalStateException("Native pipe process returned invalid descriptors");
        }
        this.processId = descriptors[0];
        this.processGroupId = descriptors[0];
        this.stdinFd = descriptors[1];
        this.stdoutFd = descriptors[2];
        this.stderrFd = descriptors[3];
        this.listener = listener;
        try {
            listener.onStarted(processId, processGroupId);
        } catch (Throwable error) {
            try { Os.kill(-processGroupId, OsConstants.SIGKILL); } catch (ErrnoException ignored) { }
            JNI.close(stdinFd);
            JNI.close(stdoutFd);
            JNI.close(stderrFd);
            JNI.waitFor(processId);
            throw error;
        }
        stdoutReader = reader(Stream.STDOUT, stdoutFd);
        stderrReader = reader(Stream.STDERR, stderrFd);
        waiter = new Thread(this::waitLoop, "ZeroStudio-Pipe-Waiter-" + processId);
        stdoutReader.setDaemon(true);
        stderrReader.setDaemon(true);
        waiter.setDaemon(true);
        stdoutReader.start();
        stderrReader.start();
        waiter.start();
    }

    public static PipeProcess start(
            String executable,
            String workingDirectory,
            String[] arguments,
            String[] environment,
            Listener listener) {
        if (executable == null || executable.isEmpty()) throw new IllegalArgumentException("Executable is required");
        if (workingDirectory == null || workingDirectory.isEmpty()) throw new IllegalArgumentException("Working directory is required");
        if (listener == null) throw new IllegalArgumentException("Listener is required");
        return new PipeProcess(
                JNI.createPipeSubprocess(executable, workingDirectory,
                        arguments == null ? new String[0] : arguments,
                        environment == null ? new String[0] : environment),
                listener);
    }

    public int getProcessId() { return processId; }
    public int getProcessGroupId() { return processGroupId; }
    public boolean isAlive() { return exited.getCount() != 0; }
    public int getExitCode() { return exitCode; }

    public boolean areResourcesClosed() {
        return stdinClosed.get() && stdoutFd < 0 && stderrFd < 0 &&
                exited.getCount() == 0 && !stdoutReader.isAlive() &&
                !stderrReader.isAlive() && !waiter.isAlive();
    }

    public void writeStdin(byte[] bytes) throws IOException {
        if (bytes == null) throw new NullPointerException("bytes");
        synchronized (stdinLock) {
            if (stdinClosed.get() || !isAlive()) throw new IOException("Command stdin is closed");
            int offset = 0;
            while (offset < bytes.length) {
                int count = JNI.writeBytes(stdinFd, bytes, offset, bytes.length - offset);
                if (count <= 0) throw new IOException("Command stdin pipe write failed");
                offset += count;
            }
        }
    }

    public void closeStdin() {
        synchronized (stdinLock) {
            if (stdinClosed.compareAndSet(false, true)) {
                int fd = stdinFd;
                stdinFd = -1;
                if (fd >= 0) JNI.close(fd);
            }
        }
    }

    public void terminate(boolean graceful) throws IOException {
        if (!isAlive()) return;
        int signal = graceful ? OsConstants.SIGTERM : OsConstants.SIGKILL;
        try {
            Os.kill(-processGroupId, signal);
        } catch (ErrnoException error) {
            if (error.errno != OsConstants.ESRCH) throw new IOException("Unable to signal command process group", error);
        }
    }

    private Thread reader(Stream stream, int fd) {
        Thread thread = new Thread(() -> {
            byte[] buffer = new byte[BUFFER_SIZE];
            try {
                while (true) {
                    int count = JNI.readBytes(fd, buffer, buffer.length);
                    if (count < 0) break;
                    if (count == 0) continue;
                    listener.onOutput(stream, buffer.clone(), count);
                }
            } catch (Throwable error) {
                if (!closed.get()) listener.onError(processId, stream + " reader failed", error);
            }
        }, "ZeroStudio-Pipe-" + stream + "-" + processId);
        return thread;
    }

    private void waitLoop() {
        boolean waitConfirmed = false;
        while (!waitConfirmed) {
            try {
                int status = JNI.waitFor(processId);
                if (status == Integer.MIN_VALUE) {
                    listener.onError(processId, "waitpid did not confirm command process exit; retaining pipe descriptors", null);
                    Thread.sleep(1_000L);
                    continue;
                }
                exitCode = status;
                waitConfirmed = true;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                listener.onError(processId, "Command process waiter was interrupted; exit remains unconfirmed", interrupted);
                return;
            } catch (Throwable error) {
                listener.onError(processId, "Command process waiter failed; exit remains unconfirmed", error);
                try {
                    Thread.sleep(1_000L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
        while (true) {
            try {
                terminateRemainingGroup();
                break;
            } catch (IOException error) {
                listener.onError(processId, "Command descendants could not be confirmed dead; retaining pipe resources", error);
                try {
                    Thread.sleep(1_000L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
        closeStdin();
        closeOutputDescriptors();
        exited.countDown();
        join(stdoutReader);
        join(stderrReader);
        if (stdoutReader.isAlive() || stderrReader.isAlive()) {
            listener.onError(processId, "Command output readers did not terminate", null);
        } else {
            listener.onExited(processId, exitCode);
        }
    }

    private void terminateRemainingGroup() throws IOException {
        long deadline = android.os.SystemClock.elapsedRealtime() + KILL_WAIT_MILLIS;
        while (groupAlive()) {
            try {
                Os.kill(-processGroupId, OsConstants.SIGKILL);
            } catch (ErrnoException error) {
                if (error.errno != OsConstants.ESRCH) throw new IOException("Unable to terminate command descendants", error);
            }
            if (android.os.SystemClock.elapsedRealtime() >= deadline) {
                throw new IOException("Command process group did not exit");
            }
            try {
                Thread.sleep(25L);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while cleaning command process group", error);
            }
        }
    }

    private boolean groupAlive() throws IOException {
        try {
            Os.kill(-processGroupId, 0);
            return true;
        } catch (ErrnoException error) {
            if (error.errno == OsConstants.ESRCH) return false;
            throw new IOException("Unable to inspect command process group", error);
        }
    }

    private void closeOutputDescriptors() {
        int out = stdoutFd;
        int err = stderrFd;
        stdoutFd = -1;
        stderrFd = -1;
        if (out >= 0) JNI.close(out);
        if (err >= 0) JNI.close(err);
    }

    private static void join(Thread thread) {
        if (Thread.currentThread() == thread) return;
        try {
            thread.join(2_000L);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() throws IOException {
        if (!closed.compareAndSet(false, true)) return;
        try {
            closeStdin();
            if (isAlive()) {
                terminate(true);
                if (!exited.await(TERM_GRACE_MILLIS, TimeUnit.MILLISECONDS)) {
                    terminate(false);
                    if (!exited.await(KILL_WAIT_MILLIS, TimeUnit.MILLISECONDS)) {
                        throw new IOException("Command process group exit and pipe cleanup were not confirmed");
                    }
                }
            }
            if (isAlive()) throw new IOException("Command process exit remains unconfirmed");
            closeOutputDescriptors();
            join(stdoutReader);
            join(stderrReader);
            join(waiter);
            if (stdoutReader.isAlive() || stderrReader.isAlive() || waiter.isAlive()) {
                throw new IOException("Command process reader or waiter thread remains active");
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            closed.set(false);
            throw new IOException("Interrupted while closing command process", error);
        } catch (IOException error) {
            closed.set(false);
            throw error;
        }
    }
}
