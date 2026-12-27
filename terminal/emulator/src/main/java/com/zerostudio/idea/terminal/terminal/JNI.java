package com.zerostudio.idea.terminal.terminal;

/**
 * Native methods for creating and managing terminal and pipe subprocesses.
 * Native implementations are provided by jni/termux.c.
 */
final class JNI {

    static {
        System.loadLibrary("termux");
    }

    public static native int createSubprocess(String cmd, String cwd, String[] args, String[] envVars, int[] processId, int rows, int columns, int cellWidth, int cellHeight);

    public static native int[] createPipeSubprocess(String command, String workingDirectory, String[] arguments, String[] environment);

    public static native void setPtyWindowSize(int fd, int rows, int cols, int cellWidth, int cellHeight);

    public static native int waitFor(int processId);

    public static native int readBytes(int fileDescriptor, byte[] buffer, int length);

    public static native int writeBytes(int fileDescriptor, byte[] buffer, int offset, int length);

    public static native void close(int fileDescriptor);
}
