// Copyright 2000-2019 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi.vfs;

/**
 * Convenience adapter with no-op implementations of all virtual file listener callbacks.
 *
 * @deprecated Implement {@link VirtualFileListener} directly.
 */
@Deprecated
public abstract class VirtualFileAdapter implements VirtualFileListener {
}
