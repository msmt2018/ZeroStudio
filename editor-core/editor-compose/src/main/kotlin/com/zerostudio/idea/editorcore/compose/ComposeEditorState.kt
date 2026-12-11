package com.zerostudio.idea.editorcore.compose

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange as ComposeTextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.zerostudio.idea.editor.api.document.EditApplyResult
import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.document.HistoryOperationResult
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Compose-side editing state backed by the authoritative ZeroStudio document.
 *
 * Only a bounded UTF-8 window is materialized in Compose state. Every committed mutation is
 * translated back to canonical document byte offsets and guarded by the snapshot version.
 * The state owns its snapshot lease, but never owns or closes [document].
 */
class ComposeEditorState(
  private val document: EditorDocument,
  windowStart: TextOffset = TextOffset(0L),
  private val windowBytes: Int = DEFAULT_WINDOW_BYTES,
) : AutoCloseable {
  private val editMutex = Mutex()
  private var snapshot = document.snapshot()
  private var windowStart = windowStart
  private var baseCoordinate = TextCoordinate(0L, 0L, TextCoordinateEncoding.UTF16)
  private var committedText = ""
  private var committedByteLength = 0
  private var opened = false

  var value by mutableStateOf(TextFieldValue(""))
    private set

  val isReadOnly: Boolean get() = document.metadata.isReadOnly
  val windowStartOffset: TextOffset get() = windowStart
  val documentVersion get() = snapshot.version
  val documentByteLength get() = snapshot.byteLength
  val windowEndOffset: TextOffset
    get() = TextOffset(windowStart.byteOffset + committedByteLength)

  val hasPreviousWindow: Boolean get() = windowStart.byteOffset > 0L
  val hasNextWindow: Boolean get() = windowEndOffset.byteOffset < documentByteLength

  var isLoaded by mutableStateOf(false)
    private set

  var lastEditFailure by mutableStateOf<Throwable?>(null)
    private set

  init {
    require(windowBytes > 0)
    require(windowBytes <= MAX_WINDOW_BYTES) {
      "Compose editor windows are capped at $MAX_WINDOW_BYTES decoded bytes"
    }
  }

  /** Loads one bounded window. The caller should invoke this from a lifecycle-aware coroutine. */
  suspend fun open() {
    editMutex.withLock {
      if (opened) return
      loadFromDocument(preserveSelection = false)
      opened = true
    }
  }

  /**
   * Moves the bounded editor window to a canonical UTF-8 byte offset.
   *
   * Pending edits are committed before the old snapshot is released. The new start offset must
   * be a valid UTF-8 scalar boundary in the current document version.
   */
  suspend fun moveToNextWindow(cursorUtf16: Int = 0) {
    commitPendingChanges()
    val nextStart = windowEndOffset
    require(nextStart.byteOffset < documentByteLength) { "No document content remains after this window" }
    moveWindow(nextStart, cursorUtf16)
  }

  /** Moves to the preceding bounded window without splitting a UTF-8 scalar. */
  suspend fun moveToPreviousWindow(cursorUtf16: Int? = null) {
    commitPendingChanges()
    editMutex.withLock {
      if (windowStart.byteOffset == 0L) return
      val previousWindowStart = windowStart
      val requested = (windowStart.byteOffset - windowBytes + 4L).coerceAtLeast(0L)
      windowStart = nearestValidUtf8Boundary(requested)
      loadFromDocument(preserveSelection = false)
      val caret = cursorUtf16?.coerceIn(0, committedText.length)
        ?: localUtf16OffsetAt(previousWindowStart.byteOffset)
      value = value.copy(selection = ComposeTextRange(caret))
    }
  }

  /** Maps a global UTF-8 boundary inside the current window to a local UTF-16 offset. */
  private fun localUtf16OffsetAt(globalByteOffset: Long): Int {
    val targetBytes = globalByteOffset - windowStart.byteOffset
    require(targetBytes in 0L..committedByteLength.toLong())
    var bytes = 0L
    var utf16 = 0
    while (bytes < targetBytes) {
      val codePoint = committedText.codePointAt(utf16)
      bytes += when {
        codePoint <= 0x7F -> 1L
        codePoint <= 0x7FF -> 2L
        codePoint <= 0xFFFF -> 3L
        else -> 4L
      }
      utf16 += Character.charCount(codePoint)
    }
    require(bytes == targetBytes) { "Requested document offset is not a UTF-8 scalar boundary" }
    return utf16
  }

  /** Deletes the previous Unicode scalar (or CRLF pair) at a collapsed caret. */
  suspend fun deletePreviousCharacterAtCursor(): Boolean {
    commitPendingChanges()
    val selection = editMutex.withLock {
      val current = value
      val cursor = current.selection.start
      if (!current.selection.collapsed || cursor == 0) return@withLock null
      var start = cursor - 1
      if (splitsSurrogatePair(current.text, start)) start--
      if (start > 0 && current.text[start - 1] == '\r' && current.text[start] == '\n') start--
      value = current.copy(selection = ComposeTextRange(start, cursor))
      ComposeTextRange(start, cursor)
    } ?: return false
    replaceSelection("")
    return !selection.collapsed
  }

  /** Deletes the next Unicode scalar (or CRLF pair) at a collapsed caret. */
  suspend fun deleteNextCharacterAtCursor(): Boolean {
    commitPendingChanges()
    val selection = editMutex.withLock {
      val current = value
      val cursor = current.selection.start
      if (!current.selection.collapsed || cursor >= current.text.length) return@withLock null
      var start = cursor
      var end = cursor + 1
      if (splitsSurrogatePair(current.text, end)) end++
      if (current.text[start] == '\r' && end < current.text.length && current.text[end] == '\n') end++
      if (start > 0 && current.text[start - 1] == '\r' && current.text[start] == '\n') {
        start--
      }
      value = current.copy(selection = ComposeTextRange(start, end))
      ComposeTextRange(start, end)
    } ?: return false
    replaceSelection("")
    return !selection.collapsed
  }

  /** Loads the first document window and places the caret at its beginning. */
  suspend fun moveToDocumentStart() {
    commitPendingChanges()
    editMutex.withLock {
      windowStart = TextOffset(0L)
      loadFromDocument(preserveSelection = false)
      value = value.copy(selection = ComposeTextRange(0))
    }
  }

  /** Loads the final document window and places the caret at its end. */
  suspend fun moveToDocumentEnd() {
    commitPendingChanges()
    editMutex.withLock {
      val requested = (snapshot.byteLength - windowBytes + 4L).coerceAtLeast(0L)
      windowStart = nearestValidUtf8Boundary(requested)
      loadFromDocument(preserveSelection = false)
      value = value.copy(selection = ComposeTextRange(committedText.length))
    }
  }

  /** Finds a valid UTF-8 boundary at or immediately before the requested byte offset. */
  private suspend fun nearestValidUtf8Boundary(requested: Long): TextOffset {
    require(requested >= 0L)
    var candidate = requested
    for (attempt in 0..3) {
      try {
        snapshot.coordinateAt(TextOffset(candidate), TextCoordinateEncoding.UTF16)
        return TextOffset(candidate)
      } catch (_: IllegalArgumentException) {
        if (candidate == 0L) break
        candidate--
      }
    }
    throw IllegalArgumentException("Unable to find a UTF-8 scalar boundary near byte $requested")
  }
  suspend fun moveWindow(start: TextOffset, cursorUtf16: Int = 0) {
    commitPendingChanges()
    editMutex.withLock {
      require(start.byteOffset <= snapshot.byteLength) {
        "Window start exceeds the current document length"
      }
      windowStart = start
      loadFromDocument(preserveSelection = false)
      val safeCursor = cursorUtf16.coerceIn(0, committedText.length)
      value = value.copy(selection = ComposeTextRange(safeCursor))
    }
  }

  /**
   * Receives IME/editor state immediately, then serializes document commits.
   *
   * Multiple rapid IME updates are coalesced against the last committed text. This prevents
   * version conflicts caused by launching one stale transaction per keystroke.
   */
  fun updateValue(next: TextFieldValue) {
    if (!isReadOnly) value = next
  }

  suspend fun onValueChange(next: TextFieldValue) {
    updateValue(next)
    commitPendingChanges()
  }

  /**
   * Replaces the current selection as one bounded-window edit and commits it through the
   * authoritative document transaction path. [cursorUtf16Offset] is measured from the beginning
   * of [replacement], allowing language newline handlers to place the caret before trailing text.
   */
  suspend fun replaceSelection(
    replacement: String,
    cursorUtf16Offset: Int = replacement.length,
  ) {
    require(cursorUtf16Offset in 0..replacement.length) {
      "Cursor offset is outside the replacement text"
    }
    require(isValidUtf16(replacement)) { "Replacement contains malformed UTF-16" }
    require(!splitsSurrogatePair(replacement, cursorUtf16Offset)) {
      "Cursor offset cannot split a UTF-16 surrogate pair"
    }
    require(!splitsCrLf(replacement, cursorUtf16Offset)) {
      "Cursor offset cannot split a CRLF line terminator"
    }

    commitPendingChanges()
    editMutex.withLock {
      if (!isLoaded || isReadOnly) return
      val current = value
      val start = minOf(current.selection.start, current.selection.end)
      val end = maxOf(current.selection.start, current.selection.end)
      require(start in 0..current.text.length && end in start..current.text.length)
      require(!splitsSurrogatePair(current.text, start) && !splitsSurrogatePair(current.text, end)) {
        "Selection cannot split a UTF-16 surrogate pair"
      }
      require(!splitsCrLf(current.text, start) && !splitsCrLf(current.text, end)) {
        "Selection cannot split a CRLF line terminator"
      }

      val updatedText = buildString(current.text.length - (end - start) + replacement.length) {
        append(current.text, 0, start)
        append(replacement)
        append(current.text, end, current.text.length)
      }
      val cursor = start + cursorUtf16Offset
      value = TextFieldValue(
        text = updatedText,
        selection = ComposeTextRange(cursor),
      )
    }
    commitPendingChanges()
  }

  suspend fun undo(): HistoryOperationResult {
    commitPendingChanges()
    return editMutex.withLock {
      val result = document.undo()
      if (result is HistoryOperationResult.Applied) {
        loadFromDocument(preserveSelection = true)
      }
      result
    }
  }

  suspend fun redo(): HistoryOperationResult {
    commitPendingChanges()
    return editMutex.withLock {
      val result = document.redo()
      if (result is HistoryOperationResult.Applied) {
        loadFromDocument(preserveSelection = true)
      }
      result
    }
  }

  suspend fun save(): SaveResult {
    commitPendingChanges()
    return document.save()
  }

  suspend fun commitPendingChanges() {
    if (!isLoaded || isReadOnly) return
    editMutex.withLock {
      lastEditFailure = null
      while (value.text != committedText) {
        val target = value
        val currentSnapshot = snapshot
        val edit = calculateReplacement(committedText, target.text)
        if (edit == null) {
          committedText = target.text
          continue
        }

        try {
          val start = localOffsetToDocumentOffset(currentSnapshot, edit.first)
          val end = localOffsetToDocumentOffset(currentSnapshot, edit.second)
          val replacement = target.text.substring(edit.first, target.text.length - edit.third)
          val byteDelta = replacement.toByteArray(Charsets.UTF_8).size.toLong() -
            (end.byteOffset - start.byteOffset)
          val result = document.apply(
            EditTransaction(
              expectedVersion = currentSnapshot.version,
              edits = listOf(
                TextEdit(
                  range = TextRange(start, end),
                  replacement = replacement,
                ),
              ),
              label = "Compose editor input",
              origin = EditOrigin.USER,
            ),
          )
          when (result) {
            is EditApplyResult.Applied -> {
              committedText = target.text
              committedByteLength = (committedByteLength.toLong() + byteDelta).toInt()
              check(committedByteLength >= 0) { "Window byte length became negative" }
              refreshSnapshot()
            }
            is EditApplyResult.VersionConflict -> {
              loadFromDocument(preserveSelection = false)
              lastEditFailure = IllegalStateException(
                "Document changed concurrently; the editor window was refreshed",
              )
              return
            }
            is EditApplyResult.Rejected -> {
              lastEditFailure = IllegalArgumentException(result.reason)
              loadFromDocument(preserveSelection = false)
              return
            }
            is EditApplyResult.Failed -> {
              lastEditFailure = result.cause
              loadFromDocument(preserveSelection = false)
              return
            }
          }
        } catch (failure: Throwable) {
          if (failure is CancellationException) throw failure
          lastEditFailure = failure
          loadFromDocument(preserveSelection = false)
          return
        }
      }
    }
  }

  private suspend fun refreshSnapshot() {
    val pendingValue = value
    snapshot.close()
    snapshot = document.snapshot()
    baseCoordinate = snapshot.coordinateAt(windowStart, TextCoordinateEncoding.UTF16)
    // committedText is already the exact text submitted in the successful transaction. Avoid
    // decoding the entire window again after every keystroke.
    value = pendingValue
  }

  private suspend fun loadFromDocument(preserveSelection: Boolean) {
    val oldSelection = value.selection
    snapshot.close()
    snapshot = document.snapshot()
    baseCoordinate = snapshot.coordinateAt(windowStart, TextCoordinateEncoding.UTF16)
    val end = minOf(snapshot.byteLength, windowStart.byteOffset + windowBytes)
    val chunk = snapshot.read(
      TextRange(windowStart, TextOffset(end)),
      maxBytes = windowBytes,
    )
    committedText = chunk.text
    committedByteLength = (chunk.range.end.byteOffset - chunk.range.start.byteOffset).toInt()
    value = TextFieldValue(
      text = committedText,
      selection = if (preserveSelection) oldSelection.coerceIn(committedText.length)
      else ComposeTextRange(committedText.length),
    )
    isLoaded = true
  }

  /**
   * Maps a UTF-16 index in the current window to the canonical document byte offset.
   * Newline handling matches LF, CRLF and CR documents; an index between CR and LF is rejected.
   */
  private suspend fun localOffsetToDocumentOffset(
    currentSnapshot: com.zerostudio.idea.editor.api.document.DocumentSnapshot,
    localIndex: Int,
  ): TextOffset {
    require(localIndex in 0..committedText.length)
    require(!splitsSurrogatePair(committedText, localIndex)) {
      "An edit boundary cannot split a UTF-16 surrogate pair"
    }
    require(!splitsCrLf(committedText, localIndex)) {
      "An edit boundary cannot split a CRLF line terminator"
    }

    var line = baseCoordinate.line
    var column = baseCoordinate.column
    var index = 0
    while (index < localIndex) {
      when (committedText[index]) {
        '\r' -> {
          if (index + 1 < localIndex && committedText[index + 1] == '\n') index++
          line++
          column = 0L
        }
        '\n' -> {
          line++
          column = 0L
        }
        else -> column++
      }
      index++
    }
    return currentSnapshot.offsetAt(
      TextCoordinate(line, column, TextCoordinateEncoding.UTF16),
    )
  }

  override fun close() {
    snapshot.close()
    isLoaded = false
    opened = false
  }

  private fun ComposeTextRange.coerceIn(length: Int) = ComposeTextRange(
    start = start.coerceIn(0, length),
    end = end.coerceIn(0, length),
  )

  private fun isValidUtf16(text: String): Boolean {
    var index = 0
    while (index < text.length) {
      when {
        Character.isHighSurrogate(text[index]) -> {
          if (index + 1 >= text.length || !Character.isLowSurrogate(text[index + 1])) return false
          index += 2
        }
        Character.isLowSurrogate(text[index]) -> return false
        else -> index++
      }
    }
    return true
  }

  private fun splitsSurrogatePair(text: String, boundary: Int): Boolean =
    boundary in 1 until text.length &&
      Character.isHighSurrogate(text[boundary - 1]) &&
      Character.isLowSurrogate(text[boundary])

  private fun splitsCrLf(text: String, boundary: Int): Boolean =
    boundary in 1 until text.length && text[boundary - 1] == '\r' && text[boundary] == '\n'

  companion object {
    const val DEFAULT_WINDOW_BYTES = 128 * 1024
    const val MAX_WINDOW_BYTES = 512 * 1024

    /**
     * Returns the minimal changed UTF-16 range as (oldStart, oldEnd, oldSuffixLength).
     * Prefix/suffix boundaries are moved away from surrogate-pair interiors.
     */
    internal fun calculateReplacement(oldText: String, newText: String): Triple<Int, Int, Int>? {
      if (oldText == newText) return null
      var prefix = 0
      val commonLimit = minOf(oldText.length, newText.length)
      while (prefix < commonLimit && oldText[prefix] == newText[prefix]) prefix++
      if (prefix > 0 && (
        splitsSurrogatePair(oldText, prefix) || splitsSurrogatePair(newText, prefix)
      )) prefix--

      var suffix = 0
      while (
        suffix < oldText.length - prefix &&
        suffix < newText.length - prefix &&
        oldText[oldText.length - 1 - suffix] == newText[newText.length - 1 - suffix]
      ) suffix++
      if (suffix > 0) {
        val oldBoundary = oldText.length - suffix
        val newBoundary = newText.length - suffix
        if (splitsSurrogatePair(oldText, oldBoundary) ||
          splitsSurrogatePair(newText, newBoundary)
        ) suffix--
      }
      return Triple(prefix, oldText.length - suffix, suffix)
    }

    private fun splitsSurrogatePair(text: String, boundary: Int): Boolean =
      boundary in 1 until text.length &&
        Character.isHighSurrogate(text[boundary - 1]) &&
        Character.isLowSurrogate(text[boundary])
  }
}
