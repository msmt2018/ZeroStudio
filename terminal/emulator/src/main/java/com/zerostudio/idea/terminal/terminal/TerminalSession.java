package com.zerostudio.idea.terminal.terminal;

import android.annotation.SuppressLint;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * A terminal session, consisting of a process coupled to a terminal interface.
 * <p>
 * The subprocess will be executed by the constructor, and when the size is made known by a call to
 * {@link #updateSize(int, int, int, int)} terminal emulation will begin and threads will be spawned to handle the subprocess I/O.
 * All terminal emulation and callback methods will be performed on the main thread.
 * <p>
 * The child process may be exited forcefully by using the {@link #finishIfRunning()} method.
 * <p>
 * NOTE: The terminal session may outlive the EmulatorView, so be careful with callbacks!
 */
public final class TerminalSession extends TerminalOutput {

    private static final int MSG_NEW_INPUT = 1;
    private static final int MSG_PROCESS_EXITED = 4;

    public final String mHandle = UUID.randomUUID().toString();

    TerminalEmulator mEmulator;

    /**
     * A queue written to from a separate thread when the process outputs, and read by main thread to process by
     * terminal emulator.
     */
    final ByteQueue mProcessToTerminalIOQueue = new ByteQueue(64 * 1024);
    /**
     * A queue written to from the main thread due to user interaction, and read by another thread which forwards by
     * writing to the {@link #mTerminalFileDescriptor}.
     */
    final ByteQueue mTerminalToProcessIOQueue = new ByteQueue(4096);
    /** Buffer to write translate code points into utf8 before writing to mTerminalToProcessIOQueue */
    private final byte[] mUtf8InputBuffer = new byte[5];

    /** Callback which gets notified when a session finishes or changes title. */
    TerminalSessionClient mClient;

    /** The pid of the shell process. 0 if not started and -1 if finished running. */
    volatile int mShellPid;

    /** The exit status of the shell process. Only valid if ${@link #mShellPid} is -1. */
    int mShellExitStatus;

    /**
     * The file descriptor referencing the master half of a pseudo-terminal pair, resulting from calling
     * {@link JNI#createSubprocess(String, String, String[], String[], int[], int, int, int, int)}.
     */
    private volatile int mTerminalFileDescriptor = -1;
    private volatile FileInputStream mTerminalInputStream;
    private volatile FileOutputStream mTerminalOutputStream;

    /** Set by the application for user identification of session, not by terminal. */
    public String mSessionName;

    final Handler mMainThreadHandler = new MainThreadHandler(Looper.getMainLooper());

    private final String mShellPath;
    private final String mCwd;
    private final String[] mArgs;
    private final String[] mEnv;
    private final Integer mTranscriptRows;
    private volatile boolean mExternalProcess;
    private volatile boolean mResourcesCleanedUp;
    private volatile boolean mStartupRollback;
    private volatile boolean mStartupFailed;
    private volatile InputStream mExternalOutput;
    private volatile OutputStream mExternalInput;
    private volatile ExternalPtyControl mExternalPtyControl;
    private volatile Thread mInputReaderThread;
    private volatile Thread mOutputWriterThread;
    private volatile Thread mProcessWaiterThread;
    private final TerminalProcessExitGate mProcessExitGate = new TerminalProcessExitGate();

    /** Control callbacks for a PTY whose process is owned by Terminal Runtime. */
    public interface ExternalPtyControl {
        void resize(int columns, int rows, int cellWidthPixels, int cellHeightPixels);
        void terminate();
    }


    private static final String LOG_TAG = "TerminalSession";

    public TerminalSession(String shellPath, String cwd, String[] args, String[] env, Integer transcriptRows, TerminalSessionClient client) {
        this.mShellPath = shellPath;
        this.mCwd = cwd;
        this.mArgs = args;
        this.mEnv = env;
        this.mTranscriptRows = transcriptRows;
        this.mClient = client;
    }

    /**
     * @param client The {@link TerminalSessionClient} interface implementation to allow
     *               for communication between {@link TerminalSession} and its client.
     */
    public void updateTerminalSessionClient(TerminalSessionClient client) {
        mClient = client;

        if (mEmulator != null)
            mEmulator.updateTerminalSessionClient(client);
    }

    /** Inform the attached pty of the new size and reflow or initialize the emulator. */
    public void updateSize(int columns, int rows, int cellWidthPixels, int cellHeightPixels) {
        if (mEmulator == null) {
            initializeEmulator(columns, rows, cellWidthPixels, cellHeightPixels);
        } else {
            if (mExternalProcess) {
                ExternalPtyControl control = mExternalPtyControl;
                if (control != null) control.resize(columns, rows, cellWidthPixels, cellHeightPixels);
            } else {
                int terminalFileDescriptor = mTerminalFileDescriptor;
                if (terminalFileDescriptor >= 0) {
                    JNI.setPtyWindowSize(terminalFileDescriptor, rows, columns, cellWidthPixels, cellHeightPixels);
                }
            }
            mEmulator.resize(columns, rows, cellWidthPixels, cellHeightPixels);
        }
    }

    /**
     * Initializes emulator I/O for a PTY owned by Terminal Runtime in another process.
     * The supplied streams carry raw PTY bytes between the emulator and Runtime IPC.
     */
    public synchronized void initializeExternalEmulator(
            int columns, int rows, int cellWidthPixels, int cellHeightPixels,
            int processId, InputStream processOutput, OutputStream processInput,
            ExternalPtyControl control) {
        if (mEmulator != null) throw new IllegalStateException("Terminal emulator is already initialized");
        if (processId <= 0) throw new IllegalArgumentException("External PTY process id must be positive");
        if (processOutput == null || processInput == null || control == null) {
            throw new IllegalArgumentException("External PTY streams and control must not be null");
        }
        if (mStartupFailed || mResourcesCleanedUp) {
            throw new IllegalStateException("Terminal session startup has already failed or been cleaned up");
        }

        boolean inputReaderStarted = false;
        boolean outputWriterStarted = false;
        try {
            mExternalProcess = true;
            mProcessExitGate.reset();
            mExternalOutput = processOutput;
            mExternalInput = processInput;
            mExternalPtyControl = control;
            mShellPid = processId;
            TerminalEmulator emulator = new TerminalEmulator(
                    this, columns, rows, cellWidthPixels, cellHeightPixels, mTranscriptRows, mClient);
            mEmulator = emulator;
            mClient.setTerminalShellPid(this, processId);

            Thread inputReader = new Thread("TermSessionExternalInputReader[pid=" + processId + "]") {
                @Override
                public void run() {
                    try (InputStream input = processOutput) {
                        byte[] buffer = new byte[4096];
                        while (true) {
                            int read = input.read(buffer);
                            if (read < 0) return;
                            if (!mProcessToTerminalIOQueue.write(buffer, 0, read)) return;
                            mMainThreadHandler.sendEmptyMessage(MSG_NEW_INPUT);
                        }
                    } catch (IOException ignored) {
                        // Runtime session shutdown closes the stream to unblock this reader.
                    } finally {
                        markInputReaderReachedEof();
                    }
                }
            };
            mInputReaderThread = inputReader;
            inputReader.start();
            inputReaderStarted = true;

            Thread outputWriter = new Thread("TermSessionExternalOutputWriter[pid=" + processId + "]") {
                @Override
                public void run() {
                    byte[] buffer = new byte[4096];
                    try (OutputStream output = processInput) {
                        while (true) {
                            int count = mTerminalToProcessIOQueue.read(buffer, true);
                            if (count < 0) return;
                            output.write(buffer, 0, count);
                            output.flush();
                        }
                    } catch (IOException ignored) {
                        // Runtime session shutdown closes the stream and queue.
                    }
                }
            };
            mOutputWriterThread = outputWriter;
            outputWriter.start();
            outputWriterStarted = true;
        } catch (RuntimeException | Error startupFailure) {
            rollbackExternalStartup(
                    processId, processOutput, processInput, control,
                    inputReaderStarted, outputWriterStarted);
            throw startupFailure;
        }
    }

    /**
     * Rolls back a partially initialized Runtime-owned PTY without joining workers
     * on the caller thread. The control endpoint remains the process owner.
     */
    private void rollbackExternalStartup(
            int processId,
            InputStream processOutput,
            OutputStream processInput,
            ExternalPtyControl control,
            boolean inputReaderStarted,
            boolean outputWriterStarted) {
        mStartupRollback = true;
        mStartupFailed = true;
        mResourcesCleanedUp = true;
        mShellPid = -1;
        mShellExitStatus = 127;
        mEmulator = null;
        mMainThreadHandler.removeMessages(MSG_NEW_INPUT);
        mMainThreadHandler.removeMessages(MSG_PROCESS_EXITED);

        mTerminalToProcessIOQueue.close();
        mProcessToTerminalIOQueue.close();
        mExternalOutput = null;
        mExternalInput = null;
        mExternalPtyControl = null;
        closeQuietly(processOutput);
        closeQuietly(processInput);
        try {
            control.terminate();
        } catch (RuntimeException ignored) {
            // Preserve the original startup failure; the Runtime owner handles process recovery.
        }

        final Thread inputReader = mInputReaderThread;
        final Thread outputWriter = mOutputWriterThread;
        final boolean joinInputReader = inputReaderStarted;
        final boolean joinOutputWriter = outputWriterStarted;
        Thread reaper = new Thread("TermSessionExternalStartupRollback[pid=" + processId + "]") {
            @Override
            public void run() {
                if (joinInputReader && inputReader != null) joinUninterruptibly(inputReader);
                if (joinOutputWriter && outputWriter != null) joinUninterruptibly(outputWriter);
                synchronized (TerminalSession.this) {
                    if (mInputReaderThread == inputReader) mInputReaderThread = null;
                    if (mOutputWriterThread == outputWriter) mOutputWriterThread = null;
                }
            }
        };
        reaper.setDaemon(true);
        reaper.start();
    }

    /** Completes an externally-owned process after all bytes preceding stream EOF are queued. */
    public void finishExternalSession(int exitStatus) {
        if (!mExternalProcess) throw new IllegalStateException("This is not an external PTY session");
        if (mShellPid == -1) return;
        Integer readyExitStatus = mProcessExitGate.requestExit(exitStatus);
        if (readyExitStatus != null) dispatchProcessExit(readyExitStatus);
    }

    private void markInputReaderReachedEof() {
        if (mStartupRollback) return;
        Integer readyExitStatus = mProcessExitGate.markInputReaderEof();
        if (readyExitStatus != null) dispatchProcessExit(readyExitStatus);
    }

    private void requestProcessExit(int exitStatus) {
        if (mStartupRollback || mShellPid == -1) return;
        Integer readyExitStatus = mProcessExitGate.requestExit(exitStatus);
        if (readyExitStatus != null) dispatchProcessExit(readyExitStatus);
    }

    private void dispatchProcessExit(int exitStatus) {
        mMainThreadHandler.sendMessage(mMainThreadHandler.obtainMessage(MSG_PROCESS_EXITED, exitStatus));
    }

    /** The terminal title as set through escape sequences or null if none set. */
    public String getTitle() {
        return (mEmulator == null) ? null : mEmulator.getTitle();
    }

    /**
     * Set the terminal emulator's window size and start terminal emulation.
     *
     * @param columns The number of columns in the terminal window.
     * @param rows    The number of rows in the terminal window.
     */
    public synchronized void initializeEmulator(int columns, int rows, int cellWidthPixels, int cellHeightPixels) {
        if (mEmulator != null) {
            throw new IllegalStateException("Terminal emulator is already initialized");
        }
        if (mStartupFailed || mResourcesCleanedUp) {
            throw new IllegalStateException("Terminal session startup has already failed or been cleaned up");
        }

        int processId = 0;
        int terminalFileDescriptor = -1;
        FileInputStream terminalInput = null;
        FileOutputStream terminalOutput = null;
        boolean inputReaderStarted = false;
        boolean outputWriterStarted = false;
        boolean processWaiterStarted = false;

        try {
            int[] processIdArray = new int[1];
            terminalFileDescriptor = JNI.createSubprocess(
                    mShellPath, mCwd, mArgs, mEnv, processIdArray,
                    rows, columns, cellWidthPixels, cellHeightPixels);
            processId = processIdArray[0];
            if (terminalFileDescriptor < 0 || processId <= 0) {
                throw new IllegalStateException("Native PTY creation returned an invalid descriptor or process ID");
            }

            FileDescriptor wrappedDescriptor = wrapFileDescriptor(terminalFileDescriptor, mClient);
            terminalInput = new FileInputStream(wrappedDescriptor);
            mTerminalFileDescriptor = terminalFileDescriptor;
            mTerminalInputStream = terminalInput;

            terminalOutput = new FileOutputStream(wrappedDescriptor);
            mTerminalOutputStream = terminalOutput;

            TerminalEmulator emulator = new TerminalEmulator(
                    this, columns, rows, cellWidthPixels, cellHeightPixels, mTranscriptRows, mClient);

            final int sessionProcessId = processId;
            final FileInputStream inputStream = terminalInput;
            final FileOutputStream outputStream = terminalOutput;

            mShellPid = sessionProcessId;
            mProcessExitGate.reset();
            mClient.setTerminalShellPid(this, sessionProcessId);

            Thread inputReader = new Thread("TermSessionInputReader[pid=" + sessionProcessId + "]") {
                @Override
                public void run() {
                    try (InputStream termIn = inputStream) {
                        final byte[] buffer = new byte[4096];
                        while (true) {
                            int read = termIn.read(buffer);
                            if (read == -1) return;
                            if (!mProcessToTerminalIOQueue.write(buffer, 0, read)) return;
                            mMainThreadHandler.sendEmptyMessage(MSG_NEW_INPUT);
                        }
                    } catch (Exception ignored) {
                        // Stream closure is part of normal session teardown.
                    } finally {
                        markInputReaderReachedEof();
                    }
                }
            };

            Thread outputWriter = new Thread("TermSessionOutputWriter[pid=" + sessionProcessId + "]") {
                @Override
                public void run() {
                    final byte[] buffer = new byte[4096];
                    try (FileOutputStream termOut = outputStream) {
                        while (true) {
                            int bytesToWrite = mTerminalToProcessIOQueue.read(buffer, true);
                            if (bytesToWrite == -1) return;
                            termOut.write(buffer, 0, bytesToWrite);
                        }
                    } catch (IOException ignored) {
                        // Stream closure is part of normal session teardown.
                    }
                }
            };

            Thread processWaiter = new Thread("TermSessionWaiter[pid=" + sessionProcessId + "]") {
                @Override
                public void run() {
                    try {
                        int processExitCode = JNI.waitFor(sessionProcessId);
                        requestProcessExit(processExitCode);
                    }
                }
            };

            mInputReaderThread = inputReader;
            mOutputWriterThread = outputWriter;
            mProcessWaiterThread = processWaiter;
            mEmulator = emulator;

            inputReader.start();
            inputReaderStarted = true;

            outputWriter.start();
            outputWriterStarted = true;

            processWaiter.start();
            processWaiterStarted = true;
        } catch (RuntimeException | Error startupFailure) {
            rollbackNativeStartup(
                    processId,
                    terminalFileDescriptor,
                    terminalInput,
                    terminalOutput,
                    inputReaderStarted,
                    outputWriterStarted,
                    processWaiterStarted);
            throw startupFailure;
        }
    }

    /**
     * Rolls back a partially initialized native PTY without blocking the caller.
     * A dedicated reaper owns the final wait/join operations.
     */
    private void rollbackNativeStartup(
            int processId,
            int terminalFileDescriptor,
            FileInputStream terminalInput,
            FileOutputStream terminalOutput,
            boolean inputReaderStarted,
            boolean outputWriterStarted,
            boolean processWaiterStarted) {
        mStartupRollback = true;
        mStartupFailed = true;
        mResourcesCleanedUp = true;
        mShellPid = -1;
        mShellExitStatus = 127;
        mEmulator = null;
        mMainThreadHandler.removeMessages(MSG_NEW_INPUT);
        mMainThreadHandler.removeMessages(MSG_PROCESS_EXITED);

        mTerminalToProcessIOQueue.close();
        mProcessToTerminalIOQueue.close();

        mTerminalInputStream = null;
        mTerminalOutputStream = null;
        mTerminalFileDescriptor = -1;
        closeQuietly(terminalInput);
        closeQuietly(terminalOutput);

        if (processId > 0) {
            try {
                Os.kill(-processId, OsConstants.SIGKILL);
            } catch (ErrnoException groupFailure) {
                try {
                    Os.kill(processId, OsConstants.SIGKILL);
                } catch (ErrnoException ignored) {
                    // The child may have exited between startup failure and rollback.
                }
            }
        } else if (terminalFileDescriptor >= 0 && terminalInput == null) {
            // No Java stream took ownership of the raw descriptor.
            JNI.close(terminalFileDescriptor);
        }

        final Thread inputReader = mInputReaderThread;
        final Thread outputWriter = mOutputWriterThread;
        final Thread processWaiter = mProcessWaiterThread;
        final boolean joinInputReader = inputReaderStarted;
        final boolean joinOutputWriter = outputWriterStarted;
        final boolean joinProcessWaiter = processWaiterStarted;
        final int childPid = processId;
        Thread reaper = new Thread("TermSessionStartupRollback[pid=" + childPid + "]") {
            @Override
            public void run() {
                if (joinProcessWaiter && processWaiter != null) {
                    joinUninterruptibly(processWaiter);
                } else if (childPid > 0) {
                    JNI.waitFor(childPid);
                }
                if (joinInputReader && inputReader != null) joinUninterruptibly(inputReader);
                if (joinOutputWriter && outputWriter != null) joinUninterruptibly(outputWriter);

                synchronized (TerminalSession.this) {
                    if (mInputReaderThread == inputReader) mInputReaderThread = null;
                    if (mOutputWriterThread == outputWriter) mOutputWriterThread = null;
                    if (mProcessWaiterThread == processWaiter) mProcessWaiterThread = null;
                }
            }
        };
        reaper.setDaemon(true);
        reaper.start();
    }

    private static void joinUninterruptibly(Thread thread) {
        boolean interrupted = false;
        while (thread.isAlive()) {
            try {
                thread.join();
            } catch (InterruptedException ignored) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    /** Write data to the shell process. */
    @Override
    public void write(byte[] data, int offset, int count) {
        if (mShellPid > 0) mTerminalToProcessIOQueue.write(data, offset, count);
    }

    /** Write the Unicode code point to the terminal encoded in UTF-8. */
    public void writeCodePoint(boolean prependEscape, int codePoint) {
        if (codePoint > 1114111 || (codePoint >= 0xD800 && codePoint <= 0xDFFF)) {
            // 1114111 (= 2**16 + 1024**2 - 1) is the highest code point, [0xD800,0xDFFF] is the surrogate range.
            throw new IllegalArgumentException("Invalid code point: " + codePoint);
        }

        int bufferPosition = 0;
        if (prependEscape) mUtf8InputBuffer[bufferPosition++] = 27;

        if (codePoint <= /* 7 bits */0b1111111) {
            mUtf8InputBuffer[bufferPosition++] = (byte) codePoint;
        } else if (codePoint <= /* 11 bits */0b11111111111) {
            /* 110xxxxx leading byte with leading 5 bits */
            mUtf8InputBuffer[bufferPosition++] = (byte) (0b11000000 | (codePoint >> 6));
            /* 10xxxxxx continuation byte with following 6 bits */
            mUtf8InputBuffer[bufferPosition++] = (byte) (0b10000000 | (codePoint & 0b111111));
        } else if (codePoint <= /* 16 bits */0b1111111111111111) {
            /* 1110xxxx leading byte with leading 4 bits */
            mUtf8InputBuffer[bufferPosition++] = (byte) (0b11100000 | (codePoint >> 12));
            /* 10xxxxxx continuation byte with following 6 bits */
            mUtf8InputBuffer[bufferPosition++] = (byte) (0b10000000 | ((codePoint >> 6) & 0b111111));
            /* 10xxxxxx continuation byte with following 6 bits */
            mUtf8InputBuffer[bufferPosition++] = (byte) (0b10000000 | (codePoint & 0b111111));
        } else { /* We have checked codePoint <= 1114111 above, so we have max 21 bits = 0b111111111111111111111 */
            /* 11110xxx leading byte with leading 3 bits */
            mUtf8InputBuffer[bufferPosition++] = (byte) (0b11110000 | (codePoint >> 18));
            /* 10xxxxxx continuation byte with following 6 bits */
            mUtf8InputBuffer[bufferPosition++] = (byte) (0b10000000 | ((codePoint >> 12) & 0b111111));
            /* 10xxxxxx continuation byte with following 6 bits */
            mUtf8InputBuffer[bufferPosition++] = (byte) (0b10000000 | ((codePoint >> 6) & 0b111111));
            /* 10xxxxxx continuation byte with following 6 bits */
            mUtf8InputBuffer[bufferPosition++] = (byte) (0b10000000 | (codePoint & 0b111111));
        }
        write(mUtf8InputBuffer, 0, bufferPosition);
    }

    public TerminalEmulator getEmulator() {
        return mEmulator;
    }

    /** Notify the {@link #mClient} that the screen has changed. */
    protected void notifyScreenUpdate() {
        mClient.onTextChanged(this);
    }

    /** Reset state for terminal emulator state. */
    public void reset() {
        mEmulator.reset();
        notifyScreenUpdate();
    }

    /** Finish this terminal session by sending SIGKILL to the shell. */
    public void finishIfRunning() {
        if (isRunning()) {
            if (mExternalProcess) {
                ExternalPtyControl control = mExternalPtyControl;
                if (control != null) control.terminate();
                return;
            }
            try {
                Os.kill(mShellPid, OsConstants.SIGKILL);
            } catch (ErrnoException e) {
                Logger.logWarn(mClient, LOG_TAG, "Failed sending SIGKILL: " + e.getMessage());
            }
        }
    }

    /** Cleanup resources when the process exits. */
    void cleanupResources(int exitStatus) {
        synchronized (this) {
            if (mResourcesCleanedUp) return;
            mResourcesCleanedUp = true;
            mShellPid = -1;
            mShellExitStatus = exitStatus;
        }

        // Stop the reader and writer threads, and close the I/O streams
        mTerminalToProcessIOQueue.close();
        mProcessToTerminalIOQueue.close();
        if (mExternalProcess) {
            InputStream externalOutput = mExternalOutput;
            OutputStream externalInput = mExternalInput;
            mExternalOutput = null;
            mExternalInput = null;
            closeQuietly(externalOutput);
            closeQuietly(externalInput);
            mExternalPtyControl = null;
        } else {
            FileInputStream terminalInput = mTerminalInputStream;
            FileOutputStream terminalOutput = mTerminalOutputStream;
            mTerminalInputStream = null;
            mTerminalOutputStream = null;
            mTerminalFileDescriptor = -1;
            closeQuietly(terminalInput);
            closeQuietly(terminalOutput);
        }
        startIoReaper();
    }

    private void startIoReaper() {
        final Thread inputReader = mInputReaderThread;
        final Thread outputWriter = mOutputWriterThread;
        final Thread processWaiter = mProcessWaiterThread;
        if (inputReader == null && outputWriter == null && processWaiter == null) return;

        Thread reaper = new Thread("TermSessionIoCleanupReaper") {
            @Override
            public void run() {
                if (inputReader != null && inputReader != Thread.currentThread()) {
                    joinUninterruptibly(inputReader);
                }
                if (outputWriter != null && outputWriter != Thread.currentThread()) {
                    joinUninterruptibly(outputWriter);
                }
                if (processWaiter != null && processWaiter != Thread.currentThread()) {
                    joinUninterruptibly(processWaiter);
                }
                synchronized (TerminalSession.this) {
                    if (mInputReaderThread == inputReader) mInputReaderThread = null;
                    if (mOutputWriterThread == outputWriter) mOutputWriterThread = null;
                    if (mProcessWaiterThread == processWaiter) mProcessWaiterThread = null;
                }
            }
        };
        reaper.setDaemon(true);
        reaper.start();
    }

    @Override
    public void titleChanged(String oldTitle, String newTitle) {
        mClient.onTitleChanged(this);
    }

    public synchronized boolean isRunning() {
        return mShellPid > 0;
    }

    /** Only valid if not {@link #isRunning()}. */
    public synchronized int getExitStatus() {
        return mShellExitStatus;
    }

    @Override
    public void onCopyTextToClipboard(String text) {
        mClient.onCopyTextToClipboard(this, text);
    }

    @Override
    public void onPasteTextFromClipboard() {
        mClient.onPasteTextFromClipboard(this);
    }

    @Override
    public void onBell() {
        mClient.onBell(this);
    }

    @Override
    public void onColorsChanged() {
        mClient.onColorsChanged(this);
    }

    public int getPid() {
        return mShellPid;
    }

    /**
     * Waits for the terminal's I/O workers to exit after session cleanup.
     * Must be called from a background thread, never from the main thread.
     *
     * @return true when every started I/O worker has terminated before the timeout.
     */
    public boolean awaitInputReaderTermination(long timeoutMillis) throws InterruptedException {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException("Terminal I/O workers must not be joined on the main thread");
        }
        if (timeoutMillis < 0) throw new IllegalArgumentException("timeoutMillis must not be negative");
        Thread reader = mInputReaderThread;
        if (reader == null) return true;
        if (reader == Thread.currentThread()) return false;
        if (reader.isAlive()) {
            if (timeoutMillis == 0) return false;
            reader.join(timeoutMillis);
        }
        if (reader.isAlive()) return false;
        synchronized (this) {
            if (mInputReaderThread == reader) mInputReaderThread = null;
        }
        return true;
    }

    public boolean awaitIoTermination(long timeoutMillis) throws InterruptedException {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException("Terminal I/O workers must not be joined on the main thread");
        }
        if (timeoutMillis < 0) throw new IllegalArgumentException("timeoutMillis must not be negative");
        long timeoutNanos = java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        long startNanos = System.nanoTime();
        Thread current = Thread.currentThread();
        Thread[] workers = {mInputReaderThread, mOutputWriterThread, mProcessWaiterThread};
        for (Thread worker : workers) {
            if (worker == null || worker == current) continue;
            while (worker.isAlive()) {
                long elapsedNanos = System.nanoTime() - startNanos;
                long remainingNanos = timeoutNanos - elapsedNanos;
                if (remainingNanos <= 0) return false;
                long waitMillis = Math.max(1L, remainingNanos / 1_000_000L);
                worker.join(waitMillis);
            }
        }
        synchronized (this) {
            if (mInputReaderThread != null && !mInputReaderThread.isAlive()) mInputReaderThread = null;
            if (mOutputWriterThread != null && !mOutputWriterThread.isAlive()) mOutputWriterThread = null;
            if (mProcessWaiterThread != null && !mProcessWaiterThread.isAlive()) mProcessWaiterThread = null;
        }
        return true;
    }

    /** Returns the shell's working directory or null if it was unavailable. */
    public String getCwd() {
        if (mShellPid < 1) {
            return null;
        }
        try {
            final String cwdSymlink = String.format("/proc/%s/cwd/", mShellPid);
            String outputPath = new File(cwdSymlink).getCanonicalPath();
            String outputPathWithTrailingSlash = outputPath;
            if (!outputPath.endsWith("/")) {
                outputPathWithTrailingSlash += '/';
            }
            if (!cwdSymlink.equals(outputPathWithTrailingSlash)) {
                return outputPath;
            }
        } catch (IOException | SecurityException e) {
            Logger.logStackTraceWithMessage(mClient, LOG_TAG, "Error getting current directory", e);
        }
        return null;
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable == null) return;
        try {
            closeable.close();
        } catch (IOException | RuntimeException ignored) {
            // Resource cleanup is best effort after process termination.
        }
    }

    private static FileDescriptor wrapFileDescriptor(int fileDescriptor, TerminalSessionClient client) {
        FileDescriptor result = new FileDescriptor();
        try {
            Field descriptorField;
            try {
                descriptorField = FileDescriptor.class.getDeclaredField("descriptor");
            } catch (NoSuchFieldException e) {
                // For desktop java:
                descriptorField = FileDescriptor.class.getDeclaredField("fd");
            }
            descriptorField.setAccessible(true);
            descriptorField.set(result, fileDescriptor);
        } catch (NoSuchFieldException | IllegalAccessException | IllegalArgumentException e) {
            Logger.logStackTraceWithMessage(client, LOG_TAG, "Error accessing FileDescriptor#descriptor private field", e);
            throw new IllegalStateException("Unable to wrap native PTY file descriptor", e);
        }
        return result;
    }

    @SuppressLint("HandlerLeak")
    class MainThreadHandler extends Handler {

        MainThreadHandler(Looper looper) {
            super(looper);
        }

        final byte[] mReceiveBuffer = new byte[64 * 1024];

        @Override
        public void handleMessage(Message msg) {
            int bytesRead;
            boolean screenChanged = false;
            TerminalEmulator activeEmulator;
            synchronized (TerminalSession.this) {
                // Do not drain output while a startup transaction is publishing its emulator.
                activeEmulator = mEmulator;
            }
            while ((bytesRead = mProcessToTerminalIOQueue.read(mReceiveBuffer, false)) > 0) {
                if (activeEmulator != null) {
                    activeEmulator.append(mReceiveBuffer, bytesRead);
                    screenChanged = true;
                }
            }
            if (screenChanged) notifyScreenUpdate();

            if (msg.what == MSG_PROCESS_EXITED) {
                TerminalEmulator emulator;
                synchronized (TerminalSession.this) {
                    // Startup and rollback are serialized on this monitor. Waiting here
                    // prevents an early process-exit callback from being lost while the
                    // emulator and its I/O workers are still being published.
                    emulator = mEmulator;
                }
                if (emulator == null) return;
                int exitCode = (Integer) msg.obj;
                cleanupResources(exitCode);

                String exitDescription = "\r\n[Process completed";
                if (exitCode > 0) {
                    // Non-zero process exit.
                    exitDescription += " (code " + exitCode + ")";
                } else if (exitCode < 0) {
                    // Negated signal.
                    exitDescription += " (signal " + (-exitCode) + ")";
                }
                exitDescription += " - press Enter]";

                byte[] bytesToWrite = exitDescription.getBytes(StandardCharsets.UTF_8);
                mEmulator.append(bytesToWrite, bytesToWrite.length);
                notifyScreenUpdate();

                mClient.onSessionFinished(TerminalSession.this);
            }
        }

    }

}
