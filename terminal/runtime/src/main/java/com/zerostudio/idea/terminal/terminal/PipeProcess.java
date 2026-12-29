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
 * Runtime command process with independent stdin, stdout and stderr pipes.
 *
 * <p>The child is started as a new session leader by ProcessJNI. This guarantees
 * that process-group termination is scoped to the command tree and never targets
 * the application process group.
 */
public final class PipeProcess implements AutoCloseable {
    private static final int READ_BUFFER_SIZE = 16 * 1024;
    private static final long CLOSE_TIMEOUT_MILLIS = 5000L;

    public enum Stream {
        STDOUT,
        STDERR
    }

    public interface Listener {
        void onOutput(Stream stream, byte[] bytes, int length);

        void onStarted(int processId, int processGroupId);

        void onExited(int processId, int exitCode);

        void onError(int processId, String message, Throwable cause);
    }

    private final int processId;
    private final int processGroupId;
    private final int stdinDescriptor;
    private final int stdoutDescriptor;
    private final int stderrDescriptor;
    private final Listener listener;
    private final FileDescriptor stdinFileDescriptor;
    private final FileDescriptor stdoutFileDescriptor;
    private final FileDescriptor stderrFileDescriptor;
    private final FileOutputStream stdin;
    private final FileInputStream stdout;
    private final FileInputStream stderr;
    private final AtomicBoolean alive = new AtomicBoolean(true);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicBoolean stdinClosed = new AtomicBoolean(false);
    private final AtomicInteger exitCode = new AtomicInteger(Integer.MIN_VALUE);
    private final CountDownLatch waiterFinished = new CountDownLatch(1);
    private final Object stdinLock = new Object();
    private final Thread stdoutThread;
    private final Thread stderrThread;
    private final Thread waiterThread;

    private PipeProcess(int[] descriptors, Listener listener) throws ReflectiveOperationException {
        this.processId = descriptors[0];
        this.processGroupId = descriptors[1];
        this.stdinDescriptor = descriptors[2];
        this.stdoutDescriptor = descriptors[3];
        this.stderrDescriptor = descriptors[4];
        this.listener = listener;

        this.stdinFileDescriptor = wrapFileDescriptor(stdinDescriptor);
        this.stdoutFileDescriptor = wrapFileDescriptor(stdoutDescriptor);
        this.stderrFileDescriptor = wrapFileDescriptor(stderrDescriptor);
        this.stdin = new FileOutputStream(stdinFileDescriptor);
        this.stdout = new FileInputStream(stdoutFileDescriptor);
        this.stderr = new FileInputStream(stderrFileDescriptor);

        this.stdoutThread = new Thread(
                () -> readOutput(this.stdout, Stream.STDOUT),
                "ZeroStudio-PipeStdout-" + processId
        );
        this.stderrThread = new Thread(
                () -> readOutput(this.stderr, Stream.STDERR),
                "ZeroStudio-PipeStderr-" + processId
        );
        this.waiterThread = new Thread(this::waitForExit, "ZeroStudio-PipeWaiter-" + processId);
        this.stdoutThread.setDaemon(true);
        this.stderrThread.setDaemon(true);
        this.waiterThread.setDaemon(true);
    }

    public static PipeProcess start(
            String executable,
            String workingDirectory,
            String[] arguments,
            String[] environment,
            Listener listener
    ) throws IOException {
        if (executable == null || executable.isEmpty()) {
            throw new IllegalArgumentException("Executable must not be empty");
        }
        if (workingDirectory == null || workingDirectory.isEmpty()) {
            throw new IllegalArgumentException("Working directory must not be empty");
        }
        if (listener == null) throw new IllegalArgumentException("Listener must not be null");

        int[] descriptors = ProcessJNI.createPipeSubprocess(
                executable,
                workingDirectory,
                arguments,
                environment
        );
        if (descriptors == null || descriptors.length != 5 ||
                descriptors[0] <= 0 || descriptors[1] != descriptors[0] ||
                descriptors[2] < 0 || descriptors[3] < 0 || descriptors[4] < 0) {
            throw new IOException("Native command process returned invalid descriptors");
        }

        final PipeProcess process;
        try {
            process = new PipeProcess(descriptors, listener);
        } catch (ReflectiveOperationException | RuntimeException error) {
            closeDescriptor(descriptors[2]);
            closeDescriptor(descriptors[3]);
            closeDescriptor(descriptors[4]);
            signalProcessGroup(descriptors[1], OsConstants.SIGKILL);
            throw new IOException("Unable to initialize command process streams", error);
        }

        try {
            process.stdoutThread.start();
            process.stderrThread.start();
            process.waiterThread.start();
            listener.onStarted(process.processId, process.processGroupId);
            return process;
        } catch (Throwable error) {
            process.terminate(false);
            process.close();
            if (error instanceof RuntimeException) throw (RuntimeException) error;
            if (error instanceof Error) throw (Error) error;
            throw new IOException("Unable to start command process observers", error);
        }
    }

