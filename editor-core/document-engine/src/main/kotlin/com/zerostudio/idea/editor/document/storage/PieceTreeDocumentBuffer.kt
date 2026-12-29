package com.zerostudio.idea.editor.document.storage

import com.zerostudio.idea.editor.api.document.DocumentHistoryPolicy
import com.zerostudio.idea.editor.api.document.TextEdit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import x.github.module.piecetable.PieceTreeSnapshot
import x.github.module.piecetable.PieceTreeTextBuffer
import x.github.module.piecetable.PieceTreeTextBufferBuilder
import x.github.module.piecetable.SliceEdit
import x.github.module.piecetable.SliceEditResult
import x.github.module.piecetable.common.EndOfLine
import x.github.module.piecetable.common.Range
import x.github.module.piecetable.common.SingleEditOperation
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.Charset
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.coroutines.coroutineContext

data class PieceTreeWindow(
  val startUtf16Offset: Int,
  val text: String,
  val documentVersion: Int,
)

data class PieceTreeDocumentStatistics(
  val logicalUtf16Units: Int,
  val retainedUtf16Units: Long,
  val changeBufferUtf16Units: Int,
  val pieceCount: Int,
  val version: Int,
  val lineCount: Int,
)

data class PieceTreeEditReceipt(
  val version: Int,
  val changedOperationCount: Int,
)

class PieceTreeHistoryCheckpoint internal constructor(
  /** Monotonic Piece Tree version captured with the history identity. */
  val documentVersion: Int,
  /** Opaque state identity captured at the same instant as [documentVersion]. */
  val position: Long,
  internal val ownerToken: Any,
)

data class PieceTreeVersionedSnapshot(
  val snapshot: PieceTreeSnapshot,
  val historyCheckpoint: PieceTreeHistoryCheckpoint,
)

/** An immutable text snapshot and coordinate index captured under one document read lock. */
data class PieceTreeIndexedSnapshot(
  val snapshot: PieceTreeSnapshot,
  val coordinateIndex: PieceTreeUtf8CoordinateIndex,
)

data class PieceTreeHistoryState(
  val documentVersion: Int,
  /** Opaque identity of the current committed text state; never an array index. */
  val currentPosition: Long,
  val savePointPosition: Long?,
  val undoStepCount: Int,
  val redoStepCount: Int,
  val retainedPayloadBytes: Long,
  val retainedStorageBytes: Long,
) {
  val canUndo: Boolean get() = undoStepCount > 0
  val canRedo: Boolean get() = redoStepCount > 0
  val isAtSavePoint: Boolean get() = savePointPosition != null && currentPosition == savePointPosition
  val isDirty: Boolean get() = !isAtSavePoint
}

/**
 * Production document storage backed exclusively by ZeroStudio's PieceTreeTextBuffer.
 *
 * The buffer is the authoritative text model. Reads that must survive concurrent edits use an
 * immutable PieceTreeSnapshot; edits, undo/redo and compaction are serialized by one document
 * write lock. Large undo payloads use PieceTree TextSlice references instead of copying deleted
 * text into Strings.
 *
 * Offsets in this low-level adapter are explicitly UTF-16 code-unit offsets because that is the
 * native coordinate system of PieceTreeTextBuffer. Editor API byte offsets are translated by
 * the document-coordinate adapter, not silently treated as interchangeable values.
 */
