package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Test

class PagePrefetchCacheCoordinatorRevisionFenceTest {
  @Test(expected = IllegalArgumentException::class)
  fun rejectsForeignDocumentDemandBeforeSnapshotAcquisition() = runBlocking {
    val id = DocumentId("fenced-doc")
    val version = DocumentVersion(4)
    val index = DocumentPageIndex(id, version, 8L, listOf(
      DocumentPageDescriptor(id, version, 0L, TextRange(TextOffset(0L), TextOffset(8L))),
    ))
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val scheduler = PagePrefetchScheduler(scope, 1)
    val coordinator = PagePrefetchCacheCoordinator(
      index,
      DocumentPageCache(PageCacheBudget(64L)),
      scheduler,
      maxPageBytes = 8,
    )
    val foreignDemand = PagePrefetchDemand(
      documentId = DocumentId("foreign-doc"),
      documentVersion = version,
      generation = 0L,
      anchorPageIndex = 0L,
      pageIndices = emptyList(),
      direction = PagePrefetchDemand.Direction.NONE,
      maxPages = 1,
    )
    try {
      coordinator.prefetch(foreignDemand) {
        throw AssertionError("A foreign demand must be rejected before acquiring a snapshot")
      }
    } finally {
      scheduler.close()
      scope.cancel()
    }
  }
}
