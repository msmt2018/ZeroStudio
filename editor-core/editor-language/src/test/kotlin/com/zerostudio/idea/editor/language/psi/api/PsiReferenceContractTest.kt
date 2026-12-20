package com.zerostudio.idea.editor.language.psi.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PsiReferenceContractTest {
  @Test
  fun resolveResultCannotBeValidWithoutTarget() {
    assertTrue(runCatching { SnapshotPsiResolveResult(null, true) }.isFailure)
  }

  @Test
  fun unresolvedResultIsInvalidByDefault() {
    val result = SnapshotPsiResolveResult(null)
    assertFalse(result.isValid)
    assertEquals(null, result.element)
  }

  @Test
  fun completionVariantRequiresVisibleLookupText() {
    assertTrue(runCatching { PsiCompletionVariant(" ") }.isFailure)
  }
}
