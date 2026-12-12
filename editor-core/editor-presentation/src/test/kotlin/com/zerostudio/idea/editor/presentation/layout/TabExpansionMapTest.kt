package com.zerostudio.idea.editor.presentation.layout

import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TabExpansionMapTest {
  @Test
  fun expandsMultipleTabsAndPreservesSourceBoundaryMapping() {
    val mapping = TabExpansionMap.create(
      sourceText = "a\tb\t",
      spacesByTabOffset = mapOf(1 to 3, 3 to 2),
    )

    assertEquals("a   b  ", mapping.expandedText)
    assertEquals(2, mapping.tabCount)
    assertEquals(
      listOf(0, 1, 4, 5, 7),
      (0..mapping.sourceText.length).map(mapping::toExpandedOffset),
    )
    for (sourceOffset in 0..mapping.sourceText.length) {
      val expandedOffset = mapping.toExpandedOffset(sourceOffset)
      assertEquals(
        sourceOffset,
        mapping.toSourceOffset(expandedOffset, HitTestAffinity.AFTER),
      )
    }
  }

  @Test
  fun mapsSyntheticSpaceCaretsByAffinityAndKeepsExactEdges() {
    val mapping = TabExpansionMap.create(
      sourceText = "x\ty",
      spacesByTabOffset = mapOf(1 to 4),
    )

    assertEquals(1, mapping.toSourceOffset(1, HitTestAffinity.BEFORE))
    assertEquals(1, mapping.toSourceOffset(1, HitTestAffinity.AFTER))
    assertEquals(1, mapping.toSourceOffset(2, HitTestAffinity.BEFORE))
    assertEquals(2, mapping.toSourceOffset(2, HitTestAffinity.AFTER))
    assertEquals(2, mapping.toSourceOffset(5, HitTestAffinity.BEFORE))
    assertEquals(2, mapping.toSourceOffset(5, HitTestAffinity.AFTER))
  }

  @Test
  fun consecutiveTabsShareTheOriginalBoundaryWithoutAmbiguity() {
    val mapping = TabExpansionMap.create(
      sourceText = "a\t\tb",
      spacesByTabOffset = mapOf(1 to 2, 2 to 3),
    )

    assertEquals("a     b", mapping.expandedText)
    assertEquals(3, mapping.toExpandedOffset(2))
    assertEquals(2, mapping.toSourceOffset(3, HitTestAffinity.BEFORE))
    assertEquals(2, mapping.toSourceOffset(3, HitTestAffinity.AFTER))
  }

  @Test
  fun preservesUtf16OffsetsAroundSupplementaryCharacters() {
    val mapping = TabExpansionMap.create(
      sourceText = "😀\tZ",
      spacesByTabOffset = mapOf(2 to 4),
    )

    assertEquals("😀    Z", mapping.expandedText)
    assertEquals(2, mapping.toExpandedOffset(2))
    assertEquals(6, mapping.toExpandedOffset(3))
    assertEquals(3, mapping.toSourceOffset(6, HitTestAffinity.AFTER))
  }

  @Test
  fun identityMappingWorksWhenThereAreNoTabs() {
    val mapping = TabExpansionMap.create("plain text", emptyMap())

    assertEquals("plain text", mapping.expandedText)
    assertEquals(0, mapping.tabCount)
    for (offset in 0..mapping.sourceText.length) {
      assertEquals(offset, mapping.toExpandedOffset(offset))
      assertEquals(offset, mapping.toSourceOffset(offset, HitTestAffinity.AFTER))
    }
  }

  @Test
  fun rejectsMissingOrInvalidTabExpansionEntries() {
    assertThrows(IllegalArgumentException::class.java) {
      TabExpansionMap.create("a\tb", emptyMap())
    }
    assertThrows(IllegalArgumentException::class.java) {
      TabExpansionMap.create("abc", mapOf(1 to 2))
    }
    assertThrows(IllegalArgumentException::class.java) {
      TabExpansionMap.create("a\tb", mapOf(1 to 0))
    }
  }

  @Test
  fun rejectsExpansionThatExceedsTheWindowBudget() {
    val source = "\t".repeat(17)
    val expansions = (0 until source.length).associateWith {
      TabExpansionMap.MAX_SPACES_PER_TAB
    }
    assertThrows(IllegalArgumentException::class.java) {
      TabExpansionMap.create(source, expansions)
    }
  }

  @Test
  fun rejectsOffsetsOutsideEitherCoordinateSpace() {
    val mapping = TabExpansionMap.create("a\tb", mapOf(1 to 2))

    assertThrows(IllegalArgumentException::class.java) {
      mapping.toExpandedOffset(-1)
    }
    assertThrows(IllegalArgumentException::class.java) {
      mapping.toSourceOffset(mapping.expandedText.length + 1, HitTestAffinity.AFTER)
    }
  }

  @Test
  fun tabStopCalculatorReturnsExactLogicalSpaceCount() {
    assertEquals(3, TabStopCalculator(4).spacesToNextStop(1))
    assertEquals(4, TabStopCalculator(4).spacesToNextStop(4))
    assertEquals(2, TabStopCalculator(3).spacesToNextStop(4))
  }
}
