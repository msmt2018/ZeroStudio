package com.intellij.openapi.vfs;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeRegistry;
import com.intellij.openapi.util.ModificationTracker;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.util.ArrayFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Storage-neutral virtual file contract. Implementations own all persistence and
 * identity semantics; SAF implementations must never synthesize java.io.File paths.
 */
public abstract class VirtualFile extends UserDataHolderBase implements ModificationTracker {
    public static final VirtualFile[] EMPTY_ARRAY = new VirtualFile[0];
    public static final ArrayFactory<VirtualFile> ARRAY_FACTORY = count -> count == 0 ? EMPTY_ARRAY : new VirtualFile[count];
    public static final String PROP_NAME = "name";
    public static final String PROP_ENCODING = "encoding";
    public static final String PROP_WRITABLE = "writable";
    public static final String PROP_HIDDEN = "HIDDEN";
    public static final String PROP_SYMLINK_TARGET = "symlink";
    public static final String PROP_CHILDREN_CASE_SENSITIVITY = "CHILDREN_CASE_SENSITIVITY";

    private volatile Charset charset;
    private volatile boolean charsetSet;
    private volatile byte[] bom;
    private volatile String detectedLineSeparator;

    protected VirtualFile() {}

    public abstract String getName();
    public CharSequence getNameSequence() { return getName(); }
    public abstract VirtualFileSystem getFileSystem();
    public abstract String getPath();

    public Path toNioPath() {
        Path path = getFileSystem().getNioPath(this);
        if (path == null) throw new UnsupportedOperationException("Virtual file is not backed by a NIO filesystem: " + getUrl());
        return path;
    }

    public String getUrl() { return VirtualFileManager.constructUrl(getFileSystem().getProtocol(), getPath()); }
    public String getPresentableUrl() { return getFileSystem().extractPresentableUrl(getPath()); }

    public String getExtension() {
        String name = getName();
        int dot = name.lastIndexOf('.');
        return dot <= 0 || dot == name.length() - 1 ? null : name.substring(dot + 1);
    }

    public String getNameWithoutExtension() {
        String name = getName();
        String extension = getExtension();
        return extension == null ? name : name.substring(0, name.length() - extension.length() - 1);
    }

    public void rename(Object requestor, String newName) throws IOException {
        Objects.requireNonNull(newName, "newName");
        if (!getFileSystem().isValidName(newName)) throw new IOException("Invalid virtual file name: " + newName);
        getFileSystem().renameFile(requestor, this, newName);
    }

    public abstract boolean isWritable();
    public void setWritable(boolean writable) throws IOException {
        if (isWritable() != writable) throw new IOException("Changing writability is not supported by " + getUrl());
    }
    public abstract boolean isDirectory();
    public boolean is(VFileProperty property) {
        Objects.requireNonNull(property, "property");
        switch (property) {
            case HIDDEN: return getName().startsWith(".");
            case SPECIAL: return false;
            case SYMLINK: return isRecursiveOrCircularSymlink();
            default: return false;
        }
    }
    public String getCanonicalPath() { return getPath(); }
    public VirtualFile getCanonicalFile() { return isValid() ? this : null; }
    public abstract boolean isValid();
    public abstract VirtualFile getParent();
    public abstract VirtualFile[] getChildren();

    public VirtualFile[] getChildren(boolean requireSorting) {
        VirtualFile[] children = getChildren();
        if (requireSorting) {
            children = children.clone();
            Arrays.sort(children, (left, right) -> left.getName().compareToIgnoreCase(right.getName()));
        }
        return children;
    }

    public VirtualFile findChild(String name) {
        if (name == null) return null;
        for (VirtualFile child : getChildren()) if (child.nameEquals(name)) return child;
        return null;
    }

    public VirtualFile findOrCreateChildData(Object requestor, String name) throws IOException {
        VirtualFile child = findChild(name);
        return child != null ? child : createChildData(requestor, name);
    }

    public FileType getFileType() { return FileTypeRegistry.getInstance().getFileTypeByFile(this); }

    public VirtualFile findFileByRelativePath(String relativePath) {
        if (relativePath == null || relativePath.isEmpty()) return this;
        VirtualFile current = this;
        for (String part : relativePath.replace('\\', '/').split("/")) {
            if (part.isEmpty() || ".".equals(part)) continue;
            if ("..".equals(part)) current = current == null ? null : current.getParent();
            else current = current == null || !current.isDirectory() ? null : current.findChild(part);
            if (current == null) return null;
        }
        return current;
    }

    public VirtualFile createChildDirectory(Object requestor, String name) throws IOException {
        if (!isDirectory()) throw new IOException("Not a directory: " + getUrl());
        if (!getFileSystem().isValidName(name)) throw new IOException("Invalid directory name: " + name);
        return getFileSystem().createChildDirectory(requestor, this, name);
    }

