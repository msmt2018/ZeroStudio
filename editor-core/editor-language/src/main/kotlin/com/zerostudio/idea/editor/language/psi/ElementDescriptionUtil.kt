package com.zerostudio.idea.editor.language.psi

/** Resolves descriptions in extension priority order, then uses the location fallback. */
object ElementDescriptionUtil {
  @JvmStatic fun getElementDescription(element: PsiElement, location: ElementDescriptionLocation): String {
    val providers = element.project.extensionRegistry.extensions(
      ElementDescriptionProvider::class.java, element.project,
    )
    for (provider in providers) {
      val description = provider.getElementDescription(element, location)
      if (description != null) return description
    }
    location.getDefaultProvider()?.getElementDescription(element, location)?.let { return it }
    return element.toString()
  }
}
