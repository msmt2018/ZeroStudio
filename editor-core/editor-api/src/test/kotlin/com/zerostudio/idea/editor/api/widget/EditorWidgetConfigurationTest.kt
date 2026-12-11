package com.zerostudio.idea.editor.api.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorWidgetConfigurationTest {

  @Test
  fun defaultsMatchCodeEditorHostDefaults() {
    val configuration = EditorWidgetConfiguration()
    assertTrue(configuration.editable)
    assertFalse(configuration.wordWrap)
    assertTrue(configuration.lineNumbers)
    assertEquals(4, configuration.tabWidth)
    assertEquals(14f, configuration.textSizeSp, 0f)
    assertEquals(1f, configuration.lineSpacingMultiplier, 0f)
  }

  @Test
  fun acceptsSupportedConfigurationOverrides() {
    val configuration = EditorWidgetConfiguration(
      editable = false,
      wordWrap = true,
      lineNumbers = false,
      tabWidth = 8,
      textSizeSp = 16f,
      lineSpacingExtraPx = 2f,
      lineSpacingMultiplier = 1.2f,
      fontFeatureSettings = "'liga' 0",
      inputType = 1,
    )
    assertFalse(configuration.editable)
    assertTrue(configuration.wordWrap)
    assertFalse(configuration.lineNumbers)
    assertEquals(8, configuration.tabWidth)
    assertEquals(16f, configuration.textSizeSp, 0f)
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsInvalidTabWidth() {
    EditorWidgetConfiguration(tabWidth = 0)
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsNonFiniteTextSize() {
    EditorWidgetConfiguration(textSizeSp = Float.NaN)
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsNonPositiveLineSpacingMultiplier() {
    EditorWidgetConfiguration(lineSpacingMultiplier = 0f)
  }
}
