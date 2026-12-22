package com.zerostudio.idea.editor.language.psi

/** Produces a localized or context-sensitive description for an element. */
fun interface ElementDescriptionProvider {
  fun getElementDescription(element: PsiElement, location: ElementDescriptionLocation): String?

  companion object {
    const val EXTENSION_ID = "com.zerostudio.idea.editor.language.elementDescriptionProvider"
    @JvmStatic fun register(
      project: PsiProject,
      id: String,
      provider: ElementDescriptionProvider,
      priority: Int = 0,
    ): AutoCloseable = project.extensionRegistry.register(id, provider, priority)
  }
}
