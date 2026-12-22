package com.intellij.navigation;

/**
 * Navigation capability exposed by PSI-backed declarations and file-system items.
 * Actual navigation is dispatched by the ZeroStudio host, not by an IDE service.
 */
public interface NavigationItem {
  void navigate(boolean requestFocus);

  boolean canNavigate();

  boolean canNavigateToSource();
}
