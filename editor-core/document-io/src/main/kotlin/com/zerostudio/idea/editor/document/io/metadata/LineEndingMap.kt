package com.zerostudio.idea.editor.document.io.metadata

import java.util.Collections

/** Run-length encoded line terminator sequence. Runs store no per-line object. */
class LineEndingMap(runs: List<Run>) {
  data class Run(val kind: LineEndingKind, val lineCount: Long) {
    init { require(lineCount > 0L) }
  }

  val runs: List<Run> = Collections.unmodifiableList(runs.toList())
  val lineTerminatorCount: Long = this.runs.fold(0L) { total, run -> Math.addExact(total, run.lineCount) }

  init {
    require(this.runs.zipWithNext().all { (a, b) -> a.kind != b.kind }) {
      "Adjacent equal line-ending runs must be merged"
    }
  }

  fun kindAt(lineIndex: Long): LineEndingKind {
    require(lineIndex >= 0L && lineIndex < lineTerminatorCount)
    var cursor = lineIndex
    for (run in runs) {
      if (cursor < run.lineCount) return run.kind
      cursor -= run.lineCount
    }
    error("Line-ending index is inconsistent")
  }

  class Builder {
    private val runs = ArrayList<Run>()
    private var count = 0L

    fun append(kind: LineEndingKind) {
      val last = runs.lastOrNull()
      if (last != null && last.kind == kind) {
        runs[runs.lastIndex] = last.copy(lineCount = Math.addExact(last.lineCount, 1L))
      } else {
        runs += Run(kind, 1L)
      }
      count = Math.addExact(count, 1L)
    }

    fun build(): LineEndingMap = LineEndingMap(runs)
    val size: Long get() = count
  }
}