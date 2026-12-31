#if os(iOS)
import SweetLineCoreIOS
#elseif os(macOS)
import SweetLineCoreMacOS
#endif

internal enum NativeBufferParser {
    static func withUTF8Bytes<R>(_ string: String, _ body: (UnsafePointer<CChar>?, Int) throws -> R) rethrows -> R {
        var copy = string
        return try copy.withUTF8 { buffer in
            guard !buffer.isEmpty, let base = buffer.baseAddress else {
                return try body(nil, 0)
            }
            return try base.withMemoryRebound(to: CChar.self, capacity: buffer.count) { cPtr in
                try body(cPtr, buffer.count)
            }
        }
    }

    static func withNativeBudget<R>(_ budget: Budget?, _ body: (UnsafePointer<sl_budget_t>?) throws -> R) rethrows -> R {
        guard let budget else {
            return try body(nil)
        }
        return try withExtendedLifetime(budget.cancelToken) {
            var native = sl_budget_t(
                max_lines: budget.maxLines,
                max_bytes: budget.maxBytes,
                max_microseconds: budget.maxMicroseconds,
                cancel_flag: budget.cancelToken?.rawPointer
            )
            return try withUnsafePointer(to: &native) { ptr in
                try body(ptr)
            }
        }
    }

    static func buildHighlightResult(
        out: sl_highlight_out_t,
        lineBuffer: [sl_line_entry_t],
        tokenBuffer: [sl_token_t],
        columnUnit: ColumnUnit
    ) -> HighlightResult {
        let lineCount = Int(out.lines_count)
        let tokenCount = Int(out.tokens_count)

        var lines: [LineEntry] = []
        lines.reserveCapacity(lineCount)
        for index in 0..<lineCount {
            let entry = lineBuffer[index]
            lines.append(LineEntry(
                tokenOffset: entry.token_offset,
                tokenCount: entry.token_count,
                endState: entry.end_state,
                flags: entry.flags
            ))
        }

        var tokens: [Token] = []
        tokens.reserveCapacity(tokenCount)
        for index in 0..<tokenCount {
            let token = tokenBuffer[index]
            tokens.append(Token(
                start: token.start,
                length: token.length,
                styleId: token.style_id,
                flags: token.flags
            ))
        }

        return HighlightResult(
            startLine: out.start_line,
            totalLineCount: out.total_line_count,
            exactFrontierLine: out.exact_frontier_line,
            columnUnit: columnUnit,
            status: AdvanceStatus(nativeValue: out.status),
            isApproximate: out.is_approximate,
            lines: lines,
            tokens: tokens
        )
    }

    static func readIndentGuideResult(_ buffer: [Int32], count: Int) throws -> IndentGuideResult {
        guard count >= 4, count <= buffer.count else {
            throw SweetLineError.invalidNativeBuffer("Indent guide buffer header is truncated (\(count) ints).")
        }

        let guideCount = Int(buffer[0])
        let lineStateCount = Int(buffer[1])
        let startLine = UInt32(bitPattern: buffer[2])
        let totalLineCount = UInt32(bitPattern: buffer[3])
        guard guideCount >= 0, lineStateCount >= 0 else {
            throw SweetLineError.invalidNativeBuffer("Indent guide buffer has negative counts.")
        }

        var index = 4
        var guideLines: [IndentGuideLine] = []
        guideLines.reserveCapacity(guideCount)

        for _ in 0..<guideCount {
            guard index + 8 <= count else {
                throw SweetLineError.invalidNativeBuffer("Indent guide record is truncated.")
            }
            let column = buffer[index]
            let guideStartLine = buffer[index + 1]
            let guideEndLine = buffer[index + 2]
            let nestingLevel = buffer[index + 3]
            let scopeRuleId = buffer[index + 4]
            let continuesBefore = buffer[index + 5] != 0
            let continuesAfter = buffer[index + 6] != 0
            let branchCount = Int(buffer[index + 7])
            index += 8

            guard branchCount >= 0, index + branchCount * 2 <= count else {
                throw SweetLineError.invalidNativeBuffer("Indent guide branch payload is truncated.")
            }
            var branches: [BranchPoint] = []
            branches.reserveCapacity(branchCount)
            for _ in 0..<branchCount {
                branches.append(BranchPoint(line: buffer[index], column: buffer[index + 1]))
                index += 2
            }

            guideLines.append(IndentGuideLine(
                column: column,
                startLine: guideStartLine,
                endLine: guideEndLine,
                nestingLevel: nestingLevel,
                scopeRuleId: scopeRuleId,
                continuesBefore: continuesBefore,
                continuesAfter: continuesAfter,
                branches: branches
            ))
        }

        guard index + lineStateCount * 4 <= count else {
            throw SweetLineError.invalidNativeBuffer("Indent guide line state payload is truncated.")
        }
        var lineStates: [LineScopeState] = []
        lineStates.reserveCapacity(lineStateCount)
        for _ in 0..<lineStateCount {
            lineStates.append(LineScopeState(
                nestingLevel: buffer[index],
                scopeState: ScopeState(nativeValue: buffer[index + 1]),
                scopeColumn: buffer[index + 2],
                indentLevel: buffer[index + 3]
            ))
            index += 4
        }

        return IndentGuideResult(
            startLine: startLine,
            totalLineCount: totalLineCount,
            guideLines: guideLines,
            lineStates: lineStates
        )
    }

