package com.intellij.openapi.util.objectTree;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;

public interface ReferenceDelegatingDisposableInternal extends Disposable {

    Disposable getDisposableDelegate();

    @Override
    default void dispose() {
        Disposer.dispose(getDisposableDelegate());
    }
}
