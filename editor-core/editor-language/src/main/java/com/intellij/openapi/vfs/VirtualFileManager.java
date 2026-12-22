package com.intellij.openapi.vfs;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.ModificationTracker;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Coordinates registered virtual file systems and VFS-wide change notifications.
 * Android runtime implementations provide storage lookup, refresh and event dispatch.
 */
public abstract class VirtualFileManager implements ModificationTracker {
    private static final AtomicReference<VirtualFileManager> INSTANCE = new AtomicReference<>();
    public static final ModificationTracker VFS_STRUCTURE_MODIFICATIONS =
            () -> getInstance().getStructureModificationCount();

    public static void installInstance(VirtualFileManager manager) {
        INSTANCE.set(Objects.requireNonNull(manager, "manager"));
    }

    public static VirtualFileManager getInstance() {
        VirtualFileManager manager = INSTANCE.get();
        if (manager == null) throw new IllegalStateException("No Android VirtualFileManager has been installed");
        return manager;
    }

    public abstract VirtualFileSystem getFileSystem(String protocol);
    public abstract long syncRefresh();
    public abstract long asyncRefresh(Runnable postAction);
    public final long asyncRefresh() { return asyncRefresh(null); }
    public abstract void refreshWithoutFileWatcher(boolean asynchronous);

    public VirtualFile findFileByUrl(String url) {
        Objects.requireNonNull(url, "url");
        String protocol = extractProtocol(url);
        if (protocol == null) return null;
        VirtualFileSystem fileSystem = getFileSystem(protocol);
        return fileSystem == null ? null : fileSystem.findFileByPath(extractPath(url));
    }

    public VirtualFile findFileByUrlWithoutCaching(String url) {
        return findFileByUrl(url);
    }

    public VirtualFile findFileByNioPath(Path path) {
        Objects.requireNonNull(path, "path");
        for (String protocol : getRegisteredProtocols()) {
            VirtualFileSystem fileSystem = getFileSystem(protocol);
            if (fileSystem == null) continue;
            VirtualFile file = fileSystem.findFileByPath(path.toString());
            if (file == null) continue;
            Path nioPath = fileSystem.getNioPath(file);
            if (nioPath != null && nioPath.normalize().equals(path.normalize())) return file;
        }
        return null;
    }

    protected abstract Iterable<String> getRegisteredProtocols();

    public VirtualFile refreshAndFindFileByUrl(String url) {
        String protocol = extractProtocol(url);
        if (protocol == null) return null;
        VirtualFileSystem fileSystem = getFileSystem(protocol);
        return fileSystem == null ? null : fileSystem.refreshAndFindFileByPath(extractPath(url));
    }

    public VirtualFile refreshAndFindFileByNioPath(Path path) {
        VirtualFile file = findFileByNioPath(path);
        if (file != null) file.refresh(false, true);
        return file;
    }

    public abstract void addVirtualFileListener(VirtualFileListener listener);
    public abstract void addVirtualFileListener(VirtualFileListener listener, Disposable parentDisposable);
    public abstract void removeVirtualFileListener(VirtualFileListener listener);

    public static String constructUrl(String protocol, String path) {
        Objects.requireNonNull(protocol, "protocol");
        Objects.requireNonNull(path, "path");
        return protocol + "://" + path;
    }

    public static String extractProtocol(String url) {
        Objects.requireNonNull(url, "url");
        int separator = url.indexOf("://");
        return separator <= 0 ? null : url.substring(0, separator);
    }

    public static String extractPath(String url) {
        Objects.requireNonNull(url, "url");
        int separator = url.indexOf("://");
        return separator < 0 ? url : url.substring(separator + 3);
    }

    public abstract void notifyPropertyChanged(
            VirtualFile virtualFile, String property, Object oldValue, Object newValue);

    public abstract void fireEvents(List<? extends VFileEvent> events, Runnable applyAction);
    @Override public abstract long getModificationCount();
    public abstract long getStructureModificationCount();
}
