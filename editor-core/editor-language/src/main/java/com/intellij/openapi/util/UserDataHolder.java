package com.intellij.openapi.util;

/** Object-local typed metadata contract used by ZeroStudio PSI objects. */
public interface UserDataHolder {
  <T> T getUserData(Key<T> key);

  <T> void putUserData(Key<T> key, T value);
}
