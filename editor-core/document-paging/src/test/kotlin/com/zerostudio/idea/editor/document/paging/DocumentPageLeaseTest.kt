package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentPageLeaseTest {
  @Test fun closeIsIdempotentAndUnpinsExactlyOnce() {
    val id = DocumentId("lease")
    val version = DocumentVersion(1)
    val page = ResidentDocumentPage(DocumentPageDescriptor(id, version, 0,
      TextRange(TextOffset(0), TextOffset(10))), "abc", 8)
    val cache = DocumentPageCache(PageCacheBudget(16))
    cache.bind(id, version)
    cache.put(page)
    val lease = cache.acquire(0)!!
    assertEquals(1L, cache.statistics().totalPins)
    lease.close()
    lease.close()
    assertTrue(lease.isClosed)
    assertEquals(0L, cache.statistics().totalPins)
  }

  @Test fun leaseExposesImmutablePageIdentityAndText() {
    val id = DocumentId("lease-view")
    val version = DocumentVersion(2)
    val page = ResidentDocumentPage(DocumentPageDescriptor(id, version, 5,
      TextRange(TextOffset(50), TextOffset(60))), "hello", 10)
    var releases = 0
    val lease = DocumentPageLease(page) { releases++ }
    assertFalse(lease.isClosed)
    assertEquals(5L, lease.page.descriptor.pageIndex)
    assertEquals("hello", lease.page.text)
    lease.close()
    assertEquals(1, releases)
  }
}
