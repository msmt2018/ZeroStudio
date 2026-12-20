package com.zerostudio.idea.editor.document.io.metadata

enum class InsertedLineEndingMode { DOMINANT, PREVIOUS_LINE, CONFIGURED }

data class InsertedLineEndingPolicy(
  val mode: InsertedLineEndingMode = InsertedLineEndingMode.DOMINANT,
  val configured: LineEndingKind = LineEndingKind.LF,
) {
  fun choose(map: LineEndingMap, lineBefore: Long?, dominant: LineEndingKind?): LineEndingKind =
    when (mode) {
      InsertedLineEndingMode.CONFIGURED -> configured
      InsertedLineEndingMode.PREVIOUS_LINE ->
        lineBefore?.takeIf { it >= 0L && it < map.lineTerminatorCount }?.let(map::kindAt)
          ?: dominant ?: configured
      InsertedLineEndingMode.DOMINANT -> dominant ?: configured
    }
}