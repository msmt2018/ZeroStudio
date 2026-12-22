package com.intellij.openapi.util;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Concurrent per-instance user data store with null-as-remove semantics. */
public class UserDataHolderBase implements UserDataHolderEx {
  private final ConcurrentMap<Key<?>, Object> values = new ConcurrentHashMap<>();

  @Override
  public final <T> T getUserData(Key<T> key) {
    Objects.requireNonNull(key, "key");
    Object value = values.get(key);
    if (value == null) return null;
    @SuppressWarnings("unchecked") T cast = (T) value;
    return cast;
  }

  @Override
  public final <T> void putUserData(Key<T> key, T value) {
    Objects.requireNonNull(key, "key");
    if (value == null) values.remove(key);
    else values.put(key, value);
  }

  @Override
  public final <T> T putUserDataIfAbsent(Key<T> key, T value) {
    Objects.requireNonNull(key, "key");
    if (value == null) throw new NullPointerException("value");
    Object previous = values.putIfAbsent(key, value);
    if (previous == null) return null;
    @SuppressWarnings("unchecked") T cast = (T) previous;
    return cast;
  }

  @Override
  public final <T> boolean replace(Key<T> key, T oldValue, T newValue) {
    Objects.requireNonNull(key, "key");
    if (oldValue == null) {
      if (newValue == null) return !values.containsKey(key);
      return values.putIfAbsent(key, newValue) == null;
    }
    if (newValue == null) return values.remove(key, oldValue);
    return values.replace(key, oldValue, newValue);
  }

  @Override
  public final <T> T putUserDataIfAbsent(Key<T> key, T value, boolean allowNull) {
    if (value == null && !allowNull) throw new NullPointerException("value");
    return putUserDataIfAbsent(key, value);
  }
}
