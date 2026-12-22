package com.zerostudio.idea.editor.language.psi

/**
 * Stateful lexer over a caller-owned bounded text window. Offsets are UTF-16 indices local to
 * the supplied CharSequence. Implementations must not retain the input after the parse lease ends.
 */
interface PsiLexer {
  val tokenType: PsiElementType?
  val tokenStart: Int
  val tokenEnd: Int
  val state: Int

  fun start(buffer: CharSequence, startOffset: Int = 0, endOffset: Int = buffer.length, initialState: Int = 0)
  fun advance()
}

/** Optional reset contract for reusable lexer instances held by parser definitions. */
interface ResettablePsiLexer : PsiLexer {
  fun reset()
}
