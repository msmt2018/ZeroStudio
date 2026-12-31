@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.qiplat.sweetline

import kotlinx.cinterop.BooleanVar
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.cValue
import kotlinx.cinterop.free
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.memcpy
import sweetline.SL_ADVANCE_BUDGET_EXCEEDED
import sweetline.SL_ADVANCE_CANCELLED
import sweetline.SL_ADVANCE_COMPLETE
import sweetline.SL_COL_UTF16_CODE_UNITS
import sweetline.SL_COL_UTF8_BYTES
import sweetline.SL_COL_UTF8_CODEPOINTS
import sweetline.SL_ERR_BUFFER_TOO_SMALL
import sweetline.SL_ERR_INVALID_ARG
import sweetline.SL_ERR_INVALID_HANDLE
import sweetline.SL_ERR_SYNTAX_NOT_FOUND
import sweetline.SL_HIGHLIGHT_APPROXIMATE
import sweetline.SL_HIGHLIGHT_EXACT
import sweetline.SL_OK
import sweetline.sl_advance_result_t
import sweetline.sl_advance_status_t
import sweetline.sl_analyzer_advance_highlight
import sweetline.sl_analyzer_advance_structure
import sweetline.sl_analyzer_apply_edits
import sweetline.sl_analyzer_config_t
import sweetline.sl_analyzer_create
import sweetline.sl_analyzer_create_by_syntax
import sweetline.sl_analyzer_create_for_document
import sweetline.sl_analyzer_destroy
import sweetline.sl_analyzer_find_matching_bracket
import sweetline.sl_analyzer_highlight_frontier
import sweetline.sl_analyzer_query_bracket_pairs
import sweetline.sl_analyzer_query_highlight
import sweetline.sl_analyzer_query_indent_guides
import sweetline.sl_analyzer_structure_frontier
import sweetline.sl_analyzer_t
import sweetline.sl_bracket_match_t
import sweetline.sl_budget_t
import sweetline.sl_column_unit_t
import sweetline.sl_document_create
import sweetline.sl_document_destroy
import sweetline.sl_document_get_line
import sweetline.sl_document_get_text
import sweetline.sl_document_get_uri
import sweetline.sl_document_line_count
import sweetline.sl_document_patch
import sweetline.sl_document_set_text
import sweetline.sl_document_t
import sweetline.sl_edit_result_t
import sweetline.sl_engine_analyze_bracket_pairs
import sweetline.sl_engine_analyze_indent_guides
import sweetline.sl_engine_analyze_line
import sweetline.sl_engine_compile_file
import sweetline.sl_engine_compile_json
import sweetline.sl_engine_create
import sweetline.sl_engine_define_macro
import sweetline.sl_engine_destroy
import sweetline.sl_engine_get_palette
import sweetline.sl_engine_highlight_text
import sweetline.sl_engine_register_style
import sweetline.sl_engine_style_name
import sweetline.sl_engine_t
import sweetline.sl_engine_undefine_macro
import sweetline.sl_error_info_t
import sweetline.sl_error_t
import sweetline.sl_highlight_mode_t
import sweetline.sl_highlight_options_t
import sweetline.sl_highlight_out_t
import sweetline.sl_int_buffer_t
import sweetline.sl_line_edit_t
import sweetline.sl_line_entry_t
import sweetline.sl_line_source_t
import sweetline.sl_range_t
import sweetline.sl_style_t
import sweetline.sl_token_t
import kotlin.concurrent.Volatile
import kotlin.math.max

actual class CancelToken actual constructor() : AutoCloseable {
    private var flagVar: IntVar? = nativeHeap.alloc<IntVar>().apply { value = 0 }

    @Volatile
    private var cancelledFlag: Boolean = false

    actual fun cancel() {
        val flag = requireFlag()
        flag.value = 1
        cancelledFlag = true
    }

    actual fun reset() {
        val flag = requireFlag()
        flag.value = 0
        cancelledFlag = false
    }

    actual fun isCancelled(): Boolean {
        val flag = requireFlag()
        return flag.value != 0 || cancelledFlag
    }

    internal fun flagPointer(): CPointer<IntVar> = requireFlag().ptr

    actual override fun close() {
        val flag = flagVar ?: return
        flagVar = null
        nativeHeap.free(flag)
    }

    private fun requireFlag(): IntVar {
        return checkNotNull(flagVar) { "CancelToken is already closed" }
    }
}

