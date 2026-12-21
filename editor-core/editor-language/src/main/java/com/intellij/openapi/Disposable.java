// Copyright 2000-2025 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi;

/**
 * An object that owns resources and releases them when disposed.
 */
public interface Disposable {

    void dispose();

    interface Default extends Disposable {
        @Override
        default void dispose() {
        }
    }

    interface Parent extends Disposable {
        void beforeTreeDispose();
    }
}
