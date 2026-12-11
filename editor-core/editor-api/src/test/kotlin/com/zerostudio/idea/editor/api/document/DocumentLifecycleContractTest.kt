package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.DocumentId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentLifecycleContractTest {
  @Test
  fun openOptionsDefaultToBoundedCacheThatCanHoldInitialWindow() {
    val options = DocumentOpenOptions()
    assertEquals(256 * 1024, options.initialPageBytes)
    assertEquals(8L * 1024L * 1024L, options.maxCachedPageBytes)
    assertTrue(options.maxCachedPageBytes >= options.initialPageBytes.toLong())
  }

  @Test
  fun openOptionsRejectNonPositiveInitialWindow() {
    assertThrows(IllegalArgumentException::class.java) {
      DocumentOpenOptions(initialPageBytes = 0)
    }
    assertThrows(IllegalArgumentException::class.java) {
      DocumentOpenOptions(initialPageBytes = -1)
    }
  }

  @Test
  fun openOptionsRejectCacheBudgetSmallerThanInitialWindow() {
    assertThrows(IllegalArgumentException::class.java) {
      DocumentOpenOptions(initialPageBytes = 4096, maxCachedPageBytes = 4095)
    }
  }

  @Test
  fun externalSourceSizeCannotBeNegative() {
    assertThrows(IllegalArgumentException::class.java) {
      ExternalDocumentChange(DocumentId("source"), null, -1, null)
    }
  }

  @Test
  fun externalSourceObservationAllowsUnknownMetadata() {
    val observation = ExternalDocumentChange(DocumentId("source"), null, null, null)
    assertEquals(DocumentId("source"), observation.documentId)
  }
}