actual class Document actual constructor(uri: String, content: String) : AutoCloseable {
    internal var nativeHandle: sl_document_t? = checkNotNull(
        sl_document_create(uri, content, utf8ByteLength(content)),
    ) {
        "Failed to allocate native SweetLine document"
    }
        private set

    actual val uri: String
        get() = sl_document_get_uri(activeHandle())?.toKString().orEmpty()

    actual val lineCount: Int
        get() = sl_document_line_count(activeHandle()).toInt()

    actual fun setText(text: String) {
        val handle = activeHandle()
        val err = sl_document_set_text(handle, text, utf8ByteLength(text))
        checkStatus(err, "Document.setText")
    }

    actual fun getText(): String {
        val handle = activeHandle()
        return memScoped {
            val outLen = alloc<ULongVar>()
            var buf = ByteArray(INITIAL_TEXT_BUFFER_BYTES)
            var err = buf.usePinned { pinned ->
                sl_document_get_text(handle, pinned.addressOf(0), buf.size.toULong(), outLen.ptr)
            }
            var needed = outLen.value.toInt()
            if (err == SL_ERR_BUFFER_TOO_SMALL) {
                buf = ByteArray(needed)
                err = if (needed == 0) {
                    sl_document_get_text(handle, null, 0uL, outLen.ptr)
                } else {
                    buf.usePinned { pinned ->
                        sl_document_get_text(handle, pinned.addressOf(0), buf.size.toULong(), outLen.ptr)
                    }
                }
                needed = outLen.value.toInt()
            }
            checkStatus(err, "Document.getText")
            if (needed <= 0) "" else buf.decodeToString(0, needed)
        }
    }

    actual fun lineText(line: Int): String {
        val handle = activeHandle()
        if (line < 0) {
            return ""
        }
        return memScoped {
            val outLen = alloc<ULongVar>()
            var buf = ByteArray(INITIAL_LINE_BUFFER_BYTES)
            var err = buf.usePinned { pinned ->
                sl_document_get_line(handle, line.toUInt(), pinned.addressOf(0), buf.size.toULong(), outLen.ptr)
            }
            if (err == SL_ERR_INVALID_ARG) {
                return@memScoped ""
            }
            var needed = outLen.value.toInt()
            if (err == SL_ERR_BUFFER_TOO_SMALL) {
                buf = ByteArray(needed)
                err = if (needed == 0) {
                    sl_document_get_line(handle, line.toUInt(), null, 0uL, outLen.ptr)
                } else {
                    buf.usePinned { pinned ->
                        sl_document_get_line(handle, line.toUInt(), pinned.addressOf(0), buf.size.toULong(), outLen.ptr)
                    }
                }
                needed = outLen.value.toInt()
            }
            checkStatus(err, "Document.lineText")
            if (needed <= 0) "" else buf.decodeToString(0, needed)
        }
    }

    actual fun patch(range: TextRange, newText: String, columnUnit: ColumnUnit): LineEdit {
        val handle = activeHandle()
        return memScoped {
            val rangeVal = cValue<sl_range_t> {
                start_line = range.start.line.toUInt()
                start_col = range.start.column.toUInt()
                end_line = range.end.line.toUInt()
                end_col = range.end.column.toUInt()
            }
            val outEdit = alloc<sl_line_edit_t>()
            val err = sl_document_patch(
                handle,
                rangeVal,
                newText,
                utf8ByteLength(newText),
                columnUnit.toNative(),
                outEdit.ptr,
            )
            checkStatus(err, "Document.patch")
            LineEdit(outEdit.start_line.toInt(), outEdit.old_end_line.toInt(), outEdit.new_end_line.toInt())
        }
    }

    actual override fun close() {
        val handle = nativeHandle ?: return
        nativeHandle = null
        sl_document_destroy(handle)
    }

    internal fun activeHandle(): sl_document_t {
        return checkNotNull(nativeHandle) { "Document is already closed" }
    }

    companion object {
        private const val INITIAL_TEXT_BUFFER_BYTES = 4096
        private const val INITIAL_LINE_BUFFER_BYTES = 256
    }
}

