package com.zerostudio.idea.editor.document.storage

import com.zerostudio.idea.editor.api.document.DocumentFragmentPolicy
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PieceTreeDocumentFragmentServerTest {

  @Test
  fun acquireReturnsContiguousUnicodeSafeFragmentsAndPinsCacheEntries() = runBlocking {
    val storage = PieceTreeDocumentBuffer.fromText("A😀é\nZ")
    val server = PieceTreeDocumentFragmentServer(
      DocumentFragmentPolicy(
        pageSizeBytes = 4,
        maxCachedBytes = 16,
        maxReadBytes = 16,
        maxConcurrentPrefetches = 1,
        prefetchPageCount = 2,
      ),
    )
    try {
      val snapshot = storage.createEditorSnapshot(DocumentId("fragment-document"))
      try {
        val requested = TextRange(TextOffset(0), TextOffset(snapshot.byteLength))
        val firstLease = server.acquire(snapshot, requested, maxBytes = 16)
        assertTrue(firstLease.window.isComplete)
        assertEquals("A😀é\nZ", firstLease.window.fragments.joinToString("") { it.text })
        assertEquals(9L, firstLease.window.fragments.sumOf { it.range.length })
        assertEquals(3, server.statistics().pinnedPageCount)
        assertEquals(3, server.statistics().cacheMissCount.toInt())

        val secondLease = server.acquire(snapshot, requested, maxBytes = 16)
        assertTrue(secondLease.window.isComplete)
        assertEquals(3, server.statistics().cacheHitCount.toInt())

        server.invalidate(
          snapshot.documentId,
          DocumentVersion(snapshot.version.value + 1L),
        )
        assertEquals(0, server.statistics().cachedPageCount)
        assertEquals("A😀é\nZ", firstLease.window.fragments.joinToString("") { it.text })
        assertEquals("A😀é\nZ", secondLease.window.fragments.joinToString("") { it.text })

        val staleSnapshotLease = server.acquire(snapshot, requested, maxBytes = 16)
        assertTrue(staleSnapshotLease.window.isComplete)
        assertEquals(0, server.statistics().cachedPageCount)
        staleSnapshotLease.close()

        firstLease.close()
        secondLease.close()
        assertEquals(0, server.statistics().cachedPageCount)
        assertEquals(0L, server.statistics().cachedBytes)
      } finally {
        snapshot.close()
      }
    } finally {
      server.close()
      storage.close()
    }
  }

  @Test
  fun maxBytesReturnsOnlyAContiguousPrefixAndReleaseTrimsLruCache() = runBlocking {
    val storage = PieceTreeDocumentBuffer.fromText("A😀é\nZ")
    val server = PieceTreeDocumentFragmentServer(
      DocumentFragmentPolicy(
        pageSizeBytes = 4,
        maxCachedBytes = 4,
        maxReadBytes = 16,
        maxConcurrentPrefetches = 0,
        prefetchPageCount = 0,
      ),
    )
    try {
      val snapshot = storage.createEditorSnapshot(DocumentId("bounded-fragment-document"))
      try {
        val requested = TextRange(TextOffset(0), TextOffset(snapshot.byteLength))
        val lease = server.acquire(snapshot, requested, maxBytes = 5)
        assertFalse(lease.window.isComplete)
        assertEquals("A😀", lease.window.fragments.joinToString("") { it.text })
        assertEquals(5L, lease.window.fragments.sumOf { it.range.length })
        assertEquals(5L, server.statistics().cachedBytes)

        lease.close()
        assertTrue(server.statistics().cachedBytes <= 4L)
        assertTrue(server.statistics().evictedPageCount > 0L)
      } finally {
        snapshot.close()
      }
    } finally {
      server.close()
      storage.close()
    }
  }
}
