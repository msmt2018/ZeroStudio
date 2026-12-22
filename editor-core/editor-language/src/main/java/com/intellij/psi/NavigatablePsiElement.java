package com.intellij.psi;

import com.intellij.navigation.NavigationItem;

/** PSI element that can be routed to a host navigation destination. */
public interface NavigatablePsiElement extends PsiElement, NavigationItem {
  NavigatablePsiElement[] EMPTY_NAVIGATABLE_ELEMENT_ARRAY = new NavigatablePsiElement[0];
}
