// Copyright 2000-2024 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi.vfs;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.util.Disposer;
import com.intellij.util.KeyedLazyInstance;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Represents a virtual file system.
 *
 * <p>A file system owns the path interpretation and storage operations for its
 * files. Implementations may be backed by local NIO storage, Android document
 * providers, archives, or other storage systems. A SAF-backed implementation
 * must preserve its Uri identity and must not manufacture a java.io.File.</p>
 *
 * @see VirtualFile
 * @see VirtualFileManager
 */
public abstract class VirtualFileSystem {

    public static final ExtensionPointName<KeyedLazyInstance<VirtualFileSystem>> EP_NAME =
            ExtensionPointName.create("com.intellij.virtualFileSystem");

    protected VirtualFileSystem() {
    }

    /**
     * Returns the unique protocol handled by this file system.
     */
    public abstract String getProtocol();

    /**
     * Finds a file by a path interpreted by this file system.
     */
    public abstract VirtualFile findFileByPath(String path);

    /**
     * Returns a user-presentable URL for a file-system-specific path.
     */
    public String extractPresentableUrl(String path) {
        Objects.requireNonNull(path, "path");
        return path.replace('/', File.separatorChar);
    }

    /**
     * Refreshes cached information from the backing store.
     */
    public abstract void refresh(boolean asynchronous);

    /**
     * Refreshes the required portion of the backing store and resolves the path.
     */
    public abstract VirtualFile refreshAndFindFileByPath(String path);

    /**
     * Registers a listener for changes originating from this file system.
     *
     * @deprecated Prefer {@link #addVirtualFileListenerBackgroundable(VirtualFileListener, Disposable)}.
     */
    @Deprecated
    public abstract void addVirtualFileListener(VirtualFileListener listener);

    /**
     * Registers a listener and binds its lifetime to the supplied parent.
     *
     * @deprecated Prefer {@link #addVirtualFileListenerBackgroundable(VirtualFileListener, Disposable)}.
     */
    @Deprecated
    public final void addVirtualFileListener(
            VirtualFileListener listener,
            Disposable parentDisposable) {
        Objects.requireNonNull(listener, "listener");
        Objects.requireNonNull(parentDisposable, "parentDisposable");
        addVirtualFileListener(listener);
        Disposer.register(parentDisposable, () -> removeVirtualFileListener(listener));
    }

    public abstract void removeVirtualFileListener(VirtualFileListener listener);

    public void addVirtualFileListenerBackgroundable(
            VirtualFileListener listener,
            Disposable parentDisposable) {
        addVirtualFileListener(listener, parentDisposable);
    }

    protected abstract void deleteFile(Object requestor, VirtualFile file) throws IOException;

    protected abstract void moveFile(
            Object requestor,
            VirtualFile file,
            VirtualFile newParent) throws IOException;

    protected abstract void renameFile(
            Object requestor,
            VirtualFile file,
            String newName) throws IOException;

    protected abstract VirtualFile createChildFile(
            Object requestor,
            VirtualFile directory,
            String fileName) throws IOException;

    protected abstract VirtualFile createChildDirectory(
            Object requestor,
            VirtualFile directory,
            String directoryName) throws IOException;

    protected abstract VirtualFile copyFile(
            Object requestor,
            VirtualFile file,
            VirtualFile newParent,
            String copyName) throws IOException;

    public abstract boolean isReadOnly();

    public boolean isCaseSensitive() {
        return true;
    }

    public boolean isValidName(String name) {
        return name != null
                && !name.isEmpty()
                && name.indexOf('\\') < 0
                && name.indexOf('/') < 0;
    }

    /**
     * Returns whether this file system exposes files backed by a live local
     * filesystem. A file:// protocol alone does not imply local backing.
     */
    public boolean isLocal() {
        return false;
    }

    /**
     * Returns a related NIO path where the backing store has a genuine NIO
     * representation; returns null for SAF and other non-NIO providers.
     */
    public Path getNioPath(VirtualFile file) {
        return null;
    }
}
