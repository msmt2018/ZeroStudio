// Copyright 2000-2025 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi.vfs.newvfs.events;

import com.intellij.openapi.vfs.SavingRequestor;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileSystem;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Base class for a change detected or performed by a virtual file system.
 */
public abstract class VFileEvent {
    @ApiStatus.Internal
    public static final Object REFRESH_REQUESTOR = "VFileEvent.refresh";

    private final Object requestor;
    private volatile String cachedPath;

    protected VFileEvent(Object requestor) {
        this.requestor = requestor;
    }

    public boolean isFromRefresh() {
        return requestor == REFRESH_REQUESTOR;
    }

    public boolean isFromSave() {
        return requestor instanceof SavingRequestor;
    }

    public Object getRequestor() {
        return requestor;
    }

    public @NotNull String getPath() {
        String path = cachedPath;
        if (path == null) {
            path = computePath();
            cachedPath = path;
        }
        return path;
    }

    protected abstract @NotNull String computePath();

    public abstract @Nullable VirtualFile getFile();

    public abstract @NotNull VirtualFileSystem getFileSystem();

    public abstract boolean isValid();

    @Override
    public abstract int hashCode();

    @Override
    public abstract boolean equals(Object other);
}
