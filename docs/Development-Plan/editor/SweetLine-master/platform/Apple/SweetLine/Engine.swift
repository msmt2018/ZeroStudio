#if os(iOS)
import SweetLineCoreIOS
#elseif os(macOS)
import SweetLineCoreMacOS
#endif

/// Grammar compiler, shared style table, analyzer factory, and one-shot highlighting facade.
public final class Engine {
    private var handle: sl_engine_t?

    /// Creates a new SweetLine engine instance.
    public init() throws {
        guard let handle = sl_engine_create() else {
            throw SweetLineError.nullHandle(action: "create engine")
        }
        self.handle = handle
    }

    deinit {
        close()
    }

    /// Defines a compile-time macro evaluated by `#ifdef` directives in `importSyntax` rules.
    public func defineMacro(_ name: String) throws {
        let handle = try nativeHandle()
        let status = name.withCString { sl_engine_define_macro(handle, $0) }
        try NativeErrorBridge.throwIfError(status, action: "define macro")
    }

    /// Removes a previously defined compile-time macro.
    public func undefineMacro(_ name: String) throws {
        let handle = try nativeHandle()
        let status = name.withCString { sl_engine_undefine_macro(handle, $0) }
        try NativeErrorBridge.throwIfError(status, action: "undefine macro")
    }

    /// Binds a style name (such as `"keyword"`) to a positive numeric style ID in the shared table.
    public func registerStyle(_ name: String, id styleId: Int32) throws {
        let handle = try nativeHandle()
        let status = name.withCString { sl_engine_register_style(handle, $0, styleId) }
        try NativeErrorBridge.throwIfError(status, action: "register style")
    }

    /// Looks up the style name registered for `styleId` (returns `"default"` if unregistered).
    public func styleName(_ styleId: Int32) throws -> String {
        let handle = try nativeHandle()
        guard let ptr = sl_engine_style_name(handle, styleId) else {
            throw SweetLineError.nullHandle(action: "style name")
        }
        return String(cString: ptr)
    }

    /// Compiles and registers a syntax definition from UTF-8 JSON text.
    public func compileJson(_ json: String, inlineStyle: Bool = false) throws {
        let handle = try nativeHandle()
        var errorInfo = sl_error_info_t()
        let status = json.withCString { jsonPtr in
            sl_engine_compile_json(handle, jsonPtr, inlineStyle, &errorInfo)
        }
        try NativeErrorBridge.throwIfCompileError(status, info: errorInfo, action: "compile syntax from JSON")
    }

    /// Compiles and registers a syntax definition from a JSON file on disk.
    public func compileFile(_ path: String, inlineStyle: Bool = false) throws {
        let handle = try nativeHandle()
        var errorInfo = sl_error_info_t()
        let status = path.withCString { pathPtr in
            sl_engine_compile_file(handle, pathPtr, inlineStyle, &errorInfo)
        }
        try NativeErrorBridge.throwIfCompileError(status, info: errorInfo, action: "compile syntax from file")
    }

    /// Returns the static inline style palette attached to a compiled syntax.
    public func getPalette(syntaxName: String) throws -> StylePalette {
        let handle = try nativeHandle()
        var count: UInt32 = 0
        var hasInline = false
        let probeStatus = syntaxName.withCString { namePtr in
            sl_engine_get_palette(handle, namePtr, nil, 0, &count, &hasInline)
        }
        try NativeErrorBridge.throwIfError(probeStatus, action: "get palette", syntaxTarget: syntaxName)
        guard count > 0 else {
            return StylePalette(styles: [], hasInlineStyles: hasInline)
        }

        var rawStyles = Array(repeating: sl_style_t(), count: Int(count))
        let fillStatus = syntaxName.withCString { namePtr in
            rawStyles.withUnsafeMutableBufferPointer { buffer in
                sl_engine_get_palette(handle, namePtr, buffer.baseAddress, count, &count, &hasInline)
            }
        }
        try NativeErrorBridge.throwIfError(fillStatus, action: "get palette", syntaxTarget: syntaxName)

        let styles = rawStyles.prefix(Int(count)).map { style in
            Style(foreground: style.foreground, background: style.background, flags: style.flags)
        }
        return StylePalette(styles: styles, hasInlineStyles: hasInline)
    }

