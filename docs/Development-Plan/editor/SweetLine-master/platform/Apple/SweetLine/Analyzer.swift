#if os(iOS)
import SweetLineCoreIOS
#elseif os(macOS)
import SweetLineCoreMacOS
#endif

/// Core incremental document analyzer bound to a compiled syntax and a `LineSource` or `Document`.
/// Reuses internal native transfer buffers across queries to avoid per-frame reallocations.
public final class Analyzer {
    private var handle: sl_analyzer_t?
    private var lineSourceBridge: LineSourceBridge?
    private var lineEntryBuffer: [sl_line_entry_t] = []
    private var tokenBuffer: [sl_token_t] = []
    private var intBuffer: [Int32] = []

    internal init(handle: sl_analyzer_t, lineSourceBridge: LineSourceBridge?) {
        self.handle = handle
        self.lineSourceBridge = lineSourceBridge
    }

    deinit {
        close()
    }

    /// Exclusive line index through which exact lexical states are currently valid.
    public var highlightFrontier: UInt32 {
        guard let handle else { return 0 }
        return sl_analyzer_highlight_frontier(handle)
    }

    /// Exclusive line index through which the structural Dyck B-Tree is currently valid.
    public var structureFrontier: UInt32 {
        guard let handle else { return 0 }
        return sl_analyzer_structure_frontier(handle)
    }

    /// Applies a single line-topology edit after the host has updated its `LineSource`.
    /// Passing `nil` for `localBudget` uses the default short local convergence budget (`{16, 0, 150}`).
    @discardableResult
    public func applyEdit(_ edit: LineEdit, localBudget: Budget? = nil) throws -> EditResult {
        try applyEdits([edit], localBudget: localBudget)
    }

    /// Applies a batch of line-topology edits after the host has updated its `LineSource`.
    /// Passing `nil` for `localBudget` uses the default short local convergence budget (`{16, 0, 150}`).
    @discardableResult
    public func applyEdits(_ edits: [LineEdit], localBudget: Budget? = nil) throws -> EditResult {
        let handle = try nativeHandle()
        let nativeEdits = edits.map(\.nativeValue)
        var nativeResult = sl_edit_result_t()

        let status = nativeEdits.withUnsafeBufferPointer { editsPtr in
            NativeBufferParser.withNativeBudget(localBudget) { budgetPtr in
                sl_analyzer_apply_edits(handle, editsPtr.baseAddress, editsPtr.count, budgetPtr, &nativeResult)
            }
        }
        try NativeErrorBridge.throwIfError(status, action: "apply edits")

        return EditResult(
            converged: nativeResult.converged,
            dirtyStartLine: nativeResult.dirty_start_line,
            dirtyLineCount: nativeResult.dirty_line_count,
            exactFrontierLine: nativeResult.exact_frontier_line
        )
    }

    /// Incrementally advances the exact lexical state frontier through `targetLine` (inclusive) within `budget`.
    @discardableResult
    public func advanceHighlight(targetLine: UInt32, budget: Budget = .unlimited) throws -> AdvanceResult {
        let handle = try nativeHandle()
        var nativeResult = sl_advance_result_t()
        let status = NativeBufferParser.withNativeBudget(budget) { budgetPtr in
            sl_analyzer_advance_highlight(handle, targetLine, budgetPtr, &nativeResult)
        }
        try NativeErrorBridge.throwIfError(status, action: "advance highlight")
        return Self.makeAdvanceResult(nativeResult)
    }

    /// Incrementally advances the structural Dyck B-Tree through `targetLine` (inclusive) within `budget`.
    @discardableResult
    public func advanceStructure(targetLine: UInt32, budget: Budget = .unlimited) throws -> AdvanceResult {
        let handle = try nativeHandle()
        var nativeResult = sl_advance_result_t()
        let status = NativeBufferParser.withNativeBudget(budget) { budgetPtr in
            sl_analyzer_advance_structure(handle, targetLine, budgetPtr, &nativeResult)
        }
        try NativeErrorBridge.throwIfError(status, action: "advance structure")
        return Self.makeAdvanceResult(nativeResult)
    }

