/*
 * Copyright 2000-2024 JetBrains s.r.o. and contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package com.intellij.pom;

import com.intellij.util.IncorrectOperationException;

/**
 * Represents an object that can be opened or selected by the editor navigation
 * subsystem. Implementations should override navigation behavior when they
 * advertise navigation support.
 */
public interface Navigatable {
    Navigatable[] EMPTY_NAVIGATABLE_ARRAY = new Navigatable[0];

    /**
     * Opens an editor and selects the represented object when possible.
     *
     * @param requestFocus whether the target editor should request focus
     */
    default void navigate(boolean requestFocus) {
        throw new IncorrectOperationException(
                "navigate(boolean) must be overridden when canNavigate() returns true. Class: "
                        + getClass().getName());
    }

    /** Returns whether this object supports navigation. */
    default boolean canNavigate() {
        return false;
    }

    /** Returns whether this object supports navigation to source code. */
    default boolean canNavigateToSource() {
        return false;
    }
}
