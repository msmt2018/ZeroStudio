// Copyright 2000-2023 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi.vfs;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Event fired when a virtual file is copied.
 */
public class VirtualFileCopyEvent extends VirtualFileEvent {
    private static final long serialVersionUID = 1L;

    private final VirtualFile originalFile;

    public VirtualFileCopyEvent(
            @Nullable Object requestor,
            @NotNull VirtualFile original,
            @NotNull VirtualFile created) {
        super(requestor, created, created.getParent(), 0L, 0L);
        this.originalFile = original;
    }

    public @NotNull VirtualFile getOriginalFile() {
        return originalFile;
    }
}
