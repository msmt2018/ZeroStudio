package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PageRequestKeyTest {
  @Test fun identityIncludesDocumentVersionAndPageIndex() {
    val key = PageRequestKey(DocumentId("doc"), DocumentVersion(3), 7L)
    assertEquals(key, PageRequestKey(DocumentId("doc"), DocumentVersion(3), 7L))
    assertNotEquals(key, PageRequestKey(DocumentId("other"), DocumentVersion(3), 7L))
    assertNotEquals(key, PageRequestKey(DocumentId("doc"), DocumentVersion(4), 7L))
    assertNotEquals(key, PageRequestKey(DocumentId("doc"), DocumentVersion(3), 8L))
  }

  @Test fun rejectsNegativePageIndex() {
    assertThrows(IllegalArgumentException::class.java) {
      PageRequestKey(DocumentId("doc"), DocumentVersion(1), -1L)
    }
  }
}
