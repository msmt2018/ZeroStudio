package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextPosition
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/** A bounded decoded window. [range] remains expressed in canonical document byte offsets. */
data class TextChunk(
  val range: TextRange,
  val text: String,
  val isComplete: Boolean,
)

/**
 * Stable, immutable, closeable lease on one logical document version. Closing releases the
 * retained storage root/resources but never closes the owner. Close is idempotent; reads and
 * coordinate lookups after close are rejected. Reads are safe for concurrent callers and do not
 * mutate a snapshot cursor or affect subsequent reads.
 */
interface DocumentSnapshot : AutoCloseable {
  val documentId: DocumentId
  val version: DocumentVersion
  /** Logical UTF-8 byte length, independent of the source file charset. */
  val byteLength: Long
  /** Logical line count for this exact snapshot version. */
  val lineCount: Long
  val metadata: DocumentMetadata

  /**
   * Reads a bounded UTF-8-byte-offset range. [maxBytes] is a hard decoded UTF-8 payload limit.
   * Implementations may return fewer bytes at a Unicode scalar boundary and mark the chunk
   * incomplete. The returned range describes actual bytes, not the requested range. Offsets
   * outside [0, byteLength] or inside a UTF-8 scalar must be rejected.
   */
  suspend fun read(
    range: TextRange,
    maxBytes: Int = DEFAULT_MAX_READ_BYTES,
  ): TextChunk {
    require(maxBytes > 0)
    return readBounded(range, maxBytes)
  }

  /** Bounded read primitive; no method may materialize the full file. */
  suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk

  /** Columns use the declared encoding; scalar interiors and CR/LF terminator columns are invalid. */
  suspend fun offsetAt(coordinate: TextCoordinate): TextOffset

  /** Maps a canonical UTF-8 byte offset to an explicitly encoded line/column coordinate. */
  suspend fun coordinateAt(offset: TextOffset, encoding: TextCoordinateEncoding): TextCoordinate

  /** Releases this snapshot's retained storage root. This operation must be idempotent. */
  override fun close()

  /** UTF-16 compatibility entry point for APIs whose column unit is explicitly UTF-16. */
  suspend fun offsetAt(position: TextPosition): TextOffset =
    offsetAt(TextCoordinate(position.line, position.columnUtf16.toLong(), TextCoordinateEncoding.UTF16))

  /** UTF-16 compatibility entry point for APIs whose column unit is explicitly UTF-16. */
  suspend fun positionAt(offset: TextOffset): TextPosition {
    val coordinate = coordinateAt(offset, TextCoordinateEncoding.UTF16)
    require(coordinate.column <= Int.MAX_VALUE.toLong()) { "UTF-16 column exceeds Int range" }
    return TextPosition(coordinate.line, coordinate.column.toInt())
  }

  companion object {
    const val DEFAULT_MAX_READ_BYTES = 256 * 1024
  }
}

/** Atomic replacement expressed in canonical document byte offsets; edits must not overlap. */
data class TextEdit(val range: TextRange, val replacement: String)

class EditTransaction(
  val expectedVersion: DocumentVersion,
  edits: List<TextEdit>,
  val label: String? = null,
  val origin: EditOrigin = EditOrigin.USER,
  /** Optional caller-stable identity; the document owner generates one when omitted. */
  val transactionId: String? = null,
  /** Optional operation correlation supplied by the command/workflow owner. */
  val operationId: String? = null,
  /** Optional originating editor instance; null for document-level operations. */
  val sourceEditorInstanceId: com.zerostudio.idea.editor.api.model.EditorInstanceId? = null,
) {
  val edits: List<TextEdit> = Collections.unmodifiableList(
    edits.sortedWith(compareBy<TextEdit> { it.range.start.byteOffset }.thenBy { it.range.end.byteOffset }),
  )
  val editsInApplicationOrder: List<TextEdit> =
    Collections.unmodifiableList(this.edits.asReversed())

  init {
    require(this.edits.isNotEmpty())
    require(transactionId == null || (transactionId.isNotBlank() && transactionId.length <= 256))
    require(operationId == null || (operationId.isNotBlank() && operationId.length <= 256))
    require(sourceEditorInstanceId == null || (sourceEditorInstanceId.value.isNotBlank() && sourceEditorInstanceId.value.length <= 256))
    for (index in 1 until this.edits.size) {
      val previous = this.edits[index - 1].range
      val current = this.edits[index].range
      require(previous.end.byteOffset <= current.start.byteOffset) { "Edit ranges must be non-overlapping" }
      require(previous.start != current.start || (!previous.isEmpty && !current.isEmpty)) {
        "Edits sharing a start offset are ambiguous"
      }
    }
  }

  override fun equals(other: Any?): Boolean =
    other is EditTransaction && expectedVersion == other.expectedVersion &&
      edits == other.edits && label == other.label && origin == other.origin &&
      transactionId == other.transactionId && operationId == other.operationId &&
      sourceEditorInstanceId == other.sourceEditorInstanceId

  override fun hashCode(): Int {
    var result = expectedVersion.hashCode()
    result = 31 * result + edits.hashCode()
    result = 31 * result + (label?.hashCode() ?: 0)
    result = 31 * result + origin.hashCode()
    result = 31 * result + (transactionId?.hashCode() ?: 0)
    result = 31 * result + (operationId?.hashCode() ?: 0)
    result = 31 * result + (sourceEditorInstanceId?.hashCode() ?: 0)
    return result
  }

  override fun toString(): String =
    "EditTransaction(expectedVersion=$expectedVersion, edits=$edits, label=$label, origin=$origin, transactionId=$transactionId)"
}

