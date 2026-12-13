package com.zerostudio.idea.editor.presentation.layout

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MeasuredDisplayColumnResolverComposeTest {
  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var textMeasurer: TextMeasurer

  private fun installTextMeasurer() {
    composeRule.setContent {
      textMeasurer = rememberTextMeasurer()
    }
    composeRule.waitForIdle()
  }

  @Test
  fun resolvesTabExpansionFromMeasuredParagraphColumns() {
    installTextMeasurer()
    val source = "a\tb"
    val index = MeasuredDisplayColumnResolver(
      tabStopCalculator = TabStopCalculator(8),
    ).resolve(
      text = source,
      textMeasurer = textMeasurer,
      style = TextStyle(fontSize = 16.sp),
      initialDisplayColumn = 1,
    )

    composeRule.runOnIdle {
      val spaces = index.spacesAtTab(1)
      assertTrue(spaces > 1)
      assertEquals(0, index.columnAt(2) % 8)
      val mapping = TabExpansionMap.create(source, index.tabExpansions())
      assertEquals("a" + " ".repeat(spaces) + "b", mapping.expandedText)
      assertEquals(1, mapping.toSourceOffset(1 + spaces / 2, HitTestAffinity.BEFORE))
      assertEquals(2, mapping.toSourceOffset(1 + spaces / 2, HitTestAffinity.AFTER))
    }
  }

  @Test
  fun carriesAnExplicitInitialDisplayColumnForBoundedWindows() {
    installTextMeasurer()
    val resolver = MeasuredDisplayColumnResolver(tabStopCalculator = TabStopCalculator(4))
    val index = resolver.resolve(
      text = "x\ty",
      textMeasurer = textMeasurer,
      style = TextStyle(fontSize = 16.sp),
      initialDisplayColumn = 2,
    )

    composeRule.runOnIdle {
      assertTrue(index.columnAt(1) >= 3)
      assertEquals(0, index.columnAt(2) % TabStopCalculator.DEFAULT_TAB_WIDTH_COLUMNS)
      val spaces = index.spacesAtTab(1)
      assertEquals("x" + " ".repeat(spaces) + "y",
        TabExpansionMap.create("x\ty", index.tabExpansions()).expandedText)
    }
  }

  @Test
  fun rejectsUtf16OffsetsInsideSupplementaryGraphemes() {
    installTextMeasurer()
    val index = MeasuredDisplayColumnResolver().resolve(
      text = "😀\t",
      textMeasurer = textMeasurer,
      style = TextStyle(fontSize = 16.sp),
    )

    composeRule.runOnIdle {
      assertThrows(IllegalArgumentException::class.java) {
        index.columnAt(1)
      }
      assertTrue(index.columnAt(2) > 0)
    }
  }
}
