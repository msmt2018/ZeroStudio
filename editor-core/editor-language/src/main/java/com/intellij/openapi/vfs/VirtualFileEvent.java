// Copyright 2000-2025 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi.vfs;

import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EventObject;

/**
 * Provides data for a virtual file system change event.
 */
public class VirtualFileEvent extends EventObject {
    private static final long serialVersionUID = 1L;

    private final Object requestor;
    private final VirtualFile file;
    private transient volatile String filePath;
    private final VirtualFile parent;
    private final long oldModificationStamp;
    private final long newModificationStamp;

    public VirtualFileEvent(
            @Nullable Object requestor,
            @NotNull VirtualFile file,
            @Nullable VirtualFile parent,
            long oldModificationStamp,
            long newModificationStamp) {
        super(file);
        this.requestor = requestor;
        this.file = file;
        this.parent = parent;
        this.oldModificationStamp = oldModificationStamp;
        this.newModificationStamp = newModificationStamp;
    }

    @ApiStatus.Internal
    public VirtualFileEvent(
            @Nullable Object requestor,
            @NotNull VirtualFile file,
            @NotNull String filePath,
            @Nullable VirtualFile parent,
            long oldModificationStamp,
            long newModificationStamp) {
        super(file);
        this.requestor = requestor;
        this.file = file;
        this.filePath = filePath;
        this.parent = parent;
        this.oldModificationStamp = oldModificationStamp;
        this.newModificationStamp = newModificationStamp;
    }

    public @NotNull VirtualFile getFile() {
        return file;
    }

    @ApiStatus.Internal
    public @NotNull String getPath() {
        String path = filePath;
        if (path == null) {
            path = file.getPath();
            filePath = path;
        }
        return path;
    }

    public @NotNull String getFileName() {
        return file.getName();
    }

    public @Nullable VirtualFile getParent() {
        return parent;
    }

    public @Nullable Object getRequestor() {
        return requestor;
    }

    public long getOldModificationStamp() {
        return oldModificationStamp;
    }

    public long getNewModificationStamp() {
        return newModificationStamp;
    }

    public boolean isFromRefresh() {
        return requestor == VFileEvent.REFRESH_REQUESTOR;
    }

    public boolean isFromSave() {
        return requestor instanceof SavingRequestor;
    }
}
