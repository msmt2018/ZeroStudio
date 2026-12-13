package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentPageCacheTest {
  private val id = DocumentId("cache-doc")
  private val version = DocumentVersion(1)
  private fun resident(index: Long, bytes: Long, text: String = "x") =
    ResidentDocumentPage(DocumentPageDescriptor(id, version, index,
      TextRange(TextOffset(index * 10), TextOffset(index * 10 + 10))), text, bytes)

  @Test fun bindsRevisionAndRejectsForeignOrStalePages() {
    val cache = DocumentPageCache(PageCacheBudget(100))
    cache.bind(id, version)
    assertEquals(PageCacheAdmission.CACHED, cache.put(resident(0, 20)))
    assertEquals(PageCacheAdmission.REJECTED_PINNED_BUDGET, cache.put(
      ResidentDocumentPage(DocumentPageDescriptor(id, DocumentVersion(2), 1,
        TextRange(TextOffset(10), TextOffset(20))), "x", 20)))
    cache.bind(id, DocumentVersion(2))
    assertNull(cache.acquire(0))
    assertEquals(0, cache.statistics().cachedPages)
  }

  @Test fun evictsLruPageToRespectByteBudget() {
    val cache = DocumentPageCache(PageCacheBudget(40))
    cache.bind(id, version)
    cache.put(resident(0, 20))
    cache.put(resident(1, 20))
    cache.acquire(0)!!.close() // touch page zero, making page one older
    assertEquals(PageCacheAdmission.CACHED, cache.put(resident(2, 20)))
    assertEquals(2, cache.statistics().cachedPages)
    assertNull(cache.acquire(1))
    cache.acquire(0)!!.close()
  }

  @Test fun activeLeasePinsPageAndBlocksEvictionAndRevisionSwitch() {
    val cache = DocumentPageCache(PageCacheBudget(20))
    cache.bind(id, version)
    cache.put(resident(0, 20))
    val lease = cache.acquire(0)!!
    assertEquals(PageCacheAdmission.REJECTED_PINNED_BUDGET, cache.put(resident(1, 20)))
    assertThrows(IllegalStateException::class.java) { cache.bind(id, DocumentVersion(2)) }
    assertThrows(IllegalStateException::class.java) { cache.invalidatePage(0) }
    lease.close()
    assertTrue(cache.invalidatePage(0))
  }

  @Test fun lruAdmissionEvictsOnlyEnoughEntriesToFit() {\n    val cache = DocumentPageCache(PageCacheBudget(40))\n    cache.bind(id, version)\n    cache.put(resident(0, 20))\n    cache.put(resident(1, 20))\n    assertEquals(PageCacheAdmission.CACHED, cache.put(resident(2, 20)))\n    assertEquals(40L, cache.statistics().residentBytes)\n    assertNull(cache.acquire(0))\n    assertTrue(cache.acquire(1) != null)\n    cache.acquire(1)!!.close()\n  }\n\n  @Test fun replacementCanEvictMultiplePagesAndMaintainExactAccounting() {\n    val cache = DocumentPageCache(PageCacheBudget(50))\n    cache.bind(id, version)\n    cache.put(resident(0, 20))\n    cache.put(resident(1, 20))\n    cache.put(resident(2, 10))\n    assertEquals(PageCacheAdmission.CACHED, cache.put(resident(2, 30, "replacement")))\n    assertEquals(50L, cache.statistics().residentBytes)\n    assertEquals(2, cache.statistics().cachedPages)\n  }\n\n  @Test fun replacingPageDoesNotSubtractResidentBytesTwice() {
    val cache = DocumentPageCache(PageCacheBudget(40))
    cache.bind(id, version)
    cache.put(resident(0, 20))
    assertEquals(PageCacheAdmission.CACHED, cache.put(resident(0, 30, "updated")))
    assertEquals(30L, cache.statistics().residentBytes)
  }
}
