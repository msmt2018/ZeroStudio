// Copyright 2000-2023 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.util;

/**
 * Signals that the requested operation has failed.
 */
public class IncorrectOperationException extends RuntimeException {

    public IncorrectOperationException() {
        super();
    }

    public IncorrectOperationException(String message) {
        super(message);
    }

    public IncorrectOperationException(Throwable cause) {
        super(cause);
    }

    public IncorrectOperationException(String message, Throwable cause) {
        super(message, cause);
    }
}
