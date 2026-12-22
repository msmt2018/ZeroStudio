// Copyright 2000-2019 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi.vfs;

import java.util.EventListener;
import org.jetbrains.annotations.NotNull;

/**
 * Receives notifications about changes in the virtual file system.
 */
public interface VirtualFileListener extends EventListener {

    default void propertyChanged(@NotNull VirtualFilePropertyEvent event) {
    }

    default void contentsChanged(@NotNull VirtualFileEvent event) {
    }

    default void fileCreated(@NotNull VirtualFileEvent event) {
    }

    default void fileDeleted(@NotNull VirtualFileEvent event) {
    }

    default void fileMoved(@NotNull VirtualFileMoveEvent event) {
    }

    default void fileCopied(@NotNull VirtualFileCopyEvent event) {
        fileCreated(event);
    }

    default void beforePropertyChange(@NotNull VirtualFilePropertyEvent event) {
    }

    default void beforeContentsChange(@NotNull VirtualFileEvent event) {
    }

    default void beforeFileDeletion(@NotNull VirtualFileEvent event) {
    }

    default void beforeFileMovement(@NotNull VirtualFileMoveEvent event) {
    }
}
