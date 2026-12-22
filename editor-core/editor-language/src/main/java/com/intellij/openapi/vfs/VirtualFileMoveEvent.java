// Copyright 2000-2023 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi.vfs;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Event fired when a virtual file is moved.
 */
public class VirtualFileMoveEvent extends VirtualFileEvent {
    private static final long serialVersionUID = 1L;

    private final VirtualFile oldParent;
    private final VirtualFile newParent;

    public VirtualFileMoveEvent(
            @Nullable Object requestor,
            @NotNull VirtualFile file,
            @NotNull VirtualFile oldParent,
            @NotNull VirtualFile newParent) {
        super(requestor, file, file.getParent(), 0L, 0L);
        this.oldParent = oldParent;
        this.newParent = newParent;
    }

    public @NotNull VirtualFile getOldParent() {
        return oldParent;
    }

    public @NotNull VirtualFile getNewParent() {
        return newParent;
    }
}
