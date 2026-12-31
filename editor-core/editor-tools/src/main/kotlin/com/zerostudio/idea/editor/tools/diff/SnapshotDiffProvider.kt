package com.zerostudio.idea.editor.tools.diff

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.features.DiffHunk
import com.zerostudio.idea.editor.api.features.DiffKind
import com.zerostudio.idea.editor.api.features.DiffProvider
import com.zerostudio.idea.editor.api.features.DocumentDiff
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Bounded, line-hashed [DiffProvider] computing version-paired [DiffHunk] ranges in canonical
 * UTF-8 byte offsets without retaining two full-document String copies in memory.
 *
 * Uses common-prefix/suffix trimming followed by Myers O((N+M)D) diff over 64-bit line hashes
 * with exact line verification on hash matches. If the edit distance exceeds [maxEditDistance],
 * safely degrades to one coarse `MODIFY` hunk over the changed middle interval.
 */
class SnapshotDiffProvider(
  private val openSnapshot: (DocumentId) -> DocumentSnapshot?,
  private val maxLinesPerSide: Int = DEFAULT_MAX_LINES_PER_SIDE,
  private val maxEditDistance: Int = DEFAULT_MAX_EDIT_DISTANCE,
  private val lineReadBudgetBytes: Int = DEFAULT_LINE_READ_BUDGET_BYTES,
) : DiffProvider {
  init {
    require(maxLinesPerSide > 0)
    require(maxEditDistance > 0)
    require(lineReadBudgetBytes > 0)
  }

  override suspend fun compare(original: DocumentId, modified: DocumentId): DocumentDiff {
    val originalSnapshot = openSnapshot(original)
      ?: throw IllegalArgumentException("Original document snapshot is unavailable: ${original.value}")
    val modifiedSnapshot = try {
      openSnapshot(modified)
        ?: throw IllegalArgumentException("Modified document snapshot is unavailable: ${modified.value}")
    } catch (failure: Throwable) {
      originalSnapshot.close()
      throw failure
    }
    try {
      return compareSnapshots(originalSnapshot, modifiedSnapshot)
    } finally {
      modifiedSnapshot.close()
      originalSnapshot.close()
    }
  }

  suspend fun compareSnapshots(
    original: DocumentSnapshot,
    modified: DocumentSnapshot,
  ): DocumentDiff {
    val originalLines = indexLines(original)
    val modifiedLines = indexLines(modified)

    var prefix = 0
    val maxPrefix = minOf(originalLines.size, modifiedLines.size)
    while (prefix < maxPrefix &&
      linesEqual(original, originalLines[prefix], modified, modifiedLines[prefix])
    ) {
      currentCoroutineContext().ensureActive()
      prefix++
    }

    var origEnd = originalLines.size
    var modEnd = modifiedLines.size
    while (origEnd > prefix && modEnd > prefix &&
      linesEqual(original, originalLines[origEnd - 1], modified, modifiedLines[modEnd - 1])
    ) {
      currentCoroutineContext().ensureActive()
      origEnd--
      modEnd--
    }

    if (prefix == origEnd && prefix == modEnd) {
      return DocumentDiff(original.version, modified.version, emptyList())
    }

    val origSlice = originalLines.subList(prefix, origEnd)
    val modSlice = modifiedLines.subList(prefix, modEnd)
    val ops = computeMyersEditScript(original, origSlice, modified, modSlice)
      ?: return DocumentDiff(
        original.version,
        modified.version,
        listOf(
          buildHunk(
            originalLines, prefix, origEnd, original.byteLength,
            modifiedLines, prefix, modEnd, modified.byteLength,
          ),
        ),
      )

    val hunks = coalesceToHunks(
      ops = ops,
      origBase = prefix,
      modBase = prefix,
      originalLines = originalLines,
      originalTotalBytes = original.byteLength,
      modifiedLines = modifiedLines,
      modifiedTotalBytes = modified.byteLength,
    )
    return DocumentDiff(original.version, modified.version, hunks)
  }

  private data class LineEntry(
    val startByte: Long,
    val endByte: Long,
    val hash: Long,
  )

  private enum class EditOp { EQUAL, DELETE, INSERT }

  private suspend fun indexLines(snapshot: DocumentSnapshot): List<LineEntry> {
    if (snapshot.byteLength == 0L) return emptyList()
    val lineCount = snapshot.lineCount
    require(lineCount <= maxLinesPerSide.toLong()) {
      "Document line count ($lineCount) exceeds diff budget ($maxLinesPerSide)"
    }
    val entries = ArrayList<LineEntry>(lineCount.toInt())
    val context = currentCoroutineContext()
    for (line in 0L until lineCount) {
      context.ensureActive()
      val startByte = snapshot.offsetAt(
        TextCoordinate(line, 0L, TextCoordinateEncoding.UTF8),
      ).byteOffset
      val endByte = if (line + 1L < lineCount) {
        snapshot.offsetAt(TextCoordinate(line + 1L, 0L, TextCoordinateEncoding.UTF8)).byteOffset
      } else {
        snapshot.byteLength
      }
      val hash = hashLine(snapshot, startByte, endByte)
      entries += LineEntry(startByte, endByte, hash)
    }
    return entries
  }

  private suspend fun hashLine(
    snapshot: DocumentSnapshot,
    startByte: Long,
    endByte: Long,
  ): Long {
    var hash = -3750763034362895579L // FNV-1a 64-bit offset basis
    var cursor = startByte
    while (cursor < endByte) {
      val remaining = endByte - cursor
      val budget = minOf(remaining, lineReadBudgetBytes.toLong()).toInt()
      val chunk = snapshot.readBounded(TextRange(TextOffset(cursor), TextOffset(endByte)), budget)
      val next = chunk.range.end.byteOffset
      if (next <= cursor) break
      val bytes = chunk.text.toByteArray(Charsets.UTF_8)
      for (b in bytes) {
        hash = (hash xor (b.toLong() and 0xFFL)) * 1099511628211L
      }
      cursor = next
    }
    return hash
  }

  private suspend fun linesEqual(
    original: DocumentSnapshot,
    origLine: LineEntry,
    modified: DocumentSnapshot,
    modLine: LineEntry,
  ): Boolean {
    if (origLine.hash != modLine.hash) return false
    val origLen = origLine.endByte - origLine.startByte
    val modLen = modLine.endByte - modLine.startByte
    if (origLen != modLen) return false
    if (origLen == 0L) return true
    var offset = 0L
    while (offset < origLen) {
      val budget = minOf(origLen - offset, lineReadBudgetBytes.toLong()).toInt()
      val a = original.readBounded(
        TextRange(TextOffset(origLine.startByte + offset), TextOffset(origLine.endByte)),
        budget,
      )
      val b = modified.readBounded(
        TextRange(TextOffset(modLine.startByte + offset), TextOffset(modLine.endByte)),
        budget,
      )
      val step = minOf(a.range.length, b.range.length)
      if (step <= 0L) return false
      if (a.text.substring(0, minOf(a.text.length, b.text.length)) !=
        b.text.substring(0, minOf(a.text.length, b.text.length))
      ) {
        return false
      }
      if (a.text.length != b.text.length) return false
      offset += step
    }
    return true
  }

  private suspend fun computeMyersEditScript(
    original: DocumentSnapshot,
    a: List<LineEntry>,
    modified: DocumentSnapshot,
    b: List<LineEntry>,
  ): List<EditOp>? {
    val n = a.size
    val m = b.size
    val maxD = minOf(n + m, maxEditDistance)
    val offset = maxD
    val v = IntArray(2 * maxD + 1)
    val trace = ArrayList<IntArray>()
    val context = currentCoroutineContext()

    for (d in 0..maxD) {
      context.ensureActive()
      val snapshotV = v.copyOf()
      trace += snapshotV
      var k = -d
      while (k <= d) {
        var x = if (k == -d || (k != d && v[offset + k - 1] < v[offset + k + 1])) {
          v[offset + k + 1]
        } else {
          v[offset + k - 1] + 1
        }
        var y = x - k
        while (x < n && y < m && linesEqual(original, a[x], modified, b[y])) {
          x++
          y++
        }
        v[offset + k] = x
        if (x >= n && y >= m) {
          return backtrack(trace, d, n, m, offset)
        }
        k += 2
      }
    }
    return null
  }

  private fun backtrack(
    trace: List<IntArray>,
    finalD: Int,
    n: Int,
    m: Int,
    offset: Int,
  ): List<EditOp> {
    var x = n
    var y = m
    val reversed = ArrayList<EditOp>(n + m)
    for (d in finalD downTo 0) {
      val v = trace[d]
      val k = x - y
      val prevK = if (d == 0) 0 else if (k == -d || (k != d && v[offset + k - 1] < v[offset + k + 1])) {
        k + 1
      } else {
        k - 1
      }
      val prevX = if (d == 0) 0 else v[offset + prevK]
      val prevY = prevX - prevK
      while (x > prevX && y > prevY) {
        reversed += EditOp.EQUAL
        x--
        y--
      }
      if (d > 0) {
        if (x == prevX) {
          reversed += EditOp.INSERT
          y--
        } else {
          reversed += EditOp.DELETE
          x--
        }
      }
    }
    reversed.reverse()
    return reversed
  }

  private fun coalesceToHunks(
    ops: List<EditOp>,
    origBase: Int,
    modBase: Int,
    originalLines: List<LineEntry>,
    originalTotalBytes: Long,
    modifiedLines: List<LineEntry>,
    modifiedTotalBytes: Long,
  ): List<DiffHunk> {
    val hunks = ArrayList<DiffHunk>()
    var oi = origBase
    var mi = modBase
    var index = 0
    while (index < ops.size) {
      if (ops[index] == EditOp.EQUAL) {
        oi++
        mi++
        index++
        continue
      }
      val hOrigStart = oi
      val hModStart = mi
      while (index < ops.size && ops[index] != EditOp.EQUAL) {
        when (ops[index]) {
          EditOp.DELETE -> oi++
          EditOp.INSERT -> mi++
          EditOp.EQUAL -> Unit
        }
        index++
      }
      hunks += buildHunk(
        originalLines, hOrigStart, oi, originalTotalBytes,
        modifiedLines, hModStart, mi, modifiedTotalBytes,
      )
    }
    return hunks
  }

  private fun buildHunk(
    originalLines: List<LineEntry>,
    origStartLine: Int,
    origEndLine: Int,
    originalTotalBytes: Long,
    modifiedLines: List<LineEntry>,
    modStartLine: Int,
    modEndLine: Int,
    modifiedTotalBytes: Long,
  ): DiffHunk {
    val origStartByte = lineBoundaryStart(originalLines, origStartLine, originalTotalBytes)
    val origEndByte = lineBoundaryStart(originalLines, origEndLine, originalTotalBytes)
    val modStartByte = lineBoundaryStart(modifiedLines, modStartLine, modifiedTotalBytes)
    val modEndByte = lineBoundaryStart(modifiedLines, modEndLine, modifiedTotalBytes)
    val kind = when {
      origStartLine == origEndLine -> DiffKind.INSERT
      modStartLine == modEndLine -> DiffKind.DELETE
      else -> DiffKind.MODIFY
    }
    return DiffHunk(
      kind = kind,
      originalRange = TextRange(TextOffset(origStartByte), TextOffset(origEndByte)),
      modifiedRange = TextRange(TextOffset(modStartByte), TextOffset(modEndByte)),
    )
  }

  private fun lineBoundaryStart(
    lines: List<LineEntry>,
    index: Int,
    totalBytes: Long,
  ): Long = when {
    index <= 0 -> 0L
    index >= lines.size -> totalBytes
    else -> lines[index].startByte
  }

  companion object {
    const val DEFAULT_MAX_LINES_PER_SIDE = 200_000
    const val DEFAULT_MAX_EDIT_DISTANCE = 4_096
    const val DEFAULT_LINE_READ_BUDGET_BYTES = 16 * 1024
  }
}