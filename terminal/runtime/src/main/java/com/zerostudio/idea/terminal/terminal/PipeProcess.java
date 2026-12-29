package com.zerostudio.idea.terminal.terminal;

import android.system.OsConstants;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runtime command-process adapter over the terminal emulator's PTY subprocess API.
 *
 * <p>The underlying Android forkpty API combines stdout and stderr on one PTY stream.
 * Consequently this adapter reports combined command output as STDOUT. It does not
 * claim to preserve independent stdout/stderr channels.
 */
public final class PipeProcess implements AutoCloseable {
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

    private final PtyProcess process;
    private final AtomicBoolean stdinClosed = new AtomicBoolean(false);

    private PipeProcess(PtyProcess process) {
        this.process = process;
    }

    public static PipeProcess start(
            String executable,
            String workingDirectory,
            String[] arguments,
            String[] environment,
            Listener listener
    ) throws IOException {
        if (listener == null) throw new IllegalArgumentException("Listener must not be null");
        PtyProcess process = PtyProcess.start(
                executable,
                workingDirectory,
                arguments,
                environment,
                24,
                80,
                new PtyProcessListener() {
                    @Override
                    public void onProcessStarted(int processId, int processGroupId) {
                        listener.onStarted(processId, processGroupId);
                    }

                    @Override
                    public void onOutput(byte[] data, int length) {
                        listener.onOutput(Stream.STDOUT, data, length);
                    }

                    @Override
                    public void onProcessExited(int processId, int exitCode) {
                        listener.onExited(processId, exitCode);
                    }

                    @Override
                    public void onProcessError(int processId, String message, Throwable cause) {
                        listener.onError(processId, message, cause);
                    }
                }
        );
        return new PipeProcess(process);
    }

    public boolean isAlive() {
        return process.isAlive();
    }

    public void writeStdin(byte[] bytes) throws IOException {
        if (stdinClosed.get()) throw new IOException("Command stdin is closed");
        process.write(bytes, 0, bytes.length);
    }

    /**
     * A PTY has no independent pipe EOF. Send the terminal EOT control byte as the
     * closest equivalent, then reject further writes.
     */
    public void closeStdin() throws IOException {
        if (stdinClosed.compareAndSet(false, true) && process.isAlive()) {
            process.write(new byte[]{0x04}, 0, 1);
        }
    }

    public void terminate(boolean graceful) {
        process.terminate(graceful);
    }

    public boolean areResourcesClosed() {
        return process.areResourcesClosed();
    }

    @Override
    public void close() {
        process.close();
    }
}
