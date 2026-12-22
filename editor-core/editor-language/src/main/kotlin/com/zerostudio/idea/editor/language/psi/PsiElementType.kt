package com.zerostudio.idea.editor.language.psi

/**
 * Stable parser element identity. IDs are language-local; equality includes the language ID so
 * independently registered languages cannot accidentally share token/node identities.
 */
data class PsiElementType(
  val id: String,
  val language: PsiLanguage,
  val debugName: String = id,
) {
  init {
    require(id.isNotBlank()) { "Element type ID must not be blank" }
    require(debugName.isNotBlank()) { "Element type debug name must not be blank" }
  }
}
