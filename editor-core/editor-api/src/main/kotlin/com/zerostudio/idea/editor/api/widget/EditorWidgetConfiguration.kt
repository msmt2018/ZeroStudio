package com.zerostudio.idea.editor.api.widget

/**
 * Configuration for the production editor widget.
 *
 * The widget implementation is an adapter over the selected editor engine. This contract keeps
 * host configuration stable while allowing the Compose integration to delegate editing,
 * rendering, selection, input and history to the engine instead of recreating those systems.
 */
data class EditorWidgetConfiguration(
  val editable: Boolean = true,
  val wordWrap: Boolean = false,
  val lineNumbers: Boolean = true,
  val pinLineNumbers: Boolean = true,
  val firstLineNumberAlwaysVisible: Boolean = false,
  val displayLineNumberPanel: Boolean = true,
  val highlightCurrentLine: Boolean = true,
  val highlightCurrentBlock: Boolean = false,
  val highlightBracketPair: Boolean = true,
  val blockLineEnabled: Boolean = false,
  val blockLineWidthDp: Float = 1f,
  val tabWidth: Int = 4,
  val textSizeSp: Float = 14f,
  val lineNumberTextSizeSp: Float = 12f,
  val lineSpacingExtraPx: Float = 0f,
  val lineSpacingMultiplier: Float = 1f,
  val textScaleX: Float = 1f,
  val textLetterSpacing: Float = 0f,
  val verticalExtraSpaceFactor: Float = 0f,
  val cursorBlinkPeriodMs: Int = 500,
  val cursorAnimationEnabled: Boolean = true,
  val scalable: Boolean = true,
  val ligatures: Boolean = true,
  val horizontalScrollBar: Boolean = true,
  val verticalScrollBar: Boolean = true,
  val nonPrintablePaintingFlags: Int = 0,
  val fontFeatureSettings: String? = null,
  val inputType: Int = 0,
) {
  init {
    require(tabWidth in 1..32) { "tabWidth must be in 1..32" }
    require(textSizeSp.isFinite() && textSizeSp > 0f)
    require(lineNumberTextSizeSp.isFinite() && lineNumberTextSizeSp > 0f)
    require(lineSpacingExtraPx.isFinite())
    require(lineSpacingMultiplier.isFinite() && lineSpacingMultiplier > 0f)
    require(blockLineWidthDp.isFinite() && blockLineWidthDp >= 0f)
    require(textScaleX.isFinite() && textScaleX > 0f)
    require(textLetterSpacing.isFinite())
    require(verticalExtraSpaceFactor.isFinite() && verticalExtraSpaceFactor >= 0f)
    require(cursorBlinkPeriodMs >= 0)
  }
}
