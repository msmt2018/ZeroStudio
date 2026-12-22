package com.intellij.psi;

import com.intellij.openapi.util.TextRange;
import com.intellij.util.IncorrectOperationException;

/**
 * Default manipulator for elements whose complete text is their editable value.
 * The actual mutation is delegated to the element's document transaction adapter.
 */
public abstract class AbstractElementManipulator<T extends PsiElement> implements ElementManipulator<T> {
  @Override
  public T handleContentChange(T element, String newContent) throws IncorrectOperationException {
    return handleContentChange(element, getRangeInElement(element), newContent);
  }

  @Override
  @SuppressWarnings("unchecked")
  public T handleContentChange(T element, TextRange range, String newContent)
      throws IncorrectOperationException {
    if (!(element instanceof PsiTextEditableElement)) {
      throw new IncorrectOperationException(
          "Element does not expose a ZeroStudio document edit capability: "
              + element.getClass().getName());
    }
    TextRange validRange = getRangeInElement(element);
    if (!validRange.contains(range)) {
      throw new IncorrectOperationException(
          "Requested edit range " + range + " is outside editable range " + validRange);
    }
    return (T) ((PsiTextEditableElement) element).replaceText(range, newContent);
  }

  @Override
  public TextRange getRangeInElement(T element) {
    return TextRange.from(0, element.getTextLength());
  }
}
