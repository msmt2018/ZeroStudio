// Copyright 2000-2023 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi.util;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * A typed key whose absent value is supplied by a default value or factory.
 */
public abstract class KeyWithDefaultValue<T> extends Key<T> {

    public KeyWithDefaultValue(String name) {
        super(name);
    }

    public abstract T getDefaultValue();

    public static <T> KeyWithDefaultValue<T> create(String name, T defaultValue) {
        return new KeyWithDefaultValue<T>(name) {
            @Override
            public T getDefaultValue() {
                return defaultValue;
            }
        };
    }

    public static <T> KeyWithDefaultValue<T> create(String name, Supplier<? extends T> factory) {
        Objects.requireNonNull(factory, "factory");
        return new KeyWithDefaultValue<T>(name) {
            @Override
            public T getDefaultValue() {
                return factory.get();
            }
        };
    }
}
