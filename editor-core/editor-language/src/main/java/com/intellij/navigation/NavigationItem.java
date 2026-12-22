/*
 * Copyright 2000-2011 JetBrains s.r.o.
 * Licensed under the Apache License, Version 2.0.
 */
package com.intellij.navigation;

import com.intellij.openapi.util.NlsSafe;
import com.intellij.pom.Navigatable;
import org.jetbrains.annotations.Nullable;

/** A named PSI or model element that can be presented and navigated to. */
public interface NavigationItem extends Navigatable {
    NavigationItem[] EMPTY_NAVIGATION_ITEM_ARRAY = new NavigationItem[0];

    @Nullable
    @NlsSafe
    String getName();

    @Nullable
    ItemPresentation getPresentation();
}
