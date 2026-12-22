package com.zerostudio.idea.editor.language.psi

/**
 * Half-open range in a materialized PSI element's UTF-16 text view.
 *
 * Document-wide storage offsets remain UTF-8 byte offsets in editor-api. Conversion between the
 * two coordinate spaces must be performed by the document snapshot/coordinate adapter; this type
 * is deliberately local to an element's CharSequence and must never be persisted as a document
 * byte range.
 */
data class PsiTextRange(val startOffset: Int, val endOffset: Int) {
  init {
    require(startOffset >= 0) { "startOffset must be non-negative" }
    require(endOffset >= startOffset) { "endOffset must not precede startOffset" }
  }

  val length: Int get() = endOffset - startOffset
  val isEmpty: Boolean get() = startOffset == endOffset

  fun contains(offset: Int): Boolean = offset >= startOffset && offset < endOffset
  fun contains(other: PsiTextRange): Boolean =
    other.startOffset >= startOffset && other.endOffset <= endOffset

  fun substring(text: CharSequence): String {
    require(endOffset <= text.length) { "Range $this exceeds text length 0" }
    return text.subSequence(startOffset, endOffset).toString()
  }

  fun shiftRight(delta: Int): PsiTextRange {
    require(startOffset + delta >= 0 && endOffset + delta >= 0)
    return PsiTextRange(startOffset + delta, endOffset + delta)
  }

  companion object {
    @JvmStatic fun from(startOffset: Int, length: Int): PsiTextRange {
      require(length >= 0)
      return PsiTextRange(startOffset, Math.addExact(startOffset, length))
    }

    @JvmStatic fun allOf(text: CharSequence): PsiTextRange = PsiTextRange(0, text.length)
  }
}
