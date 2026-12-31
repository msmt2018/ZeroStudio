package com.qiplat.sweetline

internal object NativeBufferParser {
    fun packLineEdits(edits: List<LineEdit>): IntArray {
        if (edits.isEmpty()) {
            return IntArray(0)
        }
        val packed = IntArray(edits.size * 3)
        for (i in edits.indices) {
            val edit = edits[i]
            val base = i * 3
            packed[base] = edit.startLine
            packed[base + 1] = edit.oldEndLine
            packed[base + 2] = edit.newEndLine
        }
        return packed
    }

    fun readLineEdit(buffer: IntArray?): LineEdit {
        if (buffer == null || buffer.size < 3) {
            return LineEdit(0, 0, 0)
        }
        return LineEdit(buffer[0], buffer[1], buffer[2])
    }

    fun readHighlightResult(buffer: IntArray?, defaultUnit: ColumnUnit = ColumnUnit.UTF16_CODE_UNITS): HighlightResult {
        if (buffer == null || buffer.size < 8) {
            return HighlightResult.empty(defaultUnit)
        }
        val startLine = buffer[0]
        val totalLineCount = buffer[1]
        val exactFrontierLine = buffer[2]
        val columnUnit = ColumnUnit.fromValue(buffer[3])
        val status = AdvanceStatus.fromValue(buffer[4])
        val isApproximate = buffer[5] != 0
        val lineCount = buffer[6].coerceAtLeast(0)
        val tokenCount = buffer[7].coerceAtLeast(0)
        val required = 8L + lineCount.toLong() * 4L + tokenCount.toLong() * 4L
        if (required > buffer.size) {
            return HighlightResult.empty(columnUnit)
        }

        var idx = 8
        val lines = ArrayList<LineEntry>(lineCount)
        repeat(lineCount) {
            lines += LineEntry(buffer[idx], buffer[idx + 1], buffer[idx + 2], buffer[idx + 3])
            idx += 4
        }
        val tokens = ArrayList<Token>(tokenCount)
        repeat(tokenCount) {
            tokens += Token(buffer[idx], buffer[idx + 1], buffer[idx + 2], buffer[idx + 3])
            idx += 4
        }
        return HighlightResult(
            startLine = startLine,
            totalLineCount = totalLineCount,
            exactFrontierLine = exactFrontierLine,
            columnUnit = columnUnit,
            status = status,
            isApproximate = isApproximate,
            lines = lines,
            tokens = tokens,
        )
    }

    fun readLineAnalyzeResult(buffer: IntArray?): LineAnalyzeResult {
        if (buffer == null || buffer.size < 3) {
            return LineAnalyzeResult.empty()
        }
        val endState = buffer[0]
        val isTruncated = buffer[1] != 0
        val tokenCount = buffer[2].coerceAtLeast(0)
        if (3L + tokenCount.toLong() * 4L > buffer.size) {
            return LineAnalyzeResult(emptyList(), endState, isTruncated)
        }
        val tokens = ArrayList<Token>(tokenCount)
        var idx = 3
        repeat(tokenCount) {
            tokens += Token(buffer[idx], buffer[idx + 1], buffer[idx + 2], buffer[idx + 3])
            idx += 4
        }
        return LineAnalyzeResult(tokens, endState, isTruncated)
    }

    fun readEditResult(buffer: IntArray?): EditResult {
        if (buffer == null || buffer.size < 4) {
            return EditResult()
        }
        return EditResult(buffer[0] != 0, buffer[1], buffer[2], buffer[3])
    }

    fun readAdvanceResult(buffer: IntArray?): AdvanceResult {
        if (buffer == null || buffer.size < 6) {
            return AdvanceResult()
        }
        return AdvanceResult(
            status = AdvanceStatus.fromValue(buffer[0]),
            exactFrontierLine = buffer[1],
            processedLines = buffer[2],
            hasStateChange = buffer[3] != 0,
            changedStartLine = buffer[4],
            changedLineCount = buffer[5],
        )
    }

    fun readBracketMatch(buffer: IntArray?): BracketMatch? {
        if (buffer == null || buffer.size < 6) {
            return null
        }
        val selfLine = buffer[0]
        val selfCol = buffer[1]
        val selfLen = buffer[2]
        val partnerLine = buffer[3]
        val partnerCol = buffer[4]
        val partnerLen = buffer[5]
        return BracketMatch(
            self = TextRange(selfLine, selfCol, selfLine, selfCol + selfLen),
            partner = TextRange(partnerLine, partnerCol, partnerLine, partnerCol + partnerLen),
        )
    }

