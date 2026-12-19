package com.zerostudio.idea.editor.document.io.metadata

import org.junit.Assert.assertEquals
import org.junit.Test

class FinalNewlineMetadataTest {
  @Test fun preservesOriginalAndAllowsOutputOnlyOverride() {
    val original = FinalNewlineMetadata(originalHadFinalNewline = false)
    assertEquals(false, original.outputHasFinalNewline)
    assertEquals(true, original.copy(outputOverride = true).outputHasFinalNewline)
    assertEquals(false, FinalNewlineMetadata(true, false).outputHasFinalNewline)
  }
}