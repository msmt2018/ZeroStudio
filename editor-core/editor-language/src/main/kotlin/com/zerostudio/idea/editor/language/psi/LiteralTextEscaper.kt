package com.zerostudio.idea.editor.language.psi

/**
 * Converts host literal text into injected-language text and maps decoded offsets back to the
 * host. Implementations must append only to outChars and may return the longest valid prefix.
 */
abstract class LiteralTextEscaper<T : PsiLanguageInjectionHost>(protected val host: T) {
  abstract fun decode(rangeInsideHost: PsiTextRange, outChars: StringBuilder): Boolean
  abstract fun getOffsetInHost(offsetInDecoded: Int, rangeInsideHost: PsiTextRange): Int
  open fun getRelevantTextRange(): PsiTextRange = PsiTextRange.from(0, host.textLength)
  abstract fun isOneLine(): Boolean

  protected fun validateRange(range: PsiTextRange) {
    require(PsiTextRange.from(0, host.textLength).contains(range)) {
      "Escaper range $range is outside host text"
    }
    require(getRelevantTextRange().contains(range)) {
      "Escaper range $range is outside relevant range ${getRelevantTextRange()}"
    }
  }

  companion object {
    @JvmStatic fun <T : PsiLanguageInjectionHost> createSimple(element: T): LiteralTextEscaper<T> =
      createSimple(element, true)

    @JvmStatic fun <T : PsiLanguageInjectionHost> createSimple(
      element: T,
      isOneLine: Boolean,
    ): LiteralTextEscaper<T> = object : LiteralTextEscaper<T>(element) {
      override fun decode(rangeInsideHost: PsiTextRange, outChars: StringBuilder): Boolean {
        validateRange(rangeInsideHost)
        outChars.append(rangeInsideHost.substring(host.text))
        return true
      }

      override fun getOffsetInHost(offsetInDecoded: Int, rangeInsideHost: PsiTextRange): Int {
        validateRange(rangeInsideHost)
        if (offsetInDecoded < 0 || offsetInDecoded >= rangeInsideHost.length) return -1
        return rangeInsideHost.startOffset + offsetInDecoded
      }

      override fun isOneLine(): Boolean = isOneLine
    }
  }
}