    fun readStylePalette(buffer: IntArray?): StylePalette? {
        if (buffer == null || buffer.size < 2) {
            return null
        }
        val hasInlineStyles = buffer[0] != 0
        val count = buffer[1].coerceAtLeast(0)
        if (!hasInlineStyles) {
            return StylePalette(emptyList(), false)
        }
        if (2L + count.toLong() * 3L > buffer.size) {
            return StylePalette(emptyList(), true)
        }
        val styles = ArrayList<Style>(count)
        var idx = 2
        repeat(count) {
            styles += Style(buffer[idx], buffer[idx + 1], buffer[idx + 2])
            idx += 3
        }
        return StylePalette(styles, true)
    }

    fun readIndentGuideResult(buffer: IntArray?): IndentGuideResult {
        if (buffer == null || buffer.size < 4) {
            return IndentGuideResult.empty()
        }
        return readIndentGuideResult(buffer.size) { idx -> buffer[idx] }
    }

    fun readIndentGuideResult(length: Int, read: (Int) -> Int): IndentGuideResult {
        if (length < 4) {
            return IndentGuideResult.empty()
        }
        val guideCount = read(0).coerceAtLeast(0)
        val lineStateCount = read(1).coerceAtLeast(0)
        val startLine = read(2)
        val totalLineCount = read(3)

        var idx = 4
        val guideLines = ArrayList<IndentGuideLine>(guideCount)
        repeat(guideCount) {
            if (idx + 8 > length) {
                return@repeat
            }
            val column = read(idx++)
            val guideStartLine = read(idx++)
            val guideEndLine = read(idx++)
            val nestingLevel = read(idx++)
            val scopeRuleId = read(idx++)
            val continuesBefore = read(idx++) != 0
            val continuesAfter = read(idx++) != 0
            val branchCount = read(idx++).coerceAtLeast(0)
            val branches = ArrayList<BranchPoint>(branchCount)
            repeat(branchCount) {
                if (idx + 2 > length) {
                    return@repeat
                }
                val branchLine = read(idx++)
                val branchCol = read(idx++)
                branches += BranchPoint(branchLine, branchCol)
            }
            guideLines += IndentGuideLine(
                column = column,
                startLine = guideStartLine,
                endLine = guideEndLine,
                nestingLevel = nestingLevel,
                scopeRuleId = scopeRuleId,
                continuesBefore = continuesBefore,
                continuesAfter = continuesAfter,
                branches = branches,
            )
        }

        val lineStates = ArrayList<LineScopeState>(lineStateCount)
        repeat(lineStateCount) {
            if (idx + 4 > length) {
                return@repeat
            }
            val nestingLevel = read(idx++)
            val scopeState = ScopeState.fromValue(read(idx++))
            val scopeColumn = read(idx++)
            val indentLevel = read(idx++)
            lineStates += LineScopeState(nestingLevel, scopeState, scopeColumn, indentLevel)
        }
        return IndentGuideResult(startLine, totalLineCount, guideLines, lineStates)
    }

    fun readBracketResult(buffer: IntArray?): BracketResult {
        if (buffer == null || buffer.size < 4) {
            return BracketResult.empty()
        }
        return readBracketResult(buffer.size) { idx -> buffer[idx] }
    }

    fun readBracketResult(length: Int, read: (Int) -> Int): BracketResult {
        if (length < 4) {
            return BracketResult.empty()
        }
        val startLine = read(0)
        val totalLineCount = read(1)
        val visibleLineCount = read(2).coerceAtLeast(0)
        val tokenStride = read(3)
        if (tokenStride < 8) {
            return BracketResult(startLine, totalLineCount, emptyList())
        }

        var idx = 4
        val lines = ArrayList<LineBrackets>(visibleLineCount)
        for (i in 0 until visibleLineCount) {
            if (idx >= length) {
                break
            }
            val line = startLine + i
            val tokenCount = read(idx++).coerceAtLeast(0)
            val tokens = ArrayList<BracketToken>(tokenCount)
            for (t in 0 until tokenCount) {
                if (idx + tokenStride > length) {
                    break
                }
                val startCol = read(idx)
                val endCol = read(idx + 1)
                val depth = read(idx + 2)
                val kind = BracketKind.fromValue(read(idx + 3))
                val state = BracketMatchState.fromValue(read(idx + 4))
                val partnerLine = read(idx + 5)
                val partnerStartCol = read(idx + 6)
                val partnerEndCol = read(idx + 7)
                idx += tokenStride

                val range = TextRange(line, startCol, line, endCol)
                val partnerRange = if (state == BracketMatchState.MATCHED) {
                    TextRange(partnerLine, partnerStartCol, partnerLine, partnerEndCol)
                } else {
                    null
                }
                tokens += BracketToken(range, depth, kind, state, partnerRange)
            }
            lines += LineBrackets(tokens)
        }
        return BracketResult(startLine, totalLineCount, lines)
    }
}