    static func readBracketResult(_ buffer: [Int32], count: Int) throws -> BracketResult {
        guard count >= 4, count <= buffer.count else {
            throw SweetLineError.invalidNativeBuffer("Bracket pairs buffer header is truncated (\(count) ints).")
        }

        let startLine = UInt32(bitPattern: buffer[0])
        let totalLineCount = UInt32(bitPattern: buffer[1])
        let visibleLineCount = Int(buffer[2])
        let tokenStride = Int(buffer[3])
        guard visibleLineCount >= 0, tokenStride >= 8 else {
            throw SweetLineError.invalidNativeBuffer("Bracket pairs buffer has invalid header metadata.")
        }

        var index = 4
        var lines: [LineBrackets] = []
        lines.reserveCapacity(visibleLineCount)

        for offset in 0..<visibleLineCount {
            guard index < count else {
                throw SweetLineError.invalidNativeBuffer("Bracket pairs line header is truncated.")
            }
            let tokenCount = Int(buffer[index])
            index += 1
            guard tokenCount >= 0, index + tokenCount * tokenStride <= count else {
                throw SweetLineError.invalidNativeBuffer("Bracket pairs token payload is truncated.")
            }

            let lineNumber = startLine + UInt32(offset)
            var tokens: [BracketToken] = []
            tokens.reserveCapacity(tokenCount)

            for _ in 0..<tokenCount {
                let startCol = UInt32(bitPattern: buffer[index])
                let endCol = UInt32(bitPattern: buffer[index + 1])
                let depth = buffer[index + 2]
                let kind = BracketKind(nativeValue: buffer[index + 3])
                let state = BracketMatchState(nativeValue: buffer[index + 4])
                let partnerLine = UInt32(bitPattern: buffer[index + 5])
                let partnerStartCol = UInt32(bitPattern: buffer[index + 6])
                let partnerEndCol = UInt32(bitPattern: buffer[index + 7])
                index += tokenStride

                let range = TextRange(
                    start: TextPosition(line: lineNumber, column: startCol),
                    end: TextPosition(line: lineNumber, column: endCol)
                )
                let partnerRange: TextRange?
                if state == .matched {
                    partnerRange = TextRange(
                        start: TextPosition(line: partnerLine, column: partnerStartCol),
                        end: TextPosition(line: partnerLine, column: partnerEndCol)
                    )
                } else {
                    partnerRange = nil
                }

                tokens.append(BracketToken(
                    range: range,
                    partnerRange: partnerRange,
                    depth: depth,
                    kind: kind,
                    state: state
                ))
            }

            lines.append(LineBrackets(tokens: tokens))
        }

        return BracketResult(startLine: startLine, totalLineCount: totalLineCount, lines: lines)
    }
}
