package com.zerostudio.idea.flow.event.editor.model
import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import java.time.Instant
/** External snapshot handle; large text and mutable buffers are never embedded in events. */
public data class DocumentSnapshotDescriptor(
 public val documentId: DocumentId, public val revision: DocumentRevision, public val resourceId: ResourceId,
 public val textLengthUtf16: Long, public val encoding: Encoding, public val lineEnding: LineEnding,
 public val checksum: String?, public val createdAt: Instant,
) {
 init { require(textLengthUtf16 >= 0L); require(checksum == null || checksum.isNotBlank()) }
 public enum class Encoding { UTF8, UTF16_LE, UTF16_BE, OTHER }
 public enum class LineEnding { LF, CRLF, CR, MIXED, UNKNOWN }
}
public data class DocumentCursor(public val revision: DocumentRevision, public val sequence: DocumentSequence) {
 public companion object { public val Initial = DocumentCursor(DocumentRevision.Initial, DocumentSequence.Initial) }
}