actual class Engine actual constructor() : AutoCloseable {
    private var nativeHandle: sl_engine_t? = checkNotNull(sl_engine_create()) {
        "Failed to allocate native SweetLine engine"
    }

    actual fun defineMacro(name: String) {
        checkStatus(sl_engine_define_macro(activeHandle(), name), "Engine.defineMacro")
    }

    actual fun undefineMacro(name: String) {
        checkStatus(sl_engine_undefine_macro(activeHandle(), name), "Engine.undefineMacro")
    }

    actual fun registerStyle(name: String, styleId: Int) {
        checkStatus(sl_engine_register_style(activeHandle(), name, styleId), "Engine.registerStyle")
    }

    actual fun styleName(styleId: Int): String? {
        return sl_engine_style_name(activeHandle(), styleId)?.toKString()
    }

    @Throws(SyntaxCompileError::class)
    actual fun compileJson(json: String, inlineStyle: Boolean) {
        val handle = activeHandle()
        memScoped {
            val errorInfo = alloc<sl_error_info_t>()
            val err = sl_engine_compile_json(handle, json, inlineStyle, errorInfo.ptr)
            if (err != SL_OK) {
                throw SyntaxCompileError(err, errorInfo.message.toKString())
            }
        }
    }

    @Throws(SyntaxCompileError::class)
    actual fun compileFile(path: String, inlineStyle: Boolean) {
        val handle = activeHandle()
        memScoped {
            val errorInfo = alloc<sl_error_info_t>()
            val err = sl_engine_compile_file(handle, path, inlineStyle, errorInfo.ptr)
            if (err != SL_OK) {
                throw SyntaxCompileError(err, errorInfo.message.toKString())
            }
        }
    }

    actual fun getPalette(syntaxName: String): StylePalette? {
        val handle = activeHandle()
        return memScoped {
            val countVar = alloc<UIntVar>()
            val hasInlineVar = alloc<BooleanVar>()
            var err = sl_engine_get_palette(handle, syntaxName, null, 0u, countVar.ptr, hasInlineVar.ptr)
            if (err == SL_ERR_SYNTAX_NOT_FOUND) {
                return@memScoped null
            }
            checkStatus(err, "Engine.getPalette")
            val count = countVar.value.toInt()
            val hasInline = hasInlineVar.value
            if (!hasInline || count <= 0) {
                return@memScoped StylePalette(emptyList(), hasInline)
            }
            val stylesPtr = allocArray<sl_style_t>(count)
            err = sl_engine_get_palette(handle, syntaxName, stylesPtr, count.toUInt(), countVar.ptr, hasInlineVar.ptr)
            checkStatus(err, "Engine.getPalette")
            val written = countVar.value.toInt()
            val styles = ArrayList<Style>(written)
            for (i in 0 until written) {
                val st = stylesPtr[i]
                styles += Style(st.foreground, st.background, st.flags.toInt())
            }
            StylePalette(styles, true)
        }
    }

    actual fun highlightText(syntaxOrFile: String, text: String, columnUnit: ColumnUnit): HighlightResult {
        val handle = activeHandle()
        val byteLen = utf8ByteLength(text)
        return memScoped {
            var linesCap = INITIAL_LINES_CAPACITY
            var tokensCap = INITIAL_TOKENS_CAPACITY
            var linesBuf = allocArray<sl_line_entry_t>(linesCap)
            var tokensBuf = allocArray<sl_token_t>(tokensCap)
            val out = alloc<sl_highlight_out_t>()

            while (true) {
                out.lines = linesBuf
                out.lines_capacity = linesCap.toUInt()
                out.lines_count = 0u
                out.tokens = tokensBuf
                out.tokens_capacity = tokensCap.toUInt()
                out.tokens_count = 0u

                val err = sl_engine_highlight_text(
                    handle,
                    syntaxOrFile,
                    text,
                    byteLen,
                    columnUnit.toNative(),
                    out.ptr,
                )
                if (err == SL_ERR_SYNTAX_NOT_FOUND) {
                    return@memScoped HighlightResult.empty(columnUnit)
                }
                if (err == SL_ERR_BUFFER_TOO_SMALL) {
                    val needLines = out.lines_count.toInt()
                    val needTokens = out.tokens_count.toInt()
                    if (needLines > linesCap) {
                        linesCap = needLines
                        linesBuf = allocArray<sl_line_entry_t>(linesCap)
                    }
                    if (needTokens > tokensCap) {
                        tokensCap = needTokens
                        tokensBuf = allocArray<sl_token_t>(tokensCap)
                    }
                    continue
                }
                checkStatus(err, "Engine.highlightText")
                return@memScoped readHighlightResult(out, linesBuf, tokensBuf, columnUnit)
            }
            @Suppress("UNREACHABLE_CODE")
            HighlightResult.empty(columnUnit)
        }
    }

    actual fun analyzeLine(
        syntaxOrFile: String,
        lineText: String,
        startState: Int,
        columnUnit: ColumnUnit,
    ): LineAnalyzeResult {
        val handle = activeHandle()
        val byteLen = utf8ByteLength(lineText)
        return memScoped {
            var tokensCap = INITIAL_LINE_TOKENS_CAPACITY
            var tokensBuf = allocArray<sl_token_t>(tokensCap)
            val countVar = alloc<UIntVar>()
            val endStateVar = alloc<UIntVar>()
            val truncatedVar = alloc<BooleanVar>()

            while (true) {
                val err = sl_engine_analyze_line(
                    handle,
                    syntaxOrFile,
                    lineText,
                    byteLen,
                    startState.toUInt(),
                    columnUnit.toNative(),
                    tokensBuf,
                    tokensCap.toUInt(),
                    countVar.ptr,
                    endStateVar.ptr,
                    truncatedVar.ptr,
                )
                if (err == SL_ERR_SYNTAX_NOT_FOUND) {
                    return@memScoped LineAnalyzeResult.empty()
                }
                if (err == SL_ERR_BUFFER_TOO_SMALL) {
                    tokensCap = countVar.value.toInt()
                    tokensBuf = allocArray<sl_token_t>(tokensCap)
                    continue
                }
                checkStatus(err, "Engine.analyzeLine")
                return@memScoped LineAnalyzeResult(
                    tokens = readTokens(tokensBuf, countVar.value.toInt()),
                    endState = endStateVar.value.toInt(),
                    isTruncated = truncatedVar.value,
                )
            }
            @Suppress("UNREACHABLE_CODE")
            LineAnalyzeResult.empty()
        }
    }

    actual fun analyzeIndentGuides(syntaxOrFile: String, text: String, tabSize: Int): IndentGuideResult {
        val handle = activeHandle()
        val byteLen = utf8ByteLength(text)
        return memScoped {
            var cap = INITIAL_INT_CAPACITY
            var dataBuf = allocArray<IntVar>(cap)
            val intBuf = alloc<sl_int_buffer_t>()

            while (true) {
                intBuf.data = dataBuf
                intBuf.capacity = cap.toUInt()
                intBuf.length = 0u

                val err = sl_engine_analyze_indent_guides(
                    handle,
                    syntaxOrFile,
                    text,
                    byteLen,
                    tabSize,
                    intBuf.ptr,
                )
                if (err == SL_ERR_SYNTAX_NOT_FOUND) {
                    return@memScoped IndentGuideResult.empty()
                }
                if (err == SL_ERR_BUFFER_TOO_SMALL) {
                    cap = intBuf.length.toInt()
                    dataBuf = allocArray<IntVar>(cap)
                    continue
                }
                checkStatus(err, "Engine.analyzeIndentGuides")
                val length = intBuf.length.toInt()
                return@memScoped NativeBufferParser.readIndentGuideResult(length) { idx -> dataBuf[idx] }
            }
            @Suppress("UNREACHABLE_CODE")
            IndentGuideResult.empty()
        }
    }

    actual fun analyzeBracketPairs(syntaxOrFile: String, text: String, columnUnit: ColumnUnit): BracketResult {
        val handle = activeHandle()
        val byteLen = utf8ByteLength(text)
        return memScoped {
            var cap = INITIAL_INT_CAPACITY
            var dataBuf = allocArray<IntVar>(cap)
            val intBuf = alloc<sl_int_buffer_t>()

            while (true) {
                intBuf.data = dataBuf
                intBuf.capacity = cap.toUInt()
                intBuf.length = 0u

                val err = sl_engine_analyze_bracket_pairs(
                    handle,
                    syntaxOrFile,
                    text,
                    byteLen,
                    columnUnit.toNative(),
                    intBuf.ptr,
                )
                if (err == SL_ERR_SYNTAX_NOT_FOUND) {
                    return@memScoped BracketResult.empty()
                }
                if (err == SL_ERR_BUFFER_TOO_SMALL) {
                    cap = intBuf.length.toInt()
                    dataBuf = allocArray<IntVar>(cap)
                    continue
                }
                checkStatus(err, "Engine.analyzeBracketPairs")
                val length = intBuf.length.toInt()
                return@memScoped NativeBufferParser.readBracketResult(length) { idx -> dataBuf[idx] }
            }
            @Suppress("UNREACHABLE_CODE")
            BracketResult.empty()
        }
    }

    actual fun createAnalyzer(fileName: String, source: LineSource, config: AnalyzerConfig): Analyzer? {
        val handle = activeHandle()
        val bridge = IosLineSourceBridge(source)
        return try {
            memScoped {
                val srcStruct = alloc<sl_line_source_t>()
                bridge.fillStruct(srcStruct)
                val cfgStruct = alloc<sl_analyzer_config_t>()
                fillAnalyzerConfig(cfgStruct, config)
                val analyzerHandle = sl_analyzer_create(handle, fileName, srcStruct.ptr, cfgStruct.ptr)
                bridge.rethrowIfError()
                if (analyzerHandle == null) {
                    bridge.dispose()
                    null
                } else {
                    Analyzer(analyzerHandle, bridge, ownsHandle = true)
                }
            }
        } catch (t: Throwable) {
            bridge.dispose()
            throw t
        }
    }

    actual fun createAnalyzerBySyntax(syntaxName: String, source: LineSource, config: AnalyzerConfig): Analyzer? {
        val handle = activeHandle()
        val bridge = IosLineSourceBridge(source)
        return try {
            memScoped {
                val srcStruct = alloc<sl_line_source_t>()
                bridge.fillStruct(srcStruct)
                val cfgStruct = alloc<sl_analyzer_config_t>()
                fillAnalyzerConfig(cfgStruct, config)
                val analyzerHandle = sl_analyzer_create_by_syntax(handle, syntaxName, srcStruct.ptr, cfgStruct.ptr)
                bridge.rethrowIfError()
                if (analyzerHandle == null) {
                    bridge.dispose()
                    null
                } else {
                    Analyzer(analyzerHandle, bridge, ownsHandle = true)
                }
            }
        } catch (t: Throwable) {
            bridge.dispose()
            throw t
        }
    }

    actual fun createDocumentAnalyzer(
        document: Document,
        syntaxOrFile: String?,
        config: AnalyzerConfig,
    ): DocumentAnalyzer? {
        val handle = activeHandle()
        return memScoped {
            val cfgStruct = alloc<sl_analyzer_config_t>()
            fillAnalyzerConfig(cfgStruct, config)
            val analyzerHandle = sl_analyzer_create_for_document(
                handle,
                syntaxOrFile,
                document.activeHandle(),
                cfgStruct.ptr,
            )
            if (analyzerHandle == null) {
                null
            } else {
                DocumentAnalyzer(document, Analyzer(analyzerHandle, null, ownsHandle = false))
            }
        }
    }

    actual override fun close() {
        val handle = nativeHandle ?: return
        nativeHandle = null
        sl_engine_destroy(handle)
    }

    private fun activeHandle(): sl_engine_t {
        return checkNotNull(nativeHandle) { "Engine is already closed" }
    }

    companion object {
        private const val INITIAL_LINES_CAPACITY = 64
        private const val INITIAL_TOKENS_CAPACITY = 256
        private const val INITIAL_LINE_TOKENS_CAPACITY = 64
        private const val INITIAL_INT_CAPACITY = 256
    }
}

