package com.zerostudio.idea.terminal.terminal;

/** Receives raw PTY bytes and process lifecycle callbacks on dedicated IO threads. */
public interface PtyProcessListener {
    void onOutput(byte[] data, int length);
    void onProcessStarted(int processId, int processGroupId);
    void onProcessExited(int processId, int exitCode);
    void onProcessError(int processId, String message, Throwable cause);
}
