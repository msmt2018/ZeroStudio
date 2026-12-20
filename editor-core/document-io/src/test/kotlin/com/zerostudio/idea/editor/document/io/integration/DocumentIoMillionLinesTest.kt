package com.zerostudio.idea.editor.document.io.integration

import com.zerostudio.idea.editor.document.io.metadata.LineEndingKind
import com.zerostudio.idea.editor.document.io.metadata.LineEndingTracker
import org.junit.Assert.assertEquals
import org.junit.Test

class DocumentIoMillionLinesTest {
  @Test fun storesMillionLineSeparatorsInPackedMap() {
    val tracker = LineEndingTracker()
    val chunk = "x\n".repeat(100_000)
    repeat(10) { tracker.accept(chunk) }
    val stats = tracker.finish()
    assertEquals(1_000_000L, stats.lf)
    assertEquals(1_000_000L, stats.map.lineTerminatorCount)
    assertEquals(250_000, stats.map.packedBytes().size)
    assertEquals(LineEndingKind.LF, stats.map.kindAt(999_999))
  }
}