package com.zerostudio.decompile.jadx;

import com.zerostudio.decompile.api.DecompileRequest;
import com.zerostudio.decompile.api.DecompileResult;
import com.zerostudio.decompile.api.DecompilerEngine;
import java.io.File;
import java.io.IOException;
import java.util.Locale;
import jadx.api.JadxArgs;
import jadx.api.JadxDecompiler;

/** JADX adapter for Dalvik/DEX, APK-family containers and JVM bytecode. */
public final class JadxEngine implements DecompilerEngine {
    @Override public String getId() { return "jadx"; }
    @Override public String getName() { return "JADX"; }

    @Override
    public boolean supports(DecompileRequest request) {
        String name = request.getInput().getName().toLowerCase(Locale.ROOT);
        return name.endsWith(".dex") || name.endsWith(".apk") || name.endsWith(".aab")
                || name.endsWith(".apks") || name.endsWith(".apkm") || name.endsWith(".xapk")
                || name.endsWith(".jar") || name.endsWith(".class") || name.endsWith(".zip")
                || name.endsWith(".aar");
    }

    @Override
    public DecompileResult decompile(DecompileRequest request) throws IOException {
        JadxArgs args = new JadxArgs();
        args.setInputFile(request.getInput());
        args.setOutDir(request.getOutputDirectory());
        args.setSkipResources(true);
        args.setThreadsCount(1);
        try (JadxDecompiler decompiler = new JadxDecompiler(args)) {
            decompiler.load();
            decompiler.save();
        } catch (Exception error) {
            throw new IOException("JADX failed to decompile " + request.getInput(), error);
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
