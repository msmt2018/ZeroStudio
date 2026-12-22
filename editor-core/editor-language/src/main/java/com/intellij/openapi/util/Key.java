package com.intellij.openapi.util;

import java.util.Objects;

/** Typed identity key for ZeroStudio PSI metadata. */
public final class Key<T> {
  private final String name;

  private Key(String name) {
    this.name = Objects.requireNonNull(name, "name");
    if (name.isBlank()) throw new IllegalArgumentException("Key name must not be blank");
  }

  public static <T> Key<T> create(String name) {
    return new Key<>(name);
  }

  public String getName() {
    return name;
  }

  @Override
  public String toString() {
    return name;
  }
}
