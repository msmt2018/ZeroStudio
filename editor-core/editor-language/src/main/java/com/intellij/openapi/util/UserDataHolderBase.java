// Copyright 2000-2025 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi.util;

import java.io.Serializable;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe base implementation of {@link UserDataHolder}.
 *
 * <p>Keys retain identity semantics through {@link Key#equals(Object)}. Null values
 * remove entries, matching the user-data holder contract.</p>
 */
public class UserDataHolderBase implements UserDataHolderEx, Serializable {
    private static final long serialVersionUID = 1L;

    private static final Key<Map<Key<?>, Object>> COPYABLE_USER_MAP_KEY =
            Key.create("COPYABLE_USER_MAP_KEY");

    private final ConcurrentHashMap<Key<?>, Object> userData = new ConcurrentHashMap<>();

    public UserDataHolderBase() {
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T getUserData(Key<T> key) {
        Objects.requireNonNull(key, "key");
        T value = (T) userData.get(key);
        if (value == null && key instanceof KeyWithDefaultValue<?>) {
            value = ((KeyWithDefaultValue<T>) key).getDefaultValue();
            if (value != null) {
                T existing = putUserDataIfAbsent(key, value);
                value = existing == null ? value : existing;
            }
        }
        return value;
    }

    @Override
    public <T> void putUserData(Key<T> key, T value) {
        Objects.requireNonNull(key, "key");
        if (value == null) {
            userData.remove(key);
        } else {
            userData.put(key, value);
        }
    }

    public <T> boolean replace(Key<T> key, T oldValue, T newValue) {
        Objects.requireNonNull(key, "key");
        if (newValue == null) {
            return oldValue == null ? !userData.containsKey(key) : userData.remove(key, oldValue);
        }
        if (oldValue == null) {
            return userData.putIfAbsent(key, newValue) == null;
        }
        return userData.replace(key, oldValue, newValue);
    }

    public <T> T putUserDataIfAbsent(Key<T> key, T value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        @SuppressWarnings("unchecked")
        T existing = (T) userData.putIfAbsent(key, value);
        return existing == null ? value : existing;
    }

    public <T> T getCopyableUserData(Key<T> key) {
        Map<Key<?>, Object> copyable = userDataMap(COPYABLE_USER_MAP_KEY);
        if (copyable == null) {
            return null;
        }
        @SuppressWarnings("unchecked")
        T value = (T) copyable.get(key);
        return value;
    }

    public <T> void putCopyableUserData(Key<T> key, T value) {
        Objects.requireNonNull(key, "key");
        Map<Key<?>, Object> copyable = userData.computeIfAbsent(
                COPYABLE_USER_MAP_KEY, ignored -> new ConcurrentHashMap<>());
        if (value == null) {
            copyable.remove(key);
            if (copyable.isEmpty()) {
                userData.remove(COPYABLE_USER_MAP_KEY, copyable);
            }
        } else {
            copyable.put(key, value);
        }
    }

    public void copyUserDataTo(UserDataHolderBase other) {
        Objects.requireNonNull(other, "other");
        for (Map.Entry<Key<?>, Object> entry : userData.entrySet()) {
            if (!entry.getKey().equals(COPYABLE_USER_MAP_KEY)) {
                other.userData.put(entry.getKey(), entry.getValue());
            }
        }
    }

    public void copyCopyableDataTo(UserDataHolderBase other) {
        Objects.requireNonNull(other, "other");
        Map<Key<?>, Object> copyable = userDataMap(COPYABLE_USER_MAP_KEY);
        if (copyable == null || copyable.isEmpty()) {
            other.userData.remove(COPYABLE_USER_MAP_KEY);
        } else {
            other.userData.put(COPYABLE_USER_MAP_KEY, new ConcurrentHashMap<>(copyable));
        }
    }

    public boolean isCopyableDataEqual(UserDataHolderBase other) {
        return Objects.equals(userDataMap(COPYABLE_USER_MAP_KEY),
                other.userDataMap(COPYABLE_USER_MAP_KEY));
    }

    public boolean isUserDataEmpty() {
        return userData.isEmpty();
    }

    protected void clearUserData() {
        userData.clear();
    }

    protected void setUserMap(Map<Key<?>, Object> map) {
        userData.clear();
        userData.putAll(map);
    }

    public String getUserDataString() {
        return userData.toString();
    }

    private Map<Key<?>, Object> userDataMap(Key<Map<Key<?>, Object>> key) {
        return userData.get(key);
    }

    @Override
    public String toString() {
        return userData.toString();
    }
}
