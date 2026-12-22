package com.zerostudio.idea.editor.language.psi

/**
 * Immutable AST node whose ranges are UTF-16 offsets local to its bounded parse window.
 * Source text is owned by the parse-window lease, not copied into individual nodes.
 */
data class PsiAstNode(
  val elementType: PsiElementType,
  val range: PsiTextRange,
  val children: List<PsiAstNode> = emptyList(),
) {
  init {
    require(children.all { range.contains(it.range) }) {
      "Every child AST range must be contained by its parent range"
    }
    require(children.zipWithNext().all { (left, right) ->
      left.range.startOffset <= right.range.startOffset
    }) { "AST children must be ordered by source position" }
  }
}

data class PsiParseError(
  val range: PsiTextRange,
  val message: String,
  val code: String = "parse.error",
)

interface PsiParseBuilder : PsiBuilder {
  /** Immutable decoded source text for this parse window only. */
  val sourceWindow: CharSequence
  /** UTF-16 offsets are local to [sourceWindow], so this is always zero. */
  val windowStartOffset: Int
  val windowEndOffset: Int
  val lexer: PsiLexer
  fun error(range: PsiTextRange, message: String, code: String = "parse.error")
  fun createNode(
    type: PsiElementType,
    range: PsiTextRange,
    children: List<PsiAstNode> = emptyList(),
  ): PsiAstNode
}

fun interface PsiParser {
  fun parse(rootType: PsiElementType, builder: PsiParseBuilder): PsiAstNode
}

/** A language's complete parser construction contract. Factories must return isolated instances. */
interface PsiParserDefinition {
  val language: PsiLanguage
  val fileNodeType: PsiElementType
  val whitespaceTokens: Set<PsiElementType>
  val commentTokens: Set<PsiElementType>
  val stringLiteralTokens: Set<PsiElementType>
  fun createLexer(project: PsiProject): PsiLexer
  fun createParser(project: PsiProject): PsiParser

  fun validate() {
    require(fileNodeType.language.isSameLanguage(language)) {
      "File node type must belong to parser language ${language.id}"
    }
    val all = whitespaceTokens + commentTokens + stringLiteralTokens
    require(all.all { it.language.isSameLanguage(language) }) {
      "Token sets must contain only types from ${language.id}"
    }
  }
}
