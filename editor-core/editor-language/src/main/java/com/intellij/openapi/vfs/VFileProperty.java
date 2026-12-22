// Copyright 2000-2023 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi.vfs;

import java.util.Locale;
import org.jetbrains.annotations.NotNull;

/**
 * Properties that may be associated with a virtual file.
 */
public enum VFileProperty {
    HIDDEN,
    SPECIAL,
    SYMLINK;

    /**
     * Returns the stable lower-case property name used by VFS implementations.
     *
     * @return the lower-case property name using locale-independent casing
     */
    public @NotNull String getName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
