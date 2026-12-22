// Copyright 2000-2020 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.util;

/**
 * An extension whose implementation is created lazily and identified by a stable key.
 */
public interface KeyedLazyInstance<T> {
    String getKey();

    T getInstance();
}
