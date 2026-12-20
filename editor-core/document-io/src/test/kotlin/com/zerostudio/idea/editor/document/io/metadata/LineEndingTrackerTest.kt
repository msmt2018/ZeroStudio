package com.zerostudio.idea.editor.document.io.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LineEndingTrackerTest {
  @Test fun recognizesCrLfAcrossChunkBoundary() {
    val tracker = LineEndingTracker()
    tracker.accept("a\r")
    tracker.accept("\nb\nc\r")
    val result = tracker.finish()
    assertEquals(1L, result.crlf)
    assertEquals(1L, result.lf)
    assertEquals(1L, result.cr)
    assertTrue(result.isMixed)
    assertTrue(result.hasFinalNewline)
    assertEquals(LineEndingKind.CRLF, result.map.kindAt(0))
    assertEquals(LineEndingKind.LF, result.map.kindAt(1))
    assertEquals(LineEndingKind.CR, result.map.kindAt(2))
  }

  @Test fun emptyAndNonTerminatedTextHaveNoFinalNewline() {
    assertEquals(false, LineEndingTracker().finish().hasFinalNewline)
    val tracker = LineEndingTracker()
    tracker.accept("text")
    assertEquals(false, tracker.finish().hasFinalNewline)
  }
}