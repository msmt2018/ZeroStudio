package com.zerostudio.idea.editor.document.io.recovery

import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryConflictResolverTest {
  @Test fun detectsChangedSourceAndExposesExplicitChoices() {
    val resolver = RecoveryConflictResolver()
    val conflict = RecoveryConflict("r1", "r2", 9)
    assertTrue(resolver.requiresResolution(conflict))
    resolver.validate(conflict, RecoveryConflictChoice.RESTORE_AS_COPY)
  }
}