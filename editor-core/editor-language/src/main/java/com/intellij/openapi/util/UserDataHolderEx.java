package com.intellij.openapi.util;

/** User data contract with atomic update operations for concurrent PSI readers. */
public interface UserDataHolderEx extends UserDataHolder {
  <T> T putUserDataIfAbsent(Key<T> key, T value);

  <T> boolean replace(Key<T> key, T oldValue, T newValue);

  <T> T putUserDataIfAbsent(Key<T> key, T value, boolean allowNull);
}
