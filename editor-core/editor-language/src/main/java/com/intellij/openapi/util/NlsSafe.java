/*
 * Copyright 2000-2025 JetBrains s.r.o. and contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package com.intellij.openapi.util;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a string whose value is safe to use in a localized presentation
 * without further localization.
 */
@Documented
@Retention(RetentionPolicy.CLASS)
@Target({ElementType.METHOD, ElementType.PARAMETER, ElementType.FIELD, ElementType.TYPE_USE})
public @interface NlsSafe {
}
