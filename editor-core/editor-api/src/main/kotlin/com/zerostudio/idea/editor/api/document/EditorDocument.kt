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
 * A stable, immutable, closeable lease on one logical document version.
 *
 * Closing the snapshot releases its retained storage root/resources; it never closes the owning
 * document. Implementations must make close idempotent and reject reads/coordinate lookups after
 * closure. A snapshot remains version-consistent until it is closed.
 */
interface DocumentSnapshot : AutoCloseable {
  val documentId: DocumentId
  val version: DocumentVersion

  /** Logical UTF-8 byte length of the decoded document, independent of the source file charset. */
  val byteLength: Long

  /** Logical line count for this exact snapshot version. */
  val lineCount: Long
  val metadata: DocumentMetadata

  /**
   * Reads a bounded UTF-8-byte-offset range from this immutable version.
   *
   * [maxBytes] is a hard decoded UTF-8 payload limit. Implementations may return fewer bytes at a
   * Unicode scalar boundary and set [TextChunk.isComplete] to false. [TextChunk.range] describes
   * the actual returned range, not the requested range. Implementations must reject offsets
   * outside [0, byteLength] and offsets that split a UTF-8 encoded Unicode scalar.
   */
  suspend fun read(
    range: TextRange,
    maxBytes: Int = DEFAULT_MAX_READ_BYTES,
  ): TextChunk {
    require(maxBytes > 0)
    return readBounded(range, maxBytes)
  }

  /** Implementations provide the bounded read primitive; no method may materialize the full file. */
  suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk

  /**
   * Maps an explicitly encoded line/column coordinate to a canonical UTF-8 byte offset.
   * Positions inside a UTF-8 sequence or UTF-16 surrogate pair are invalid and must be rejected.
   * Columns are measured before the line terminator; CR/LF bytes are not part of the column.
   */
  suspend fun offsetAt(coordinate: TextCoordinate): TextOffset

  /** Maps a canonical UTF-8 byte offset to the requested line/column encoding. */
  suspend fun coordinateAt(
    offset: TextOffset,
    encoding: TextCoordinateEncoding,
  ): TextCoordinate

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
data class TextEdit(
  val range: TextRange,
  val replacement: String,
)

class EditTransaction(
  val expectedVersion: DocumentVersion,
  edits: List<TextEdit>,
  val label: String? = null,
  val origin: EditOrigin = EditOrigin.USER,
) {
  /** A defensive, deterministic copy; callers cannot mutate the transaction after validation. */
  val edits: List<TextEdit> = Collections.unmodifiableList(
    edits.sortedWith(
      compareBy<TextEdit> { it.range.start.byteOffset }
        .thenBy { it.range.end.byteOffset },
    ),
  )

  /**
   * Deterministic mutation order for offset-based storage engines. Applying edits from the
   * greatest offset to the smallest prevents an earlier replacement from shifting the offsets
   * of edits that have not yet been applied. The transaction remains canonically sorted in
   * [edits] for validation, equality and diagnostics.
   */
  val editsInApplicationOrder: List<TextEdit> =
    Collections.unmodifiableList(this.edits.asReversed())

  init {
    require(this.edits.isNotEmpty())
    for (index in 1 until this.edits.size) {
      val previous = this.edits[index - 1].range
      val current = this.edits[index].range
      require(previous.end.byteOffset <= current.start.byteOffset) {
        "Edit ranges must be non-overlapping"
      }
      require(previous.start != current.start || (!previous.isEmpty && !current.isEmpty)) {
        "Edits sharing a start offset are ambiguous"
      }
    }
  }

  override fun equals(other: Any?): Boolean =
    other is EditTransaction &&
      expectedVersion == other.expectedVersion &&
      edits == other.edits &&
      label == other.label &&
      origin == other.origin

  override fun hashCode(): Int {
    var result = expectedVersion.hashCode()
    result = 31 * result + edits.hashCode()
    result = 31 * result + (label?.hashCode() ?: 0)
    result = 31 * result + origin.hashCode()
    return result
  }

  override fun toString(): String =
    "EditTransaction(expectedVersion=$expectedVersion, edits=$edits, label=$label, origin=$origin)"
}

enum class EditOrigin {
  USER,
  FORMATTER,
  COMPLETION,
  CODE_ACTION,
  REFACTORING,
  UNDO_REDO,
  EXTERNAL_CHANGE,
  SYSTEM,
}

data class EditResult(
  val documentId: DocumentId,
  val previousVersion: DocumentVersion,
  val newVersion: DocumentVersion,
  val changedRanges: List<TextRange>,
)

sealed interface EditApplyResult {
  data class Applied(val change: EditResult) : EditApplyResult
  data class VersionConflict(
    val expectedVersion: DocumentVersion,
    val currentVersion: DocumentVersion,
  ) : EditApplyResult
  data class Rejected(val reason: String) : EditApplyResult
  data class Failed(val cause: Throwable) : EditApplyResult
}

sealed interface HistoryOperationResult {
  data class Applied(val version: DocumentVersion) : HistoryOperationResult
  data class Unavailable(val currentVersion: DocumentVersion) : HistoryOperationResult
  data class Failed(val cause: Throwable) : HistoryOperationResult
}

/**
 * Mutable document owner backed by the authoritative document storage engine.
 *
 * Implementations must serialize edits, history operations and saves against a monotonically
 * increasing version. Closing the document releases its storage and subscriptions; previously
 * acquired snapshots remain valid until each snapshot is closed.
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

  /** Listener notifications are published only after a committed transaction is visible. */
  fun addChangeListener(listener: DocumentChangeListener): DocumentChangeSubscription

  /** Version conflicts and validation failures are values, not implicit exceptions. */
  suspend fun apply(transaction: EditTransaction): EditApplyResult

  /** Undo and redo are serialized by the same document owner as ordinary edits. */
  suspend fun undo(): HistoryOperationResult = history.undo()
  suspend fun redo(): HistoryOperationResult = history.redo()

  /**
   * Saves a stable document version. A successful implementation must mark the exact returned
   * version as the history save point; edits made while the save is running must remain dirty.
   */
  suspend fun save(): SaveResult

  /** Releases document-owned storage, listeners and background resources. Must be idempotent. */
  override fun close()
}

sealed interface SaveResult {
  data class Saved(val version: DocumentVersion) : SaveResult
  data class Conflict(val currentVersion: DocumentVersion) : SaveResult
  data class Failed(val cause: Throwable) : SaveResult
}

/**
 * Persists one immutable snapshot to the document's backing resource.
 *
 * The document owner retains snapshot lifetime and closes it after this callback completes.
 * Implementations must not close the supplied snapshot. A successful result must identify the
 * exact snapshot version that was serialized.
 */
fun interface DocumentSaveHandler {
  suspend fun save(snapshot: DocumentSnapshot): SaveResult
}

interface DocumentChangeSubscription : AutoCloseable

fun interface DocumentChangeListener {
  fun onDocumentChanged(change: EditResult)
}
