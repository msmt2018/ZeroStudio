package com.zerostudio.language.source;

import com.zerostudio.decompile.api.JavaDecompiler;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** Resolves workspace/source-archive sources before falling back to the shared decompile engines. */
public final class SourceResolver {
    public enum Kind { WORKSPACE_SOURCE, SOURCE_JAR, DECOMPILED, BUILTIN, MISSING }

    public static final class ResolvedSource {
        public final Kind kind;
        public final String className;
        public final String displayPath;
        public final String sourceText;
        public final String originPath;
        public final String failure;

        private ResolvedSource(Kind kind, String className, String displayPath,
                               String sourceText, String originPath, String failure) {
            this.kind = kind;
            this.className = className;
            this.displayPath = displayPath;
            this.sourceText = sourceText;
            this.originPath = originPath;
            this.failure = failure;
        }

        public boolean isResolved() {
            return kind != Kind.MISSING && sourceText != null;
        }
    }

    public static final class ClasspathEntry {
        public enum Kind { SOURCE_JAR, CLASS_JAR }
        public final String path;
        public final Kind kind;

        public ClasspathEntry(String path, Kind kind) {
            this.path = path;
            this.kind = kind;
        }

        public static ClasspathEntry sourceJar(String path) {
            return new ClasspathEntry(path, Kind.SOURCE_JAR);
        }

        public static ClasspathEntry classJar(String path) {
            return new ClasspathEntry(path, Kind.CLASS_JAR);
        }
    }

    private File workspaceRoot;
    private JavaDecompiler decompiler = LanguageDecompiler.getDefault();
    private final List<ClasspathEntry> classpath = new ArrayList<>();

    public void setWorkspaceRoot(File root) {
        this.workspaceRoot = root;
    }

    /** Injects a configured decompile/ engine registry; null disables class-file decompilation. */
    public void setDecompiler(JavaDecompiler decompiler) {
        this.decompiler = decompiler;
    }

    public void addClasspathEntry(ClasspathEntry entry) {
        if (entry != null) classpath.add(entry);
    }

    public ResolvedSource resolve(String className) {
        if (workspaceRoot != null) {
            ResolvedSource workspace = resolveWorkspace(className);
            if (workspace != null && workspace.isResolved()) return workspace;
        }

        for (ClasspathEntry cp : classpath) {
            if (cp.kind == ClasspathEntry.Kind.SOURCE_JAR) {
                ResolvedSource source = readFromSourceJar(cp.path, className);
                if (source != null && source.isResolved()) return source;
            }
        }

        for (ClasspathEntry cp : classpath) {
            if (cp.kind == ClasspathEntry.Kind.CLASS_JAR) {
                ResolvedSource decompiled = readClassBytes(cp.path, className);
                if (decompiled != null && decompiled.isResolved()) return decompiled;
            }
        }

        ResolvedSource builtin = builtin(className);
        if (builtin != null) return builtin;
        return new ResolvedSource(Kind.MISSING, className, null, null, null,
                "Cannot find source for: " + className);
    }

    private ResolvedSource resolveWorkspace(String className) {
        String relative = className.replace('.', File.separatorChar);
        for (String extension : Arrays.asList(".java", ".kt")) {
            File file = new File(workspaceRoot, relative + extension);
            if (file.isFile()) {
                try {
                    String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
                    return new ResolvedSource(Kind.WORKSPACE_SOURCE, className,
                            file.getAbsolutePath(), text, file.getAbsolutePath(), null);
                } catch (IOException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    private ResolvedSource readFromSourceJar(String jarPath, String className) {
        String entryName = className.replace('.', '/');
        File archive = new File(jarPath);
        if (!archive.isFile()) return null;

        try (JarFile jar = new JarFile(archive)) {
            for (String suffix : Arrays.asList("", "-src", "-sources")) {
                for (String extension : Arrays.asList(".java", ".kt")) {
                    String path = entryName + suffix + extension;
                    JarEntry entry = jar.getJarEntry(path);
                    if (entry != null) {
                        try (InputStream input = jar.getInputStream(entry)) {
                            String text = new String(readFully(input), StandardCharsets.UTF_8);
                            String displayPath = jarPath + "!/" + entry.getName();
                            return new ResolvedSource(Kind.SOURCE_JAR, className,
                                    displayPath, text, displayPath, null);
                        }
                    }
                }
            }
        } catch (IOException ignored) {
            return null;
        }
        return null;
    }

    private ResolvedSource readClassBytes(String classpathPath, String className) {
        if (decompiler == null) return null;
        String entryName = className.replace('.', '/') + ".class";
        File classpathFile = new File(classpathPath);
        if (!classpathFile.exists()) return null;

        byte[] bytes = null;
        if (classpathFile.isDirectory()) {
            File classFile = new File(classpathFile, entryName);
            if (classFile.isFile()) {
                try {
                    bytes = Files.readAllBytes(classFile.toPath());
                } catch (IOException ignored) {
                    return null;
                }
            }
        } else if (classpathFile.isFile()) {
            try (JarFile jar = new JarFile(classpathFile)) {
                JarEntry entry = jar.getJarEntry(entryName);
                if (entry != null) {
                    try (InputStream input = jar.getInputStream(entry)) {
                        bytes = readFully(input);
                    }
                }
            } catch (IOException ignored) {
                return null;
            }
        }

        if (bytes == null) return null;
        try {
            String source = LanguageDecompiler.decompileClass(decompiler, className, bytes);
            return new ResolvedSource(Kind.DECOMPILED, className,
                    "[" + className + "] (decompiled from " + classpathPath + ")",
                    source, classpathPath, null);
        } catch (IOException | RuntimeException failure) {
            return new ResolvedSource(Kind.MISSING, className, null, null, classpathPath,
                    "decompile failed: " + failure.getMessage());
        }
    }

    private static byte[] readFully(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        return output.toByteArray();
    }

    private ResolvedSource builtin(String className) {
        if (className.startsWith("java.lang.") || className.startsWith("java.util.")
                || className.startsWith("java.io.") || className.startsWith("java.nio.")) {
            String simpleName = className.substring(className.lastIndexOf('.') + 1);
            String text = "public final class " + simpleName + " { /* builtin */ }";
            return new ResolvedSource(Kind.BUILTIN, className,
                    "[" + className + "] (builtin)", text, "builtin:" + className, null);
        }
        return null;
    }
}