    /// Queries highlight tokens for `[startLine, startLine + lineCount)`.
    public func queryHighlight(
        startLine: UInt32,
        lineCount: UInt32,
        columnUnit: ColumnUnit = .utf16CodeUnits,
        mode: HighlightMode = .approximate,
        budget: Budget = .unlimited
    ) throws -> HighlightResult {
        let handle = try nativeHandle()
        ensureHighlightCapacity(minLines: max(Int(lineCount), 64), minTokens: max(Int(lineCount) * 8, 256))

        for _ in 0..<4 {
            var out = sl_highlight_out_t()
            let status = withExtendedLifetime(budget.cancelToken) {
                var options = sl_highlight_options_t(
                    column_unit: columnUnit.nativeValue,
                    mode: mode.nativeValue,
                    budget: sl_budget_t(
                        max_lines: budget.maxLines,
                        max_bytes: budget.maxBytes,
                        max_microseconds: budget.maxMicroseconds,
                        cancel_flag: budget.cancelToken?.rawPointer
                    )
                )
                return lineEntryBuffer.withUnsafeMutableBufferPointer { linesPtr in
                    tokenBuffer.withUnsafeMutableBufferPointer { tokensPtr in
                        out.lines = linesPtr.baseAddress
                        out.lines_capacity = UInt32(linesPtr.count)
                        out.tokens = tokensPtr.baseAddress
                        out.tokens_capacity = UInt32(tokensPtr.count)
                        return sl_analyzer_query_highlight(handle, startLine, lineCount, &options, &out)
                    }
                }
            }

            if status == SL_OK {
                return NativeBufferParser.buildHighlightResult(
                    out: out,
                    lineBuffer: lineEntryBuffer,
                    tokenBuffer: tokenBuffer,
                    columnUnit: columnUnit
                )
            }
            if status == SL_ERR_BUFFER_TOO_SMALL {
                ensureHighlightCapacity(minLines: Int(out.lines_count), minTokens: Int(out.tokens_count))
                continue
            }
            try NativeErrorBridge.throwIfError(status, action: "query highlight")
        }

        throw SweetLineError.invalidNativeBuffer("queryHighlight exceeded buffer resize retries.")
    }

    /// Queries highlight tokens for a `LineRange` using a `HighlightOptions` value.
    public func queryHighlight(range: LineRange, options: HighlightOptions = HighlightOptions()) throws -> HighlightResult {
        try queryHighlight(
            startLine: range.startLine,
            lineCount: range.lineCount,
            columnUnit: options.columnUnit,
            mode: options.mode,
            budget: options.budget
        )
    }

    /// Queries visible indent guides for `[startLine, startLine + lineCount)`.
    public func queryIndentGuides(
        startLine: UInt32,
        lineCount: UInt32,
        budget: Budget = .unlimited
    ) throws -> IndentGuideResult {
        let handle = try nativeHandle()
        ensureIntBufferCapacity(max(Int(lineCount) * 6, 256))

        for _ in 0..<4 {
            var nativeBuf = sl_int_buffer_t()
            let status = NativeBufferParser.withNativeBudget(budget) { budgetPtr in
                intBuffer.withUnsafeMutableBufferPointer { ptr in
                    nativeBuf.data = ptr.baseAddress
                    nativeBuf.capacity = UInt32(ptr.count)
                    nativeBuf.length = 0
                    return sl_analyzer_query_indent_guides(handle, startLine, lineCount, budgetPtr, &nativeBuf)
                }
            }

            if status == SL_OK {
                return try NativeBufferParser.readIndentGuideResult(intBuffer, count: Int(nativeBuf.length))
            }
            if status == SL_ERR_BUFFER_TOO_SMALL {
                ensureIntBufferCapacity(Int(nativeBuf.length))
                continue
            }
            try NativeErrorBridge.throwIfError(status, action: "query indent guides")
        }

        throw SweetLineError.invalidNativeBuffer("queryIndentGuides exceeded buffer resize retries.")
    }

