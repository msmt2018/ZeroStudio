package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.io.OutputStream
import java.nio.charset.Charset

/**
 * Resource limits for large-document implementations. These are cache budgets, not document
 * size limits; a document larger than the cache remains fully editable through bounded windows.
 */
data class LargeDocumentPolicy(
  val largeDocumentThresholdBytes: Long = 8L * 1024L * 1024L,
  val pageSizeBytes: Int = 256 * 1024,
  val maxCachedPageBytes: Long = 8L * 1024L * 1024L,
  val maxReadWindowBytes: Int = 1024 * 1024,
  val compactGarbageThresholdBytes: Long = 16L * 1024L * 1024L,
  val compactPieceCountThreshold: Int = 50_000,
) {
  init {
    require(largeDocumentThresholdBytes > 0L)
    require(pageSizeBytes > 0)
    require(maxCachedPageBytes >= pageSizeBytes)
    require(maxReadWindowBytes >= pageSizeBytes)
    require(compactGarbageThresholdBytes > 0L)
    require(compactPieceCountThreshold > 0)
  }

  fun isLarge(byteLength: Long): Boolean = byteLength >= largeDocumentThresholdBytes
}

data class DocumentStorageStatistics(
  val logicalByteLength: Long,
  val residentTextBytes: Long,
  val cachedPageBytes: Long,
  val cachedPageCount: Int,
  val pieceCount: Int,
  val version: DocumentVersion,
)

data class DocumentWindow(
  val documentId: DocumentId,
  val version: DocumentVersion,
  val requestedRange: TextRange,
  val actualRange: TextRange,
  val text: CharSequence,
  val isComplete: Boolean,
)

/** Streaming save never requires materializing the complete document as one String or byte array. */
interface StreamingDocumentWriter {
  suspend fun writeTo(
    output: OutputStream,
    charset: Charset,
    includeBom: Boolean = true,
  ): DocumentVersion
}

/**
 * Large-document operations exposed to editor infrastructure. Implementations must use bounded
 * reads and must not allocate a full-document String/ByteArray for ordinary editing or saving.
 */
interface LargeDocumentAccess : StreamingDocumentWriter {
  val policy: LargeDocumentPolicy
  suspend fun readWindow(range: TextRange): DocumentWindow
  suspend fun storageStatistics(): DocumentStorageStatistics
  suspend fun compactIfNeeded(): Boolean
  suspend fun discardCachedPages()
}
