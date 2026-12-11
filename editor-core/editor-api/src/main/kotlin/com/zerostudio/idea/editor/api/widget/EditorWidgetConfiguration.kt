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
  val highlightCurrentLine: Boolean = true,
  val highlightCurrentBlock: Boolean = false,
  val highlightBracketPair: Boolean = true,
  val tabWidth: Int = 4,
  val textSizeSp: Float = 14f,
  val lineNumberTextSizeSp: Float = 12f,
  val lineSpacingExtraPx: Float = 0f,
  val lineSpacingMultiplier: Float = 1f,
  val ligatures: Boolean = true,
  val horizontalScrollBar: Boolean = true,
  val verticalScrollBar: Boolean = true,
  val displayLineNumberPanel: Boolean = true,
  val fontFeatureSettings: String? = null,
  val inputType: Int? = null,
) {
  init {
    require(tabWidth in 1..32) { "tabWidth must be in 1..32" }
    require(textSizeSp.isFinite() && textSizeSp > 0f)
    require(lineNumberTextSizeSp.isFinite() && lineNumberTextSizeSp > 0f)
    require(lineSpacingExtraPx.isFinite())
    require(lineSpacingMultiplier.isFinite() && lineSpacingMultiplier > 0f)
  }
}
