package com.intellij.psi.tree;

import com.intellij.lang.Language;

import java.util.Objects;

/** Stable token/tree-node type identity owned by a language frontend. */
public class IElementType {
  private final String debugName;
  private final Language language;
  private final boolean leftBound;

  public IElementType(String debugName, Language language) {
    this(debugName, language, false);
  }

  public IElementType(String debugName, Language language, boolean leftBound) {
    this.debugName = Objects.requireNonNull(debugName, "debugName");
    this.language = Objects.requireNonNull(language, "language");
    this.leftBound = leftBound;
  }

  public final String getDebugName() {
    return debugName;
  }

  public final Language getLanguage() {
    return language;
  }

  public final boolean isLeftBound() {
    return leftBound;
  }

  @Override
  public String toString() {
    return debugName;
  }
}