    public VirtualFile createChildData(Object requestor, String name) throws IOException {
        if (!isDirectory()) throw new IOException("Not a directory: " + getUrl());
        if (!getFileSystem().isValidName(name)) throw new IOException("Invalid file name: " + name);
        return getFileSystem().createChildFile(requestor, this, name);
    }

    public void delete(Object requestor) throws IOException { getFileSystem().deleteFile(requestor, this); }
    public void move(Object requestor, VirtualFile newParent) throws IOException {
        Objects.requireNonNull(newParent, "newParent");
        if (newParent.getFileSystem() != getFileSystem()) throw new IOException("Cross-filesystem move is not supported");
        getFileSystem().moveFile(requestor, this, newParent);
    }
    public VirtualFile copy(Object requestor, VirtualFile newParent, String copyName) throws IOException {
        Objects.requireNonNull(newParent, "newParent");
        if (newParent.getFileSystem() != getFileSystem()) throw new IOException("Cross-filesystem copy is not supported");
        return getFileSystem().copyFile(requestor, this, newParent, copyName);
    }

    public Charset getCharset() {
        Charset value = charset;
        return value != null ? value : Charset.defaultCharset();
    }
    protected void storeCharset(Charset value) { charset = Objects.requireNonNull(value, "charset"); charsetSet = true; }
    public void setCharset(Charset value) { setCharset(value, null, true); }
    public void setCharset(Charset value, Runnable whenChanged) { setCharset(value, whenChanged, true); }
    public void setCharset(Charset value, Runnable whenChanged, boolean fireEventsWhenChanged) {
        Objects.requireNonNull(value, "charset");
        Charset old = getCharset();
        storeCharset(value);
        if (!old.equals(value)) {
            if (fireEventsWhenChanged) VirtualFileManager.getInstance().notifyPropertyChanged(this, PROP_ENCODING, old, value);
            if (whenChanged != null) whenChanged.run();
        }
    }
    public boolean isCharsetSet() { return charsetSet; }

    public final void setBinaryContent(byte[] content) throws IOException { setBinaryContent(content, -1L, -1L, null); }
    public void setBinaryContent(byte[] content, long newModificationStamp, long newTimeStamp) throws IOException {
        setBinaryContent(content, newModificationStamp, newTimeStamp, null);
    }
    public void setBinaryContent(byte[] content, long newModificationStamp, long newTimeStamp, Object requestor) throws IOException {
        Objects.requireNonNull(content, "content");
        try (OutputStream output = getOutputStream(requestor, newModificationStamp, newTimeStamp)) { output.write(content); }
    }
    public final OutputStream getOutputStream(Object requestor) throws IOException {
        return getOutputStream(requestor, -1L, -1L);
    }
    public abstract OutputStream getOutputStream(Object requestor, long newModificationStamp, long newTimeStamp) throws IOException;
    public abstract byte[] contentsToByteArray() throws IOException;
    public byte[] contentsToByteArray(boolean cacheContent) throws IOException { return contentsToByteArray(); }
    public long getModificationStamp() { throw new UnsupportedOperationException(getClass().getName()); }
    public abstract long getTimeStamp();
    public abstract long getLength();

    public void refresh(boolean asynchronous, boolean recursive) { refresh(asynchronous, recursive, null); }
    public abstract void refresh(boolean asynchronous, boolean recursive, Runnable postRunnable);
    public String getPresentableName() { return getName(); }
    @Override public long getModificationCount() { return isValid() ? getTimeStamp() : -1L; }
    protected boolean nameEquals(String name) {
        String currentName = getName();
        return getFileSystem().isCaseSensitive()
                ? currentName.equals(name)
                : currentName.equalsIgnoreCase(name);
    }
    public abstract InputStream getInputStream() throws IOException;
    public byte[] getBOM() { byte[] value = bom; return value == null ? null : value.clone(); }
    public void setBOM(byte[] value) { bom = value == null ? null : value.clone(); }
    @Override public String toString() { return getUrl(); }
    public boolean exists() { return isValid(); }
    public boolean isInLocalFileSystem() { return getFileSystem().isLocal(); }
    public String getDetectedLineSeparator() { return detectedLineSeparator; }
    public void setDetectedLineSeparator(String separator) { detectedLineSeparator = separator; }
    public <T> T computeWithPreloadedContentHint(byte[] hint, Supplier<? extends T> computable) {
        Objects.requireNonNull(hint, "preloadedContentHint");
        Objects.requireNonNull(computable, "computable");
        return computable.get();
    }
    public boolean isRecursiveOrCircularSymlink() { return false; }
    public boolean isCaseSensitive() { return getFileSystem().isCaseSensitive(); }
}