actual class Analyzer internal constructor(
    private var nativeHandle: sl_analyzer_t?,
    private val lineSourceBridge: IosLineSourceBridge?,
    private val ownsHandle: Boolean,
) : AutoCloseable {
    private var linesBuf: CPointer<sl_line_entry_t>? = null
    private var linesCap: Int = 0
    private var tokensBuf: CPointer<sl_token_t>? = null
    private var tokensCap: Int = 0
    private var intBuf: CPointer<IntVar>? = null
    private var intCap: Int = 0

    actual val highlightFrontier: Int
        get() = sl_analyzer_highlight_frontier(activeHandle()).toInt()

    actual val structureFrontier: Int
        get() = sl_analyzer_structure_frontier(activeHandle()).toInt()

    actual fun applyEdit(edit: LineEdit, localBudget: Budget?): EditResult {
        return applyEdits(listOf(edit), localBudget)
    }

    actual fun applyEdits(edits: List<LineEdit>, localBudget: Budget?): EditResult {
        val handle = activeHandle()
        return memScoped {
            val count = edits.size
            val editsPtr = if (count > 0) {
                allocArray<sl_line_edit_t>(count).also { arr ->
                    for (i in 0 until count) {
                        val e = edits[i]
                        arr[i].start_line = e.startLine.toUInt()
                        arr[i].old_end_line = e.oldEndLine.toUInt()
                        arr[i].new_end_line = e.newEndLine.toUInt()
                    }
                }
            } else {
                null
            }
            val budgetPtr = localBudget?.let { b ->
                alloc<sl_budget_t>().also { fillBudget(it, b) }.ptr
            }
            val result = alloc<sl_edit_result_t>()
            val err = sl_analyzer_apply_edits(handle, editsPtr, count.toULong(), budgetPtr, result.ptr)
            lineSourceBridge?.rethrowIfError()
            checkStatus(err, "Analyzer.applyEdits")
            EditResult(
                converged = result.converged,
                dirtyStartLine = result.dirty_start_line.toInt(),
                dirtyLineCount = result.dirty_line_count.toInt(),
                exactFrontierLine = result.exact_frontier_line.toInt(),
            )
        }
    }

    actual fun advanceHighlight(targetLine: Int, budget: Budget?): AdvanceResult {
        val handle = activeHandle()
        require(targetLine >= 0) { "targetLine must be non-negative: $targetLine" }
        return memScoped {
            val budgetPtr = budget?.let { b -> alloc<sl_budget_t>().also { fillBudget(it, b) }.ptr }
            val result = alloc<sl_advance_result_t>()
            val err = sl_analyzer_advance_highlight(handle, targetLine.toUInt(), budgetPtr, result.ptr)
            lineSourceBridge?.rethrowIfError()
            checkStatus(err, "Analyzer.advanceHighlight")
            readAdvanceResult(result)
        }
    }

    actual fun advanceStructure(targetLine: Int, budget: Budget?): AdvanceResult {
        val handle = activeHandle()
        require(targetLine >= 0) { "targetLine must be non-negative: $targetLine" }
        return memScoped {
            val budgetPtr = budget?.let { b -> alloc<sl_budget_t>().also { fillBudget(it, b) }.ptr }
            val result = alloc<sl_advance_result_t>()
            val err = sl_analyzer_advance_structure(handle, targetLine.toUInt(), budgetPtr, result.ptr)
            lineSourceBridge?.rethrowIfError()
            checkStatus(err, "Analyzer.advanceStructure")
            readAdvanceResult(result)
        }
    }

    actual fun queryHighlight(
        startLine: Int,
        lineCount: Int,
        columnUnit: ColumnUnit,
        mode: HighlightMode,
        budget: Budget?,
    ): HighlightResult {
        val handle = activeHandle()
        require(startLine >= 0 && lineCount >= 0) { "startLine and lineCount must be non-negative" }
        ensureLinesCapacity(max(INITIAL_LINES_CAPACITY, lineCount))
        ensureTokensCapacity(INITIAL_TOKENS_CAPACITY)

        return memScoped {
            val opts = alloc<sl_highlight_options_t>()
            opts.column_unit = columnUnit.toNative()
            opts.mode = mode.toNative()
            fillBudget(opts.budget, budget ?: Budget.UNLIMITED)
            val out = alloc<sl_highlight_out_t>()

            while (true) {
                out.lines = linesBuf
                out.lines_capacity = linesCap.toUInt()
                out.lines_count = 0u
                out.tokens = tokensBuf
                out.tokens_capacity = tokensCap.toUInt()
                out.tokens_count = 0u

                val err = sl_analyzer_query_highlight(handle, startLine.toUInt(), lineCount.toUInt(), opts.ptr, out.ptr)
                lineSourceBridge?.rethrowIfError()
                if (err == SL_ERR_BUFFER_TOO_SMALL) {
                    ensureLinesCapacity(out.lines_count.toInt())
                    ensureTokensCapacity(out.tokens_count.toInt())
                    continue
                }
                checkStatus(err, "Analyzer.queryHighlight")
                return@memScoped readHighlightResult(out, linesBuf, tokensBuf, columnUnit)
            }
            @Suppress("UNREACHABLE_CODE")
            HighlightResult.empty(columnUnit)
        }
    }

    actual fun queryIndentGuides(startLine: Int, lineCount: Int, budget: Budget?): IndentGuideResult {
        val handle = activeHandle()
        require(startLine >= 0 && lineCount >= 0) { "startLine and lineCount must be non-negative" }
        ensureIntCapacity(INITIAL_INT_CAPACITY)

        return memScoped {
            val budgetPtr = budget?.let { b -> alloc<sl_budget_t>().also { fillBudget(it, b) }.ptr }
            val buf = alloc<sl_int_buffer_t>()

            while (true) {
                buf.data = intBuf
                buf.capacity = intCap.toUInt()
                buf.length = 0u

                val err = sl_analyzer_query_indent_guides(
                    handle,
                    startLine.toUInt(),
                    lineCount.toUInt(),
                    budgetPtr,
                    buf.ptr,
                )
                lineSourceBridge?.rethrowIfError()
                if (err == SL_ERR_BUFFER_TOO_SMALL) {
                    ensureIntCapacity(buf.length.toInt())
                    continue
                }
                checkStatus(err, "Analyzer.queryIndentGuides")
                val data = intBuf ?: return@memScoped IndentGuideResult.empty()
                return@memScoped NativeBufferParser.readIndentGuideResult(buf.length.toInt()) { idx -> data[idx] }
            }
            @Suppress("UNREACHABLE_CODE")
            IndentGuideResult.empty()
        }
    }

    actual fun queryBracketPairs(
        startLine: Int,
        lineCount: Int,
        columnUnit: ColumnUnit,
        budget: Budget?,
    ): BracketResult {
        val handle = activeHandle()
        require(startLine >= 0 && lineCount >= 0) { "startLine and lineCount must be non-negative" }
        ensureIntCapacity(INITIAL_INT_CAPACITY)

        return memScoped {
            val budgetPtr = budget?.let { b -> alloc<sl_budget_t>().also { fillBudget(it, b) }.ptr }
            val buf = alloc<sl_int_buffer_t>()

            while (true) {
                buf.data = intBuf
                buf.capacity = intCap.toUInt()
                buf.length = 0u

                val err = sl_analyzer_query_bracket_pairs(
                    handle,
                    startLine.toUInt(),
                    lineCount.toUInt(),
                    columnUnit.toNative(),
                    budgetPtr,
                    buf.ptr,
                )
                lineSourceBridge?.rethrowIfError()
                if (err == SL_ERR_BUFFER_TOO_SMALL) {
                    ensureIntCapacity(buf.length.toInt())
                    continue
                }
                checkStatus(err, "Analyzer.queryBracketPairs")
                val data = intBuf ?: return@memScoped BracketResult.empty()
                return@memScoped NativeBufferParser.readBracketResult(buf.length.toInt()) { idx -> data[idx] }
            }
            @Suppress("UNREACHABLE_CODE")
            BracketResult.empty()
        }
    }

    actual fun findMatchingBracket(
        line: Int,
        column: Int,
        columnUnit: ColumnUnit,
        budget: Budget?,
    ): BracketMatch? {
        val handle = activeHandle()
        if (line < 0 || column < 0) {
            return null
        }
        return memScoped {
            val budgetPtr = budget?.let { b -> alloc<sl_budget_t>().also { fillBudget(it, b) }.ptr }
            val match = alloc<sl_bracket_match_t>()
            val found = sl_analyzer_find_matching_bracket(
                handle,
                line.toUInt(),
                column.toUInt(),
                columnUnit.toNative(),
                budgetPtr,
                match.ptr,
            )
            lineSourceBridge?.rethrowIfError()
            if (!found) {
                null
            } else {
                val selfLine = match.self_line.toInt()
                val selfCol = match.self_col.toInt()
                val selfLen = match.self_len.toInt()
                val partnerLine = match.partner_line.toInt()
                val partnerCol = match.partner_col.toInt()
                val partnerLen = match.partner_len.toInt()
                BracketMatch(
                    self = TextRange(selfLine, selfCol, selfLine, selfCol + selfLen),
                    partner = TextRange(partnerLine, partnerCol, partnerLine, partnerCol + partnerLen),
                )
            }
        }
    }

    internal fun destroyInternal() {
        val handle = nativeHandle ?: return
        nativeHandle = null
        try {
            sl_analyzer_destroy(handle)
        } finally {
            lineSourceBridge?.dispose()
            linesBuf?.let { nativeHeap.free(it) }
            linesBuf = null
            linesCap = 0
            tokensBuf?.let { nativeHeap.free(it) }
            tokensBuf = null
            tokensCap = 0
            intBuf?.let { nativeHeap.free(it) }
            intBuf = null
            intCap = 0
        }
    }

    actual override fun close() {
        if (!ownsHandle) {
            return
        }
        destroyInternal()
    }

    private fun activeHandle(): sl_analyzer_t {
        return checkNotNull(nativeHandle) { "Analyzer is already closed" }
    }

    private fun ensureLinesCapacity(required: Int) {
        if (required <= linesCap) {
            return
        }
        val newCap = max(required, max(INITIAL_LINES_CAPACITY, linesCap * 2))
        val newBuf = nativeHeap.allocArray<sl_line_entry_t>(newCap)
        linesBuf?.let { nativeHeap.free(it) }
        linesBuf = newBuf
        linesCap = newCap
    }

    private fun ensureTokensCapacity(required: Int) {
        if (required <= tokensCap) {
            return
        }
        val newCap = max(required, max(INITIAL_TOKENS_CAPACITY, tokensCap * 2))
        val newBuf = nativeHeap.allocArray<sl_token_t>(newCap)
        tokensBuf?.let { nativeHeap.free(it) }
        tokensBuf = newBuf
        tokensCap = newCap
    }

    private fun ensureIntCapacity(required: Int) {
        if (required <= intCap) {
            return
        }
        val newCap = max(required, max(INITIAL_INT_CAPACITY, intCap * 2))
        val newBuf = nativeHeap.allocArray<IntVar>(newCap)
        intBuf?.let { nativeHeap.free(it) }
        intBuf = newBuf
        intCap = newCap
    }

    companion object {
        private const val INITIAL_LINES_CAPACITY = 128
        private const val INITIAL_TOKENS_CAPACITY = 1024
        private const val INITIAL_INT_CAPACITY = 512
    }
}

