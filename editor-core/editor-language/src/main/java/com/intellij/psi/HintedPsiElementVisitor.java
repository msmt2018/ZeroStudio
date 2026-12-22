package com.intellij.psi;

import java.util.List;

/**
 * Exposes a stable set of PSI element classes accepted by an inspection visitor.
 * Implementations must return the same immutable list for every invocation.
 */
public interface HintedPsiElementVisitor {
  List<Class<?>> getHintPsiElements();
}
