package com.zerostudio.decompile.cfr;

import com.zerostudio.decompile.api.DecompileRequest;
import com.zerostudio.decompile.api.DecompileResult;
import com.zerostudio.decompile.api.DecompilerEngine;
import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.benf.cfr.reader.api.CfrDriver;

/** CFR adapter for JVM class files and archives. */
public final class CfrEngine implements DecompilerEngine {
    @Override public String getId() { return "cfr"; }
    @Override public String getName() { return "CFR"; }

    @Override
    public boolean supports(DecompileRequest request) {
        String name = request.getInput().getName().toLowerCase(Locale.ROOT);
        return name.endsWith(".class") || name.endsWith(".jar") || name.endsWith(".zip");
    }

    @Override
    public DecompileResult decompile(DecompileRequest request) throws IOException {
        Map<String, String> options = new HashMap<>(request.getOptions());
        options.put("outputdir", request.getOutputDirectory().getAbsolutePath());
        options.putIfAbsent("silent", "true");
        try {
            CfrDriver driver = new CfrDriver.Builder().withOptions(options).build();
            driver.analyse(Collections.singletonList(request.getInput().getAbsolutePath()));
        } catch (RuntimeException error) {
            throw new IOException("CFR failed to decompile " + request.getInput(), error);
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