enum class EditOrigin {
  USER, FORMATTER, COMPLETION, CODE_ACTION, REFACTORING, UNDO_REDO, EXTERNAL_CHANGE, SYSTEM,
}

data class EditResult(
  val documentId: DocumentId,
  val previousVersion: DocumentVersion,
  val newVersion: DocumentVersion,
  /** Post-commit [newVersion] coordinates, sorted and non-overlapping. */
  val changedRanges: List<TextRange>,
)

sealed interface EditApplyResult {
  data class Applied(val change: EditResult) : EditApplyResult
  data class VersionConflict(val expectedVersion: DocumentVersion, val currentVersion: DocumentVersion) : EditApplyResult
  data class Rejected(val reason: String) : EditApplyResult
  data class Failed(val cause: Throwable) : EditApplyResult
}

sealed interface HistoryOperationResult {
  data class Applied(val version: DocumentVersion) : HistoryOperationResult
  data class Unavailable(val currentVersion: DocumentVersion) : HistoryOperationResult
  data class Failed(val cause: Throwable) : HistoryOperationResult
}

/**
 * Mutable document owner backed by authoritative storage. Edits, history operations and saves
 * serialize against a monotonically increasing version. Closing releases document-owned storage,
 * listeners and background resources; previously acquired snapshots remain valid until closed.
 * A committed state is observable before listeners are notified. Notifications are ordered by
 * committed version and dispatched outside the storage mutation lock; listener failures cannot
 * roll back a commit.
 */
interface EditorDocument : AutoCloseable {
  val id: DocumentId
  val version: DocumentVersion
  val metadata: DocumentMetadata
  val byteLength: Long
  val lineCount: Long
  val isDirty: Boolean get() = history.state.isDirty
  val history: DocumentHistory
  val canUndo: Boolean get() = history.state.canUndo
  val canRedo: Boolean get() = history.state.canRedo

  /** Returns an immutable snapshot captured atomically at one document version. */
  fun snapshot(): DocumentSnapshot

  /**
   * Registers for future committed changes; registration does not replay prior changes.
   * Closing the subscription is idempotent and prevents future callback admission. A callback
   * already admitted may finish after close returns.
   */
  fun addChangeListener(listener: DocumentChangeListener): DocumentChangeSubscription

  /**
   * Registers for authoritative committed transaction records. Unlike [addChangeListener], this
   * callback preserves base-revision edits, transaction identity, origin and post-commit ranges.
   * Registration does not replay prior commits; callback ordering follows committed document
   * version and callbacks run outside the storage mutation lock.
   */
  fun addCommittedTransactionListener(
    listener: CommittedDocumentTransactionListener,
  ): CommittedDocumentTransactionSubscription {
    throw UnsupportedOperationException(
      "This EditorDocument implementation does not expose committed transaction notifications",
    )
  }

  /** Version conflicts and validation failures are values, not implicit exceptions. */
  suspend fun apply(transaction: EditTransaction): EditApplyResult
  /** Undo and redo are serialized by the same document owner as ordinary edits. */
  suspend fun undo(): HistoryOperationResult = history.undo()
  suspend fun redo(): HistoryOperationResult = history.redo()

  /**
   * Saves a stable snapshot version and marks only that history position as saved. Edits committed
   * during save remain dirty. Cancellation propagates; the implementation closes its snapshot.
   */
  suspend fun save(): SaveResult

  /** Releases document-owned storage, listeners and background resources. Must be idempotent. */
  override fun close()
}

sealed interface SaveResult {
  /** The exact immutable snapshot version durably written to the backing resource. */
  data class Saved(val version: DocumentVersion) : SaveResult
  /** Backing resource conflict; current in-memory content remains unchanged. */
  data class Conflict(val currentVersion: DocumentVersion) : SaveResult
  /** Ordinary persistence failure. Coroutine cancellation must never be wrapped here. */
  data class Failed(val cause: Throwable) : SaveResult
}

/**
 * Persists one immutable snapshot. The document owner retains snapshot lifetime and closes it
 * after this callback completes. Implementations must not close the supplied snapshot. A successful
 * result identifies the exact snapshot version serialized. Cancellation/failure leave closure to
 * the owner.
 */
fun interface DocumentSaveHandler {
  suspend fun save(snapshot: DocumentSnapshot): SaveResult
}

interface DocumentChangeSubscription : AutoCloseable
fun interface DocumentChangeListener {
  fun onDocumentChanged(change: EditResult)
}
