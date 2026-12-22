// Copyright 2000-2023 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi.util;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.UnknownNullability;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Provides type-safe access to data. Key instances use identity equality.
 * Keep keys in static fields rather than creating them for each access.
 */
public @NonNls class Key<T> {
  private static final AtomicInteger NEXT_INDEX = new AtomicInteger();
  private static final Map<Integer, WeakReference<Key<?>>> KEYS = new ConcurrentHashMap<>();
  private final int index = NEXT_INDEX.getAndIncrement();
  private final String name;

  public Key(@NonNls @NotNull String name) {
    this.name = Objects.requireNonNull(name, "name");
    KEYS.put(index, new WeakReference<>(this));
  }

  @Override
  public final int hashCode() {
    return index;
  }

  @Override
  public final boolean equals(Object other) {
    return other == this;
  }

  @Override
  public String toString() {
    return name;
  }

  public static @NotNull <T> Key<T> create(@NonNls @NotNull String name) {
    return new Key<>(name);
  }

  @Contract("null -> null")
  public @UnknownNullability T get(@Nullable UserDataHolder holder) {
    return holder == null ? null : holder.getUserData(this);
  }

  public T get(@Nullable UserDataHolder holder, T defaultValue) {
    T value = get(holder);
    return value == null ? defaultValue : value;
  }

  public @NotNull T getRequired(@NotNull UserDataHolder holder) {
    return Objects.requireNonNull(holder.getUserData(this));
  }

  public boolean isIn(@Nullable UserDataHolder holder) {
    return get(holder) != null;
  }

  public void set(@Nullable UserDataHolder holder, @Nullable T value) {
    if (holder != null) {
      holder.putUserData(this, value);
    }
  }

  @SuppressWarnings("unchecked")
  public static @Nullable("can become null if the key has been gc-ed") <T> Key<T> getKeyByIndex(int index) {
    WeakReference<Key<?>> reference = KEYS.get(index);
    return reference == null ? null : (Key<T>) reference.get();
  }

  @Deprecated
  public static @Nullable Key<?> findKeyByName(@NotNull String name) {
    for (Map.Entry<Integer, WeakReference<Key<?>>> entry : KEYS.entrySet()) {
      Key<?> key = entry.getValue().get();
      if (key == null) {
        KEYS.remove(entry.getKey(), entry.getValue());
      }
      else if (name.equals(key.name)) {
        return key;
      }
    }
    return null;
  }
}
