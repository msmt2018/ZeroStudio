// Copyright 2000-2022 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi.util;

/**
 * Extended user-data holder with atomic insertion and replacement operations.
 */
public interface UserDataHolderEx extends UserDataHolder {

    /**
     * Stores the value if the key is absent and returns the stored value.
     */
    <T> T putUserDataIfAbsent(Key<T> key, T value);

    /**
     * Atomically replaces the old value with the new value.
     */
    <T> boolean replace(Key<T> key, T oldValue, T newValue);
}
