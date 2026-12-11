package com.zerostudio.idea.editorcore.sora.language

import android.os.Bundle
import com.zerostudio.idea.editor.api.language.EditorNewlineEdit
import com.zerostudio.idea.editor.api.language.EditorSymbolPair
import io.github.rosemoe.sora.lang.Language
import io.github.rosemoe.sora.lang.analysis.AnalyzeManager
import io.github.rosemoe.sora.lang.completion.CompletionPublisher
import io.github.rosemoe.sora.lang.format.Formatter
import io.github.rosemoe.sora.lang.smartEnter.NewlineHandleResult
import io.github.rosemoe.sora.lang.smartEnter.NewlineHandler
import io.github.rosemoe.sora.lang.styling.Styles
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.ContentReference
import io.github.rosemoe.sora.widget.SymbolPairMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SoraLanguageFeatureAdapterTest {

  @Test
  fun readsSingleCharacterPairsWithoutCodeEditor() {
    val adapter = SoraLanguageFeatureAdapter(TestLanguage(SymbolPairMatch.DefaultSymbolPairs()))

    assertEquals(EditorSymbolPair("(", ")"), adapter.symbolPairFor('('))
    assertEquals(EditorSymbolPair("{", "}"), adapter.symbolPairFor('{'))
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
      listOf(EditorSymbolPair("->", "")),
      adapter.symbolPairsEndingWith('>'),
    )
    assertEquals(
      listOf(EditorSymbolPair("::", "")),
      adapter.symbolPairsEndingWith(':'),
    )
    assertEquals(emptyList<EditorSymbolPair>(), adapter.symbolPairsEndingWith('x'))
  }

  @Test
  fun ignoresSorasExplicitEmptyNoOpPair() {
    val pairs = SymbolPairMatch().apply {
      putPair('x', SymbolPairMatch.SymbolPair.EMPTY_SYMBOL_PAIR)
    }
    val adapter = SoraLanguageFeatureAdapter(TestLanguage(pairs))

    assertNull(adapter.symbolPairFor('x'))
  }

  @Test
  fun delegatesIndentationToLanguageWithoutOpeningAnalyzer() {
    val adapter = SoraLanguageFeatureAdapter(
      TestLanguage(SymbolPairMatch(), indentationDelta = 2, tabPreferred = true),
    )

    assertEquals(2, adapter.indentationAdvance(Content("  value"), line = 0, column = 2))
    assertEquals(true, adapter.usesTabs)
  }

  @Test
  fun resolvesNewlineHandlerAgainstOnlyTheProvidedWindow() {
    val adapter = SoraLanguageFeatureAdapter(
      TestLanguage(
        pairs = SymbolPairMatch(),
        newlineHandlers = arrayOf(FixedNewlineHandler()),
      ),
    )

    val result = adapter.newlineEdit(windowText = "abc", cursorUtf16 = 1, tabSize = 4)

    assertEquals(EditorNewlineEdit("\n  ", cursorUtf16Offset = 2), result)
  }

  @Test
  fun rejectsOversizedWindowsAndSurrogateSplitCursors() {
    val boundedAdapter = SoraLanguageFeatureAdapter(
      TestLanguage(SymbolPairMatch()),
      maxWindowChars = 2,
    )
    val standardAdapter = SoraLanguageFeatureAdapter(TestLanguage(SymbolPairMatch()))

    assertIllegalArgument { boundedAdapter.newlineEdit("abc", cursorUtf16 = 1, tabSize = 4) }
    assertIllegalArgument { standardAdapter.newlineEdit("a😀", cursorUtf16 = 2, tabSize = 4) }
  }

  private class FixedNewlineHandler : NewlineHandler {
    override fun matchesRequirement(
      text: Content,
      position: CharPosition,
      style: Styles?,
    ): Boolean = true

    override fun handleNewline(
      text: Content,
      position: CharPosition,
      style: Styles?,
      tabSize: Int,
    ): NewlineHandleResult = NewlineHandleResult("\n  ", 1)
  }

  private class TestLanguage(
    private val pairs: SymbolPairMatch,
    private val indentationDelta: Int = 0,
    private val tabPreferred: Boolean = false,
    private val newlineHandlers: Array<NewlineHandler>? = null,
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
    ): Int = indentationDelta

    override fun useTab(): Boolean = tabPreferred

    override fun getFormatter(): Formatter =
      error("The editing adapter must not access the formatter")

    override fun getSymbolPairs(): SymbolPairMatch = pairs

    override fun getNewlineHandlers(): Array<NewlineHandler>? = newlineHandlers

    override fun destroy() = Unit
  }

  private inline fun assertIllegalArgument(block: () -> Unit) {
    try {
      block()
      throw AssertionError("Expected IllegalArgumentException")
    } catch (_: IllegalArgumentException) {
      // Expected.
    }
  }
}
