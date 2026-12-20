package com.zerostudio.idea.editor.language.psi.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PsiReferenceProviderContractTest {
  @Test
  fun registrationRejectsBlankIdsAndNonFinitePriorities() {
    assertTrue(runCatching {
      PsiReferenceProviderRegistration(" ", PsiElementPattern<PsiElement> { _, _ -> true },
        object : PsiReferenceProvider<PsiElement> {
          override fun references(element: PsiElement, context: PsiReferenceContext) = emptyList<PsiReference>()
        })
    }.isFailure)
    assertTrue(runCatching {
      PsiReferenceProviderRegistration("provider", PsiElementPattern<PsiElement> { _, _ -> true },
        object : PsiReferenceProvider<PsiElement> {
          override fun references(element: PsiElement, context: PsiReferenceContext) = emptyList<PsiReference>()
        }, Double.NaN)
    }.isFailure)
  }

  @Test
  fun contextIsAnImmutableSnapshot() {
    val source = mutableMapOf<String, Any?>("language" to "kotlin")
    val context = PsiReferenceContext(source)
    source["language"] = "java"
    assertEquals("kotlin", context["language"])
  }
}
