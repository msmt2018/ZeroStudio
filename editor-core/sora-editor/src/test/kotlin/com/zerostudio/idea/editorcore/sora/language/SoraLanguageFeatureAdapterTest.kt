package com.zerostudio.idea.editorcore.sora.language

import android.os.Bundle
import io.github.rosemoe.sora.lang.Language
import io.github.rosemoe.sora.lang.analysis.AnalyzeManager
import io.github.rosemoe.sora.lang.completion.CompletionPublisher
import io.github.rosemoe.sora.lang.format.Formatter
import io.github.rosemoe.sora.lang.smartEnter.NewlineHandler
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.ContentReference
import io.github.rosemoe.sora.widget.SymbolPairMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SoraLanguageFeatureAdapterTest {

  @Test
  fun readsSingleCharacterPairsWithoutCodeEditor() {
    val adapter = SoraLanguageFeatureAdapter(TestLanguage(SymbolPairMatch.DefaultSymbolPairs()))

    assertEquals(SoraSymbolPair("(", ")"), adapter.symbolPairFor('('))
    assertEquals(SoraSymbolPair("{", "}"), adapter.symbolPairFor('{'))
    assertNull(adapter.symbolPairFor('x'))
  }

  @Test
  fun readsMultiCharacterPairsByTheirFinalCharacter() {
    val pairs = SymbolPairMatch().apply {
      putPair("->", SymbolPairMatch.SymbolPair("->", ""))
      putPair("::", SymbolPairMatch.SymbolPair("::", ""))
    }
    val adapter = SoraLanguageFeatureAdapter(TestLanguage(pairs))

    assertEquals(
      listOf(SoraSymbolPair("->", "")),
      adapter.symbolPairsEndingWith('>'),
    )
    assertEquals(
      listOf(SoraSymbolPair("::", "")),
      adapter.symbolPairsEndingWith(':'),
    )
    assertEquals(emptyList<SoraSymbolPair>(), adapter.symbolPairsEndingWith('x'))
  }

  @Test
  fun ignoresSorasExplicitEmptyNoOpPair() {
    val pairs = SymbolPairMatch().apply {
      putPair('x', SymbolPairMatch.SymbolPair.EMPTY_SYMBOL_PAIR)
    }
    val adapter = SoraLanguageFeatureAdapter(TestLanguage(pairs))

    assertNull(adapter.symbolPairFor('x'))
  }

  private class TestLanguage(
    private val pairs: SymbolPairMatch,
  ) : Language {
    override fun getAnalyzeManager(): AnalyzeManager =
      error("The editing adapter must not access the analyzer")

    override fun getInterruptionLevel(): Int = Language.INTERRUPTION_LEVEL_NONE

    override fun requireAutoComplete(
      content: ContentReference,
      position: CharPosition,
      publisher: CompletionPublisher,
      extraArguments: Bundle,
    ) {
      error("The editing adapter must not invoke completion")
    }

    override fun getIndentAdvance(
      content: ContentReference,
      line: Int,
      column: Int,
    ): Int = 0

    override fun useTab(): Boolean = false

    override fun getFormatter(): Formatter =
      error("The editing adapter must not access the formatter")

    override fun getSymbolPairs(): SymbolPairMatch = pairs

    override fun getNewlineHandlers(): Array<NewlineHandler>? = null

    override fun destroy() = Unit
  }
}
