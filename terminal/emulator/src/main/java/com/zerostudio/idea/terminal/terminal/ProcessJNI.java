package com.zerostudio.idea.terminal.terminal;

/** Native process-pipe creation for Runtime command sessions. */
final class ProcessJNI {
    static {
        System.loadLibrary("termux");
    }

    private ProcessJNI() {
    }

    /**
     * Creates a new session leader with independent stdin, stdout and stderr pipes.
     *
     * @return [pid, processGroupId, stdinWriteFd, stdoutReadFd, stderrReadFd].
     */
    static native int[] createPipeSubprocess(
            String executable,
            String workingDirectory,
            String[] arguments,
            String[] environment
    );
}
