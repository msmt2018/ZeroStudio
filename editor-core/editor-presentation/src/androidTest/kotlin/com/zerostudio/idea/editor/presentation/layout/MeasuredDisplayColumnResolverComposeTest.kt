package com.zerostudio.idea.editor.presentation.layout

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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
    val source = "alpha\tbeta"
    val resolver = MeasuredDisplayColumnResolver()
    val index = resolver.resolve(
      text = source,
      textMeasurer = textMeasurer,
      style = TextStyle(fontSize = 16.sp),
    )

    composeRule.runOnIdle {
      assertEquals(5, index.columnAt(5))
      assertEquals(3, index.spacesAtTab(5))
      assertEquals(8, index.columnAt(6))
      val mapping = TabExpansionMap.create(source, index.tabExpansions())
      assertEquals("alpha   beta", mapping.expandedText)
      assertEquals(5, mapping.toSourceOffset(6, HitTestAffinity.BEFORE))
      assertEquals(6, mapping.toSourceOffset(6, HitTestAffinity.AFTER))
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
      assertEquals(3, index.columnAt(1))
      assertEquals(1, index.spacesAtTab(1))
      assertEquals(4, index.columnAt(2))
      assertEquals("x y", TabExpansionMap.create("x\ty", index.tabExpansions()).expandedText)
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
      assertEquals(2, index.columnAt(2))
    }
  }
}