class PieceTreeDocumentBuffer private constructor(
  private val buffer: PieceTreeTextBuffer,
  val sourceCharset: Charset,
) : AutoCloseable {
  private data class HistoryEntry(
    val beforePosition: Long,
    val afterPosition: Long,
    var undoEdits: List<SliceEdit>,
    var redoEdits: List<SliceEdit>? = null,
  )

  private val lock = ReentrantReadWriteLock()
  /** Version-keyed sparse index; reused by snapshots until the next text mutation. */
  private var cachedUtf8CoordinateIndex: PieceTreeUtf8CoordinateIndex? = null
  private val historyOwnerToken = Any()
  /**
   * One indexed history sequence plus a cursor replaces the old pair of deques.
   * Undo/redo navigation is O(1); appending after undo truncates the redo suffix.
   * SliceEdit payloads retain Piece Tree storage instead of copying deleted text.
   */
  private val history = ArrayList<HistoryEntry>()
  /** O(1) reachability check for asynchronous save checkpoints. */
  private val reachableHistoryPositions = HashSet<Long>().apply { add(0L) }
  private var historyCursor = 0
  private var nextHistoryPosition = 1L
  private var currentHistoryPosition = 0L
  private var savePointHistoryPosition: Long? = 0L
  private var retainedHistoryPayloadBytes = 0L
  private var retainedHistoryStorageBytes = 0L
  @Volatile private var closed = false

  val version: Int get() = lock.read { ensureOpen(); buffer.getVersionId() }
  val lengthUtf16: Int get() = lock.read { ensureOpen(); buffer.length }
  val lineCount: Int get() = lock.read { ensureOpen(); buffer.getLineCount() }
  val bom: String get() = lock.read { ensureOpen(); buffer.getBOM() }
  val eol: String get() = lock.read { ensureOpen(); buffer.getEOL() }
  val historyState: PieceTreeHistoryState get() = lock.read {
    ensureOpen()
    historyStateLocked()
  }

  private var maxHistorySteps: Int = DocumentHistoryPolicy().maxSteps
  private var maxHistoryPayloadBytes: Long = DocumentHistoryPolicy().maxPayloadBytes
  private var maxHistoryRetainedStorageBytes: Long = DocumentHistoryPolicy().maxRetainedStorageBytes

  private fun historyStateLocked(): PieceTreeHistoryState {
    return PieceTreeHistoryState(
      documentVersion = buffer.getVersionId(),
      currentPosition = currentHistoryPosition,
      savePointPosition = savePointHistoryPosition,
      undoStepCount = historyCursor,
      redoStepCount = history.size - historyCursor,
      retainedPayloadBytes = retainedHistoryPayloadBytes,
      retainedStorageBytes = retainedHistoryStorageBytes,
    )
  }

  fun configureHistory(policy: DocumentHistoryPolicy): PieceTreeHistoryState = lock.write {
    ensureOpen()
    maxHistorySteps = policy.maxSteps
    maxHistoryPayloadBytes = policy.maxPayloadBytes
    maxHistoryRetainedStorageBytes = policy.maxRetainedStorageBytes
    pruneHistoryLocked()
    historyStateLocked()
  }

  fun isHistoryPositionReachable(position: Long): Boolean = lock.read {
    ensureOpen()
    position in reachableHistoryPositions
  }

  fun snapshot(): PieceTreeSnapshot = lock.read {
    ensureOpen()
    buffer.createSnapshot()
  }

  /**
   * Captures text and its save-point identity under the same read lock. A document owner must use
   * this method when starting an asynchronous save so the snapshot version cannot race the
   * history checkpoint version.
   */
  fun snapshotWithHistoryCheckpoint(): PieceTreeVersionedSnapshot = lock.read {
    ensureOpen()
    val snapshot = buffer.createSnapshot()
    val checkpoint = PieceTreeHistoryCheckpoint(
      documentVersion = snapshot.versionId,
      position = currentHistoryPosition,
      ownerToken = historyOwnerToken,
    )
    PieceTreeVersionedSnapshot(snapshot, checkpoint)
  }

  /**
   * Captures a Piece Tree snapshot and its UTF-8 coordinate index atomically. The returned
   * components always refer to the same storage version, even when edits are being submitted
   * concurrently by another thread.
   */
  fun snapshotWithCoordinateIndex(): PieceTreeIndexedSnapshot = lock.read {
    ensureOpen()
    val snapshot = buffer.createSnapshot()
    val index = createUtf8CoordinateIndexLocked()
    check(snapshot.versionId == index.version) { "Snapshot and coordinate index versions diverged" }
    PieceTreeIndexedSnapshot(snapshot, index.forSnapshot(snapshot))
  }

  /**
   * Creates the public Editor API snapshot for this document. The storage snapshot and coordinate
   * index are captured atomically and the returned object owns their lifetime.
   */
  fun createEditorSnapshot(
    documentId: com.zerostudio.idea.editor.api.model.DocumentId,
    metadata: com.zerostudio.idea.editor.api.model.DocumentMetadata =
      com.zerostudio.idea.editor.api.model.DocumentMetadata(),
    documentVersion: com.zerostudio.idea.editor.api.model.DocumentVersion? = null,
  ): PieceTreeDocumentSnapshot = PieceTreeDocumentSnapshot(
    documentId = documentId,
    indexedSnapshot = snapshotWithCoordinateIndex(),
    metadata = metadata,
    documentVersion = documentVersion,
  )

  /**
   * Builds a sparse UTF-8 byte-offset index for this exact Piece Tree version.
   *
   * The index stores one checkpoint per [PieceTreeUtf8CoordinateIndex.CHECKPOINT_LINE_STRIDE]
   * lines rather than allocating a per-line table. It is invalidated by any document edit and
   * rejects reads after the buffer version changes.
   */
  fun createUtf8CoordinateIndex(): PieceTreeUtf8CoordinateIndex = lock.read {
    ensureOpen()
    createUtf8CoordinateIndexLocked()
  }

  private fun createUtf8CoordinateIndexLocked(): PieceTreeUtf8CoordinateIndex {
    val expectedVersion = buffer.getVersionId()
    cachedUtf8CoordinateIndex?.takeIf { it.version == expectedVersion }?.let { return it }
    val lineCount = buffer.getLineCount()
    val eol = buffer.getEOL()
    val eolByteLength = eol.toByteArray(Charsets.UTF_8).size.toLong()
    val checkpoints = ArrayList<PieceTreeUtf8CoordinateIndex.Checkpoint>(
      (lineCount / PieceTreeUtf8CoordinateIndex.CHECKPOINT_LINE_STRIDE) + 1,
    )
    var byteOffset = 0L
    var utf16Offset = 0L
    for (lineNumber in 1..lineCount) {
      val zeroBasedLine = lineNumber - 1
      if (zeroBasedLine % PieceTreeUtf8CoordinateIndex.CHECKPOINT_LINE_STRIDE == 0) {
        checkpoints += PieceTreeUtf8CoordinateIndex.Checkpoint(zeroBasedLine, byteOffset, utf16Offset)
      }
      val line = buffer.getLineContent(lineNumber)
      byteOffset = Math.addExact(byteOffset, PieceTreeUtf8CoordinateIndex.utf8Length(line))
      utf16Offset = Math.addExact(utf16Offset, line.length.toLong())
      if (lineNumber < lineCount) {
        byteOffset = Math.addExact(byteOffset, eolByteLength)
        utf16Offset = Math.addExact(utf16Offset, eol.length.toLong())
      }
    }
    return PieceTreeUtf8CoordinateIndex(
      owner = this,
      version = expectedVersion,
      lineCount = lineCount,
      eol = eol,
      checkpoints = checkpoints,
      byteLength = byteOffset,
    ).also { cachedUtf8CoordinateIndex = it }
  }

  internal fun <T> withVersionedRead(expectedVersion: Int, action: () -> T): T = lock.read {
    ensureOpen()
    check(buffer.getVersionId() == expectedVersion) {
      "Piece Tree coordinate index is stale; rebuild it for the current document version"
    }
    action()
  }

  /** Returns a bounded window without joining the complete document. */
  fun readWindow(startUtf16Offset: Long, maxChars: Int): PieceTreeWindow {
    require(startUtf16Offset >= 0L)
    require(maxChars > 0)
    val stable = snapshot()
    require(startUtf16Offset <= stable.length.toLong()) { "Window starts beyond document end" }
    val start = startUtf16Offset.toInt()
    val text = stable.getNearestChunk(start, maxChars)
    return PieceTreeWindow(start, text, stable.versionId)
  }

  /**
   * Applies one atomic Piece Tree edit batch. Every operation uses the same pre-edit coordinates,
   * matching PieceTreeTextBuffer.applyEditsWithSliceUndo semantics.
   */
  fun applyEdits(operations: List<SingleEditOperation>): PieceTreeEditReceipt = lock.write {
    ensureOpen()
    require(operations.isNotEmpty())
    val result = buffer.applyEditsWithSliceUndo(operations)
    recordAppliedEditsLocked(result)
    PieceTreeEditReceipt(buffer.getVersionId(), result.changes.size)
  }

  /**
   * Applies canonical UTF-8 byte-range edits only when the expected Piece Tree version is current.
   * Coordinate conversion and mutation execute under one write lock, so no intervening edit can
   * invalidate the ranges between validation and commit.
   */
  fun applyByteEdits(
    expectedVersion: Int,
    edits: List<TextEdit>,
  ): PieceTreeEditReceipt? = lock.write {
    ensureOpen()
    require(edits.isNotEmpty())
    if (buffer.getVersionId() != expectedVersion) return@write null
    val index = createUtf8CoordinateIndexLocked()
    val operations = edits.map { edit ->
      require(edit.range.end.byteOffset <= index.byteLength) {
        "Edit range exceeds the current document"
      }
      requireWellFormedUtf16(edit.replacement)
      val start = index.coordinateAt(edit.range.start.byteOffset, PieceTreeCoordinateEncoding.UTF16)
      val end = index.coordinateAt(edit.range.end.byteOffset, PieceTreeCoordinateEncoding.UTF16)
      SingleEditOperation(
        Range(
          Math.toIntExact(start.line + 1L),
          Math.toIntExact(start.column + 1L),
          Math.toIntExact(end.line + 1L),
          Math.toIntExact(end.column + 1L),
        ),
        edit.replacement,
      )
    }
    val result = buffer.applyEditsWithSliceUndo(operations)
    recordAppliedEditsLocked(result)
    PieceTreeEditReceipt(buffer.getVersionId(), result.changes.size)
  }

  private fun requireWellFormedUtf16(text: String) {
    var index = 0
    while (index < text.length) {
      val character = text[index]
      when {
        character.isHighSurrogate() -> {
          require(index + 1 < text.length && text[index + 1].isLowSurrogate()) {
            "Replacement contains an unpaired UTF-16 high surrogate"
          }
          index += 2
        }
        character.isLowSurrogate() -> throw IllegalArgumentException(
          "Replacement contains an unpaired UTF-16 low surrogate",
        )
        else -> index++
      }
    }
  }

  private fun recordAppliedEditsLocked(result: SliceEditResult) {
    cachedUtf8CoordinateIndex = null
    if (result.changes.isEmpty()) return
    // A new edit after undo creates a new branch and releases the discarded redo slices.
    while (history.size > historyCursor) {
      val removed = history.removeAt(history.lastIndex)
      removeHistoryEntryUsage(removed)
      reachableHistoryPositions.remove(removed.afterPosition)
      if (savePointHistoryPosition == removed.afterPosition) savePointHistoryPosition = null
    }
    val afterPosition = allocateHistoryPosition()
    addHistoryUsage(result.reverseEdits)
    history += HistoryEntry(
      beforePosition = currentHistoryPosition,
      afterPosition = afterPosition,
      undoEdits = result.reverseEdits,
    )
    historyCursor++
    reachableHistoryPositions += afterPosition
    currentHistoryPosition = afterPosition
    pruneHistoryLocked()
  }

  private fun sliceUsage(edits: List<SliceEdit>): Pair<Long, Long> {
    var payloadBytes = 0L
    var retainedBytes = 0L
    edits.forEach { edit ->
      val slice = edit.content ?: return@forEach
      val bytes = Math.multiplyExact(slice.length.toLong(), 2L)
      if (slice.isText) payloadBytes = Math.addExact(payloadBytes, bytes)
      else retainedBytes = Math.addExact(retainedBytes, bytes)
    }
    return payloadBytes to retainedBytes
  }

  private fun addHistoryUsage(edits: List<SliceEdit>) {
    val (payload, retained) = sliceUsage(edits)
    retainedHistoryPayloadBytes = Math.addExact(retainedHistoryPayloadBytes, payload)
    retainedHistoryStorageBytes = Math.addExact(retainedHistoryStorageBytes, retained)
  }

  private fun removeHistoryUsage(edits: List<SliceEdit>) {
    val (payload, retained) = sliceUsage(edits)
    retainedHistoryPayloadBytes -= payload
    retainedHistoryStorageBytes -= retained
    check(retainedHistoryPayloadBytes >= 0L && retainedHistoryStorageBytes >= 0L) {
      "Piece Tree history accounting underflow"
    }
  }

  private fun removeHistoryEntryUsage(entry: HistoryEntry) {
    removeHistoryUsage(entry.undoEdits)
    entry.redoEdits?.let(::removeHistoryUsage)
  }

  private fun pruneHistoryLocked() {
    while (history.isNotEmpty()) {
      val withinBudget = history.size <= maxHistorySteps &&
        retainedHistoryPayloadBytes <= maxHistoryPayloadBytes &&
        retainedHistoryStorageBytes <= maxHistoryRetainedStorageBytes
      if (withinBudget) return

      if (historyCursor > 0) {
        val removed = history.removeAt(0)
        removeHistoryEntryUsage(removed)
        historyCursor--
        if (reachableHistoryPositions.remove(removed.beforePosition) &&
          savePointHistoryPosition == removed.beforePosition) {
          savePointHistoryPosition = null
        }
      } else {
        val removed = history.removeAt(history.lastIndex)
        removeHistoryEntryUsage(removed)
        if (reachableHistoryPositions.remove(removed.afterPosition) &&
          savePointHistoryPosition == removed.afterPosition) {
          savePointHistoryPosition = null
        }
      }
    }
  }

  fun undo(): Boolean = lock.write {
    ensureOpen()
    if (historyCursor == 0) return@write false
    val entry = history[historyCursor - 1]
    val result = buffer.applySliceEdits(entry.undoEdits)
    cachedUtf8CoordinateIndex = null
    entry.redoEdits?.let(::removeHistoryUsage)
    entry.redoEdits = result.reverseEdits
    addHistoryUsage(result.reverseEdits)
    historyCursor--
    currentHistoryPosition = entry.beforePosition
    pruneHistoryLocked()
    true
  }

  fun redo(): Boolean = lock.write {
    ensureOpen()
    if (historyCursor >= history.size) return@write false
    val entry = history[historyCursor]
    val forward = entry.redoEdits ?: return@write false
    val result = buffer.applySliceEdits(forward)
    cachedUtf8CoordinateIndex = null
    removeHistoryUsage(entry.undoEdits)
    entry.redoEdits?.let(::removeHistoryUsage)
    entry.undoEdits = result.reverseEdits
    addHistoryUsage(result.reverseEdits)
    entry.redoEdits = null
    historyCursor++
    currentHistoryPosition = entry.afterPosition
    pruneHistoryLocked()
    true
  }

  private fun allocateHistoryPosition(): Long {
    check(nextHistoryPosition < Long.MAX_VALUE) { "Piece Tree history position space exhausted" }
    return nextHistoryPosition++
  }

  /** Captures the exact version/state pair before an asynchronous save starts. */
  fun captureHistoryCheckpoint(): PieceTreeHistoryCheckpoint = lock.read {
    ensureOpen()
    PieceTreeHistoryCheckpoint(
      documentVersion = buffer.getVersionId(),
      position = currentHistoryPosition,
      ownerToken = historyOwnerToken,
    )
  }

  /**
   * Marks the captured state as saved only while that state is still reachable from the cursor.
   * If the save completed after its redo branch was discarded, the stale checkpoint is rejected.
   * A newer current document version is allowed: it remains dirty unless it has the same state ID.
   */
  fun markSaved(checkpoint: PieceTreeHistoryCheckpoint): Boolean = lock.write {
    ensureOpen()
    if (checkpoint.ownerToken !== historyOwnerToken ||
      checkpoint.documentVersion < 0 || checkpoint.documentVersion > buffer.getVersionId()) {
      return@write false
    }
    if (checkpoint.position !in reachableHistoryPositions) return@write false
    savePointHistoryPosition = checkpoint.position
    true
  }

  fun find(
    regex: Regex,
    range: Range? = null,
    limit: Int = 1_000,
    isCancelled: () -> Boolean = { false },
  ): List<Range> = lock.read {
    ensureOpen()
    require(limit > 0)
    val searchRange = range ?: Range(1, 1, buffer.getLineCount(), buffer.getLineMaxColumn(buffer.getLineCount()))
    buffer.find(regex, searchRange, limit, isCancelled).map {
      Range(it.startLine, it.startColumn, it.endLine, it.endColumn)
    }
  }

  fun lineContent(lineNumber: Int): String = lock.read {
    ensureOpen()
    buffer.getLineContent(lineNumber)
  }

  fun offsetAt(lineNumber: Int, columnUtf16: Int): Int = lock.read {
    ensureOpen()
    buffer.getOffsetAt(lineNumber, columnUtf16)
  }

  fun positionAt(offsetUtf16: Int): x.github.module.piecetable.common.Position = lock.read {
    ensureOpen()
    buffer.getPositionAt(offsetUtf16)
  }

  fun statistics(): PieceTreeDocumentStatistics = lock.read {
    ensureOpen()
    val storage = buffer.getStorageStats()
    PieceTreeDocumentStatistics(
      logicalUtf16Units = storage.length,
      retainedUtf16Units = storage.storedLength,
      changeBufferUtf16Units = storage.changeBufferLength,
      pieceCount = storage.pieceCount,
      version = buffer.getVersionId(),
      lineCount = buffer.getLineCount(),
    )
  }

  /**
   * Reclaims deleted Piece Tree storage only after the configured garbage or piece-count
   * threshold is crossed. This is intentionally not called from applyEdits or readWindow.
   */
  fun compactIfNeeded(
    minimumGarbageUtf16Units: Long = 8L * 1024L * 1024L,
    maximumPieceCount: Int = 50_000,
  ): Boolean = lock.write {
    ensureOpen()
    require(minimumGarbageUtf16Units > 0L)
    require(maximumPieceCount > 0)
    val stats = buffer.getStorageStats()
    val garbage = stats.storedLength - stats.length.toLong()
    if (garbage < minimumGarbageUtf16Units && stats.pieceCount < maximumPieceCount) {
      return@write false
    }
    buffer.compact()
    true
  }

  /**
   * Writes a stable snapshot piece-by-piece. No full-document String or byte array is created.
   * The output stream remains owned by the caller.
   */
  suspend fun writeTo(
    output: OutputStream,
    charset: Charset = sourceCharset,
    includeBom: Boolean = true,
  ): Int {
    val captured = lock.read {
      ensureOpen()
      buffer.createSnapshot() to buffer.getBOM()
    }
    return writeSnapshotTo(captured.first, output, charset, includeBom, captured.second)
  }

  /**
   * Streams a caller-captured immutable snapshot. The snapshot and BOM value may safely outlive
   * this mutable buffer owner, allowing document owners to release their lock before blocking I/O.
   */
  suspend fun writeSnapshotTo(
    stable: PieceTreeSnapshot,
    output: OutputStream,
    charset: Charset,
    includeBom: Boolean,
    capturedBom: String,
  ): Int {
    val bomText = if (includeBom) capturedBom else ""
    return withContext(Dispatchers.IO) {
      val ioContext = coroutineContext
      val outputCharset = if (!includeBom && charset.name().equals("UTF-16", ignoreCase = true)) {
        Charsets.UTF_16BE
      } else {
        charset
      }
      val writer = OutputStreamWriter(output, outputCharset)
      val encoderWritesUtf16Bom = outputCharset.name().equals("UTF-16", ignoreCase = true)
      if (bomText.isNotEmpty() && !encoderWritesUtf16Bom) writer.write(bomText)
      synchronized(stable) {
        stable.readPiecesContent { piece ->
          ioContext.ensureActive()
          writer.write(piece)
        }
      }
      writer.flush()
      stable.versionId
    }
  }

  override fun close() {
    lock.write {
      if (closed) return
      closed = true
      cachedUtf8CoordinateIndex = null
      history.clear()
      retainedHistoryPayloadBytes = 0L
      retainedHistoryStorageBytes = 0L
      reachableHistoryPositions.clear()
      historyCursor = 0
      currentHistoryPosition = 0L
      savePointHistoryPosition = null
    }
  }

  private fun ensureOpen() {
    check(!closed) { "Piece Tree document buffer is closed" }
  }

  companion object {
    /**
     * Incremental decoded-text builder used by document-io. It accepts bounded character chunks
     * and creates exactly one authoritative Piece Tree buffer at build time.
     */
    class Builder(
      private val charset: Charset = Charsets.UTF_8,
      private val defaultEol: EndOfLine = EndOfLine.LF,
    ) {
      private val delegate = PieceTreeTextBufferBuilder()
      private var built = false

      fun appendChunk(text: CharSequence) {
        check(!built) { "Piece Tree builder is already finalized" }
        if (text.isNotEmpty()) delegate.acceptChunk(text.toString())
      }

      fun build(): PieceTreeDocumentBuffer {
        check(!built) { "Piece Tree builder is already finalized" }
        built = true
        return PieceTreeDocumentBuffer(delegate.build(defaultEol, normalizeEOL = true), charset)
      }
    }

    const val READ_CHUNK_CHARS = 64 * 1024

    /**
     * Streams decoded input into PieceTreeTextBufferBuilder. InputStreamReader carries partial
     * multibyte sequences across reads; the Piece Tree builder also protects CRLF and surrogate
     * pairs across character chunk boundaries.
     */
    suspend fun open(
      input: InputStream,
      charset: Charset = Charsets.UTF_8,
      defaultEol: EndOfLine = EndOfLine.LF,
    ): PieceTreeDocumentBuffer = withContext(Dispatchers.IO) {
      val builder = PieceTreeTextBufferBuilder()
      InputStreamReader(input, charset).use { reader ->
        val chars = CharArray(READ_CHUNK_CHARS)
        while (true) {
          coroutineContext.ensureActive()
          val count = reader.read(chars)
          if (count < 0) break
          if (count > 0) builder.acceptChunk(String(chars, 0, count))
        }
      }
      PieceTreeDocumentBuffer(builder.build(defaultEol, normalizeEOL = true), charset)
    }

    fun fromText(
      text: CharSequence,
      charset: Charset = Charsets.UTF_8,
      defaultEol: EndOfLine = EndOfLine.LF,
    ): PieceTreeDocumentBuffer {
      val builder = PieceTreeTextBufferBuilder()
      val chunk = CharArray(READ_CHUNK_CHARS)
      var offset = 0
      while (offset < text.length) {
        val count = minOf(chunk.size, text.length - offset)
        for (index in 0 until count) chunk[index] = text[offset + index]
        builder.acceptChunk(String(chunk, 0, count))
        offset += count
      }
      return PieceTreeDocumentBuffer(builder.build(defaultEol, normalizeEOL = true), charset)
    }
  }
}
