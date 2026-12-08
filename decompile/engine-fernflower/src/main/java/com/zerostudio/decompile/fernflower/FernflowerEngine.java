package com.zerostudio.decompile.fernflower;

import com.zerostudio.decompile.api.DecompileRequest;
import com.zerostudio.decompile.api.DecompileResult;
import com.zerostudio.decompile.api.DecompilerEngine;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.Locale;

/**
 * Optional IntelliJ Fernflower provider.
 *
 * This adapter deliberately uses the upstream ConsoleDecompiler entry point. The module is
 * mutually exclusive with the Vineflower module because both publish the same package names.
 */
public final class FernflowerEngine implements DecompilerEngine {
    @Override public String getId() { return "fernflower"; }
    @Override public String getName() { return "IntelliJ Fernflower"; }

    @Override
    public boolean supports(DecompileRequest request) {
        String name = request.getInput().getName().toLowerCase(Locale.ROOT);
        return name.endsWith(".class") || name.endsWith(".jar") || name.endsWith(".zip");
    }

    @Override
    public DecompileResult decompile(DecompileRequest request) throws IOException {
        try {
            Class<?> console = Class.forName(
                    "org.jetbrains.java.decompiler.main.decompiler.ConsoleDecompiler");
            Method main = console.getMethod("main", String[].class);
            String[] args = new String[] {
                    request.getInput().getAbsolutePath(),
                    request.getOutputDirectory().getAbsolutePath()
            };
            main.invoke(null, (Object) args);
        } catch (ReflectiveOperationException error) {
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