actual class DocumentAnalyzer internal constructor(
    actual val document: Document,
    actual val core: Analyzer,
) : AutoCloseable {
    actual fun analyze(columnUnit: ColumnUnit): HighlightResult {
        return core.queryHighlight(0, document.lineCount, columnUnit, HighlightMode.EXACT, null)
    }

    actual fun analyzeRange(range: LineRange, columnUnit: ColumnUnit, mode: HighlightMode): HighlightResult {
        return core.queryHighlight(range.startLine, range.lineCount, columnUnit, mode, null)
    }

    actual fun patchAndAnalyze(range: TextRange, newText: String, columnUnit: ColumnUnit): HighlightResult {
        val edit = document.patch(range, newText, columnUnit)
        core.applyEdit(edit, Budget.UNLIMITED)
        return analyze(columnUnit)
    }

    actual fun patchAndAnalyzeRange(
        range: TextRange,
        newText: String,
        visibleRange: LineRange,
        columnUnit: ColumnUnit,
    ): HighlightResult {
        val edit = document.patch(range, newText, columnUnit)
        core.applyEdit(edit, Budget.UNLIMITED)
        return analyzeRange(visibleRange, columnUnit, HighlightMode.EXACT)
    }

    actual fun analyzeIndentGuides(): IndentGuideResult {
        return core.queryIndentGuides(0, document.lineCount, null)
    }

    actual fun analyzeIndentGuides(range: LineRange): IndentGuideResult {
        return core.queryIndentGuides(range.startLine, range.lineCount, null)
    }

    actual fun analyzeBracketPairs(columnUnit: ColumnUnit): BracketResult {
        return core.queryBracketPairs(0, document.lineCount, columnUnit, null)
    }

    actual fun analyzeBracketPairs(range: LineRange, columnUnit: ColumnUnit, budget: Budget?): BracketResult {
        return core.queryBracketPairs(range.startLine, range.lineCount, columnUnit, budget)
    }

    actual fun findMatchingBracket(line: Int, column: Int, columnUnit: ColumnUnit): BracketMatch? {
        return core.findMatchingBracket(line, column, columnUnit, null)
    }

    actual override fun close() {
        core.destroyInternal()
    }
}

