package com.zerostudio.idea.editor.language.tree

import com.zerostudio.idea.editor.language.api.TokenKindId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParserErrorRecoveryTest {
  private val identifier = TokenKindId("test.identifier")
  private val semicolon = TokenKindId("test.semicolon")
  private val closeBrace = TokenKindId("test.close-brace")

  @Test fun panicModeStopsBeforeFirstSynchronizationToken() {
    val tokens = listOf(
      ParserRecoveryToken(identifier, SyntaxByteRange(0, 1)),
      ParserRecoveryToken(identifier, SyntaxByteRange(2, 3)),
      ParserRecoveryToken(semicolon, SyntaxByteRange(3, 4)),
      ParserRecoveryToken(closeBrace, SyntaxByteRange(5, 6)),
    )
    val decision = PanicModeParserErrorRecoveryStrategy().recover(
      ParserRecoveryInput(tokens, 0, setOf(semicolon, closeBrace)),
    )
    assertEquals(ParserRecoveryAction.SKIP_TO_SYNC, decision.action)
    assertEquals(2, decision.resumeTokenIndex)
    assertEquals(2, decision.skippedTokenCount)
    assertEquals(3L, decision.synchronizationPoint?.byteOffset)
    assertEquals(semicolon, decision.synchronizationPoint?.tokenKind)
  }

  @Test fun panicModeAbortsWhenNoSynchronizationTokenIsFoundWithinBudget() {
    val tokens = listOf(
      ParserRecoveryToken(identifier, SyntaxByteRange(0, 1)),
      ParserRecoveryToken(identifier, SyntaxByteRange(2, 3)),
      ParserRecoveryToken(identifier, SyntaxByteRange(4, 5)),
    )
    val decision = PanicModeParserErrorRecoveryStrategy().recover(
      ParserRecoveryInput(tokens, 0, setOf(semicolon), maxSkippedTokens = 2),
    )
    assertEquals(ParserRecoveryAction.ABORT_REGION, decision.action)
    assertEquals(2, decision.resumeTokenIndex)
    assertEquals(2, decision.skippedTokenCount)
    assertNull(decision.synchronizationPoint)
  }

  @Test fun synchronizationTokenAtStartRequiresNoSkippedTokens() {
    val tokens = listOf(ParserRecoveryToken(closeBrace, SyntaxByteRange(8, 9)))
    val decision = PanicModeParserErrorRecoveryStrategy().recover(
      ParserRecoveryInput(tokens, 0, setOf(closeBrace)),
    )
    assertEquals(ParserRecoveryAction.SKIP_TO_SYNC, decision.action)
    assertEquals(0, decision.skippedTokenCount)
    assertEquals(0, decision.resumeTokenIndex)
  }
}
