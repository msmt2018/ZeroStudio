package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.TextRange

/**
 * Reads one immutable page payload from a revision-pinned snapshot without flattening the document.
 * Snapshot ownership remains with the caller; this reader does not retain or close it.
 */
class DocumentFragmentReader {
  suspend fun readPage(
    snapshot: DocumentSnapshot,
    descriptor: DocumentPageDescriptor,
    maxBytes: Int,
  ): ResidentDocumentPage {
    require(maxBytes > 0)
    require(snapshot.documentId == descriptor.documentId) { "Page belongs to another document" }
    require(snapshot.version == descriptor.documentVersion) { "Page belongs to a stale document revision" }
    require(descriptor.byteRange.end.byteOffset <= snapshot.byteLength)
    require(descriptor.byteRange.length <= maxBytes.toLong()) { "Page exceeds the bounded read limit" }

    val chunk = snapshot.readBounded(descriptor.byteRange, maxBytes)
    require(chunk.isComplete) { "Snapshot returned an incomplete page payload" }
    require(chunk.range == descriptor.byteRange) { "Snapshot returned a mismatched byte range" }
    val estimatedResidentBytes = Math.multiplyExact(chunk.text.length.toLong(), Char.SIZE_BYTES.toLong())
    return ResidentDocumentPage(descriptor, chunk.text, estimatedResidentBytes)
  }
}
