package com.zerostudio.idea.editor.language.psi

/** Comment node retaining its grammar token identity and URL-reference capability. */
interface PsiComment : PsiElement, UrlReferenceHost {
  fun getTokenType(): PsiTokenType
}

data class PsiTokenType(val languageId: String, val tokenId: String) {
  init { require(languageId.isNotBlank()); require(tokenId.isNotBlank()) }
}

/** Marker/extension contract for comments and documentation nodes that can expose URL references. */
interface UrlReferenceHost {
  fun getUrlReferences(): Array<PsiReference> = emptyArray()
}
