package com.zerostudio.idea.terminal.terminal;

/**
 * Coordinates process termination with completion of the PTY output reader.
 *
 * <p>An exit status is dispatched exactly once, and only after the reader has
 * reached EOF so the terminal handler can drain all bytes queued before EOF.</p>
 */
final class TerminalProcessExitGate {

    private boolean mInputReaderReachedEof;
    private boolean mExitRequested;
    private boolean mExitDispatched;
    private int mExitStatus;

    synchronized void reset() {
        mInputReaderReachedEof = false;
        mExitRequested = false;
        mExitDispatched = false;
        mExitStatus = 0;
    }

    synchronized Integer requestExit(int exitStatus) {
        if (mExitRequested || mExitDispatched) return null;
        mExitRequested = true;
        mExitStatus = exitStatus;
        return dispatchIfReady();
    }

    synchronized Integer markInputReaderEof() {
        mInputReaderReachedEof = true;
        return dispatchIfReady();
    }

    private Integer dispatchIfReady() {
        if (!mInputReaderReachedEof || !mExitRequested || mExitDispatched) return null;
        mExitDispatched = true;
        return mExitStatus;
    }
}
