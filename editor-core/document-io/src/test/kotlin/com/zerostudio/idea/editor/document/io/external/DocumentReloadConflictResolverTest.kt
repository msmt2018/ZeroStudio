package com.zerostudio.idea.editor.document.io.external

import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentReloadConflictResolverTest {
  @Test fun dirtyDocumentOffersNonDestructiveConflictChoices() {
    val resolver = DocumentReloadConflictResolver()
    val conflict = ReloadConflict(true, 5, "external-r2")
    assertTrue(ReloadConflictChoice.KEEP_LOCAL in resolver.allowedChoices(conflict))
    assertTrue(ReloadConflictChoice.COMPARE in resolver.allowedChoices(conflict))
    resolver.validate(conflict, ReloadConflictChoice.KEEP_LOCAL)
  }
}