package com.intellij.psi;

import com.intellij.openapi.util.TextRange;

import java.util.List;

/** A single semantic reference represented by multiple disjoint source ranges. */
public interface MultiRangeReference extends PsiReference {
  List<TextRange> getRanges();
}
