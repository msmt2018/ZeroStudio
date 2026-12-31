package com.qiplat.sweetline

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SweetLineJvmSmokeTest {
    private val sampleSyntaxJson = """
        {
          "name": "mini",
          "fileSuffixes": [".mini"],
          "styles": [
            { "name": "keyword", "foreground": "#FF569CD6", "tags": ["bold"] },
            { "name": "string", "foreground": "#FFBD63C5" },
            { "name": "comment", "foreground": "#FF60AE6F", "tags": ["italic"] }
          ],
          "states": {
            "default": [
              { "pattern": "\\b(?:fun|val|return|if|else)\\b", "style": "keyword" },
              { "pattern": "\"(?:[^\"\\\\]|\\\\.)*\"", "style": "string" },
              { "pattern": "/\\*", "style": "comment", "state": "blockComment" },
              { "pattern": "//.*", "style": "comment" }
            ],
            "blockComment": [
              { "pattern": "\\*/", "style": "comment", "state": "default" },
              { "pattern": "[^*]+|\\*", "style": "comment" }
            ]
          },
          "scopeRules": {
            "rules": [
              { "kind": "delimiter", "start": "{", "end": "}", "branches": ["else"] }
            ]
          },
          "bracketRules": {
            "pairs": [
              { "start": "(", "end": ")" },
              { "start": "{", "end": "}" }
            ]
          }
        }
    """.trimIndent()

    private class MutableLineSource(initialLines: List<String>) : LineSource {
        val lines = initialLines.toMutableList()
        override fun lineCount(): Int = lines.size
        override fun readLine(line: Int): String? = lines.getOrNull(line)
    }

    @Test
    fun engineStatelessAndStyles() {
        Engine().use { engine ->
            engine.defineMacro("DESKTOP")
            engine.undefineMacro("DESKTOP")
            engine.registerStyle("keyword", 1)
            engine.registerStyle("string", 2)
            engine.registerStyle("comment", 3)
            assertEquals("keyword", engine.styleName(1))

            engine.compileJson(sampleSyntaxJson, inlineStyle = false)

            val code = "fun greet() {\n    val msg = \"hi\"\n    return msg\n}"
            val result = engine.highlightText("mini", code)
            assertEquals(4, result.lines.size)
            assertTrue(result.spanCount > 0)
            assertEquals(ColumnUnit.UTF16_CODE_UNITS, result.columnUnit)
            assertEquals(AdvanceStatus.COMPLETE, result.status)

            val line0Tokens = result.tokensOfLine(0)
            assertEquals(1, line0Tokens.first().styleId)
            assertEquals(0, line0Tokens.first().start)
            assertEquals(3, line0Tokens.first().length)

            val firstLine = engine.analyzeLine("test.mini", "/* open comment", startState = 0)
            assertTrue(firstLine.endState != 0)
            val secondLine = engine.analyzeLine("test.mini", "still comment */ fun x", startState = firstLine.endState)
            assertEquals(0, secondLine.endState)
            assertTrue(secondLine.tokens.any { it.styleId == 1 })

            val guides = engine.analyzeIndentGuides("mini", code, tabSize = 4)
            assertEquals(4, guides.totalLineCount)
            assertTrue(guides.guideLines.isNotEmpty())
            assertEquals(4, guides.lineStates.size)

            val brackets = engine.analyzeBracketPairs("mini", code)
            assertEquals(4, brackets.totalLineCount)
            val openBrace = brackets.lines[0].tokens.firstOrNull { it.kind == BracketKind.OPEN && it.range.start.column == 12 }
            assertNotNull(openBrace)
            assertEquals(BracketMatchState.MATCHED, openBrace.matchState)
            assertEquals(Position(3, 0), openBrace.partnerRange?.start)

            assertTrue(engine.highlightText("nonexistent", code).lines.isEmpty())
            assertNull(engine.getPalette("nonexistent"))
        }
    }

    @Test
    fun inlineStylePalette() {
        Engine().use { engine ->
            engine.compileJson(sampleSyntaxJson, inlineStyle = true)
            val palette = engine.getPalette("mini")
            assertNotNull(palette)
            assertTrue(palette.hasInlineStyles)
            assertTrue(palette.styles.size >= 4)

            val result = engine.highlightText("mini", "fun x = \"ok\"")
            val keywordToken = result.tokensOfLine(0).first()
            val keywordStyle = palette.style(keywordToken.styleId)
            assertEquals(0xFF569CD6u.toInt(), keywordStyle.foreground)
            assertTrue(keywordStyle.isBold)
            assertFalse(keywordStyle.isItalic)
        }
    }

    @Test
    fun syntaxCompileErrorIsThrown() {
        Engine().use { engine ->
            val invalidJsonErr = assertFailsWith<SyntaxCompileError> {
                engine.compileJson("{ not valid json")
            }
            assertEquals(SyntaxCompileError.ERR_JSON_INVALID, invalidJsonErr.errorCode)
            assertTrue(!invalidJsonErr.message.isNullOrBlank())

            val missingFileErr = assertFailsWith<SyntaxCompileError> {
                engine.compileFile("/nonexistent/sweetline-missing-syntax.json")
            }
            assertEquals(SyntaxCompileError.ERR_FILE_NOT_EXISTS, missingFileErr.errorCode)
        }
    }

    @Test
    fun documentAndDocumentAnalyzerWithUtf16Emoji() {
        Engine().use { engine ->
            engine.registerStyle("keyword", 1)
            engine.registerStyle("string", 2)
            engine.registerStyle("comment", 3)
            engine.compileJson(sampleSyntaxJson)

            val line0 = "val s = \"😀\" // end"
            val initial = "$line0\nfun main() {\n    return s\n}"
            Document("sample.mini", initial).use { doc ->
                assertEquals("sample.mini", doc.uri)
                assertEquals(4, doc.lineCount)
                assertEquals(line0, doc.lineText(0))
                assertEquals(initial, doc.getText())
                assertEquals("", doc.lineText(99))

                engine.createDocumentAnalyzer(doc).use { analyzer ->
                    assertNotNull(analyzer)
                    assertEquals(doc, analyzer.document)

                    val hl = analyzer.analyze()
                    assertEquals(4, hl.lines.size)
                    val line0Tokens = hl.tokensOfLine(0)
                    val stringTok = assertNotNull(
                        line0Tokens.firstOrNull { it.styleId == 2 },
                        "Expected string token (styleId=2) in $line0Tokens (all tokens=${hl.tokens}, lines=${hl.lines})",
                    )
                    assertEquals("\"😀\"", line0.substring(stringTok.start, stringTok.end))
                    val commentTok = assertNotNull(
                        line0Tokens.firstOrNull { it.styleId == 3 },
                        "Expected comment token (styleId=3) in $line0Tokens",
                    )
                    assertEquals("// end", line0.substring(commentTok.start, commentTok.end))

                    val match = analyzer.findMatchingBracket(1, 11)
                    assertNotNull(match)
                    assertEquals(TextRange(1, 11, 1, 12), match.self)
                    assertEquals(TextRange(3, 0, 3, 1), match.partner)

                    val patched = analyzer.patchAndAnalyze(
                        range = TextRange(2, 4, 2, 10),
                        newText = "val y = 1\n    return",
                    )
                    assertEquals(5, patched.totalLineCount)
                    assertEquals(5, doc.lineCount)

                    val slice = analyzer.analyzeRange(LineRange(1, 3))
                    assertEquals(1, slice.startLine)
                    assertEquals(3, slice.lines.size)

                    val patchedSlice = analyzer.patchAndAnalyzeRange(
                        range = TextRange(0, 0, 0, 3),
                        newText = "fun",
                        visibleRange = LineRange(0, 2),
                    )
                    assertEquals(0, patchedSlice.startLine)
                    assertEquals(2, patchedSlice.lines.size)
                    assertTrue(doc.lineText(0).startsWith("fun s ="))

                    val guides = analyzer.analyzeIndentGuides(LineRange(0, doc.lineCount))
                    assertTrue(guides.guideLines.isNotEmpty())

                    val brackets = analyzer.analyzeBracketPairs(LineRange(0, doc.lineCount))
                    assertEquals(doc.lineCount, brackets.lines.size)

                    // Borrowed core analyzer close should be a safe no-op.
                    analyzer.core.close()
                    assertTrue(analyzer.core.highlightFrontier > 0)
                }

                doc.setText("return 1")
                assertEquals(1, doc.lineCount)
                assertEquals("return 1", doc.getText())
            }
        }
    }

    @Test
    fun incrementalAnalyzerWithLineSourceBudgetAndCancelToken() {
        Engine().use { engine ->
            engine.registerStyle("keyword", 1)
            engine.registerStyle("string", 2)
            engine.registerStyle("comment", 3)
            engine.compileJson(sampleSyntaxJson)

            val lines = buildList {
                add("fun work() {")
                repeat(120) { idx -> add("    val v$idx = \"item_$idx\"") }
                add("    return v0")
                add("}")
            }
            val source = MutableLineSource(lines)
            val lastLine = lines.lastIndex

            engine.createAnalyzer("work.mini", source, AnalyzerConfig(tabSize = 4, approximateLookback = 4)).use { analyzer ->
                assertNotNull(analyzer)
                assertEquals(0, analyzer.highlightFrontier)

                val step1 = analyzer.advanceHighlight(targetLine = lastLine, budget = Budget.ofLines(10))
                assertEquals(AdvanceStatus.BUDGET_EXCEEDED, step1.status)
                assertTrue(step1.processedLines in 1..10)
                assertEquals(step1.exactFrontierLine, analyzer.highlightFrontier)

                val approx = analyzer.queryHighlight(startLine = 90, lineCount = 5, mode = HighlightMode.APPROXIMATE)
                assertEquals(90, approx.startLine)
                assertEquals(5, approx.lines.size)
                assertTrue(approx.isApproximate, "Expected approximate highlight at line 90 with frontier=${approx.exactFrontierLine}")

                CancelToken().use { token ->
                    assertFalse(token.isCancelled())
                    token.cancel()
                    assertTrue(token.isCancelled())
                    val cancelled = analyzer.advanceHighlight(targetLine = lastLine, budget = Budget.ofCancelToken(token))
                    assertEquals(AdvanceStatus.CANCELLED, cancelled.status)

                    token.reset()
                    assertFalse(token.isCancelled())
                    val completed = analyzer.advanceHighlight(targetLine = lastLine, budget = Budget.ofCancelToken(token))
                    assertEquals(AdvanceStatus.COMPLETE, completed.status)
                    assertEquals(source.lineCount(), analyzer.highlightFrontier)
                }

                val structDone = analyzer.advanceStructure(targetLine = lastLine)
                assertEquals(AdvanceStatus.COMPLETE, structDone.status)
                assertEquals(source.lineCount(), analyzer.structureFrontier)

                val match = analyzer.findMatchingBracket(0, 11)
                assertNotNull(match)
                assertEquals(Position(lastLine, 0), match.partner.start)

                source.lines[2] = "    /* comment"
                val editRes = analyzer.applyEdit(LineEdit(2, 2, 2))
                assertTrue(editRes.dirtyLineCount >= 1)
                val rehighlighted = analyzer.queryHighlight(startLine = 2, lineCount = 3, mode = HighlightMode.EXACT)
                assertEquals(3, rehighlighted.lines.size)
                assertEquals(3, rehighlighted.tokensOfLine(1).first().styleId)
            }

            engine.createAnalyzerBySyntax("mini", source).use { bySyntax ->
                assertNotNull(bySyntax)
                val hl = bySyntax.queryHighlight(0, 2, mode = HighlightMode.EXACT)
                assertEquals(2, hl.lines.size)
            }
        }
    }
}
