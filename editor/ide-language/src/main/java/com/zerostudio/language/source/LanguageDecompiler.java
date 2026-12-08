package com.zerostudio.language.source;

import com.zerostudio.decompile.api.DecompileRequest;
import com.zerostudio.decompile.api.DecompileResult;
import com.zerostudio.decompile.api.DecompilerEngine;
import com.zerostudio.decompile.api.DecompilerEngines;
import com.zerostudio.decompile.api.JavaDecompiler;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Comparator;

/**
 * Shared adapter from the language source lookup API to the decompile/ engine modules.
 *
 * <p>Class bytes are materialized only for the duration of the operation because the public
 * decompile API accepts files. The generated Java source is read before the temporary directory
 * is removed.</p>
 */
public final class LanguageDecompiler {
    private static final JavaDecompiler DEFAULT = createDefault();

    private LanguageDecompiler() { }

    /** Returns the process-wide engine registry used by source lookup. */
    public static JavaDecompiler getDefault() {
        return DEFAULT;
    }

    /** Creates an independently configurable registry for tests or host integrations. */
    public static JavaDecompiler createDefault() {
        JavaDecompiler decompiler = new JavaDecompiler();

        // Vineflower and IntelliJ Fernflower share package names. The Gradle build includes
        // exactly one of these provider modules, selected by zero.decompile.fernflower.
        registerIfPresent(decompiler, "com.zerostudio.decompile.vineflower.VineflowerEngine");
        registerIfPresent(decompiler, "com.zerostudio.decompile.fernflower.FernflowerEngine");
        registerIfPresent(decompiler, "com.zerostudio.decompile.jadx.JadxEngine");
        registerIfPresent(decompiler, "com.zerostudio.decompile.cfr.CfrEngine");

        String preferred;
        if (decompiler.isEngineAvailable(DecompilerEngines.VINEFLOWER)) {
            preferred = DecompilerEngines.VINEFLOWER;
        } else if (decompiler.isEngineAvailable(DecompilerEngines.FERNFLOWER)) {
            preferred = DecompilerEngines.FERNFLOWER;
        } else if (decompiler.isEngineAvailable(DecompilerEngines.CFR)) {
            preferred = DecompilerEngines.CFR;
        } else if (decompiler.isEngineAvailable(DecompilerEngines.JADX)) {
            preferred = DecompilerEngines.JADX;
        } else {
            throw new IllegalStateException("No decompiler engine module is available");
        }
        decompiler.setDefaultEngine(preferred);
        return decompiler;
    }

    /**
     * Decompiles one JVM class file using the selected/default decompile engine.
     *
     * @param decompiler configured engine registry
     * @param className fully qualified class name
     * @param classBytes original class-file bytes
     * @return generated Java source
     */
    public static String decompileClass(
            JavaDecompiler decompiler, String className, byte[] classBytes) throws IOException {
        if (decompiler == null) throw new IllegalArgumentException("decompiler == null");
        if (className == null || className.trim().isEmpty()) {
            throw new IllegalArgumentException("className is empty");
        }
        if (classBytes == null || classBytes.length == 0) {
            throw new IllegalArgumentException("classBytes are empty");
        }

        File workDirectory = Files.createTempDirectory("zerostudio-language-decompile-").toFile();
        File input = new File(workDirectory, simpleName(className) + ".class");
        File output = new File(workDirectory, "source");
        try {
            if (!output.mkdirs() && !output.isDirectory()) {
                throw new IOException("Cannot create decompiler output directory: " + output);
            }
            Files.write(input.toPath(), classBytes);

            DecompileRequest request = DecompileRequest.builder(input, output).build();
            DecompileResult result = decompiler.decompile(request);
            File javaFile = findSourceFile(output, simpleName(className));
            if (javaFile == null) {
                throw new IOException("Decompiler " + result.getEngineId()
                        + " generated no Java source for " + className);
            }
            return new String(Files.readAllBytes(javaFile.toPath()), StandardCharsets.UTF_8);
        } finally {
            deleteRecursively(workDirectory);
        }
    }

    private static void registerIfPresent(JavaDecompiler decompiler, String className) {
        try {
            Class<?> providerClass = Class.forName(className);
            Object instance = providerClass.getDeclaredConstructor().newInstance();
            if (instance instanceof DecompilerEngine) {
                decompiler.registerEngine((DecompilerEngine) instance);
            }
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // Optional providers are absent from builds that do not package that engine.
        }
    }

    private static String simpleName(String className) {
        int separator = Math.max(className.lastIndexOf('.'), className.lastIndexOf('/'));
        return className.substring(separator + 1);
    }

    private static File findSourceFile(File root, String expectedName) {
        File[] files = root.listFiles();
        if (files == null) return null;
        File fallback = null;
        for (File file : files) {
            if (file.isDirectory()) {
                File nested = findSourceFile(file, expectedName);
                if (nested != null) {
                    if (nested.getName().equals(expectedName + ".java")) return nested;
                    if (fallback == null) fallback = nested;
                }
            } else if (file.isFile() && file.getName().endsWith(".java")) {
                if (file.getName().equals(expectedName + ".java")) return file;
                if (fallback == null) fallback = file;
            }
        }
        return fallback;
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) deleteRecursively(child);
            }
        }
        try {
            Files.deleteIfExists(file.toPath());
        } catch (IOException ignored) {
            file.deleteOnExit();
        }
    }
}
