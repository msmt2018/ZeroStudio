// Copyright 2026 ZeroStudio contributors.
// SPDX-License-Identifier: Apache-2.0
package com.intellij.psi;

import org.jetbrains.annotations.NotNull;

/**
 * A PSI element representing a parser-reported syntax error.
 *
 * <p>The description is diagnostic text intended for presentation to a user.
 * The element remains part of the PSI tree so visitors and inspections can
 * reason about malformed source without discarding surrounding structure.</p>
 */
public interface PsiErrorElement extends PsiElement {
  @NotNull
  String getErrorDescription();
}
