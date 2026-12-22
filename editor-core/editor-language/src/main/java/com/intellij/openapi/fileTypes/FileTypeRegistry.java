package com.intellij.openapi.fileTypes;

import com.intellij.openapi.vfs.VirtualFile;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/** Runtime registry boundary for Android file-type resolution. */
public abstract class FileTypeRegistry {
    private static final AtomicReference<FileTypeRegistry> INSTANCE = new AtomicReference<>();

    public static void installInstance(FileTypeRegistry registry) {
        INSTANCE.set(Objects.requireNonNull(registry, "registry"));
    }

    public static FileTypeRegistry getInstance() {
        FileTypeRegistry value = INSTANCE.get();
        if (value == null) throw new IllegalStateException("No Android FileTypeRegistry has been installed");
        return value;
    }

    public abstract boolean isFileIgnored(VirtualFile file);
    public boolean isFileOfType(VirtualFile file, FileType type) { return getFileTypeByFile(file) == type; }
    public abstract FileType[] getRegisteredFileTypes();
    public abstract FileType getFileTypeByFile(VirtualFile file);
    public FileType getFileTypeByFile(VirtualFile file, byte[] content) { return getFileTypeByFile(file); }
    public FileType getFileTypeByFileName(CharSequence fileName) { return getFileTypeByFileName(fileName.toString()); }
    public abstract FileType getFileTypeByFileName(String fileName);
    public abstract FileType getFileTypeByExtension(String extension);
    public abstract FileType findFileTypeByName(String fileTypeName);
}
