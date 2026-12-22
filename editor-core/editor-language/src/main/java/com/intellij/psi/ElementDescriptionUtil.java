package com.intellij.psi;

import com.zerostudio.idea.editor.language.psi.runtime.PsiExtensionRegistry;

/** Ordered provider resolution for human-readable PSI element descriptions. */
public final class ElementDescriptionUtil {
  private ElementDescriptionUtil() {
  }

  public static String getElementDescription(
      PsiElement element, ElementDescriptionLocation location) {
    if (element == null) throw new NullPointerException("element");
    if (location == null) throw new NullPointerException("location");

    for (ElementDescriptionProvider provider :
        PsiExtensionRegistry.global().extensions(ElementDescriptionProvider.class, element.getProject())) {
      String description = provider.getElementDescription(element, location);
      if (description != null) return description;
    }

    ElementDescriptionProvider fallback = location.getDefaultProvider();
    if (fallback != null) {
      String description = fallback.getElementDescription(element, location);
      if (description != null) return description;
    }
    return element.toString();
  }
}