    /// Highlights raw text in a single call by syntax name (checked first) or file name.
    public func highlightText(
        syntaxOrFile: String,
        text: String,
        columnUnit: ColumnUnit = .utf16CodeUnits
    ) throws -> HighlightResult {
        let handle = try nativeHandle()
        let estimatedLines = max(32, text.utf8.count / 24)
        let estimatedTokens = max(128, text.utf8.count / 6)
        var lineBuffer = Array(repeating: sl_line_entry_t(), count: estimatedLines)
        var tokenBuffer = Array(repeating: sl_token_t(), count: estimatedTokens)
        var out = sl_highlight_out_t()

        for _ in 0..<4 {
            out = sl_highlight_out_t()
            let status = syntaxOrFile.withCString { targetPtr in
                NativeBufferParser.withUTF8Bytes(text) { textPtr, textLen in
                    lineBuffer.withUnsafeMutableBufferPointer { linesPtr in
                        tokenBuffer.withUnsafeMutableBufferPointer { tokensPtr in
                            out.lines = linesPtr.baseAddress
                            out.lines_capacity = UInt32(linesPtr.count)
                            out.tokens = tokensPtr.baseAddress
                            out.tokens_capacity = UInt32(tokensPtr.count)
                            return sl_engine_highlight_text(
                                handle, targetPtr, textPtr, textLen, columnUnit.nativeValue, &out
                            )
                        }
                    }
                }
            }

            if status == SL_OK {
                return NativeBufferParser.buildHighlightResult(
                    out: out,
                    lineBuffer: lineBuffer,
                    tokenBuffer: tokenBuffer,
                    columnUnit: columnUnit
                )
            }
            if status == SL_ERR_BUFFER_TOO_SMALL {
                if Int(out.lines_count) > lineBuffer.count {
                    lineBuffer = Array(repeating: sl_line_entry_t(), count: Int(out.lines_count))
                }
                if Int(out.tokens_count) > tokenBuffer.count {
                    tokenBuffer = Array(repeating: sl_token_t(), count: Int(out.tokens_count))
                }
                continue
            }
            try NativeErrorBridge.throwIfError(status, action: "highlight text", syntaxTarget: syntaxOrFile)
        }

        throw SweetLineError.invalidNativeBuffer("highlightText exceeded buffer resize retries.")
    }

    /// Analyzes a single line starting from `startState` and returns its tokens and end state.
    public func analyzeLine(
        syntaxOrFile: String,
        lineText: String,
        startState: UInt32 = 0,
        columnUnit: ColumnUnit = .utf16CodeUnits
    ) throws -> LineAnalyzeResult {
        let handle = try nativeHandle()
        var tokenBuffer = Array(repeating: sl_token_t(), count: max(32, lineText.utf8.count / 4))
        var tokenCount: UInt32 = 0
        var endState: UInt32 = 0
        var isTruncated = false

        for _ in 0..<4 {
            let status = syntaxOrFile.withCString { targetPtr in
                NativeBufferParser.withUTF8Bytes(lineText) { textPtr, textLen in
                    tokenBuffer.withUnsafeMutableBufferPointer { tokensPtr in
                        sl_engine_analyze_line(
                            handle, targetPtr, textPtr, textLen, startState, columnUnit.nativeValue,
                            tokensPtr.baseAddress, UInt32(tokensPtr.count), &tokenCount, &endState, &isTruncated
                        )
                    }
                }
            }

            if status == SL_OK {
                let tokens = tokenBuffer.prefix(Int(tokenCount)).map { token in
                    Token(start: token.start, length: token.length, styleId: token.style_id, flags: token.flags)
                }
                return LineAnalyzeResult(tokens: tokens, endState: endState, isTruncated: isTruncated)
            }
            if status == SL_ERR_BUFFER_TOO_SMALL {
                tokenBuffer = Array(repeating: sl_token_t(), count: Int(tokenCount))
                continue
            }
            try NativeErrorBridge.throwIfError(status, action: "analyze line", syntaxTarget: syntaxOrFile)
        }

        throw SweetLineError.invalidNativeBuffer("analyzeLine exceeded buffer resize retries.")
    }

    /// Computes indent guides for raw text in a single call.
    public func analyzeIndentGuides(syntaxOrFile: String, text: String, tabSize: Int32 = 4) throws -> IndentGuideResult {
        let handle = try nativeHandle()
        var buffer = [Int32](repeating: 0, count: max(128, text.utf8.count / 4))

        for _ in 0..<4 {
            var nativeBuf = sl_int_buffer_t()
            let status = syntaxOrFile.withCString { targetPtr in
                NativeBufferParser.withUTF8Bytes(text) { textPtr, textLen in
                    buffer.withUnsafeMutableBufferPointer { ptr in
                        nativeBuf.data = ptr.baseAddress
                        nativeBuf.capacity = UInt32(ptr.count)
                        nativeBuf.length = 0
                        return sl_engine_analyze_indent_guides(handle, targetPtr, textPtr, textLen, tabSize, &nativeBuf)
                    }
                }
            }

            if status == SL_OK {
                return try NativeBufferParser.readIndentGuideResult(buffer, count: Int(nativeBuf.length))
            }
            if status == SL_ERR_BUFFER_TOO_SMALL {
                buffer = [Int32](repeating: 0, count: Int(nativeBuf.length))
                continue
            }
            try NativeErrorBridge.throwIfError(status, action: "analyze indent guides", syntaxTarget: syntaxOrFile)
        }

        throw SweetLineError.invalidNativeBuffer("analyzeIndentGuides exceeded buffer resize retries.")
    }

