package com.zerostudio.idea.editor.document.paging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import x.github.module.piecetable.common.Range
import x.github.module.piecetable.common.SingleEditOperation
import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer

class PieceTreePageCacheTest {
  @Test
  fun readsBoundedPagesAndEvictsLeastRecentlyUsedPages() {
    val document = PieceTreeDocumentBuffer.fromText("abcdefghijkl")
    val cache = PieceTreePageCache(document, pageSizeUtf16Units = 4, maximumCacheBytes = 16)

    assertEquals("abcd", cache.pageAt(0).text)
    assertEquals("efgh", cache.pageAt(4).text)
    cache.pageAt(8)

    val stats = cache.statistics()
    assertEquals(2, stats.cachedPages)
    assertTrue(stats.estimatedBytes <= 16L)
    document.close()
  }

  @Test
  fun documentVersionInvalidatesStalePages() {
    val document = PieceTreeDocumentBuffer.fromText("abcdef")
    val cache = PieceTreePageCache(document, pageSizeUtf16Units = 3, maximumCacheBytes = 64)
    assertEquals("abc", cache.pageAt(0).text)

    document.applyEdits(listOf(SingleEditOperation(Range(1, 1, 1, 2), "X")))

    val page = cache.pageAt(0)
    assertEquals("Xbc", page.text)
    assertEquals(document.version, page.documentVersion)
    assertEquals(1, cache.statistics().cachedPages)
    document.close()
  }
}
