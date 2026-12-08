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
import java.util.Enumeration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 三层源码定位器：workspace 源码 → source-jar → class-jar + decompile/ 引擎反编译。
 *
 * <p>反编译统一通过 {@link JavaDecompiler} 调用 decompile/api，并由对应 engine 模块
 * 提供 Vineflower、Fernflower、JADX 或 CFR 实现。</p>
 */
public final class SourceLocator {

    public enum Kind { WORKSPACE_SOURCE, SOURCE_JAR, DECOMPILED, BUILTIN, MISSING }

    public static final class LocatedSource {
        public final Kind kind;
        public final String className;
        public final String displayPath;
        public final String sourceText;
        public final String originPath;
        public final String failure;

        private LocatedSource(Kind kind, String className, String displayPath,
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

        public static LocatedSource of(Kind kind, String className, String displayPath,
                                       String sourceText, String originPath) {
            return new LocatedSource(kind, className, displayPath, sourceText, originPath, null);
        }

        public static LocatedSource missing(String className, String reason) {
            return new LocatedSource(Kind.MISSING, className, null, null, null, reason);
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

        @Override public boolean equals(Object o) {
            if (!(o instanceof ClasspathEntry)) return false;
            ClasspathEntry e = (ClasspathEntry) o;
            return Objects.equals(path, e.path) && kind == e.kind;
        }

        @Override public int hashCode() {
            return Objects.hash(path, kind);
        }
    }

    private final List<File> workspaceRoots = new ArrayList<>();
    private final List<ClasspathEntry> classpath = new ArrayList<>();
    private final ConcurrentHashMap<String, LocatedSource> cache = new ConcurrentHashMap<>();
    private final java.util.LinkedHashMap<String, Boolean> lruOrder =
            new java.util.LinkedHashMap<>(16, 0.75f, true);
    private int maxCacheSize = 512;
    private JavaDecompiler decompiler = LanguageDecompiler.getDefault();

    public void addWorkspaceRoot(File root) {
        if (root != null && root.exists() && root.isDirectory()) workspaceRoots.add(root);
    }

    public void addClasspathEntry(ClasspathEntry entry) {
        if (entry != null) classpath.add(entry);
    }

    /** Injects a configured decompile engine registry; null disables class-file decompilation. */
    public void setDecompiler(JavaDecompiler decompiler) {
        this.decompiler = decompiler;
        clearCache();
    }

    public void setMaxCacheSize(int size) {
        this.maxCacheSize = Math.max(0, size);
    }

    public int cacheSize() {
        return cache.size();
    }

    public void clearCache() {
        cache.clear();
        synchronized (lruOrder) {
            lruOrder.clear();
        }
    }

    /** 主动失效某个类的缓存（class 文件被修改时调用） */
    public void invalidate(String className) {
        cache.remove(className);
        synchronized (lruOrder) {
            lruOrder.remove(className);
        }
    }

    public LocatedSource locate(String className) {
        synchronized (lruOrder) {
            LocatedSource cached = cache.get(className);
            if (cached != null) {
                lruOrder.put(className, Boolean.TRUE);
                return cached;
            }
        }
        LocatedSource result = doLocate(className);
        synchronized (lruOrder) {
            cache.put(className, result);
            lruOrder.put(className, Boolean.TRUE);
            while (lruOrder.size() > maxCacheSize) {
                String oldest = lruOrder.keySet().iterator().next();
                lruOrder.remove(oldest);
                cache.remove(oldest);
            }
        }
        return result;
    }

    private LocatedSource doLocate(String className) {
        LocatedSource workspace = locateWorkspace(className);
        if (workspace != null) return workspace;

        for (ClasspathEntry cp : classpath) {
            if (cp.kind == ClasspathEntry.Kind.SOURCE_JAR) {
                LocatedSource source = readFromSourceArchive(cp.path, className);
                if (source != null) return source;
            }
        }

        for (ClasspathEntry cp : classpath) {
            if (cp.kind == ClasspathEntry.Kind.CLASS_JAR) {
                LocatedSource decompiled = readFromClassArchive(cp.path, className);
                if (decompiled != null && decompiled.isResolved()) return decompiled;
            }
        }

        LocatedSource builtin = builtin(className);
        if (builtin != null) return builtin;
        return LocatedSource.missing(className, "No source for " + className);
    }

    private LocatedSource locateWorkspace(String className) {
        String relative = className.replace('.', File.separatorChar);
        for (File root : workspaceRoots) {
            for (String extension : Arrays.asList(".java", ".kt")) {
                File file = new File(root, relative + extension);
                if (file.isFile()) {
                    try {
                        return LocatedSource.of(Kind.WORKSPACE_SOURCE, className,
                                file.getAbsolutePath(),
                                new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8),
                                file.getAbsolutePath());
                    } catch (IOException ignored) {
                        return null;
                    }
                }
            }
        }
        return null;
    }

    private LocatedSource readFromSourceArchive(String archivePath, String className) {
        File archive = new File(archivePath);
        if (!archive.isFile()) return null;
        String entryName = className.replace('.', '/');
        try (ZipFile zip = new ZipFile(archive)) {
            for (String suffix : Arrays.asList("", "-src", "-sources")) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (entry.isDirectory()) continue;
                    String name = entry.getName();
                    if ((!name.endsWith(".java") && !name.endsWith(".kt"))
                            || !name.startsWith(entryName)) continue;
                    boolean matches = suffix.isEmpty()
                            ? name.substring(entryName.length()).startsWith(".")
                            : name.contains(suffix);
                    if (matches) {
                        try (InputStream input = zip.getInputStream(entry)) {
                            return LocatedSource.of(Kind.SOURCE_JAR, className,
                                    archivePath + "!/" + name,
                                    new String(readFully(input), StandardCharsets.UTF_8),
                                    archivePath + "!/" + name);
                        }
                    }
                }
            }
        } catch (IOException ignored) {
            return null;
        }
        return null;
    }

    private LocatedSource readFromClassArchive(String archivePath, String className) {
        if (decompiler == null) return null;
        String entryName = className.replace('.', '/') + ".class";
        File archive = new File(archivePath);
        byte[] bytes = null;

        if (archive.isDirectory()) {
            File classFile = new File(archive, entryName);
            if (classFile.isFile()) {
                try {
                    bytes = Files.readAllBytes(classFile.toPath());
                } catch (IOException ignored) {
                    return null;
                }
            }
        } else if (archive.isFile()) {
            try (ZipFile zip = new ZipFile(archive)) {
                ZipEntry entry = zip.getEntry(entryName);
                if (entry != null) {
                    try (InputStream input = zip.getInputStream(entry)) {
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
            return LocatedSource.of(Kind.DECOMPILED, className,
                    "[" + className + "] (decompiled from " + archivePath + ")",
                    source, archivePath);
        } catch (IOException | RuntimeException failure) {
            return LocatedSource.missing(className,
                    "decompile failed for " + archivePath + ": " + failure.getMessage());
        }
    }

    private static byte[] readFully(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        return output.toByteArray();
    }

    private LocatedSource builtin(String className) {
        if (className.startsWith("java.lang.") || className.startsWith("java.util.")
                || className.startsWith("java.io.") || className.startsWith("java.nio.")) {
            String simpleName = className.substring(className.lastIndexOf('.') + 1);
            String text = "public final class " + simpleName + " { /* builtin */ }";
            return LocatedSource.of(Kind.BUILTIN, className,
                    "[" + className + "] (builtin)", text, "builtin:" + className);
        }
        return null;
    }
}
