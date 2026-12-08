package com.zerostudio.decompile.vineflower;

import com.zerostudio.decompile.api.DecompileRequest;
import com.zerostudio.decompile.api.DecompileResult;
import com.zerostudio.decompile.api.DecompilerEngine;
import java.io.File;
import java.io.IOException;
import java.util.Locale;
import org.jetbrains.java.decompiler.api.Decompiler;
import org.jetbrains.java.decompiler.main.decompiler.DirectoryResultSaver;

/** Vineflower adapter. This release requires an Android runtime with Java 17 API coverage. */
public final class VineflowerEngine implements DecompilerEngine {
    @Override public String getId() { return "vineflower"; }
    @Override public String getName() { return "Vineflower"; }

    @Override public boolean isRuntimeSupported() {
        return android.os.Build.VERSION.SDK_INT >= 34;
    }

    @Override
    public boolean supports(DecompileRequest request) {
        String name = request.getInput().getName().toLowerCase(Locale.ROOT);
        return name.endsWith(".class") || name.endsWith(".jar") || name.endsWith(".zip");
    }

    @Override
    public DecompileResult decompile(DecompileRequest request) throws IOException {
        if (!isRuntimeSupported() || !supports(request)) {
            throw new UnsupportedOperationException(
                    "Vineflower 1.12 requires a compatible Android 14+ ART runtime and JVM bytecode input");
        }
        try {
            Decompiler.Builder builder = Decompiler.builder()
                    .inputs(request.getInput())
                    .output(new DirectoryResultSaver(request.getOutputDirectory()));
            for (java.util.Map.Entry<String, String> option : request.getOptions().entrySet()) {
                builder.option(option.getKey(), option.getValue());
            }
            builder.build().decompile();
        } catch (Exception error) {
            throw new IOException("Vineflower failed to decompile " + request.getInput(), error);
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
