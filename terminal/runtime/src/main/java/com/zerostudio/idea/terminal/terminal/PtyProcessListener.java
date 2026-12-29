package com.zerostudio.idea.terminal.terminal;

/** Receives process lifecycle and byte output callbacks from {@link PtyProcess}. */
public interface PtyProcessListener {
    void onProcessStarted(int processId, int processGroupId);

    void onOutput(byte[] data, int length);

    void onProcessExited(int processId, int exitCode);

    void onProcessError(int processId, String message, Throwable cause);
}
