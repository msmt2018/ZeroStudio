package com.zerostudio.decompile.fernflower;

import android.os.Build;
import com.zerostudio.decompile.api.DecompileRequest;
import com.zerostudio.decompile.api.DecompileResult;
import com.zerostudio.decompile.api.DecompilerEngine;
import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import org.jetbrains.java.decompiler.main.decompiler.ConsoleDecompiler;
import org.jetbrains.java.decompiler.main.extern.IFernflowerLogger;

/**
 * Optional IntelliJ Fernflower provider. It invokes the engine API in-process;
 * no external JVM or command process is started.
 *
 * This module is mutually exclusive with Vineflower because both expose the
 * org.jetbrains.java.decompiler package.
 */
public final class FernflowerEngine implements DecompilerEngine {
    @Override public String getId() { return "fernflower"; }
    @Override public String getName() { return "IntelliJ Fernflower"; }

    @Override public boolean isRuntimeSupported() {
        return Build.VERSION.SDK_INT >= 34;
    }

    @Override
    public boolean supports(DecompileRequest request) {
        String name = request.getInput().getName().toLowerCase(Locale.ROOT);
        return name.endsWith(".class") || name.endsWith(".jar") || name.endsWith(".zip");
    }

    @Override
    public DecompileResult decompile(DecompileRequest request) throws IOException {
        if (!isRuntimeSupported()) {
            throw new UnsupportedOperationException("Fernflower requires a compatible Android 14+ ART runtime");
        }
        IFernflowerLogger logger = new IFernflowerLogger() {
            @Override public void writeMessage(String message, Severity severity) { }
            @Override public void writeMessage(String message, Severity severity, Throwable error) { }
        };
        try {
            ConsoleDecompiler decompiler =
                    new ConsoleDecompiler(request.getOutputDirectory(), new HashMap<>(), logger);
            decompiler.addSource(request.getInput());
            decompiler.decompileContext();
        } catch (RuntimeException error) {
            throw new IOException("IntelliJ Fernflower failed to decompile " + request.getInput(), error);
        }
        return new DecompileResult(getId(), request.getOutputDirectory(),
                0L, countFiles(request.getOutputDirectory()));
    }

    private static int countFiles(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return 0;
        int count = 0;
        for (File file : files) count += file.isDirectory() ? countFiles(file) : 1;
        return count;
    }
}
