/*
 * Copyright 2000-2021 JetBrains s.r.o.
 * Licensed under the Apache License, Version 2.0.
 */
package com.intellij.navigation;

import android.graphics.drawable.Drawable;
import com.intellij.openapi.util.NlsSafe;
import org.jetbrains.annotations.Nullable;

/**
 * Presentation data for an item rendered in a tree, list, or equivalent UI.
 *
 * <p>Android Drawable replaces the IntelliJ desktop Swing Icon type. The
 * presentation contract otherwise retains the original text and location
 * semantics.</p>
 */
public interface ItemPresentation {
    @Nullable
    @NlsSafe
    String getPresentableText();

    @Nullable
    @NlsSafe
    default String getLocationString() {
        return null;
    }

    @Nullable
    Drawable getIcon(boolean unused);
}
