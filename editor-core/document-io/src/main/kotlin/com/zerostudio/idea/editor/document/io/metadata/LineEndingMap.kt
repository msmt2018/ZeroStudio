package com.zerostudio.idea.editor.document.io.metadata

import java.io.ByteArrayOutputStream

/** Two-bit packed terminator map: one quarter byte per line terminator, independent of run shape. */
class LineEndingMap private constructor(
  private val packed: ByteArray,
  val lineTerminatorCount: Long,
) {
  data class Run(val kind: LineEndingKind, val lineCount: Long) {
    init { require(lineCount > 0L) }
  }

  constructor(runs: List<Run>) : this(pack(runs), runs.fold(0L) { total, run ->
    Math.addExact(total, run.lineCount)
  })

  init {
    require(lineTerminatorCount >= 0L)
    require(packed.size.toLong() == (lineTerminatorCount + 3L) / 4L)
  }

  fun kindAt(lineIndex: Long): LineEndingKind {
    require(lineIndex >= 0L && lineIndex < lineTerminatorCount)
    val byteIndex = (lineIndex / 4L).toInt()
    val shift = ((lineIndex % 4L) * 2L).toInt()
    return when ((packed[byteIndex].toInt() ushr shift) and 0x03) {
      0 -> LineEndingKind.LF
      1 -> LineEndingKind.CRLF
      2 -> LineEndingKind.CR
      else -> error("Reserved line-ending code")
    }
  }

  fun packedBytes(): ByteArray = packed.copyOf()

  /** Materializes run descriptors only when a caller explicitly requests them. */
  val runs: List<Run>
    get() {
      if (lineTerminatorCount == 0L) return emptyList()
      val result = ArrayList<Run>()
      var kind = kindAt(0)
      var count = 1L
      var index = 1L
      while (index < lineTerminatorCount) {
        val next = kindAt(index)
        if (next == kind) count++
        else {
          result += Run(kind, count)
          kind = next
          count = 1L
        }
        index++
      }
      result += Run(kind, count)
      return result
    }

  class Builder {
    private val output = ByteArrayOutputStream()
    private var currentByte = 0
    private var usedCodes = 0
    private var count = 0L

    fun append(kind: LineEndingKind) {
      val code = when (kind) {
        LineEndingKind.LF -> 0
        LineEndingKind.CRLF -> 1
        LineEndingKind.CR -> 2
      }
      currentByte = currentByte or (code shl (usedCodes * 2))
      usedCodes++
      count = Math.addExact(count, 1L)
      if (usedCodes == 4) flushByte()
    }

    fun build(): LineEndingMap {
      if (usedCodes > 0) flushByte()
      return LineEndingMap(output.toByteArray(), count)
    }

    val size: Long get() = count

    private fun flushByte() {
      output.write(currentByte)
      currentByte = 0
      usedCodes = 0
    }
  }

  companion object {
    fun fromPacked(bytes: ByteArray, count: Long): LineEndingMap = LineEndingMap(bytes.copyOf(), count)

    private fun pack(runs: List<Run>): ByteArray {
      val builder = Builder()
      runs.forEach { run ->
        var remaining = run.lineCount
        while (remaining > 0L) {
          builder.append(run.kind)
          remaining--
        }
      }
      return builder.build().packedBytes()
    }
  }
}