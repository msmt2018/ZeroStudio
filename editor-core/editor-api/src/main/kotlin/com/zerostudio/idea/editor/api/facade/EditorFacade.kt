package com.zerostudio.idea.editor.api.facade

import com.zerostudio.idea.editor.api.document.EditApplyResult
import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.session.EditorSession
import java.io.File
import kotlinx.coroutines.CancellationException
import java.util.ConcurrentModificationException

/**
 * Stable, engine-independent entry point for editor clients.
 *
 * The facade deliberately exposes logical document coordinates rather than UI pixels or
 * implementation-specific buffer positions. All document reads are performed against a leased
 * immutable snapshot; all mutations are committed through [EditorDocument.apply] with the
 * snapshot version as an optimistic concurrency guard.
 */
interface EditorFacade : AutoCloseable {
  val document: EditorDocument
  val session: EditorSession

  /** Returns a filesystem path only when the document metadata identifies one. */
  fun getFile(): File?

  fun isModified(): Boolean

  suspend fun setSelection(position: TextCoordinate)
  suspend fun setSelection(range: TextRange)
  suspend fun setSelection(start: TextCoordinate, end: TextCoordinate)

  /** Selects the Unicode word surrounding [position], or places a caret if no word is present. */
  suspend fun setSelectionAround(position: TextCoordinate)

  fun getSelectionRange(): TextRange
  suspend fun getCursorPosition(encoding: TextCoordinateEncoding = TextCoordinateEncoding.UTF16): TextCoordinate

  /** Clamps offsets to the current document and to UTF-8 scalar boundaries. */
  suspend fun validateRange(range: TextRange): TextRange

  suspend fun isValidRange(
    range: TextRange,
    allowColumnEqual: Boolean = false,
    encoding: TextCoordinateEncoding = TextCoordinateEncoding.UTF16,
  ): Boolean

  suspend fun isValidPosition(
    position: TextCoordinate,
    allowColumnEqual: Boolean = false,
  ): Boolean

  suspend fun isValidLine(line: Long): Boolean

  /**
   * Returns the logical line's length excluding CR/LF separators, measured in [encoding] units.
   *
   * The implementation reads bounded snapshot windows and therefore remains usable for very long
   * lines without materializing the complete document. Returns -1 when [line] does not exist.
   */
  suspend fun getColumnCount(
    line: Long,
    encoding: TextCoordinateEncoding = TextCoordinateEncoding.UTF16,
  ): Long

  suspend fun isValidColumn(
    line: Long,
    column: Long,
    encoding: TextCoordinateEncoding = TextCoordinateEncoding.UTF16,
    allowColumnEqual: Boolean = false,
  ): Boolean

  /** Appends text atomically and returns the logical line where insertion began. */
  suspend fun append(text: CharSequence): Long

  /** Replaces the complete logical document in one version-checked transaction. */
  suspend fun replaceContent(newContent: CharSequence)

  suspend fun goToEnd()

  override fun close()
}

/**
 * Production facade backed by the authoritative document and session implementations.
 *
 * This class does not own the document or session by default. Closing it rejects new operations.
 * If [closeUnderlying] is enabled, owned resources are closed after all in-flight snapshot-backed
 * operations release their leases.
 */
