package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextPosition
import com.zerostudio.idea.editor.api.model.TextRange

/** A bounded decoded window. [range] remains expressed in canonical document byte offsets. */
data class TextChunk(
  val range: TextRange,
  val text: CharSequence,
  val isComplete: Boolean,
)

/** A stable, immutable view of one logical document version. */
interface DocumentSnapshot {
  val documentId: DocumentId
  val version: DocumentVersion
  val byteLength: Long
  val lineCount: Long
  val metadata: DocumentMetadata

  suspend fun read(range: TextRange): TextChunk
  suspend fun offsetAt(position: TextPosition): TextOffset
  suspend fun positionAt(offset: TextOffset): TextPosition
}

/** Atomic replacement expressed in canonical document byte offsets; edits must not overlap. */
data class TextEdit(
  val range: TextRange,
  val replacement: String,
)

data class EditTransaction(
  val expectedVersion: DocumentVersion,
  val edits: List<TextEdit>,
  val label: String? = null,
  val origin: EditOrigin = EditOrigin.USER,
) {
  init {
    require(edits.isNotEmpty())
    val ordered = edits.sortedBy { it.range.start.byteOffset }
    for (index in 1 until ordered.size) {
      val previous = ordered[index - 1].range
      val current = ordered[index].range
      require(previous.end.byteOffset <= current.start.byteOffset) {
        "Edit ranges must be non-overlapping"
      }
      require(!(previous.isEmpty && current.isEmpty && previous.start == current.start)) {
        "Multiple insertions at the same offset have ambiguous order"
      }
    }
  }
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

interface EditorDocument {
  val id: DocumentId
  val version: DocumentVersion
  val metadata: DocumentMetadata
  val byteLength: Long
  val lineCount: Long
  val isDirty: Boolean

  fun snapshot(): DocumentSnapshot
  fun addChangeListener(listener: DocumentChangeListener): DocumentChangeSubscription
  suspend fun apply(transaction: EditTransaction): EditResult
  suspend fun undo(): Boolean
  suspend fun redo(): Boolean
  suspend fun save(): SaveResult
}

sealed interface SaveResult {
  data class Saved(val version: DocumentVersion) : SaveResult
  data class Conflict(val currentVersion: DocumentVersion) : SaveResult
  data class Failed(val cause: Throwable) : SaveResult
}

interface DocumentChangeSubscription : AutoCloseable

fun interface DocumentChangeListener {
  fun onDocumentChanged(change: EditResult)
}