internal class IosLineSourceBridge(val source: LineSource) {
    private var lineBuf: CPointer<ByteVar>? = null
    private var lineBufCap: Int = 0
    private var disposed: Boolean = false
    var lastError: Throwable? = null
    private val stableRef: StableRef<IosLineSourceBridge> = StableRef.create(this)

    fun fillStruct(target: sl_line_source_t) {
        target.user_data = stableRef.asCPointer()
        target.line_count = iosLineCountCallback
        target.read_line = iosReadLineCallback
    }

    fun ensureLineBuffer(required: Int): CPointer<ByteVar> {
        if (required <= lineBufCap && lineBuf != null) {
            return lineBuf!!
        }
        val newCap = max(required, max(INITIAL_LINE_BUFFER_BYTES, lineBufCap * 2))
        val newBuf = nativeHeap.allocArray<ByteVar>(newCap)
        lineBuf?.let { nativeHeap.free(it) }
        lineBuf = newBuf
        lineBufCap = newCap
        return newBuf
    }

    fun rethrowIfError() {
        val error = lastError ?: return
        lastError = null
        throw error
    }

    fun dispose() {
        if (disposed) {
            return
        }
        disposed = true
        lineBuf?.let { nativeHeap.free(it) }
        lineBuf = null
        lineBufCap = 0
        stableRef.dispose()
    }