class DefaultEditorFacade(
  override val document: EditorDocument,
  override val session: EditorSession,
  private val closeUnderlying: Boolean = false,
) : EditorFacade {
  private val lifecycleLock = Any()
  private var activeOperations = 0
  private var ownedResourcesClosed = false

  @Volatile
  private var closed = false

  init {
    require(session.document === document) {
      "Editor session must reference the same document instance as the facade"
    }
  }

  override fun getFile(): File? = withOperation {
    val sourceName = document.metadata.sourceName?.takeIf(String::isNotBlank) ?: return@withOperation null
    runCatching { File(sourceName) }.getOrNull()
  }

  override fun isModified(): Boolean = withOperation { document.isDirty }

  override suspend fun setSelection(position: TextCoordinate) {
    val snapshot = openSnapshot()
    try {
      val offset = snapshot.offsetAt(position)
      val current = requireSessionVersion(snapshot).cursor
      session.updateCursors(current.move(current.primaryCursorId, offset))
    } finally {
      releaseSnapshot(snapshot)
    }
  }

  override suspend fun setSelection(range: TextRange) {
    val snapshot = openSnapshot()
    try {
      val start = normalizeOffset(snapshot, range.start)
      val end = normalizeOffset(snapshot, range.end)
      val validated = if (start.byteOffset <= end.byteOffset) TextRange(start, end) else TextRange(end, start)
      val current = requireSessionVersion(snapshot).cursor
      session.updateCursors(current.select(current.primaryCursorId, validated.start, validated.end))
    } finally {
      releaseSnapshot(snapshot)
    }
  }

  override suspend fun setSelection(start: TextCoordinate, end: TextCoordinate) {
    val snapshot = openSnapshot()
    try {
      val anchor = snapshot.offsetAt(start)
      val active = snapshot.offsetAt(end)
      val current = requireSessionVersion(snapshot).cursor
      session.updateCursors(current.select(current.primaryCursorId, anchor, active))
    } finally {
      releaseSnapshot(snapshot)
    }
  }

  override suspend fun setSelectionAround(position: TextCoordinate) {
    val snapshot = openSnapshot()
    try {
      val caret = snapshot.offsetAt(position)
      val wordRange = findWordRange(snapshot, caret)
      val current = requireSessionVersion(snapshot).cursor
      session.updateCursors(
        current.select(
          current.primaryCursorId,
          wordRange?.start ?: caret,
          wordRange?.end ?: caret,
        ),
      )
    } finally {
      releaseSnapshot(snapshot)
    }
  }

  override fun getSelectionRange(): TextRange {
    val snapshot = openSnapshot()
    try {
      return requireSessionVersion(snapshot).cursor.primary.range
    } finally {
      releaseSnapshot(snapshot)
    }
  }

  override suspend fun getCursorPosition(encoding: TextCoordinateEncoding): TextCoordinate {
    val snapshot = openSnapshot()
    try {
      val state = requireSessionVersion(snapshot)
      return snapshot.coordinateAt(state.cursor.primary.caret, encoding)
    } finally {
      releaseSnapshot(snapshot)
    }
  }

  override suspend fun validateRange(range: TextRange): TextRange {
    val snapshot = openSnapshot()
    try {
      val start = normalizeOffset(snapshot, range.start)
      val end = normalizeOffset(snapshot, range.end)
      return if (start.byteOffset <= end.byteOffset) TextRange(start, end) else TextRange(end, start)
    } finally {
      releaseSnapshot(snapshot)
    }
  }

  override suspend fun isValidRange(
    range: TextRange,
    allowColumnEqual: Boolean,
    encoding: TextCoordinateEncoding,
  ): Boolean {
    val snapshot = openSnapshot()
    try {
      if (range.start.byteOffset > range.end.byteOffset ||
        range.end.byteOffset > snapshot.byteLength
      ) return false
      return isValidOffset(snapshot, range.start, allowColumnEqual, encoding) &&
        isValidOffset(snapshot, range.end, allowColumnEqual, encoding)
    } finally {
      releaseSnapshot(snapshot)
    }
  }

  override suspend fun isValidPosition(
    position: TextCoordinate,
    allowColumnEqual: Boolean,
  ): Boolean {
    val snapshot = openSnapshot()
    try {
      return isValidCoordinate(snapshot, position, allowColumnEqual)
    } finally {
      releaseSnapshot(snapshot)
    }
  }

  override suspend fun isValidLine(line: Long): Boolean {
    val snapshot = openSnapshot()
    try {
      return line >= 0L && line < snapshot.lineCount
    } finally {
      releaseSnapshot(snapshot)
    }
  }

  override suspend fun getColumnCount(
    line: Long,
    encoding: TextCoordinateEncoding,
  ): Long {
    val snapshot = openSnapshot()
    try {
      return countColumns(snapshot, line, encoding)
    } finally {
      releaseSnapshot(snapshot)
    }
  }

  override suspend fun isValidColumn(
    line: Long,
    column: Long,
    encoding: TextCoordinateEncoding,
    allowColumnEqual: Boolean,
  ): Boolean = isValidPosition(TextCoordinate(line, column, encoding), allowColumnEqual)

  override suspend fun append(text: CharSequence): Long {
    val value = text.toString()
    val snapshot = openSnapshot()
    try {
      val insertionOffset = TextOffset(snapshot.byteLength)
      val insertionLine = snapshot.coordinateAt(
        insertionOffset,
        TextCoordinateEncoding.UTF8,
      ).line
      if (value.isEmpty()) return insertionLine
      val result = document.apply(
        EditTransaction(
          expectedVersion = snapshot.version,
          edits = listOf(TextEdit(TextRange(insertionOffset, insertionOffset), value)),
          label = "Append text",
          origin = EditOrigin.USER,
        ),
      )
      ensureApplied(result)
      return insertionLine
    } finally {
      releaseSnapshot(snapshot)
    }
  }

  override suspend fun replaceContent(newContent: CharSequence) {
    val value = newContent.toString()
    val snapshot = openSnapshot()
    try {
      val fullRange = TextRange(TextOffset(0L), TextOffset(snapshot.byteLength))
      val result = document.apply(
        EditTransaction(
          expectedVersion = snapshot.version,
          edits = listOf(TextEdit(fullRange, value)),
          label = "Replace document content",
          origin = EditOrigin.USER,
        ),
      )
      ensureApplied(result)
    } finally {
      releaseSnapshot(snapshot)
    }
  }

  override suspend fun goToEnd() {
    val snapshot = openSnapshot()
    try {
      val end = TextOffset(snapshot.byteLength)
      val current = requireSessionVersion(snapshot).cursor
      session.updateCursors(current.move(current.primaryCursorId, end))
    } finally {
      releaseSnapshot(snapshot)
    }
  }

  override fun close() {
    val closeResources = synchronized(lifecycleLock) {
      if (closed) return
      closed = true
      claimOwnedResourceClosureIfIdle()
    }
    if (closeResources) closeOwnedResources()
  }

  private fun openSnapshot(): DocumentSnapshot {
    beginOperation()
    return try {
      document.snapshot()
    } catch (failure: Throwable) {
      finishOperation(failure)
      throw failure
    }
  }

  private fun releaseSnapshot(snapshot: DocumentSnapshot) {
    var failure: Throwable? = null
    try {
      snapshot.close()
    } catch (closeFailure: Throwable) {
      failure = closeFailure
    }
    finishOperation(failure)
    failure?.let { throw it }
  }

  private fun <T> withOperation(block: () -> T): T {
    beginOperation()
    var failure: Throwable? = null
    return try {
      block()
    } catch (operationFailure: Throwable) {
      failure = operationFailure
      throw operationFailure
    } finally {
      finishOperation(failure)
    }
  }

  /**
   * Releases the operation lease without masking a failure from the operation or snapshot close.
   * Resource-close failures remain observable as the primary failure or as suppressed failures.
   */
  private fun finishOperation(primaryFailure: Throwable?) {
    try {
      endOperation()
    } catch (releaseFailure: Throwable) {
      if (primaryFailure == null) {
        throw releaseFailure
      }
      if (releaseFailure !== primaryFailure) {
        primaryFailure.addSuppressed(releaseFailure)
      }
    }
  }

  private fun beginOperation() {
    synchronized(lifecycleLock) {
      check(!closed) { "Editor facade is closed" }
      activeOperations++
    }
  }

  private fun endOperation() {
    val closeResources = synchronized(lifecycleLock) {
      check(activeOperations > 0) { "Facade operation accounting underflow" }
      activeOperations--
      claimOwnedResourceClosureIfIdle()
    }
    if (closeResources) closeOwnedResources()
  }

  /** Must be called while [lifecycleLock] is held. */
  private fun claimOwnedResourceClosureIfIdle(): Boolean {
    if (!closed || !closeUnderlying || activeOperations != 0 || ownedResourcesClosed) return false
    ownedResourcesClosed = true
    return true
  }

  private fun closeOwnedResources() {
    var failure: Throwable? = null
    try {
      session.close()
    } catch (closeFailure: Throwable) {
      failure = closeFailure
    }
    try {
      document.close()
    } catch (closeFailure: Throwable) {
      if (failure == null) failure = closeFailure else failure.addSuppressed(closeFailure)
    }
    failure?.let { throw it }
  }

  private fun requireSessionVersion(snapshot: DocumentSnapshot) =
    session.state.also { state ->
      if (state.documentVersion != snapshot.version) {
        throw ConcurrentModificationException(
          "Session state is at document version ${state.documentVersion.value}, " +
            "but the facade snapshot is at version ${snapshot.version.value}",
        )
      }
    }

  private fun ensureApplied(result: EditApplyResult) {
    when (result) {
      is EditApplyResult.Applied -> Unit
      is EditApplyResult.VersionConflict -> throw ConcurrentModificationException(
        "Document changed during facade operation: expected ${result.expectedVersion.value}, " +
          "current ${result.currentVersion.value}",
      )
      is EditApplyResult.Rejected -> throw IllegalArgumentException(result.reason)
      is EditApplyResult.Failed -> throw IllegalStateException("Document edit failed", result.cause)
    }
  }

  private suspend fun normalizeOffset(
    snapshot: com.zerostudio.idea.editor.api.document.DocumentSnapshot,
    requested: TextOffset,
  ): TextOffset {
    var candidate = requested.byteOffset.coerceIn(0L, snapshot.byteLength)
    val minimum = (candidate - 3L).coerceAtLeast(0L)
    while (candidate >= minimum) {
      val offset = TextOffset(candidate)
      if (isValidUtf8Boundary(snapshot, offset)) return offset
      candidate--
    }
    return TextOffset(0L)
  }

  private suspend fun isValidOffset(
    snapshot: com.zerostudio.idea.editor.api.document.DocumentSnapshot,
    offset: TextOffset,
    allowColumnEqual: Boolean,
    encoding: TextCoordinateEncoding,
  ): Boolean {
    if (offset.byteOffset > snapshot.byteLength) return false
    val coordinate = try {
      snapshot.coordinateAt(offset, encoding)
    } catch (cancellation: CancellationException) {
      throw cancellation
    } catch (_: IllegalArgumentException) {
      return false
    } catch (_: IllegalStateException) {
      return false
    }
    return isValidCoordinate(snapshot, coordinate, allowColumnEqual)
  }

  private suspend fun isValidCoordinate(
    snapshot: com.zerostudio.idea.editor.api.document.DocumentSnapshot,
    coordinate: TextCoordinate,
    allowColumnEqual: Boolean,
  ): Boolean {
    if (coordinate.line < 0L || coordinate.line >= snapshot.lineCount || coordinate.column < 0L) {
      return false
    }

    val columnCount = countColumns(snapshot, coordinate.line, coordinate.encoding)
    if (columnCount < 0L) return false
    if (if (allowColumnEqual) coordinate.column > columnCount else coordinate.column >= columnCount) {
      return false
    }

    // The logical line bound is checked above. offsetAt additionally rejects positions that split
    // a UTF-8 scalar or UTF-16 surrogate pair.
    return try {
      snapshot.offsetAt(coordinate)
      true
    } catch (cancellation: CancellationException) {
      throw cancellation
    } catch (_: IllegalArgumentException) {
      false
    } catch (_: IllegalStateException) {
      false
    }
  }

  /**
   * Counts columns from one immutable snapshot without materializing a logical line or document.
   * Snapshot reads are bounded in UTF-8 bytes and advance only at scalar boundaries.
   */
  private suspend fun countColumns(
    snapshot: com.zerostudio.idea.editor.api.document.DocumentSnapshot,
    line: Long,
    encoding: TextCoordinateEncoding,
  ): Long {
    if (line < 0L || line >= snapshot.lineCount) return -1L
    var offset = snapshot.offsetAt(TextCoordinate(line, 0L, TextCoordinateEncoding.UTF8))
    val documentEnd = TextOffset(snapshot.byteLength)
    var columns = 0L

    while (offset.byteOffset < documentEnd.byteOffset) {
      val chunk = snapshot.read(TextRange(offset, documentEnd), COLUMN_SCAN_CHUNK_BYTES)
      if (chunk.text.isEmpty()) {
        if (chunk.isComplete) break
        error("Snapshot returned an empty, incomplete column-count window at $offset")
      }

      var index = 0
      while (index < chunk.text.length) {
        val codePoint = Character.codePointAt(chunk.text, index)
        if (codePoint == '\r'.code || codePoint == '\n'.code) return columns

        columns += when (encoding) {
          TextCoordinateEncoding.UTF8 -> utf8CodePointWidth(codePoint).toLong()
          TextCoordinateEncoding.UTF16 -> Character.charCount(codePoint).toLong()
          TextCoordinateEncoding.UTF32 -> 1L
        }
        index += Character.charCount(codePoint)
      }

      val nextOffset = chunk.range.end
      check(nextOffset.byteOffset > offset.byteOffset) {
        "Snapshot column-count read did not advance from $offset"
      }
      offset = nextOffset
      if (chunk.isComplete) break
    }
    return columns
  }

  /**
   * Expands over Unicode letters, digits, marks and connector punctuation. The scan is bounded
   * to the current logical line and uses small snapshot reads, so it never materializes the file.
   */
  private suspend fun findWordRange(
    snapshot: com.zerostudio.idea.editor.api.document.DocumentSnapshot,
    caret: TextOffset,
  ): TextRange? {
    if (snapshot.byteLength == 0L || caret.byteOffset > snapshot.byteLength) return null
    val requestedStart = (caret.byteOffset - 256L).coerceAtLeast(0L)
    val requestedEnd = if (caret.byteOffset > Long.MAX_VALUE - 256L) {
      snapshot.byteLength
    } else {
      (caret.byteOffset + 256L).coerceAtMost(snapshot.byteLength)
    }
    val windowStart = alignOffsetBackward(snapshot, requestedStart)
    val windowEnd = alignOffsetForward(snapshot, requestedEnd)
    if (windowStart >= windowEnd) return null

    val chunk = snapshot.read(TextRange(TextOffset(windowStart), TextOffset(windowEnd)), 1024)
    if (chunk.text.isEmpty()) return null
    val localByteOffset = caret.byteOffset - chunk.range.start.byteOffset
    val localCaret = utf8ByteOffsetToUtf16Index(chunk.text, localByteOffset) ?: return null
    val chars = chunk.text
    if (localCaret !in 0..chars.length) return null
    fun isWord(codePoint: Int): Boolean {
      val type = Character.getType(codePoint)
      return Character.isLetterOrDigit(codePoint) ||
        type == Character.NON_SPACING_MARK.toInt() ||
        type == Character.COMBINING_SPACING_MARK.toInt() ||
        type == Character.ENCLOSING_MARK.toInt() ||
        type == Character.CONNECTOR_PUNCTUATION.toInt()
    }
    var start = localCaret
    var end = start
    if (start == chars.length || !isWord(Character.codePointAt(chars, start))) {
      if (start > 0 && isWord(Character.codePointBefore(chars, start))) {
        end = start
      } else {
        return null
      }
    } else {
      end += Character.charCount(Character.codePointAt(chars, end))
    }
    while (start > 0) {
      val cp = Character.codePointBefore(chars, start)
      if (!isWord(cp)) break
      start -= Character.charCount(cp)
    }
    while (end < chars.length) {
      val cp = Character.codePointAt(chars, end)
      if (!isWord(cp)) break
      end += Character.charCount(cp)
    }
    val startBytes = utf8Length(chars, 0, start)
    val endBytes = utf8Length(chars, 0, end)
    return TextRange(
      TextOffset(chunk.range.start.byteOffset + startBytes),
      TextOffset(chunk.range.start.byteOffset + endBytes),
    )
  }

  private suspend fun alignOffsetBackward(
    snapshot: com.zerostudio.idea.editor.api.document.DocumentSnapshot,
    requested: Long,
  ): Long {
    var candidate = requested
    repeat(4) {
      if (isValidUtf8Boundary(snapshot, TextOffset(candidate))) return candidate
      if (candidate == 0L) return 0L
      candidate--
    }
    return candidate
  }

  private suspend fun alignOffsetForward(
    snapshot: com.zerostudio.idea.editor.api.document.DocumentSnapshot,
    requested: Long,
  ): Long {
    var candidate = requested
    repeat(4) {
      if (isValidUtf8Boundary(snapshot, TextOffset(candidate))) return candidate
      if (candidate >= snapshot.byteLength) return snapshot.byteLength
      candidate++
    }
    return candidate.coerceAtMost(snapshot.byteLength)
  }

  /**
   * Returns false only for invalid coordinate boundaries. CancellationException and every
   * unexpected failure propagate to the caller instead of being converted into a fallback offset.
   */
  private suspend fun isValidUtf8Boundary(
    snapshot: com.zerostudio.idea.editor.api.document.DocumentSnapshot,
    offset: TextOffset,
  ): Boolean = try {
    snapshot.coordinateAt(offset, TextCoordinateEncoding.UTF8)
    true
  } catch (cancellation: CancellationException) {
    throw cancellation
  } catch (_: IllegalArgumentException) {
    false
  } catch (_: IllegalStateException) {
    false
  }

  /** Converts a UTF-8 byte displacement in [text] to its UTF-16 String index. */
  private fun utf8ByteOffsetToUtf16Index(text: String, byteOffset: Long): Int? {
    if (byteOffset < 0L) return null
    var bytes = 0L
    var index = 0
    while (index < text.length && bytes < byteOffset) {
      val codePoint = Character.codePointAt(text, index)
      val width = utf8CodePointWidth(codePoint)
      if (bytes + width > byteOffset) return null
      bytes += width
      index += Character.charCount(codePoint)
    }
    return index.takeIf { bytes == byteOffset }
  }

  private fun utf8Length(text: String, start: Int, end: Int): Long {
    var bytes = 0L
    var index = start
    while (index < end) {
      val codePoint = Character.codePointAt(text, index)
      bytes += utf8CodePointWidth(codePoint)
      index += Character.charCount(codePoint)
    }
    return bytes
  }

  private fun utf8CodePointWidth(codePoint: Int): Int = when {
    codePoint <= 0x7f -> 1
    codePoint <= 0x7ff -> 2
    codePoint <= 0xffff -> 3
    else -> 4
  }

  private companion object {
    const val COLUMN_SCAN_CHUNK_BYTES = 16 * 1024
  }
}
