package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

class PagePrefetchCacheCoordinatorContractTest {
  @Test fun constructorBindsCacheToExactPageIndexRevision() {
    val id = DocumentId("coordinator-doc")
    val version = DocumentVersion(3)
    val descriptor = DocumentPageDescriptor(id, version, 0L, TextRange(TextOffset(0L), TextOffset(4L)))
    val index = DocumentPageIndex(id, version, 4L, listOf(descriptor))
    val cache = DocumentPageCache(PageCacheBudget(128L))
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val scheduler = PagePrefetchScheduler(scope, 1)

    PagePrefetchCacheCoordinator(index, cache, scheduler, maxPageBytes = 4)
    val stats = cache.statistics()
    assertEquals(id, stats.documentId)
    assertEquals(version, stats.documentVersion)

    scheduler.close()
    scope.cancel()
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsNonPositivePageReadBudget() {
    val id = DocumentId("coordinator-doc")
    val version = DocumentVersion(0)
    val index = DocumentPageIndex(id, version, 0L, emptyList())
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val scheduler = PagePrefetchScheduler(scope, 1)
    try {
      PagePrefetchCacheCoordinator(index, DocumentPageCache(PageCacheBudget(32L)), scheduler, maxPageBytes = 0)
    } finally {
      scheduler.close()
      scope.cancel()
    }
  }
}