    /// Queries bracket pairs for `[startLine, startLine + lineCount)`.
    public func queryBracketPairs(
        startLine: UInt32,
        lineCount: UInt32,
        columnUnit: ColumnUnit = .utf16CodeUnits,
        budget: Budget = .unlimited
    ) throws -> BracketResult {
        let handle = try nativeHandle()
        ensureIntBufferCapacity(max(Int(lineCount) * 10, 256))

        for _ in 0..<4 {
            var nativeBuf = sl_int_buffer_t()
            let status = NativeBufferParser.withNativeBudget(budget) { budgetPtr in
                intBuffer.withUnsafeMutableBufferPointer { ptr in
                    nativeBuf.data = ptr.baseAddress
                    nativeBuf.capacity = UInt32(ptr.count)
                    nativeBuf.length = 0
                    return sl_analyzer_query_bracket_pairs(
                        handle, startLine, lineCount, columnUnit.nativeValue, budgetPtr, &nativeBuf
                    )
                }
            }

            if status == SL_OK {
                return try NativeBufferParser.readBracketResult(intBuffer, count: Int(nativeBuf.length))
            }
            if status == SL_ERR_BUFFER_TOO_SMALL {
                ensureIntBufferCapacity(Int(nativeBuf.length))
                continue
            }
            try NativeErrorBridge.throwIfError(status, action: "query bracket pairs")
        }

        throw SweetLineError.invalidNativeBuffer("queryBracketPairs exceeded buffer resize retries.")
    }

    /// Finds the matching partner bracket for `(line, column)` in O(log N) time, or returns `nil` if unmatched.
    public func findMatchingBracket(
        line: UInt32,
        column: UInt32,
        columnUnit: ColumnUnit = .utf16CodeUnits,
        budget: Budget = .unlimited
    ) throws -> BracketMatch? {
        let handle = try nativeHandle()
        var nativeMatch = sl_bracket_match_t()
        let found = NativeBufferParser.withNativeBudget(budget) { budgetPtr in
            sl_analyzer_find_matching_bracket(handle, line, column, columnUnit.nativeValue, budgetPtr, &nativeMatch)
        }
        return found ? BracketMatch(native: nativeMatch) : nil
    }

    /// Releases the native analyzer handle immediately. Safe to call multiple times.
    public func close() {
        guard let handle else { return }
        sl_analyzer_destroy(handle)
        self.handle = nil
        self.lineSourceBridge = nil
    }

    private func nativeHandle() throws -> sl_analyzer_t {
        guard let handle else {
            throw SweetLineError.closedObject("Analyzer")
        }
        return handle
    }

    private func ensureHighlightCapacity(minLines: Int, minTokens: Int) {
        if lineEntryBuffer.count < minLines {
            lineEntryBuffer = Array(repeating: sl_line_entry_t(), count: max(minLines, lineEntryBuffer.count * 2))
        }
        if tokenBuffer.count < minTokens {
            tokenBuffer = Array(repeating: sl_token_t(), count: max(minTokens, tokenBuffer.count * 2))
        }
    }

    private func ensureIntBufferCapacity(_ minCount: Int) {
        if intBuffer.count < minCount {
            intBuffer = [Int32](repeating: 0, count: max(minCount, intBuffer.count * 2))
        }
    }

    private static func makeAdvanceResult(_ native: sl_advance_result_t) -> AdvanceResult {
        AdvanceResult(
            status: AdvanceStatus(nativeValue: native.status),
            exactFrontierLine: native.exact_frontier_line,
            processedLines: native.processed_lines,
            hasStateChange: native.has_state_change,
            changedStartLine: native.changed_start_line,
            changedLineCount: native.changed_line_count
        )
    }
}
