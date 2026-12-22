package com.intellij.psi;

import com.zerostudio.idea.editor.language.psi.runtime.PsiExtensionRegistry;

/** Produces a location-dependent description for a PSI element. */
public interface ElementDescriptionProvider {
  String getElementDescription(PsiElement element, ElementDescriptionLocation location);

  static PsiExtensionRegistry.Registration register(ElementDescriptionProvider provider, int priority) {
    return PsiExtensionRegistry.global().registerGlobal(
        ElementDescriptionProvider.class, provider, priority);
  }
}