    companion object {
        private const val INITIAL_LINE_BUFFER_BYTES = 4096
    }
}

private val iosLineCountCallback = staticCFunction { userData: COpaquePointer? ->
    val bridge = userData?.asStableRef<IosLineSourceBridge>()?.get() ?: return@staticCFunction 0u
    try {
        bridge.source.lineCount().coerceAtLeast(0).toUInt()
    } catch (t: Throwable) {
        bridge.lastError = t
        0u
    }
}

private val iosReadLineCallback = staticCFunction {
    userData: COpaquePointer?,
    line: UInt,
    outPtr: CPointer<CPointerVar<ByteVar>>?,
    outLen: CPointer<ULongVar>?,
    ->
    val bridge = userData?.asStableRef<IosLineSourceBridge>()?.get() ?: return@staticCFunction false
    try {
        val text = bridge.source.readLine(line.toInt()) ?: return@staticCFunction false
        if (text.isEmpty()) {
            outPtr?.pointed?.value = null
            outLen?.pointed?.value = 0uL
            return@staticCFunction true
        }
        val utf8 = text.encodeToByteArray()
        val buf = bridge.ensureLineBuffer(utf8.size)
        utf8.usePinned { pinned ->
            memcpy(buf, pinned.addressOf(0), utf8.size.toULong())
        }
        outPtr?.pointed?.value = buf
        outLen?.pointed?.value = utf8.size.toULong()
        true
    } catch (t: Throwable) {
        bridge.lastError = t
        false
    }
}

