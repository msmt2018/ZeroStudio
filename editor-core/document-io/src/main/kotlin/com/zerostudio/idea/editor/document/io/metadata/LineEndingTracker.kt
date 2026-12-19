package com.zerostudio.idea.editor.document.io.metadata

data class LineEndingStatistics(
  val lf: Long,
  val crlf: Long,
  val cr: Long,
  val map: LineEndingMap,
  val hasFinalNewline: Boolean,
) {
  val total: Long get() = lf + crlf + cr
  val dominant: LineEndingKind?
    get() = listOf(LineEndingKind.CRLF to crlf, LineEndingKind.LF to lf, LineEndingKind.CR to cr)
      .maxByOrNull { it.second }?.takeIf { it.second > 0L }?.first
  val isMixed: Boolean get() = listOf(lf, crlf, cr).count { it > 0L } > 1
}

class LineEndingTracker {
  private val map = LineEndingMap.Builder()
  private var lf = 0L
  private var crlf = 0L
  private var cr = 0L
  private var pendingCr = false
  private var sawCharacter = false
  private var lastWasTerminator = false
  private var finished = false

  fun accept(chunk: CharSequence) {
    check(!finished) { "Line-ending tracker is finalized" }
    for (character in chunk) {
      sawCharacter = true
      if (pendingCr) {
        pendingCr = false
        if (character == '\n') {
          append(LineEndingKind.CRLF)
          lastWasTerminator = true
          continue
        }
        append(LineEndingKind.CR)
        lastWasTerminator = true
      }
      when (character) {
        '\r' -> { pendingCr = true; lastWasTerminator = false }
        '\n' -> { append(LineEndingKind.LF); lastWasTerminator = true }
        else -> lastWasTerminator = false
      }
    }
  }

  fun finish(): LineEndingStatistics {
    if (!finished) {
      if (pendingCr) {
        append(LineEndingKind.CR)
        lastWasTerminator = true
      }
      pendingCr = false
      finished = true
    }
    return LineEndingStatistics(lf, crlf, cr, map.build(), sawCharacter && lastWasTerminator)
  }

  private fun append(kind: LineEndingKind) {
    map.append(kind)
    when (kind) {
      LineEndingKind.LF -> lf++
      LineEndingKind.CRLF -> crlf++
      LineEndingKind.CR -> cr++
    }
  }
}