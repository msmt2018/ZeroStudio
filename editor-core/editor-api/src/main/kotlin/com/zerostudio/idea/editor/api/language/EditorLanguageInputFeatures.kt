package com.zerostudio.idea.editor.api.language

/**
 * Language-provided editing behavior that can be consumed by native editor surfaces.
 *
 * All offsets passed to these methods are UTF-16 indices local to the supplied bounded window.
 * Implementations must not request or materialize the complete document. The document's
 * authoritative coordinates remain the editor API's versioned UTF-8 byte offsets.
 */
interface EditorLanguageInputFeatures {
  /** True when the language prefers literal tab characters for indentation. */
  val usesTabs: Boolean

  /** Returns a language-declared pair for a single typed character, if one exists. */
  fun symbolPairFor(character: Char): EditorSymbolPair? = null

  /** Returns multi-character opening rules indexed by the final typed character. */
  fun symbolPairsEndingWith(character: Char): List<EditorSymbolPair> = emptyList()

  /**
   * Computes language-specific Enter behavior for a collapsed caret in [windowText].
   *
   * Return null to let the editor apply its default newline behavior. [cursorUtf16] must be a
   * Unicode-scalar boundary. Implementations must keep work bounded by the supplied window.
   */
  fun newlineEdit(
    windowText: String,
    cursorUtf16: Int,
    tabSize: Int,
  ): EditorNewlineEdit? = null
}

/** Immutable language-provided opening/closing pair. */
data class EditorSymbolPair(
  val open: String,
  val close: String,
) {
  init {
    require(open.isNotEmpty() || close.isNotEmpty()) {
      "A symbol pair cannot have both an empty opening and closing value"
    }
  }
}

/** Text and caret position produced by a language-specific Enter handler. */
data class EditorNewlineEdit(
  val text: String,
  val cursorUtf16Offset: Int,
) {
  init {
    require(cursorUtf16Offset in 0..text.length) {
      "Cursor offset must be within the inserted newline text"
    }
    require(!splitsSurrogatePair(text, cursorUtf16Offset)) {
      "Cursor offset cannot split a UTF-16 surrogate pair"
    }
    require(!(cursorUtf16Offset > 0 && cursorUtf16Offset < text.length &&
      text[cursorUtf16Offset - 1] == '\\r' && text[cursorUtf16Offset] == '\\n')) {
      "Cursor offset cannot split a CRLF line terminator"
    }
  }

  private fun splitsSurrogatePair(value: String, boundary: Int): Boolean =
    boundary in 1 until value.length &&
      Character.isHighSurrogate(value[boundary - 1]) &&
      Character.isLowSurrogate(value[boundary])
}
