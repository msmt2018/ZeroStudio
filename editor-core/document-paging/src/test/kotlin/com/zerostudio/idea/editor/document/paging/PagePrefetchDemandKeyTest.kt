package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PagePrefetchDemandKeyTest {
  @Test fun demandIdentityIncludesGenerationAndRevision() {
    val key = PagePrefetchDemandKey(DocumentId("doc"), DocumentVersion(2), 10L)
    assertEquals(key, PagePrefetchDemandKey(DocumentId("doc"), DocumentVersion(2), 10L))
    assertNotEquals(key, PagePrefetchDemandKey(DocumentId("doc"), DocumentVersion(2), 11L))
    assertNotEquals(key, PagePrefetchDemandKey(DocumentId("doc"), DocumentVersion(3), 10L))
    assertNotEquals(key, PagePrefetchDemandKey(DocumentId("other"), DocumentVersion(2), 10L))
  }

  @Test fun rejectsNegativeGeneration() {
    assertThrows(IllegalArgumentException::class.java) {
      PagePrefetchDemandKey(DocumentId("doc"), DocumentVersion(1), -1L)
    }
  }
}
