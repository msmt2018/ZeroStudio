// Copyright 2000-2023 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi.vfs;

import java.nio.charset.Charset;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Event fired when a virtual file property changes.
 */
public class VirtualFilePropertyEvent extends VirtualFileEvent {
    private static final long serialVersionUID = 1L;

    private final String propertyName;
    private final Object oldValue;
    private final Object newValue;

    public VirtualFilePropertyEvent(
            Object requestor,
            @NotNull VirtualFile file,
            @NotNull String propertyName,
            Object oldValue,
            Object newValue) {
        super(requestor, file, file.getParent(), 0L, 0L);
        checkPropertyValuesCorrect(propertyName, oldValue, newValue);
        this.propertyName = propertyName;
        this.oldValue = oldValue;
        this.newValue = newValue;
    }

    private static void checkPropertyValuesCorrect(String propertyName, Object oldValue, Object newValue) {
        if (Objects.equals(oldValue, newValue)) {
            throw new IllegalArgumentException("Values must be different, got the same: " + oldValue);
        }
        switch (propertyName) {
            case VirtualFile.PROP_NAME:
                if (!(oldValue instanceof String) || !(newValue instanceof String)) {
                    throw new IllegalArgumentException("Name property values must be non-null strings");
                }
                break;
            case VirtualFile.PROP_ENCODING:
                if (!(oldValue instanceof Charset)) {
                    throw new IllegalArgumentException("Old encoding value must be a Charset");
                }
                break;
            case VirtualFile.PROP_WRITABLE:
            case VirtualFile.PROP_HIDDEN:
                if (!(oldValue instanceof Boolean) || !(newValue instanceof Boolean)) {
                    throw new IllegalArgumentException("Boolean property values are required");
                }
                break;
            case VirtualFile.PROP_SYMLINK_TARGET:
                if ((oldValue != null && !(oldValue instanceof String))
                        || (newValue != null && !(newValue instanceof String))) {
                    throw new IllegalArgumentException("Symlink target values must be strings or null");
                }
                break;
            default:
                throw new IllegalArgumentException("Unknown virtual file property: " + propertyName);
        }
    }

    public @NotNull String getPropertyName() {
        return propertyName;
    }

    public Object getOldValue() {
        return oldValue;
    }

    public Object getNewValue() {
        return newValue;
    }
}
