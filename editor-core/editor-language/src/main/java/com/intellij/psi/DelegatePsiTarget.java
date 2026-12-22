package com.intellij.psi;

import com.zerostudio.idea.editor.language.psi.navigation.PsiNavigationDispatcher;
import com.zerostudio.idea.editor.language.psi.navigation.PsiNavigationRegistry;

import java.util.Objects;

/**
 * Delegates navigation to the element's canonical navigation element through
 * the host-provided ZeroStudio navigation dispatcher.
 */
public class DelegatePsiTarget implements PsiTarget {
  private final PsiElement navigationElement;
  private final PsiNavigationDispatcher dispatcher;

  public DelegatePsiTarget(PsiElement element) {
    this(element, PsiNavigationRegistry.require(Objects.requireNonNull(element, "element").getProject()));
  }

  public DelegatePsiTarget(PsiElement element, PsiNavigationDispatcher dispatcher) {
    Objects.requireNonNull(element, "element");
    this.navigationElement = Objects.requireNonNull(
        element.getNavigationElement(), "PSI element returned a null navigation element");
    this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
  }

  public int getTextOffset() {
    return navigationElement.getTextOffset();
  }

  @Override
  public void navigate(boolean requestFocus) {
    if (!isValid()) throw new IllegalStateException("Cannot navigate to an invalid PSI element");
    dispatcher.navigate(navigationElement, getTextOffset(), requestFocus);
  }

  @Override
  public boolean canNavigate() {
    return isValid() && dispatcher.canNavigate(navigationElement);
  }

  @Override
  public boolean canNavigateToSource() {
    return isValid() && dispatcher.canNavigateToSource(navigationElement);
  }

  @Override
  public final PsiElement getNavigationElement() {
    return navigationElement;
  }

  @Override
  public boolean isValid() {
    return navigationElement.isValid();
  }

  @Override
  public boolean equals(Object other) {
    if (this == other) return true;
    if (other == null || getClass() != other.getClass()) return false;
    DelegatePsiTarget that = (DelegatePsiTarget) other;
    return navigationElement.equals(that.navigationElement);
  }

  @Override
  public int hashCode() {
    return navigationElement.hashCode();
  }
}
