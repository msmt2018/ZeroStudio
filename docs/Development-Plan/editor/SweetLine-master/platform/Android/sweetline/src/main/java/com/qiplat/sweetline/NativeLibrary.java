package com.qiplat.sweetline;

final class NativeLibrary {
    static {
        System.loadLibrary("sweetline");
    }

    private NativeLibrary() {
    }

    static void ensureLoaded() {
    }
}
