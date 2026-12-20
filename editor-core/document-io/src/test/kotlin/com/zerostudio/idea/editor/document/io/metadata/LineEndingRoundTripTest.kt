package com.zerostudio.idea.editor.document.io.metadata

import org.junit.Assert.assertEquals
import org.junit.Test

class LineEndingRoundTripTest {
  @Test fun runLengthMapRetainsExactMixedSequence() {
    val tracker = LineEndingTracker()
    tracker.accept("a\r\nb\nc\rd\r\ne")
    val map = tracker.finish().map
    assertEquals(4L, map.lineTerminatorCount)
    assertEquals(
      listOf(LineEndingKind.CRLF, LineEndingKind.LF, LineEndingKind.CR, LineEndingKind.CRLF),
      (0L until map.lineTerminatorCount).map(map::kindAt),
    )
  }
}