private fun ColumnUnit.toNative(): sl_column_unit_t = when (this) {
    ColumnUnit.UTF8_BYTES -> SL_COL_UTF8_BYTES
    ColumnUnit.UTF8_CODEPOINTS -> SL_COL_UTF8_CODEPOINTS
    ColumnUnit.UTF16_CODE_UNITS -> SL_COL_UTF16_CODE_UNITS
}

private fun HighlightMode.toNative(): sl_highlight_mode_t = when (this) {
    HighlightMode.EXACT -> SL_HIGHLIGHT_EXACT
    HighlightMode.APPROXIMATE -> SL_HIGHLIGHT_APPROXIMATE
}

private fun fromNativeAdvanceStatus(status: sl_advance_status_t): AdvanceStatus = when (status) {
    SL_ADVANCE_BUDGET_EXCEEDED -> AdvanceStatus.BUDGET_EXCEEDED
    SL_ADVANCE_CANCELLED -> AdvanceStatus.CANCELLED
    SL_ADVANCE_COMPLETE -> AdvanceStatus.COMPLETE
    else -> AdvanceStatus.COMPLETE
}

private fun fillBudget(target: sl_budget_t, budget: Budget) {
    target.max_lines = budget.maxLines.toUInt()
    target.max_bytes = budget.maxBytes.toUInt()
    target.max_microseconds = budget.maxMicroseconds.toULong()
    target.cancel_flag = budget.cancelToken?.flagPointer()
}

private fun fillAnalyzerConfig(target: sl_analyzer_config_t, config: AnalyzerConfig) {
    target.tab_size = config.tabSize
    target.max_line_bytes = config.maxLineBytes.toUInt()
    target.regex_retry_limit = config.regexRetryLimit.toULong()
    target.approximate_lookback = config.approximateLookback.toUInt()
    target.enable_indent_guides = config.enableIndentGuides
    target.enable_bracket_pairs = config.enableBracketPairs
}

private fun readTokens(tokensBuf: CPointer<sl_token_t>?, count: Int): List<Token> {
    if (count <= 0 || tokensBuf == null) {
        return emptyList()
    }
    val tokens = ArrayList<Token>(count)
    for (i in 0 until count) {
        val tok = tokensBuf[i]
        tokens += Token(tok.start.toInt(), tok.length.toInt(), tok.style_id.toInt(), tok.flags.toInt())
    }
    return tokens
}

private fun readLineEntries(linesBuf: CPointer<sl_line_entry_t>?, count: Int): List<LineEntry> {
    if (count <= 0 || linesBuf == null) {
        return emptyList()
    }
    val entries = ArrayList<LineEntry>(count)
    for (i in 0 until count) {
        val le = linesBuf[i]
        entries += LineEntry(le.token_offset.toInt(), le.token_count.toInt(), le.end_state.toInt(), le.flags.toInt())
    }
    return entries
}

private fun readHighlightResult(
    out: sl_highlight_out_t,
    linesBuf: CPointer<sl_line_entry_t>?,
    tokensBuf: CPointer<sl_token_t>?,
    columnUnit: ColumnUnit,
): HighlightResult {
    return HighlightResult(
        startLine = out.start_line.toInt(),
        totalLineCount = out.total_line_count.toInt(),
        exactFrontierLine = out.exact_frontier_line.toInt(),
        columnUnit = columnUnit,
        status = fromNativeAdvanceStatus(out.status),
        isApproximate = out.is_approximate,
        lines = readLineEntries(linesBuf, out.lines_count.toInt()),
        tokens = readTokens(tokensBuf, out.tokens_count.toInt()),
    )
}

private fun readAdvanceResult(res: sl_advance_result_t): AdvanceResult {
    return AdvanceResult(
        status = fromNativeAdvanceStatus(res.status),
        exactFrontierLine = res.exact_frontier_line.toInt(),
        processedLines = res.processed_lines.toInt(),
        hasStateChange = res.has_state_change,
        changedStartLine = res.changed_start_line.toInt(),
        changedLineCount = res.changed_line_count.toInt(),
    )
}

private fun utf8ByteLength(text: String): ULong {
    var bytes = 0L
    var i = 0
    val len = text.length
    while (i < len) {
        val c = text[i].code
        when {
            c < 0x80 -> {
                bytes += 1
                i += 1
            }
            c < 0x800 -> {
                bytes += 2
                i += 1
            }
            c in 0xD800..0xDBFF && i + 1 < len && text[i + 1].code in 0xDC00..0xDFFF -> {
                bytes += 4
                i += 2
            }
            else -> {
                bytes += 3
                i += 1
            }
        }
    }
    return bytes.toULong()
}

private fun checkStatus(err: sl_error_t, operation: String) {
    when (err) {
        SL_OK -> return
        SL_ERR_INVALID_ARG -> throw IllegalArgumentException("$operation failed: invalid argument")
        SL_ERR_INVALID_HANDLE -> throw IllegalStateException("$operation failed: invalid native handle")
        SL_ERR_SYNTAX_NOT_FOUND -> throw IllegalArgumentException("$operation failed: syntax not found")
        else -> throw IllegalStateException("$operation failed with native error code $err")
    }
}