    /// Computes bracket pairs for raw text in a single call.
    public func analyzeBracketPairs(
        syntaxOrFile: String,
        text: String,
        columnUnit: ColumnUnit = .utf16CodeUnits
    ) throws -> BracketResult {
        let handle = try nativeHandle()
        var buffer = [Int32](repeating: 0, count: max(128, text.utf8.count / 4))

        for _ in 0..<4 {
            var nativeBuf = sl_int_buffer_t()
            let status = syntaxOrFile.withCString { targetPtr in
                NativeBufferParser.withUTF8Bytes(text) { textPtr, textLen in
                    buffer.withUnsafeMutableBufferPointer { ptr in
                        nativeBuf.data = ptr.baseAddress
                        nativeBuf.capacity = UInt32(ptr.count)
                        nativeBuf.length = 0
                        return sl_engine_analyze_bracket_pairs(
                            handle, targetPtr, textPtr, textLen, columnUnit.nativeValue, &nativeBuf
                        )
                    }
                }
            }

            if status == SL_OK {
                return try NativeBufferParser.readBracketResult(buffer, count: Int(nativeBuf.length))
            }
            if status == SL_ERR_BUFFER_TOO_SMALL {
                buffer = [Int32](repeating: 0, count: Int(nativeBuf.length))
                continue
            }
            try NativeErrorBridge.throwIfError(status, action: "analyze bracket pairs", syntaxTarget: syntaxOrFile)
        }

        throw SweetLineError.invalidNativeBuffer("analyzeBracketPairs exceeded buffer resize retries.")
    }

    /// Creates an incremental `Analyzer` by routing `fileName` and binding an external `LineSource`.
    public func createAnalyzer(
        fileName: String,
        source: any LineSource,
        config: AnalyzerConfig = AnalyzerConfig()
    ) throws -> Analyzer? {
        let handle = try nativeHandle()
        let bridge = LineSourceBridge(source: source)
        var nativeSource = bridge.makeNativeSource()
        var nativeConfig = config.nativeValue
        let analyzerHandle = fileName.withCString { filePtr in
            sl_analyzer_create(handle, filePtr, &nativeSource, &nativeConfig)
        }
        guard let analyzerHandle else { return nil }
        return Analyzer(handle: analyzerHandle, lineSourceBridge: bridge)
    }

    /// Creates an incremental `Analyzer` using an explicit syntax name and external `LineSource`.
    public func createAnalyzer(
        syntaxName: String,
        source: any LineSource,
        config: AnalyzerConfig = AnalyzerConfig()
    ) throws -> Analyzer? {
        let handle = try nativeHandle()
        let bridge = LineSourceBridge(source: source)
        var nativeSource = bridge.makeNativeSource()
        var nativeConfig = config.nativeValue
        let analyzerHandle = syntaxName.withCString { syntaxPtr in
            sl_analyzer_create_by_syntax(handle, syntaxPtr, &nativeSource, &nativeConfig)
        }
        guard let analyzerHandle else { return nil }
        return Analyzer(handle: analyzerHandle, lineSourceBridge: bridge)
    }

    /// Creates a high-level `DocumentAnalyzer` bound directly to a built-in `Document`.
    /// When `syntaxOrFile` is `nil`, syntax routing uses `document.uri`.
    public func createDocumentAnalyzer(
        document: Document,
        syntaxOrFile: String? = nil,
        config: AnalyzerConfig = AnalyzerConfig()
    ) throws -> DocumentAnalyzer? {
        let engineHandle = try nativeHandle()
        let documentHandle = try document.nativeHandle()
        var nativeConfig = config.nativeValue

        let analyzerHandle: sl_analyzer_t?
        if let syntaxOrFile {
            analyzerHandle = syntaxOrFile.withCString { targetPtr in
                sl_analyzer_create_for_document(engineHandle, targetPtr, documentHandle, &nativeConfig)
            }
        } else {
            analyzerHandle = sl_analyzer_create_for_document(engineHandle, nil, documentHandle, &nativeConfig)
        }

        guard let analyzerHandle else { return nil }
        let core = Analyzer(handle: analyzerHandle, lineSourceBridge: nil)
        return DocumentAnalyzer(document: document, core: core)
    }

    /// Releases the native engine handle immediately. Existing analyzers retain their compiled syntaxes.
    public func close() {
        guard let handle else { return }
        sl_engine_destroy(handle)
        self.handle = nil
    }

    internal func nativeHandle() throws -> sl_engine_t {
        guard let handle else {
            throw SweetLineError.closedObject("Engine")
        }
        return handle
    }
}
