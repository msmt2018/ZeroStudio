package com.intellij.psi;

import com.intellij.lang.Language;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;

import java.util.Objects;

/**
 * Root contract for ZeroStudio-owned structural elements.
 *
 * <p>Every element belongs to one immutable PSI generation. Implementations
 * must validate that generation before exposing mutable or source-backed data.
 * Text is read from the owning document snapshot; implementations must not
 * maintain an independent mutable copy of the complete document.</p>
 */
public interface PsiElement {
  PsiElement[] EMPTY_ARRAY = new PsiElement[0];

  Project getProject();

  Language getLanguage();

  PsiManager getManager();

  PsiElement[] getChildren();

  PsiElement getParent();

  TextRange getTextRange();

  int getTextLength();

  String getText();

  boolean isValid();

  boolean isWritable();

  void accept(PsiElementVisitor visitor);

  default PsiFile getContainingFile() {
    PsiElement current = this;
    while (current != null && !(current instanceof PsiFile)) {
      current = current.getParent();
    }
    return (PsiFile) current;
  }

  default int getStartOffsetInParent() {
    PsiElement parent = getParent();
    if (parent == null) return 0;
    return getTextRange().getStartOffset() - parent.getTextRange().getStartOffset();
  }

  default TextRange getTextRangeInParent() {
    return TextRange.from(getStartOffsetInParent(), getTextLength());
  }

  default int getTextOffset() {
    return getTextRange().getStartOffset();
  }

  default char[] textToCharArray() {
    return getText().toCharArray();
  }

  default PsiElement getNavigationElement() {
    return this;
  }

  default PsiElement getOriginalElement() {
    return this;
  }

  default boolean textMatches(CharSequence text) {
    Objects.requireNonNull(text, "text");
    return getText().contentEquals(text);
  }

  default boolean textMatches(PsiElement element) {
    Objects.requireNonNull(element, "element");
    return textMatches(element.getText());
  }

  default boolean textContains(char value) {
    return getText().indexOf(value) >= 0;
  }

  default PsiElement getFirstChild() {
    PsiElement[] children = getChildren();
    return children.length == 0 ? null : children[0];
  }

  default PsiElement getLastChild() {
    PsiElement[] children = getChildren();
    return children.length == 0 ? null : children[children.length - 1];
  }

  default PsiElement getNextSibling() {
    PsiElement parent = getParent();
    if (parent == null) return null;
    PsiElement[] siblings = parent.getChildren();
    for (int index = 0; index + 1 < siblings.length; index++) {
      if (siblings[index] == this) return siblings[index + 1];
    }
    return null;
  }

  default PsiElement getPrevSibling() {
    PsiElement parent = getParent();
    if (parent == null) return null;
    PsiElement[] siblings = parent.getChildren();
    for (int index = 1; index < siblings.length; index++) {
      if (siblings[index] == this) return siblings[index - 1];
    }
    return null;
  }

  default PsiElement findElementAt(int offset) {
    if (offset < 0 || offset >= getTextLength()) return null;
    PsiElement[] children = getChildren();
    for (PsiElement child : children) {
      int relativeStart = child.getStartOffsetInParent();
      int relativeEnd = relativeStart + child.getTextLength();
      if (offset >= relativeStart && offset < relativeEnd) {
        PsiElement nested = child.findElementAt(offset - relativeStart);
        return nested == null ? child : nested;
      }
    }
    return this;
  }

  default PsiReference[] getReferences() {
    return PsiReference.EMPTY_ARRAY;
  }

  default PsiReference findReferenceAt(int offset) {
    if (offset < 0 || offset >= getTextLength()) return null;
    for (PsiReference reference : getReferences()) {
      if (reference.getRangeInElement().contains(offset)) return reference;
    }
    return null;
  }

  default void acceptChildren(PsiElementVisitor visitor) {
    Objects.requireNonNull(visitor, "visitor");
    for (PsiElement child : getChildren()) child.accept(visitor);
  }

  default PsiElement copy() {
    throw new UnsupportedOperationException("This PSI implementation does not support detached copies");
  }
}
