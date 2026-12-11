package com.zerostudio.idea.editorcore.compose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComposeEditorStateTest {
  @Test
  fun replacementRangeTracksInsertionDeletionAndReplacement() {
    assertEquals(Triple(2, 2, 0), ComposeEditorState.calculateReplacement("abcd", "abXcd"))
    assertEquals(Triple(2, 3, 0), ComposeEditorState.calculateReplacement("abcd", "abd"))
    assertEquals(Triple(1, 3, 1), ComposeEditorState.calculateReplacement("abcd", "aXd"))
    assertNull(ComposeEditorState.calculateReplacement("same", "same"))
  }

  @Test
  fun replacementRangeNeverSplitsSurrogatePairs() {
    val oldText = "A\uD83D\uDE00B"
    val insertedInsidePair = "A\uD83DX\uDE00B"
    val range = ComposeEditorState.calculateReplacement(oldText, insertedInsidePair)
    assertEquals(Triple(1, 3, 1), range)
  }
}
