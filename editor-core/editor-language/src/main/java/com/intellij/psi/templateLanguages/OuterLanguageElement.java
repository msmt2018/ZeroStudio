// Copyright 2026 ZeroStudio contributors.
// SPDX-License-Identifier: Apache-2.0
package com.intellij.psi.templateLanguages;

import com.intellij.psi.PsiElement;

/**
 * Marks source text owned by an enclosing/template language rather than by
 * the embedded language currently represented by the surrounding PSI tree.
 */
public interface OuterLanguageElement extends PsiElement {
}