    private static FileDescriptor wrapFileDescriptor(int fd) throws ReflectiveOperationException {
        FileDescriptor descriptor = new FileDescriptor();
        Field field;
        try {
            field = FileDescriptor.class.getDeclaredField("descriptor");
        } catch (NoSuchFieldException ignored) {
            field = FileDescriptor.class.getDeclaredField("fd");
        }
        field.setAccessible(true);
        field.setInt(descriptor, fd);
        return descriptor;
    }

    private void readOutput(FileInputStream stream, Stream outputStream) {
        byte[] buffer = new byte[READ_BUFFER_SIZE];
        try {
            while (!closed.get()) {
                int count = stream.read(buffer);
                if (count < 0) break;
                if (count > 0) listener.onOutput(outputStream, buffer, count);
            }
        } catch (IOException error) {
            if (!closed.get() && alive.get()) {
                notifyError("Command " + outputStream + " reader failed", error);
            }
        } catch (RuntimeException error) {
            if (!closed.get()) notifyError("Command " + outputStream + " callback failed", error);
        }
    }

    private void waitForExit() {
        try {
            int status = JNI.waitFor(processId);
            exitCode.set(status);
            alive.set(false);
            listener.onExited(processId, status);
        } catch (Throwable error) {
            alive.set(false);
            notifyError("Unable to wait for command process", error);
        } finally {
            waiterFinished.countDown();
        }
    }

    private void notifyError(String message, Throwable error) {
        try {
            listener.onError(processId, message, error);
        } catch (RuntimeException ignored) {
        }
    }

    public boolean isAlive() {
        return alive.get();
    }

    public void writeStdin(byte[] bytes) throws IOException {
        if (bytes == null) throw new NullPointerException("bytes");
        synchronized (stdinLock) {
            if (closed.get() || stdinClosed.get()) throw new IOException("Command stdin is closed");
            if (!alive.get()) throw new IOException("Command process is not running");
            stdin.write(bytes);
            stdin.flush();
        }
    }

    public void closeStdin() {
        synchronized (stdinLock) {
            if (!stdinClosed.compareAndSet(false, true)) return;
            closeStream(stdin);
        }
    }

    public void terminate(boolean graceful) {
        signalProcessGroup(
                processGroupId,
                graceful ? OsConstants.SIGTERM : OsConstants.SIGKILL
        );
    }

    public int getExitCode() {
        return exitCode.get();
    }

    public boolean areResourcesClosed() {
        return closed.get()
                && !stdinFileDescriptor.valid()
                && !stdoutFileDescriptor.valid()
                && !stderrFileDescriptor.valid()
                && !stdoutThread.isAlive()
                && !stderrThread.isAlive()
                && !waiterThread.isAlive();
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;

        if (alive.get()) signalProcessGroup(processGroupId, OsConstants.SIGKILL);

        synchronized (stdinLock) {
            if (stdinClosed.compareAndSet(false, true)) closeStream(stdin);
        }
        closeStream(stdout);
        closeStream(stderr);

        join(stdoutThread, CLOSE_TIMEOUT_MILLIS);
        join(stderrThread, CLOSE_TIMEOUT_MILLIS);
        try {
            if (!waiterFinished.await(CLOSE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)) {
                throw new IllegalStateException("Native command waiter did not terminate");
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while closing command process", error);
        }
        join(waiterThread, CLOSE_TIMEOUT_MILLIS);

        if (stdoutThread.isAlive() || stderrThread.isAlive() || waiterThread.isAlive()) {
            throw new IllegalStateException("Command reader or waiter thread remains active");
        }
    }

    private static void signalProcessGroup(int processGroupId, int signal) {
        try {
            Os.kill(-processGroupId, signal);
        } catch (ErrnoException error) {
            if (error.errno != OsConstants.ESRCH) {
                throw new IllegalStateException("Unable to signal command process group " + processGroupId, error);
            }
        }
    }

    private static void closeDescriptor(int descriptor) {
        if (descriptor < 0) return;
        try {
            JNI.close(descriptor);
        } catch (RuntimeException ignored) {
        }
    }

    private static void closeStream(java.io.Closeable stream) {
        try {
            stream.close();
        } catch (IOException ignored) {
        }
    }

    private static void join(Thread thread, long timeoutMillis) {
        try {
            thread.join(timeoutMillis);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while joining command process thread", error);
        }
    }
}
