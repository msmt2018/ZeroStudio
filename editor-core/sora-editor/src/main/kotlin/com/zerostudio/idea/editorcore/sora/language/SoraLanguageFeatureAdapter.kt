package com.zerostudio.idea.editorcore.sora.language

import io.github.rosemoe.sora.lang.Language
import io.github.rosemoe.sora.lang.smartEnter.NewlineHandleResult
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.ContentReference
import io.github.rosemoe.sora.widget.SymbolPairMatch

/**
 * A bounded, non-rendering adapter over Sora's language editing primitives.
 *
 * This adapter deliberately does not call Sora's AnalyzeManager, StyleReceiver,
 * completion pipeline, Formatter, or any syntax-highlighting implementation. It reuses only
 * indentation, newline-handler and symbol-pair rules. The supplied [Content] must represent one
 * bounded window, never the authoritative document. ZeroStudio's Piece Tree remains the only
 * document store.
 *
 * [language] is borrowed. Closing this adapter does not destroy the language instance; its owner
 * remains responsible for the language lifecycle.
 */
class SoraLanguageFeatureAdapter(
  private val language: Language,
  private val maxWindowChars: Int = DEFAULT_MAX_WINDOW_CHARS,
) {
  private val symbolPairs by lazy(LazyThreadSafetyMode.NONE) {
    language.getSymbolPairs()
  }

  init {
    require(maxWindowChars > 0) { "maxWindowChars must be positive" }
  }

  /** Whether the language's indentation convention prefers literal tab characters. */
  fun usesTabs(): Boolean = language.useTab()

  /**
   * Returns Sora's indentation delta for a line in the supplied bounded window.
   *
   * The five-argument Sora overload preserves language-specific behavior when the host already
   * knows the line's leading space and tab counts. No whole-document text is requested.
   */
  fun indentationAdvance(
    content: Content,
    line: Int,
    column: Int,
    spacesOnLine: Int = 0,
    tabsOnLine: Int = 0,
  ): Int {
    requireBounded(content)
    require(line in 0 until content.lineCount) { "Line is outside the Sora window" }
    require(column in 0..content.getColumnCount(line)) { "Column is outside the Sora line" }
    require(spacesOnLine >= 0 && tabsOnLine >= 0) {
      "Indentation counts cannot be negative"
    }
    return language.getIndentAdvance(
      ContentReference(content),
      line,
      column,
      spacesOnLine,
      tabsOnLine,
    )
  }

  /**
   * Resolves the first Sora newline handler matching the current bounded-window position.
   *
   * Sora's handler contract accepts nullable styles. This adapter passes null intentionally:
   * syntax analysis is not enabled or invoked by this bridge. A language handler that requires
   * analyzed styles must provide a separate ZeroStudio-native implementation.
   */
  fun newlineEdit(
    content: Content,
    position: CharPosition,
    tabSize: Int,
  ): SoraNewlineEdit? {
    requireBounded(content)
    require(tabSize > 0) { "tabSize must be positive" }
    require(content.isValidPosition(position)) { "Cursor position is outside the Sora window" }

    val handler = language.getNewlineHandlers()
      ?.firstOrNull { it.matchesRequirement(content, position, null) }
      ?: return null

    val result: NewlineHandleResult =
      handler.handleNewline(content, position, null, tabSize)
    return SoraNewlineEdit(
      text = result.text.toString(),
      shiftLeft = result.shiftLeft,
    )
  }

  /**
   * Convenience entry point for Compose hosts. The temporary Sora Content is built only from the
   * already-bounded window string; it is never populated from the full Piece Tree document.
   */
  fun newlineEdit(
    windowText: String,
    cursorUtf16: Int,
    tabSize: Int,
  ): SoraNewlineEdit? {
    require(windowText.length <= maxWindowChars) {
      "Sora language adapters accept bounded windows of at most $maxWindowChars UTF-16 units"
    }
    require(cursorUtf16 in 0..windowText.length) { "Cursor is outside the bounded window" }
    require(!splitsSurrogatePair(windowText, cursorUtf16)) {
      "Cursor cannot split a UTF-16 surrogate pair"
    }
    val content = Content(windowText, false)
    val position = content.getIndexer().getCharPosition(cursorUtf16)
    return newlineEdit(content, position, tabSize)
  }

  /** Returns the Sora single-character auto-pair rule without invoking CodeEditor. */
  fun symbolPairFor(character: Char): SoraSymbolPair? =
    symbolPairs.matchBestPairBySingleChar(character)?.toModel()

  /** Returns multi-character opening rules indexed by their final typed character. */
  fun symbolPairsEndingWith(character: Char): List<SoraSymbolPair> =
    symbolPairs.matchBestPairList(character).mapNotNull { it.toModel() }

  private fun requireBounded(content: Content) {
    require(content.length <= maxWindowChars) {
      "Sora language adapters accept bounded windows of at most $maxWindowChars UTF-16 units"
    }
  }

  private fun splitsSurrogatePair(text: String, boundary: Int): Boolean =
    boundary in 1 until text.length &&
      Character.isHighSurrogate(text[boundary - 1]) &&
      Character.isLowSurrogate(text[boundary])

  private fun SymbolPairMatch.SymbolPair.toModel(): SoraSymbolPair? {
    if (open.isEmpty() && close.isEmpty()) return null
    return SoraSymbolPair(open = open, close = close)
  }

  companion object {
    const val DEFAULT_MAX_WINDOW_CHARS = 512 * 1024
  }
}

/** Immutable language-provided symbol pair, independent of Sora's mutable editor state. */
data class SoraSymbolPair(
  val open: String,
  val close: String,
) {
  init {
    require(open.isNotEmpty() || close.isNotEmpty()) {
      "A symbol pair cannot have both an empty opening and closing value"
    }
  }
}

/** Text and cursor placement returned by a Sora newline handler. */
data class SoraNewlineEdit(
  val text: String,
  val shiftLeft: Int,
) {
  init {
    require(shiftLeft in 0..text.length) {
      "shiftLeft must be within the inserted text"
    }
  }

  val cursorUtf16Offset: Int
    get() = text.length - shiftLeft
}
