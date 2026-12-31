package com.qiplat.sweetline

import java.io.FileNotFoundException
import java.io.IOException
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemoryLayout
import java.lang.foreign.MemoryLayout.PathElement
import java.lang.foreign.MemorySegment
import java.lang.foreign.StructLayout
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_BOOLEAN
import java.lang.foreign.ValueLayout.JAVA_BYTE
import java.lang.foreign.ValueLayout.JAVA_INT
import java.lang.foreign.ValueLayout.JAVA_LONG
import java.lang.foreign.ValueLayout.JAVA_SHORT
import java.lang.invoke.MethodHandle
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import java.lang.invoke.VarHandle
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

actual class CancelToken actual constructor() : AutoCloseable {
    private val arena: Arena = Arena.ofShared()
    private val flagSegment: MemorySegment = arena.allocate(JAVA_INT)
    private val closed = AtomicBoolean(false)

    init {
        INT_HANDLE.setVolatile(flagSegment, 0L, 0)
    }

    actual fun cancel() {
        ensureOpen()
        INT_HANDLE.setVolatile(flagSegment, 0L, 1)
    }

    actual fun reset() {
        ensureOpen()
        INT_HANDLE.setVolatile(flagSegment, 0L, 0)
    }

    actual fun isCancelled(): Boolean {
        ensureOpen()
        return (INT_HANDLE.getVolatile(flagSegment, 0L) as Int) != 0
    }

    internal fun segment(): MemorySegment {
        ensureOpen()
        return flagSegment
    }

    actual override fun close() {
        if (closed.compareAndSet(false, true)) {
            arena.close()
        }
    }

    private fun ensureOpen() {
        check(!closed.get()) { "CancelToken is already closed" }
    }

    companion object {
        private val INT_HANDLE: VarHandle = JAVA_INT.varHandle()
    }
}

actual class Document actual constructor(uri: String, content: String) : AutoCloseable {
    internal val handle: MemorySegment = confined { arena ->
        val uriSeg = arena.allocateFrom(uri)
        val utf8 = content.toByteArray(StandardCharsets.UTF_8)
        val textSeg = SweetLineJvmNative.allocateUtf8Slice(arena, utf8)
        val created = SweetLineJvmNative.slDocumentCreate
            .invokeWithArguments(uriSeg, textSeg, utf8.size.toLong()) as MemorySegment
        check(created != MemorySegment.NULL) { "Failed to allocate native SweetLine document" }
        created
    }
    private var closed = false

    actual val uri: String
        @Synchronized get() {
            ensureOpen()
            val ptr = SweetLineJvmNative.slDocumentGetUri.invokeWithArguments(handle) as MemorySegment
            return if (ptr == MemorySegment.NULL) "" else ptr.reinterpret(Long.MAX_VALUE).getString(0, StandardCharsets.UTF_8)
        }

    actual val lineCount: Int
        @Synchronized get() {
            ensureOpen()
            return SweetLineJvmNative.slDocumentLineCount.invokeWithArguments(handle) as Int
        }

    @Synchronized
    actual fun setText(text: String) {
        ensureOpen()
        confined { arena ->
            val utf8 = text.toByteArray(StandardCharsets.UTF_8)
            val textSeg = SweetLineJvmNative.allocateUtf8Slice(arena, utf8)
            val err = SweetLineJvmNative.slDocumentSetText
                .invokeWithArguments(handle, textSeg, utf8.size.toLong()) as Int
            SweetLineJvmNative.checkStatus(err, "Document.setText")
        }
    }

    @Synchronized
    actual fun getText(): String {
        ensureOpen()
        return confined { arena ->
            val outLenSeg = arena.allocate(SweetLineJvmNative.SIZE_T)
            var buf = arena.allocate(INITIAL_TEXT_BUFFER_BYTES.toLong())
            var err = SweetLineJvmNative.slDocumentGetText
                .invokeWithArguments(handle, buf, INITIAL_TEXT_BUFFER_BYTES.toLong(), outLenSeg) as Int
            var needed = outLenSeg.get(SweetLineJvmNative.SIZE_T, 0)
            if (err == SweetLineJvmNative.SL_ERR_BUFFER_TOO_SMALL) {
                buf = arena.allocate(needed)
                err = SweetLineJvmNative.slDocumentGetText
                    .invokeWithArguments(handle, buf, needed, outLenSeg) as Int
                needed = outLenSeg.get(SweetLineJvmNative.SIZE_T, 0)
            }
            SweetLineJvmNative.checkStatus(err, "Document.getText")
            SweetLineJvmNative.readUtf8(buf, Math.toIntExact(needed))
        }
    }

    @Synchronized
    actual fun lineText(line: Int): String {
        ensureOpen()
        if (line < 0) {
            return ""
        }
        return confined { arena ->
            val outLenSeg = arena.allocate(SweetLineJvmNative.SIZE_T)
            var buf = arena.allocate(INITIAL_LINE_BUFFER_BYTES.toLong())
            var err = SweetLineJvmNative.slDocumentGetLine
                .invokeWithArguments(handle, line, buf, INITIAL_LINE_BUFFER_BYTES.toLong(), outLenSeg) as Int
            if (err == SweetLineJvmNative.SL_ERR_INVALID_ARG) {
                return@confined ""
            }
            var needed = outLenSeg.get(SweetLineJvmNative.SIZE_T, 0)
            if (err == SweetLineJvmNative.SL_ERR_BUFFER_TOO_SMALL) {
                buf = arena.allocate(needed)
                err = SweetLineJvmNative.slDocumentGetLine
                    .invokeWithArguments(handle, line, buf, needed, outLenSeg) as Int
                needed = outLenSeg.get(SweetLineJvmNative.SIZE_T, 0)
            }
            SweetLineJvmNative.checkStatus(err, "Document.lineText")
            SweetLineJvmNative.readUtf8(buf, Math.toIntExact(needed))
        }
    }

    @Synchronized
    actual fun patch(range: TextRange, newText: String, columnUnit: ColumnUnit): LineEdit {
        ensureOpen()
        return confined { arena ->
            val rangeSeg = SweetLineJvmNative.allocateRange(arena, range)
            val utf8 = newText.toByteArray(StandardCharsets.UTF_8)
            val textSeg = SweetLineJvmNative.allocateUtf8Slice(arena, utf8)
            val outEditSeg = arena.allocate(SweetLineJvmNative.SL_LINE_EDIT)
            val err = SweetLineJvmNative.slDocumentPatch.invokeWithArguments(
                handle,
                rangeSeg,
                textSeg,
                utf8.size.toLong(),
                columnUnit.value,
                outEditSeg,
            ) as Int
            SweetLineJvmNative.checkStatus(err, "Document.patch")
            SweetLineJvmNative.readLineEdit(outEditSeg)
        }
    }

    @Synchronized
    actual override fun close() {
        if (!closed) {
            closed = true
            SweetLineJvmNative.slDocumentDestroy.invokeWithArguments(handle)
        }
    }

    @Synchronized
    internal fun activeHandle(): MemorySegment {
        ensureOpen()
        return handle
    }

    private fun ensureOpen() {
        check(!closed) { "Document is already closed" }
    }

    companion object {
        private const val INITIAL_TEXT_BUFFER_BYTES = 4096
        private const val INITIAL_LINE_BUFFER_BYTES = 256
    }
}

actual class Engine actual constructor() : AutoCloseable {
    private val handle: MemorySegment = run {
        val created = SweetLineJvmNative.slEngineCreate.invokeWithArguments() as MemorySegment
        check(created != MemorySegment.NULL) { "Failed to allocate native SweetLine engine" }
        created
    }
    private var closed = false

    @Synchronized
    actual fun defineMacro(name: String) {
        ensureOpen()
        confined { arena ->
            val err = SweetLineJvmNative.slEngineDefineMacro
                .invokeWithArguments(handle, arena.allocateFrom(name)) as Int
            SweetLineJvmNative.checkStatus(err, "Engine.defineMacro")
        }
    }

    @Synchronized
    actual fun undefineMacro(name: String) {
        ensureOpen()
        confined { arena ->
            val err = SweetLineJvmNative.slEngineUndefineMacro
                .invokeWithArguments(handle, arena.allocateFrom(name)) as Int
            SweetLineJvmNative.checkStatus(err, "Engine.undefineMacro")
        }
    }

    @Synchronized
    actual fun registerStyle(name: String, styleId: Int) {
        ensureOpen()
        confined { arena ->
            val err = SweetLineJvmNative.slEngineRegisterStyle
                .invokeWithArguments(handle, arena.allocateFrom(name), styleId) as Int
            SweetLineJvmNative.checkStatus(err, "Engine.registerStyle")
        }
    }

    @Synchronized
    actual fun styleName(styleId: Int): String? {
        ensureOpen()
        val ptr = SweetLineJvmNative.slEngineStyleName.invokeWithArguments(handle, styleId) as MemorySegment
        return if (ptr == MemorySegment.NULL) null else ptr.reinterpret(Long.MAX_VALUE).getString(0, StandardCharsets.UTF_8)
    }

    @Synchronized
    @Throws(SyntaxCompileError::class)
    actual fun compileJson(json: String, inlineStyle: Boolean) {
        ensureOpen()
        confined { arena ->
            val errorSeg = arena.allocate(SweetLineJvmNative.SL_ERROR_INFO)
            val err = SweetLineJvmNative.slEngineCompileJson
                .invokeWithArguments(handle, arena.allocateFrom(json), inlineStyle, errorSeg) as Int
            if (err != SweetLineJvmNative.SL_OK) {
                throw SyntaxCompileError(err, SweetLineJvmNative.readErrorMessage(errorSeg))
            }
        }
    }

    @Synchronized
    @Throws(SyntaxCompileError::class)
    actual fun compileFile(path: String, inlineStyle: Boolean) {
        ensureOpen()
        confined { arena ->
            val errorSeg = arena.allocate(SweetLineJvmNative.SL_ERROR_INFO)
            val err = SweetLineJvmNative.slEngineCompileFile
                .invokeWithArguments(handle, arena.allocateFrom(path), inlineStyle, errorSeg) as Int
            if (err != SweetLineJvmNative.SL_OK) {
                throw SyntaxCompileError(err, SweetLineJvmNative.readErrorMessage(errorSeg))
            }
        }
    }

    @Synchronized
    actual fun getPalette(syntaxName: String): StylePalette? {
        ensureOpen()
        return confined { arena ->
            val nameSeg = arena.allocateFrom(syntaxName)
            val countSeg = arena.allocate(JAVA_INT)
            val hasInlineSeg = arena.allocate(JAVA_BOOLEAN)
            var err = SweetLineJvmNative.slEngineGetPalette
                .invokeWithArguments(handle, nameSeg, MemorySegment.NULL, 0, countSeg, hasInlineSeg) as Int
            if (err == SweetLineJvmNative.SL_ERR_SYNTAX_NOT_FOUND) {
                return@confined null
            }
            SweetLineJvmNative.checkStatus(err, "Engine.getPalette")
            val count = countSeg.get(JAVA_INT, 0)
            val hasInline = hasInlineSeg.get(JAVA_BOOLEAN, 0)
            if (!hasInline || count <= 0) {
                return@confined StylePalette(emptyList(), hasInline)
            }
            val stylesSeg = arena.allocate(SweetLineJvmNative.SL_STYLE, count.toLong())
            err = SweetLineJvmNative.slEngineGetPalette
                .invokeWithArguments(handle, nameSeg, stylesSeg, count, countSeg, hasInlineSeg) as Int
            SweetLineJvmNative.checkStatus(err, "Engine.getPalette")
            val written = countSeg.get(JAVA_INT, 0)
            StylePalette(SweetLineJvmNative.readStyles(stylesSeg, written), true)
        }
    }

    @Synchronized
    actual fun highlightText(syntaxOrFile: String, text: String, columnUnit: ColumnUnit): HighlightResult {
        ensureOpen()
        return confined { arena ->
            val syntaxSeg = arena.allocateFrom(syntaxOrFile)
            val utf8 = text.toByteArray(StandardCharsets.UTF_8)
            val textSeg = SweetLineJvmNative.allocateUtf8Slice(arena, utf8)

            var linesCap = INITIAL_LINES_CAPACITY
            var tokensCap = INITIAL_TOKENS_CAPACITY
            var linesSeg = arena.allocate(SweetLineJvmNative.SL_LINE_ENTRY, linesCap.toLong())
            var tokensSeg = arena.allocate(SweetLineJvmNative.SL_TOKEN, tokensCap.toLong())
            val outSeg = arena.allocate(SweetLineJvmNative.SL_HIGHLIGHT_OUT)

            while (true) {
                outSeg.set(ADDRESS, SweetLineJvmNative.OFF_HL_OUT_LINES, linesSeg)
                outSeg.set(JAVA_INT, SweetLineJvmNative.OFF_HL_OUT_LINES_CAP, linesCap)
                outSeg.set(JAVA_INT, SweetLineJvmNative.OFF_HL_OUT_LINES_COUNT, 0)
                outSeg.set(ADDRESS, SweetLineJvmNative.OFF_HL_OUT_TOKENS, tokensSeg)
                outSeg.set(JAVA_INT, SweetLineJvmNative.OFF_HL_OUT_TOKENS_CAP, tokensCap)
                outSeg.set(JAVA_INT, SweetLineJvmNative.OFF_HL_OUT_TOKENS_COUNT, 0)

                val err = SweetLineJvmNative.slEngineHighlightText.invokeWithArguments(
                    handle,
                    syntaxSeg,
                    textSeg,
                    utf8.size.toLong(),
                    columnUnit.value,
                    outSeg,
                ) as Int
                if (err == SweetLineJvmNative.SL_ERR_SYNTAX_NOT_FOUND) {
                    return@confined HighlightResult.empty(columnUnit)
                }
                if (err == SweetLineJvmNative.SL_ERR_BUFFER_TOO_SMALL) {
                    val needLines = outSeg.get(JAVA_INT, SweetLineJvmNative.OFF_HL_OUT_LINES_COUNT)
                    val needTokens = outSeg.get(JAVA_INT, SweetLineJvmNative.OFF_HL_OUT_TOKENS_COUNT)
                    if (needLines > linesCap) {
                        linesCap = needLines
                        linesSeg = arena.allocate(SweetLineJvmNative.SL_LINE_ENTRY, linesCap.toLong())
                    }
                    if (needTokens > tokensCap) {
                        tokensCap = needTokens
                        tokensSeg = arena.allocate(SweetLineJvmNative.SL_TOKEN, tokensCap.toLong())
                    }
                    continue
                }
                SweetLineJvmNative.checkStatus(err, "Engine.highlightText")
                return@confined SweetLineJvmNative.readHighlightResult(outSeg, linesSeg, tokensSeg, columnUnit)
            }
            @Suppress("UNREACHABLE_CODE")
            HighlightResult.empty(columnUnit)
        }
    }

    @Synchronized
    actual fun analyzeLine(
        syntaxOrFile: String,
        lineText: String,
        startState: Int,
        columnUnit: ColumnUnit,
    ): LineAnalyzeResult {
        ensureOpen()
        return confined { arena ->
            val syntaxSeg = arena.allocateFrom(syntaxOrFile)
            val utf8 = lineText.toByteArray(StandardCharsets.UTF_8)
            val textSeg = SweetLineJvmNative.allocateUtf8Slice(arena, utf8)

            var tokensCap = INITIAL_LINE_TOKENS_CAPACITY
            var tokensSeg = arena.allocate(SweetLineJvmNative.SL_TOKEN, tokensCap.toLong())
            val countSeg = arena.allocate(JAVA_INT)
            val endStateSeg = arena.allocate(JAVA_INT)
            val truncatedSeg = arena.allocate(JAVA_BOOLEAN)

            while (true) {
                val err = SweetLineJvmNative.slEngineAnalyzeLine.invokeWithArguments(
                    handle,
                    syntaxSeg,
                    textSeg,
                    utf8.size.toLong(),
                    startState,
                    columnUnit.value,
                    tokensSeg,
                    tokensCap,
                    countSeg,
                    endStateSeg,
                    truncatedSeg,
                ) as Int
                if (err == SweetLineJvmNative.SL_ERR_SYNTAX_NOT_FOUND) {
                    return@confined LineAnalyzeResult.empty()
                }
                if (err == SweetLineJvmNative.SL_ERR_BUFFER_TOO_SMALL) {
                    tokensCap = countSeg.get(JAVA_INT, 0)
                    tokensSeg = arena.allocate(SweetLineJvmNative.SL_TOKEN, tokensCap.toLong())
                    continue
                }
                SweetLineJvmNative.checkStatus(err, "Engine.analyzeLine")
                val count = countSeg.get(JAVA_INT, 0)
                val endState = endStateSeg.get(JAVA_INT, 0)
                val truncated = truncatedSeg.get(JAVA_BOOLEAN, 0)
                return@confined LineAnalyzeResult(SweetLineJvmNative.readTokens(tokensSeg, count), endState, truncated)
            }
            @Suppress("UNREACHABLE_CODE")
            LineAnalyzeResult.empty()
        }
    }

    @Synchronized
    actual fun analyzeIndentGuides(syntaxOrFile: String, text: String, tabSize: Int): IndentGuideResult {
        ensureOpen()
        return confined { arena ->
            val syntaxSeg = arena.allocateFrom(syntaxOrFile)
            val utf8 = text.toByteArray(StandardCharsets.UTF_8)
            val textSeg = SweetLineJvmNative.allocateUtf8Slice(arena, utf8)

            var cap = INITIAL_INT_CAPACITY
            var dataSeg = arena.allocate(JAVA_INT, cap.toLong())
            val bufSeg = arena.allocate(SweetLineJvmNative.SL_INT_BUFFER)

            while (true) {
                bufSeg.set(ADDRESS, SweetLineJvmNative.OFF_INT_BUF_DATA, dataSeg)
                bufSeg.set(JAVA_INT, SweetLineJvmNative.OFF_INT_BUF_CAP, cap)
                bufSeg.set(JAVA_INT, SweetLineJvmNative.OFF_INT_BUF_LEN, 0)

                val err = SweetLineJvmNative.slEngineAnalyzeIndentGuides.invokeWithArguments(
                    handle,
                    syntaxSeg,
                    textSeg,
                    utf8.size.toLong(),
                    tabSize,
                    bufSeg,
                ) as Int
                if (err == SweetLineJvmNative.SL_ERR_SYNTAX_NOT_FOUND) {
                    return@confined IndentGuideResult.empty()
                }
                if (err == SweetLineJvmNative.SL_ERR_BUFFER_TOO_SMALL) {
                    cap = bufSeg.get(JAVA_INT, SweetLineJvmNative.OFF_INT_BUF_LEN)
                    dataSeg = arena.allocate(JAVA_INT, cap.toLong())
                    continue
                }
                SweetLineJvmNative.checkStatus(err, "Engine.analyzeIndentGuides")
                val length = bufSeg.get(JAVA_INT, SweetLineJvmNative.OFF_INT_BUF_LEN)
                return@confined NativeBufferParser.readIndentGuideResult(length) { idx ->
                    dataSeg.getAtIndex(JAVA_INT, idx.toLong())
                }
            }
            @Suppress("UNREACHABLE_CODE")
            IndentGuideResult.empty()
        }
    }

    @Synchronized
    actual fun analyzeBracketPairs(syntaxOrFile: String, text: String, columnUnit: ColumnUnit): BracketResult {
        ensureOpen()
        return confined { arena ->
            val syntaxSeg = arena.allocateFrom(syntaxOrFile)
            val utf8 = text.toByteArray(StandardCharsets.UTF_8)
            val textSeg = SweetLineJvmNative.allocateUtf8Slice(arena, utf8)

            var cap = INITIAL_INT_CAPACITY
            var dataSeg = arena.allocate(JAVA_INT, cap.toLong())
            val bufSeg = arena.allocate(SweetLineJvmNative.SL_INT_BUFFER)

            while (true) {
                bufSeg.set(ADDRESS, SweetLineJvmNative.OFF_INT_BUF_DATA, dataSeg)
                bufSeg.set(JAVA_INT, SweetLineJvmNative.OFF_INT_BUF_CAP, cap)
                bufSeg.set(JAVA_INT, SweetLineJvmNative.OFF_INT_BUF_LEN, 0)

                val err = SweetLineJvmNative.slEngineAnalyzeBracketPairs.invokeWithArguments(
                    handle,
                    syntaxSeg,
                    textSeg,
                    utf8.size.toLong(),
                    columnUnit.value,
                    bufSeg,
                ) as Int
                if (err == SweetLineJvmNative.SL_ERR_SYNTAX_NOT_FOUND) {
                    return@confined BracketResult.empty()
                }
                if (err == SweetLineJvmNative.SL_ERR_BUFFER_TOO_SMALL) {
                    cap = bufSeg.get(JAVA_INT, SweetLineJvmNative.OFF_INT_BUF_LEN)
                    dataSeg = arena.allocate(JAVA_INT, cap.toLong())
                    continue
                }
                SweetLineJvmNative.checkStatus(err, "Engine.analyzeBracketPairs")
                val length = bufSeg.get(JAVA_INT, SweetLineJvmNative.OFF_INT_BUF_LEN)
                return@confined NativeBufferParser.readBracketResult(length) { idx ->
                    dataSeg.getAtIndex(JAVA_INT, idx.toLong())
                }
            }
            @Suppress("UNREACHABLE_CODE")
            BracketResult.empty()
        }
    }

    @Synchronized
    actual fun createAnalyzer(fileName: String, source: LineSource, config: AnalyzerConfig): Analyzer? {
        ensureOpen()
        val bridge = JvmLineSourceBridge(source)
        return try {
            confined { arena ->
                val cfgSeg = SweetLineJvmNative.allocateAnalyzerConfig(arena, config)
                val analyzerHandle = SweetLineJvmNative.slAnalyzerCreate.invokeWithArguments(
                    handle,
                    arena.allocateFrom(fileName),
                    bridge.structSegment(),
                    cfgSeg,
                ) as MemorySegment
                bridge.rethrowIfError()
                if (analyzerHandle == MemorySegment.NULL) {
                    bridge.close()
                    null
                } else {
                    Analyzer(analyzerHandle, bridge, ownsHandle = true)
                }
            }
        } catch (t: Throwable) {
            bridge.close()
            throw t
        }
    }

    @Synchronized
    actual fun createAnalyzerBySyntax(syntaxName: String, source: LineSource, config: AnalyzerConfig): Analyzer? {
        ensureOpen()
        val bridge = JvmLineSourceBridge(source)
        return try {
            confined { arena ->
                val cfgSeg = SweetLineJvmNative.allocateAnalyzerConfig(arena, config)
                val analyzerHandle = SweetLineJvmNative.slAnalyzerCreateBySyntax.invokeWithArguments(
                    handle,
                    arena.allocateFrom(syntaxName),
                    bridge.structSegment(),
                    cfgSeg,
                ) as MemorySegment
                bridge.rethrowIfError()
                if (analyzerHandle == MemorySegment.NULL) {
                    bridge.close()
                    null
                } else {
                    Analyzer(analyzerHandle, bridge, ownsHandle = true)
                }
            }
        } catch (t: Throwable) {
            bridge.close()
            throw t
        }
    }

    @Synchronized
    actual fun createDocumentAnalyzer(
        document: Document,
        syntaxOrFile: String?,
        config: AnalyzerConfig,
    ): DocumentAnalyzer? {
        ensureOpen()
        return confined { arena ->
            val routeSeg = if (syntaxOrFile != null) arena.allocateFrom(syntaxOrFile) else MemorySegment.NULL
            val cfgSeg = SweetLineJvmNative.allocateAnalyzerConfig(arena, config)
            val analyzerHandle = SweetLineJvmNative.slAnalyzerCreateForDocument.invokeWithArguments(
                handle,
                routeSeg,
                document.activeHandle(),
                cfgSeg,
            ) as MemorySegment
            if (analyzerHandle == MemorySegment.NULL) {
                null
            } else {
                DocumentAnalyzer(document, Analyzer(analyzerHandle, null, ownsHandle = false))
            }
        }
    }

    @Synchronized
    actual override fun close() {
        if (!closed) {
            closed = true
            SweetLineJvmNative.slEngineDestroy.invokeWithArguments(handle)
        }
    }

    private fun ensureOpen() {
        check(!closed) { "Engine is already closed" }
    }

    companion object {
        private const val INITIAL_LINES_CAPACITY = 64
        private const val INITIAL_TOKENS_CAPACITY = 256
        private const val INITIAL_LINE_TOKENS_CAPACITY = 64
        private const val INITIAL_INT_CAPACITY = 256
    }
}

actual class Analyzer internal constructor(
    private val handle: MemorySegment,
    private val lineSourceBridge: JvmLineSourceBridge?,
    private val ownsHandle: Boolean,
) : AutoCloseable {
    private var linesArena: Arena? = null
    private var linesBuffer: MemorySegment = MemorySegment.NULL
    private var linesCapacity: Int = 0

    private var tokensArena: Arena? = null
    private var tokensBuffer: MemorySegment = MemorySegment.NULL
    private var tokensCapacity: Int = 0

    private var intArena: Arena? = null
    private var intBuffer: MemorySegment = MemorySegment.NULL
    private var intCapacity: Int = 0

    private var closed: Boolean = false

    actual val highlightFrontier: Int
        @Synchronized get() {
            ensureOpen()
            return SweetLineJvmNative.slAnalyzerHighlightFrontier.invokeWithArguments(handle) as Int
        }

    actual val structureFrontier: Int
        @Synchronized get() {
            ensureOpen()
            return SweetLineJvmNative.slAnalyzerStructureFrontier.invokeWithArguments(handle) as Int
        }

    actual fun applyEdit(edit: LineEdit, localBudget: Budget?): EditResult {
        return applyEdits(listOf(edit), localBudget)
    }

    @Synchronized
    actual fun applyEdits(edits: List<LineEdit>, localBudget: Budget?): EditResult {
        ensureOpen()
        return confined { arena ->
            val count = edits.size
            val editsSeg = if (count > 0) {
                val seg = arena.allocate(SweetLineJvmNative.SL_LINE_EDIT, count.toLong())
                val stride = SweetLineJvmNative.SL_LINE_EDIT.byteSize()
                for (i in 0 until count) {
                    val edit = edits[i]
                    val base = i * stride
                    seg.set(JAVA_INT, base + SweetLineJvmNative.OFF_LINE_EDIT_START, edit.startLine)
                    seg.set(JAVA_INT, base + SweetLineJvmNative.OFF_LINE_EDIT_OLD_END, edit.oldEndLine)
                    seg.set(JAVA_INT, base + SweetLineJvmNative.OFF_LINE_EDIT_NEW_END, edit.newEndLine)
                }
                seg
            } else {
                MemorySegment.NULL
            }
            val budgetSeg = SweetLineJvmNative.allocateBudget(arena, localBudget)
            val resultSeg = arena.allocate(SweetLineJvmNative.SL_EDIT_RESULT)
            val err = SweetLineJvmNative.slAnalyzerApplyEdits.invokeWithArguments(
                handle,
                editsSeg,
                count.toLong(),
                budgetSeg,
                resultSeg,
            ) as Int
            rethrowUpcallErrorIfAny()
            SweetLineJvmNative.checkStatus(err, "Analyzer.applyEdits")
            SweetLineJvmNative.readEditResult(resultSeg)
        }
    }

    @Synchronized
    actual fun advanceHighlight(targetLine: Int, budget: Budget?): AdvanceResult {
        ensureOpen()
        require(targetLine >= 0) { "targetLine must be non-negative: $targetLine" }
        return confined { arena ->
            val budgetSeg = SweetLineJvmNative.allocateBudget(arena, budget)
            val resultSeg = arena.allocate(SweetLineJvmNative.SL_ADVANCE_RESULT)
            val err = SweetLineJvmNative.slAnalyzerAdvanceHighlight
                .invokeWithArguments(handle, targetLine, budgetSeg, resultSeg) as Int
            rethrowUpcallErrorIfAny()
            SweetLineJvmNative.checkStatus(err, "Analyzer.advanceHighlight")
            SweetLineJvmNative.readAdvanceResult(resultSeg)
        }
    }

    @Synchronized
    actual fun advanceStructure(targetLine: Int, budget: Budget?): AdvanceResult {
        ensureOpen()
        require(targetLine >= 0) { "targetLine must be non-negative: $targetLine" }
        return confined { arena ->
            val budgetSeg = SweetLineJvmNative.allocateBudget(arena, budget)
            val resultSeg = arena.allocate(SweetLineJvmNative.SL_ADVANCE_RESULT)
            val err = SweetLineJvmNative.slAnalyzerAdvanceStructure
                .invokeWithArguments(handle, targetLine, budgetSeg, resultSeg) as Int
            rethrowUpcallErrorIfAny()
            SweetLineJvmNative.checkStatus(err, "Analyzer.advanceStructure")
            SweetLineJvmNative.readAdvanceResult(resultSeg)
        }
    }

    @Synchronized
    actual fun queryHighlight(
        startLine: Int,
        lineCount: Int,
        columnUnit: ColumnUnit,
        mode: HighlightMode,
        budget: Budget?,
    ): HighlightResult {
        ensureOpen()
        require(startLine >= 0 && lineCount >= 0) { "startLine and lineCount must be non-negative" }
        ensureLinesCapacity(max(INITIAL_LINES_CAPACITY, lineCount))
        ensureTokensCapacity(INITIAL_TOKENS_CAPACITY)

        return confined { arena ->
            val optSeg = SweetLineJvmNative.allocateHighlightOptions(arena, columnUnit, mode, budget)
            val outSeg = arena.allocate(SweetLineJvmNative.SL_HIGHLIGHT_OUT)

            while (true) {
                outSeg.set(ADDRESS, SweetLineJvmNative.OFF_HL_OUT_LINES, linesBuffer)
                outSeg.set(JAVA_INT, SweetLineJvmNative.OFF_HL_OUT_LINES_CAP, linesCapacity)
                outSeg.set(JAVA_INT, SweetLineJvmNative.OFF_HL_OUT_LINES_COUNT, 0)
                outSeg.set(ADDRESS, SweetLineJvmNative.OFF_HL_OUT_TOKENS, tokensBuffer)
                outSeg.set(JAVA_INT, SweetLineJvmNative.OFF_HL_OUT_TOKENS_CAP, tokensCapacity)
                outSeg.set(JAVA_INT, SweetLineJvmNative.OFF_HL_OUT_TOKENS_COUNT, 0)

                val err = SweetLineJvmNative.slAnalyzerQueryHighlight
                    .invokeWithArguments(handle, startLine, lineCount, optSeg, outSeg) as Int
                rethrowUpcallErrorIfAny()
                if (err == SweetLineJvmNative.SL_ERR_BUFFER_TOO_SMALL) {
                    ensureLinesCapacity(outSeg.get(JAVA_INT, SweetLineJvmNative.OFF_HL_OUT_LINES_COUNT))
                    ensureTokensCapacity(outSeg.get(JAVA_INT, SweetLineJvmNative.OFF_HL_OUT_TOKENS_COUNT))
                    continue
                }
                SweetLineJvmNative.checkStatus(err, "Analyzer.queryHighlight")
                return@confined SweetLineJvmNative.readHighlightResult(outSeg, linesBuffer, tokensBuffer, columnUnit)
            }
            @Suppress("UNREACHABLE_CODE")
            HighlightResult.empty(columnUnit)
        }
    }

    @Synchronized
    actual fun queryIndentGuides(startLine: Int, lineCount: Int, budget: Budget?): IndentGuideResult {
        ensureOpen()
        require(startLine >= 0 && lineCount >= 0) { "startLine and lineCount must be non-negative" }
        ensureIntCapacity(INITIAL_INT_CAPACITY)

        return confined { arena ->
            val budgetSeg = SweetLineJvmNative.allocateBudget(arena, budget)
            val bufSeg = arena.allocate(SweetLineJvmNative.SL_INT_BUFFER)

            while (true) {
                bufSeg.set(ADDRESS, SweetLineJvmNative.OFF_INT_BUF_DATA, intBuffer)
                bufSeg.set(JAVA_INT, SweetLineJvmNative.OFF_INT_BUF_CAP, intCapacity)
                bufSeg.set(JAVA_INT, SweetLineJvmNative.OFF_INT_BUF_LEN, 0)

                val err = SweetLineJvmNative.slAnalyzerQueryIndentGuides
                    .invokeWithArguments(handle, startLine, lineCount, budgetSeg, bufSeg) as Int
                rethrowUpcallErrorIfAny()
                if (err == SweetLineJvmNative.SL_ERR_BUFFER_TOO_SMALL) {
                    ensureIntCapacity(bufSeg.get(JAVA_INT, SweetLineJvmNative.OFF_INT_BUF_LEN))
                    continue
                }
                SweetLineJvmNative.checkStatus(err, "Analyzer.queryIndentGuides")
                val length = bufSeg.get(JAVA_INT, SweetLineJvmNative.OFF_INT_BUF_LEN)
                return@confined NativeBufferParser.readIndentGuideResult(length) { idx ->
                    intBuffer.getAtIndex(JAVA_INT, idx.toLong())
                }
            }
            @Suppress("UNREACHABLE_CODE")
            IndentGuideResult.empty()
        }
    }

    @Synchronized
    actual fun queryBracketPairs(
        startLine: Int,
        lineCount: Int,
        columnUnit: ColumnUnit,
        budget: Budget?,
    ): BracketResult {
        ensureOpen()
        require(startLine >= 0 && lineCount >= 0) { "startLine and lineCount must be non-negative" }
        ensureIntCapacity(INITIAL_INT_CAPACITY)

        return confined { arena ->
            val budgetSeg = SweetLineJvmNative.allocateBudget(arena, budget)
            val bufSeg = arena.allocate(SweetLineJvmNative.SL_INT_BUFFER)

            while (true) {
                bufSeg.set(ADDRESS, SweetLineJvmNative.OFF_INT_BUF_DATA, intBuffer)
                bufSeg.set(JAVA_INT, SweetLineJvmNative.OFF_INT_BUF_CAP, intCapacity)
                bufSeg.set(JAVA_INT, SweetLineJvmNative.OFF_INT_BUF_LEN, 0)

                val err = SweetLineJvmNative.slAnalyzerQueryBracketPairs
                    .invokeWithArguments(handle, startLine, lineCount, columnUnit.value, budgetSeg, bufSeg) as Int
                rethrowUpcallErrorIfAny()
                if (err == SweetLineJvmNative.SL_ERR_BUFFER_TOO_SMALL) {
                    ensureIntCapacity(bufSeg.get(JAVA_INT, SweetLineJvmNative.OFF_INT_BUF_LEN))
                    continue
                }
                SweetLineJvmNative.checkStatus(err, "Analyzer.queryBracketPairs")
                val length = bufSeg.get(JAVA_INT, SweetLineJvmNative.OFF_INT_BUF_LEN)
                return@confined NativeBufferParser.readBracketResult(length) { idx ->
                    intBuffer.getAtIndex(JAVA_INT, idx.toLong())
                }
            }
            @Suppress("UNREACHABLE_CODE")
            BracketResult.empty()
        }
    }

    @Synchronized
    actual fun findMatchingBracket(
        line: Int,
        column: Int,
        columnUnit: ColumnUnit,
        budget: Budget?,
    ): BracketMatch? {
        ensureOpen()
        if (line < 0 || column < 0) {
            return null
        }
        return confined { arena ->
            val budgetSeg = SweetLineJvmNative.allocateBudget(arena, budget)
            val matchSeg = arena.allocate(SweetLineJvmNative.SL_BRACKET_MATCH)
            val found = SweetLineJvmNative.slAnalyzerFindMatchingBracket
                .invokeWithArguments(handle, line, column, columnUnit.value, budgetSeg, matchSeg) as Boolean
            rethrowUpcallErrorIfAny()
            if (found) SweetLineJvmNative.readBracketMatch(matchSeg) else null
        }
    }

    @Synchronized
    internal fun destroyInternal() {
        if (!closed) {
            closed = true
            try {
                SweetLineJvmNative.slAnalyzerDestroy.invokeWithArguments(handle)
            } finally {
                lineSourceBridge?.close()
                linesArena?.close()
                linesArena = null
                linesBuffer = MemorySegment.NULL
                linesCapacity = 0
                tokensArena?.close()
                tokensArena = null
                tokensBuffer = MemorySegment.NULL
                tokensCapacity = 0
                intArena?.close()
                intArena = null
                intBuffer = MemorySegment.NULL
                intCapacity = 0
            }
        }
    }

    @Synchronized
    actual override fun close() {
        if (!ownsHandle) {
            return
        }
        destroyInternal()
    }

    private fun ensureOpen() {
        check(!closed) { "Analyzer is already closed" }
    }

    private fun ensureLinesCapacity(required: Int) {
        if (required <= linesCapacity) {
            return
        }
        val newCap = max(required, max(INITIAL_LINES_CAPACITY, linesCapacity * 2))
        val newArena = Arena.ofShared()
        val newBuf = newArena.allocate(SweetLineJvmNative.SL_LINE_ENTRY, newCap.toLong())
        val oldArena = linesArena
        linesArena = newArena
        linesBuffer = newBuf
        linesCapacity = newCap
        oldArena?.close()
    }

    private fun ensureTokensCapacity(required: Int) {
        if (required <= tokensCapacity) {
            return
        }
        val newCap = max(required, max(INITIAL_TOKENS_CAPACITY, tokensCapacity * 2))
        val newArena = Arena.ofShared()
        val newBuf = newArena.allocate(SweetLineJvmNative.SL_TOKEN, newCap.toLong())
        val oldArena = tokensArena
        tokensArena = newArena
        tokensBuffer = newBuf
        tokensCapacity = newCap
        oldArena?.close()
    }

    private fun ensureIntCapacity(required: Int) {
        if (required <= intCapacity) {
            return
        }
        val newCap = max(required, max(INITIAL_INT_CAPACITY, intCapacity * 2))
        val newArena = Arena.ofShared()
        val newBuf = newArena.allocate(JAVA_INT, newCap.toLong())
        val oldArena = intArena
        intArena = newArena
        intBuffer = newBuf
        intCapacity = newCap
        oldArena?.close()
    }

    private fun rethrowUpcallErrorIfAny() {
        lineSourceBridge?.rethrowIfError()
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

internal class JvmLineSourceBridge(private val source: LineSource) : AutoCloseable {
    private val upcallArena: Arena = Arena.ofShared()
    private val lineSourceStruct: MemorySegment
    private var lineBufferArena: Arena? = Arena.ofShared()
    private var lineBuffer: MemorySegment = lineBufferArena!!.allocate(INITIAL_LINE_BUFFER_BYTES.toLong())
    private var lineBufferCapacity: Int = INITIAL_LINE_BUFFER_BYTES
    @Volatile private var lastError: Throwable? = null
    private val closed = AtomicBoolean(false)

    init {
        try {
            val lookup = MethodHandles.lookup()
            val lineCountTarget = lookup.findVirtual(
                JvmLineSourceBridge::class.java,
                "onLineCount",
                MethodType.methodType(Int::class.javaPrimitiveType, MemorySegment::class.java),
            ).bindTo(this)
            val readLineTarget = lookup.findVirtual(
                JvmLineSourceBridge::class.java,
                "onReadLine",
                MethodType.methodType(
                    Boolean::class.javaPrimitiveType,
                    MemorySegment::class.java,
                    Int::class.javaPrimitiveType,
                    MemorySegment::class.java,
                    MemorySegment::class.java,
                ),
            ).bindTo(this)

            val lineCountStub = SweetLineJvmNative.LINKER.upcallStub(
                lineCountTarget,
                SweetLineJvmNative.LINE_COUNT_UPCALL_DESC,
                upcallArena,
            )
            val readLineStub = SweetLineJvmNative.LINKER.upcallStub(
                readLineTarget,
                SweetLineJvmNative.READ_LINE_UPCALL_DESC,
                upcallArena,
            )

            lineSourceStruct = upcallArena.allocate(SweetLineJvmNative.SL_LINE_SOURCE)
            lineSourceStruct.set(ADDRESS, SweetLineJvmNative.OFF_LINE_SOURCE_USER_DATA, MemorySegment.NULL)
            lineSourceStruct.set(ADDRESS, SweetLineJvmNative.OFF_LINE_SOURCE_LINE_COUNT, lineCountStub)
            lineSourceStruct.set(ADDRESS, SweetLineJvmNative.OFF_LINE_SOURCE_READ_LINE, readLineStub)
        } catch (t: Throwable) {
            close()
            throw RuntimeException("Failed to initialize LineSource upcall bridge", t)
        }
    }

    fun structSegment(): MemorySegment = lineSourceStruct

    fun rethrowIfError() {
        val error = lastError ?: return
        lastError = null
        throw error
    }

    fun onLineCount(@Suppress("UNUSED_PARAMETER") userData: MemorySegment): Int {
        return try {
            max(0, source.lineCount())
        } catch (t: Throwable) {
            lastError = t
            0
        }
    }

    fun onReadLine(
        @Suppress("UNUSED_PARAMETER") userData: MemorySegment,
        line: Int,
        outPtr: MemorySegment,
        outLen: MemorySegment,
    ): Boolean {
        return try {
            val text = source.readLine(line) ?: return false
            val ptrSlot = outPtr.reinterpret(ADDRESS.byteSize())
            val lenSlot = outLen.reinterpret(SweetLineJvmNative.SIZE_T.byteSize())
            if (text.isEmpty()) {
                ptrSlot.set(ADDRESS, 0, MemorySegment.NULL)
                lenSlot.set(SweetLineJvmNative.SIZE_T, 0, 0L)
                return true
            }
            val utf8 = text.toByteArray(StandardCharsets.UTF_8)
            ensureLineBufferCapacity(utf8.size)
            MemorySegment.copy(utf8, 0, lineBuffer, JAVA_BYTE, 0, utf8.size)
            ptrSlot.set(ADDRESS, 0, lineBuffer)
            lenSlot.set(SweetLineJvmNative.SIZE_T, 0, utf8.size.toLong())
            true
        } catch (t: Throwable) {
            lastError = t
            false
        }
    }

    private fun ensureLineBufferCapacity(required: Int) {
        if (required <= lineBufferCapacity) {
            return
        }
        val newCap = max(required, lineBufferCapacity * 2)
        val newArena = Arena.ofShared()
        val newBuf = newArena.allocate(newCap.toLong())
        val oldArena = lineBufferArena
        lineBufferArena = newArena
        lineBuffer = newBuf
        lineBufferCapacity = newCap
        oldArena?.close()
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            lineBufferArena?.close()
            lineBufferArena = null
            lineBuffer = MemorySegment.NULL
            lineBufferCapacity = 0
            upcallArena.close()
        }
    }

    companion object {
        private const val INITIAL_LINE_BUFFER_BYTES = 4096
    }
}

private object SweetLineJvmNative {
    private const val LIB_PATH_KEY = "sweetline.lib.path"
    private const val NATIVE_RESOURCE_ROOT = "/native/"
    private const val LOAD_LIBRARY_ERROR =
        "Cannot load native library 'sweetline'. Set -Dsweetline.lib.path=<dir-or-file> or add the library to java.library.path."

    const val SL_OK = 0
    const val SL_ERR_INVALID_HANDLE = 1
    const val SL_ERR_INVALID_ARG = 2
    const val SL_ERR_SYNTAX_NOT_FOUND = 3
    const val SL_ERR_BUFFER_TOO_SMALL = 4

    val SIZE_T: ValueLayout.OfLong = JAVA_LONG
    val LINKER: Linker = Linker.nativeLinker()
    private val lookup: SymbolLookup = loadLibraryLookup()

    val SL_ERROR_INFO: StructLayout = MemoryLayout.structLayout(
        JAVA_INT.withName("code"),
        MemoryLayout.sequenceLayout(256, JAVA_BYTE).withName("message"),
    ).withName("sl_error_info_t")
    val OFF_ERROR_MESSAGE: Long = SL_ERROR_INFO.byteOffset(PathElement.groupElement("message"))

    val SL_STYLE: StructLayout = MemoryLayout.structLayout(
        JAVA_INT.withName("foreground"),
        JAVA_INT.withName("background"),
        JAVA_SHORT.withName("flags"),
        JAVA_SHORT.withName("reserved"),
    ).withName("sl_style_t")
    val OFF_STYLE_FOREGROUND: Long = SL_STYLE.byteOffset(PathElement.groupElement("foreground"))
    val OFF_STYLE_BACKGROUND: Long = SL_STYLE.byteOffset(PathElement.groupElement("background"))
    val OFF_STYLE_FLAGS: Long = SL_STYLE.byteOffset(PathElement.groupElement("flags"))

    val SL_TOKEN: StructLayout = MemoryLayout.structLayout(
        JAVA_INT.withName("start"),
        JAVA_INT.withName("length"),
        JAVA_SHORT.withName("style_id"),
        JAVA_SHORT.withName("flags"),
    ).withName("sl_token_t")
    val OFF_TOKEN_START: Long = SL_TOKEN.byteOffset(PathElement.groupElement("start"))
    val OFF_TOKEN_LENGTH: Long = SL_TOKEN.byteOffset(PathElement.groupElement("length"))
    val OFF_TOKEN_STYLE_ID: Long = SL_TOKEN.byteOffset(PathElement.groupElement("style_id"))
    val OFF_TOKEN_FLAGS: Long = SL_TOKEN.byteOffset(PathElement.groupElement("flags"))

    val SL_LINE_ENTRY: StructLayout = MemoryLayout.structLayout(
        JAVA_INT.withName("token_offset"),
        JAVA_INT.withName("token_count"),
        JAVA_INT.withName("end_state"),
        JAVA_BYTE.withName("flags"),
        MemoryLayout.paddingLayout(3),
    ).withName("sl_line_entry_t")
    val OFF_LINE_ENTRY_TOKEN_OFFSET: Long = SL_LINE_ENTRY.byteOffset(PathElement.groupElement("token_offset"))
    val OFF_LINE_ENTRY_TOKEN_COUNT: Long = SL_LINE_ENTRY.byteOffset(PathElement.groupElement("token_count"))
    val OFF_LINE_ENTRY_END_STATE: Long = SL_LINE_ENTRY.byteOffset(PathElement.groupElement("end_state"))
    val OFF_LINE_ENTRY_FLAGS: Long = SL_LINE_ENTRY.byteOffset(PathElement.groupElement("flags"))

    val SL_LINE_SOURCE: StructLayout = MemoryLayout.structLayout(
        ADDRESS.withName("user_data"),
        ADDRESS.withName("line_count"),
        ADDRESS.withName("read_line"),
    ).withName("sl_line_source_t")
    val OFF_LINE_SOURCE_USER_DATA: Long = SL_LINE_SOURCE.byteOffset(PathElement.groupElement("user_data"))
    val OFF_LINE_SOURCE_LINE_COUNT: Long = SL_LINE_SOURCE.byteOffset(PathElement.groupElement("line_count"))
    val OFF_LINE_SOURCE_READ_LINE: Long = SL_LINE_SOURCE.byteOffset(PathElement.groupElement("read_line"))

    val SL_LINE_EDIT: StructLayout = MemoryLayout.structLayout(
        JAVA_INT.withName("start_line"),
        JAVA_INT.withName("old_end_line"),
        JAVA_INT.withName("new_end_line"),
    ).withName("sl_line_edit_t")
    val OFF_LINE_EDIT_START: Long = SL_LINE_EDIT.byteOffset(PathElement.groupElement("start_line"))
    val OFF_LINE_EDIT_OLD_END: Long = SL_LINE_EDIT.byteOffset(PathElement.groupElement("old_end_line"))
    val OFF_LINE_EDIT_NEW_END: Long = SL_LINE_EDIT.byteOffset(PathElement.groupElement("new_end_line"))

    val SL_RANGE: StructLayout = MemoryLayout.structLayout(
        JAVA_INT.withName("start_line"),
        JAVA_INT.withName("start_col"),
        JAVA_INT.withName("end_line"),
        JAVA_INT.withName("end_col"),
    ).withName("sl_range_t")
    val OFF_RANGE_START_LINE: Long = SL_RANGE.byteOffset(PathElement.groupElement("start_line"))
    val OFF_RANGE_START_COL: Long = SL_RANGE.byteOffset(PathElement.groupElement("start_col"))
    val OFF_RANGE_END_LINE: Long = SL_RANGE.byteOffset(PathElement.groupElement("end_line"))
    val OFF_RANGE_END_COL: Long = SL_RANGE.byteOffset(PathElement.groupElement("end_col"))

    val SL_BUDGET: StructLayout = MemoryLayout.structLayout(
        JAVA_INT.withName("max_lines"),
        JAVA_INT.withName("max_bytes"),
        JAVA_LONG.withName("max_microseconds"),
        ADDRESS.withName("cancel_flag"),
    ).withName("sl_budget_t")
    val OFF_BUDGET_MAX_LINES: Long = SL_BUDGET.byteOffset(PathElement.groupElement("max_lines"))
    val OFF_BUDGET_MAX_BYTES: Long = SL_BUDGET.byteOffset(PathElement.groupElement("max_bytes"))
    val OFF_BUDGET_MAX_US: Long = SL_BUDGET.byteOffset(PathElement.groupElement("max_microseconds"))
    val OFF_BUDGET_CANCEL_FLAG: Long = SL_BUDGET.byteOffset(PathElement.groupElement("cancel_flag"))

    val SL_ANALYZER_CONFIG: StructLayout = MemoryLayout.structLayout(
        JAVA_INT.withName("tab_size"),
        JAVA_INT.withName("max_line_bytes"),
        JAVA_LONG.withName("regex_retry_limit"),
        JAVA_INT.withName("approximate_lookback"),
        JAVA_BOOLEAN.withName("enable_indent_guides"),
        JAVA_BOOLEAN.withName("enable_bracket_pairs"),
        MemoryLayout.paddingLayout(2),
    ).withName("sl_analyzer_config_t")
    val OFF_CFG_TAB_SIZE: Long = SL_ANALYZER_CONFIG.byteOffset(PathElement.groupElement("tab_size"))
    val OFF_CFG_MAX_LINE_BYTES: Long = SL_ANALYZER_CONFIG.byteOffset(PathElement.groupElement("max_line_bytes"))
    val OFF_CFG_REGEX_RETRY: Long = SL_ANALYZER_CONFIG.byteOffset(PathElement.groupElement("regex_retry_limit"))
    val OFF_CFG_APPROX_LOOKBACK: Long = SL_ANALYZER_CONFIG.byteOffset(PathElement.groupElement("approximate_lookback"))
    val OFF_CFG_INDENT_GUIDES: Long = SL_ANALYZER_CONFIG.byteOffset(PathElement.groupElement("enable_indent_guides"))
    val OFF_CFG_BRACKET_PAIRS: Long = SL_ANALYZER_CONFIG.byteOffset(PathElement.groupElement("enable_bracket_pairs"))

    val SL_EDIT_RESULT: StructLayout = MemoryLayout.structLayout(
        JAVA_BOOLEAN.withName("converged"),
        MemoryLayout.paddingLayout(3),
        JAVA_INT.withName("dirty_start_line"),
        JAVA_INT.withName("dirty_line_count"),
        JAVA_INT.withName("exact_frontier_line"),
    ).withName("sl_edit_result_t")
    val OFF_EDIT_RES_CONVERGED: Long = SL_EDIT_RESULT.byteOffset(PathElement.groupElement("converged"))
    val OFF_EDIT_RES_DIRTY_START: Long = SL_EDIT_RESULT.byteOffset(PathElement.groupElement("dirty_start_line"))
    val OFF_EDIT_RES_DIRTY_COUNT: Long = SL_EDIT_RESULT.byteOffset(PathElement.groupElement("dirty_line_count"))
    val OFF_EDIT_RES_FRONTIER: Long = SL_EDIT_RESULT.byteOffset(PathElement.groupElement("exact_frontier_line"))

    val SL_ADVANCE_RESULT: StructLayout = MemoryLayout.structLayout(
        JAVA_INT.withName("status"),
        JAVA_INT.withName("exact_frontier_line"),
        JAVA_INT.withName("processed_lines"),
        JAVA_BOOLEAN.withName("has_state_change"),
        MemoryLayout.paddingLayout(3),
        JAVA_INT.withName("changed_start_line"),
        JAVA_INT.withName("changed_line_count"),
    ).withName("sl_advance_result_t")
    val OFF_ADV_STATUS: Long = SL_ADVANCE_RESULT.byteOffset(PathElement.groupElement("status"))
    val OFF_ADV_FRONTIER: Long = SL_ADVANCE_RESULT.byteOffset(PathElement.groupElement("exact_frontier_line"))
    val OFF_ADV_PROCESSED: Long = SL_ADVANCE_RESULT.byteOffset(PathElement.groupElement("processed_lines"))
    val OFF_ADV_HAS_CHANGE: Long = SL_ADVANCE_RESULT.byteOffset(PathElement.groupElement("has_state_change"))
    val OFF_ADV_CHANGED_START: Long = SL_ADVANCE_RESULT.byteOffset(PathElement.groupElement("changed_start_line"))
    val OFF_ADV_CHANGED_COUNT: Long = SL_ADVANCE_RESULT.byteOffset(PathElement.groupElement("changed_line_count"))

    val SL_HIGHLIGHT_OPTIONS: StructLayout = MemoryLayout.structLayout(
        JAVA_INT.withName("column_unit"),
        JAVA_INT.withName("mode"),
        SL_BUDGET.withName("budget"),
    ).withName("sl_highlight_options_t")
    val OFF_OPT_COLUMN_UNIT: Long = SL_HIGHLIGHT_OPTIONS.byteOffset(PathElement.groupElement("column_unit"))
    val OFF_OPT_MODE: Long = SL_HIGHLIGHT_OPTIONS.byteOffset(PathElement.groupElement("mode"))
    val OFF_OPT_BUDGET: Long = SL_HIGHLIGHT_OPTIONS.byteOffset(PathElement.groupElement("budget"))

    val SL_HIGHLIGHT_OUT: StructLayout = MemoryLayout.structLayout(
        ADDRESS.withName("lines"),
        JAVA_INT.withName("lines_capacity"),
        JAVA_INT.withName("lines_count"),
        ADDRESS.withName("tokens"),
        JAVA_INT.withName("tokens_capacity"),
        JAVA_INT.withName("tokens_count"),
        JAVA_INT.withName("start_line"),
        JAVA_INT.withName("total_line_count"),
        JAVA_INT.withName("exact_frontier_line"),
        JAVA_INT.withName("status"),
        JAVA_BOOLEAN.withName("is_approximate"),
        MemoryLayout.paddingLayout(7),
    ).withName("sl_highlight_out_t")
    val OFF_HL_OUT_LINES: Long = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("lines"))
    val OFF_HL_OUT_LINES_CAP: Long = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("lines_capacity"))
    val OFF_HL_OUT_LINES_COUNT: Long = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("lines_count"))
    val OFF_HL_OUT_TOKENS: Long = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("tokens"))
    val OFF_HL_OUT_TOKENS_CAP: Long = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("tokens_capacity"))
    val OFF_HL_OUT_TOKENS_COUNT: Long = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("tokens_count"))
    val OFF_HL_OUT_START_LINE: Long = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("start_line"))
    val OFF_HL_OUT_TOTAL_LINES: Long = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("total_line_count"))
    val OFF_HL_OUT_FRONTIER: Long = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("exact_frontier_line"))
    val OFF_HL_OUT_STATUS: Long = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("status"))
    val OFF_HL_OUT_APPROX: Long = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("is_approximate"))

    val SL_INT_BUFFER: StructLayout = MemoryLayout.structLayout(
        ADDRESS.withName("data"),
        JAVA_INT.withName("capacity"),
        JAVA_INT.withName("length"),
    ).withName("sl_int_buffer_t")
    val OFF_INT_BUF_DATA: Long = SL_INT_BUFFER.byteOffset(PathElement.groupElement("data"))
    val OFF_INT_BUF_CAP: Long = SL_INT_BUFFER.byteOffset(PathElement.groupElement("capacity"))
    val OFF_INT_BUF_LEN: Long = SL_INT_BUFFER.byteOffset(PathElement.groupElement("length"))

    val SL_BRACKET_MATCH: StructLayout = MemoryLayout.structLayout(
        JAVA_INT.withName("self_line"),
        JAVA_INT.withName("self_col"),
        JAVA_INT.withName("self_len"),
        JAVA_INT.withName("partner_line"),
        JAVA_INT.withName("partner_col"),
        JAVA_INT.withName("partner_len"),
    ).withName("sl_bracket_match_t")
    val OFF_MATCH_SELF_LINE: Long = SL_BRACKET_MATCH.byteOffset(PathElement.groupElement("self_line"))
    val OFF_MATCH_SELF_COL: Long = SL_BRACKET_MATCH.byteOffset(PathElement.groupElement("self_col"))
    val OFF_MATCH_SELF_LEN: Long = SL_BRACKET_MATCH.byteOffset(PathElement.groupElement("self_len"))
    val OFF_MATCH_PARTNER_LINE: Long = SL_BRACKET_MATCH.byteOffset(PathElement.groupElement("partner_line"))
    val OFF_MATCH_PARTNER_COL: Long = SL_BRACKET_MATCH.byteOffset(PathElement.groupElement("partner_col"))
    val OFF_MATCH_PARTNER_LEN: Long = SL_BRACKET_MATCH.byteOffset(PathElement.groupElement("partner_len"))

    val LINE_COUNT_UPCALL_DESC: FunctionDescriptor = FunctionDescriptor.of(JAVA_INT, ADDRESS)
    val READ_LINE_UPCALL_DESC: FunctionDescriptor = FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_INT, ADDRESS, ADDRESS)

    val slEngineCreate: MethodHandle = downcall("sl_engine_create", FunctionDescriptor.of(ADDRESS))
    val slEngineDestroy: MethodHandle = downcall("sl_engine_destroy", FunctionDescriptor.ofVoid(ADDRESS))
    val slEngineDefineMacro: MethodHandle = downcall("sl_engine_define_macro", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS))
    val slEngineUndefineMacro: MethodHandle = downcall("sl_engine_undefine_macro", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS))
    val slEngineRegisterStyle: MethodHandle = downcall("sl_engine_register_style", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT))
    val slEngineStyleName: MethodHandle = downcall("sl_engine_style_name", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT))
    val slEngineCompileJson: MethodHandle = downcall("sl_engine_compile_json", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_BOOLEAN, ADDRESS))
    val slEngineCompileFile: MethodHandle = downcall("sl_engine_compile_file", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_BOOLEAN, ADDRESS))
    val slEngineGetPalette: MethodHandle = downcall("sl_engine_get_palette", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS))
    val slEngineHighlightText: MethodHandle = downcall("sl_engine_highlight_text", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, SIZE_T, JAVA_INT, ADDRESS))
    val slEngineAnalyzeLine: MethodHandle = downcall(
        "sl_engine_analyze_line",
        FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, SIZE_T, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    )
    val slEngineAnalyzeIndentGuides: MethodHandle = downcall("sl_engine_analyze_indent_guides", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, SIZE_T, JAVA_INT, ADDRESS))
    val slEngineAnalyzeBracketPairs: MethodHandle = downcall("sl_engine_analyze_bracket_pairs", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, SIZE_T, JAVA_INT, ADDRESS))

    val slAnalyzerCreate: MethodHandle = downcall("sl_analyzer_create", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS))
    val slAnalyzerCreateBySyntax: MethodHandle = downcall("sl_analyzer_create_by_syntax", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS))
    val slAnalyzerCreateForDocument: MethodHandle = downcall("sl_analyzer_create_for_document", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS))
    val slAnalyzerDestroy: MethodHandle = downcall("sl_analyzer_destroy", FunctionDescriptor.ofVoid(ADDRESS))
    val slAnalyzerApplyEdits: MethodHandle = downcall("sl_analyzer_apply_edits", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, SIZE_T, ADDRESS, ADDRESS))
    val slAnalyzerAdvanceHighlight: MethodHandle = downcall("sl_analyzer_advance_highlight", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS))
    val slAnalyzerAdvanceStructure: MethodHandle = downcall("sl_analyzer_advance_structure", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS))
    val slAnalyzerQueryHighlight: MethodHandle = downcall("sl_analyzer_query_highlight", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS))
    val slAnalyzerQueryIndentGuides: MethodHandle = downcall("sl_analyzer_query_indent_guides", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS))
    val slAnalyzerQueryBracketPairs: MethodHandle = downcall("sl_analyzer_query_bracket_pairs", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS))
    val slAnalyzerFindMatchingBracket: MethodHandle = downcall("sl_analyzer_find_matching_bracket", FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS))
    val slAnalyzerHighlightFrontier: MethodHandle = downcall("sl_analyzer_highlight_frontier", FunctionDescriptor.of(JAVA_INT, ADDRESS))
    val slAnalyzerStructureFrontier: MethodHandle = downcall("sl_analyzer_structure_frontier", FunctionDescriptor.of(JAVA_INT, ADDRESS))

    val slDocumentCreate: MethodHandle = downcall("sl_document_create", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, SIZE_T))
    val slDocumentSetText: MethodHandle = downcall("sl_document_set_text", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, SIZE_T))
    val slDocumentLineCount: MethodHandle = downcall("sl_document_line_count", FunctionDescriptor.of(JAVA_INT, ADDRESS))
    val slDocumentGetUri: MethodHandle = downcall("sl_document_get_uri", FunctionDescriptor.of(ADDRESS, ADDRESS))
    val slDocumentGetText: MethodHandle = downcall("sl_document_get_text", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, SIZE_T, ADDRESS))
    val slDocumentGetLine: MethodHandle = downcall("sl_document_get_line", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, SIZE_T, ADDRESS))
    val slDocumentPatch: MethodHandle = downcall("sl_document_patch", FunctionDescriptor.of(JAVA_INT, ADDRESS, SL_RANGE, ADDRESS, SIZE_T, JAVA_INT, ADDRESS))
    val slDocumentDestroy: MethodHandle = downcall("sl_document_destroy", FunctionDescriptor.ofVoid(ADDRESS))

    fun allocateUtf8Slice(arena: Arena, utf8: ByteArray): MemorySegment {
        if (utf8.isEmpty()) {
            return MemorySegment.NULL
        }
        val seg = arena.allocate(utf8.size.toLong())
        MemorySegment.copy(utf8, 0, seg, JAVA_BYTE, 0, utf8.size)
        return seg
    }

    fun readUtf8(buffer: MemorySegment, byteLength: Int): String {
        if (byteLength <= 0 || buffer == MemorySegment.NULL) {
            return ""
        }
        val bytes = buffer.asSlice(0, byteLength.toLong()).toArray(JAVA_BYTE)
        return String(bytes, StandardCharsets.UTF_8)
    }

    fun readErrorMessage(errorInfoSeg: MemorySegment): String {
        return errorInfoSeg.asSlice(OFF_ERROR_MESSAGE, 256).getString(0, StandardCharsets.UTF_8)
    }

    fun writeBudget(seg: MemorySegment, budget: Budget) {
        seg.set(JAVA_INT, OFF_BUDGET_MAX_LINES, budget.maxLines)
        seg.set(JAVA_INT, OFF_BUDGET_MAX_BYTES, budget.maxBytes)
        seg.set(JAVA_LONG, OFF_BUDGET_MAX_US, budget.maxMicroseconds)
        val token = budget.cancelToken
        seg.set(ADDRESS, OFF_BUDGET_CANCEL_FLAG, token?.segment() ?: MemorySegment.NULL)
    }

    fun allocateBudget(arena: Arena, budget: Budget?): MemorySegment {
        if (budget == null) {
            return MemorySegment.NULL
        }
        val seg = arena.allocate(SL_BUDGET)
        writeBudget(seg, budget)
        return seg
    }

    fun allocateAnalyzerConfig(arena: Arena, config: AnalyzerConfig): MemorySegment {
        val seg = arena.allocate(SL_ANALYZER_CONFIG)
        seg.set(JAVA_INT, OFF_CFG_TAB_SIZE, config.tabSize)
        seg.set(JAVA_INT, OFF_CFG_MAX_LINE_BYTES, config.maxLineBytes)
        seg.set(JAVA_LONG, OFF_CFG_REGEX_RETRY, config.regexRetryLimit)
        seg.set(JAVA_INT, OFF_CFG_APPROX_LOOKBACK, config.approximateLookback)
        seg.set(JAVA_BOOLEAN, OFF_CFG_INDENT_GUIDES, config.enableIndentGuides)
        seg.set(JAVA_BOOLEAN, OFF_CFG_BRACKET_PAIRS, config.enableBracketPairs)
        return seg
    }

    fun allocateRange(arena: Arena, range: TextRange): MemorySegment {
        val seg = arena.allocate(SL_RANGE)
        seg.set(JAVA_INT, OFF_RANGE_START_LINE, range.start.line)
        seg.set(JAVA_INT, OFF_RANGE_START_COL, range.start.column)
        seg.set(JAVA_INT, OFF_RANGE_END_LINE, range.end.line)
        seg.set(JAVA_INT, OFF_RANGE_END_COL, range.end.column)
        return seg
    }

    fun allocateHighlightOptions(
        arena: Arena,
        columnUnit: ColumnUnit,
        mode: HighlightMode,
        budget: Budget?,
    ): MemorySegment {
        val seg = arena.allocate(SL_HIGHLIGHT_OPTIONS)
        seg.set(JAVA_INT, OFF_OPT_COLUMN_UNIT, columnUnit.value)
        seg.set(JAVA_INT, OFF_OPT_MODE, mode.value)
        writeBudget(seg.asSlice(OFF_OPT_BUDGET, SL_BUDGET.byteSize()), budget ?: Budget.UNLIMITED)
        return seg
    }

    fun readTokens(tokensSeg: MemorySegment, count: Int): List<Token> {
        if (count <= 0 || tokensSeg == MemorySegment.NULL) {
            return emptyList()
        }
        val tokens = ArrayList<Token>(count)
        val stride = SL_TOKEN.byteSize()
        for (i in 0 until count) {
            val base = i * stride
            val start = tokensSeg.get(JAVA_INT, base + OFF_TOKEN_START)
            val length = tokensSeg.get(JAVA_INT, base + OFF_TOKEN_LENGTH)
            val styleId = tokensSeg.get(JAVA_SHORT, base + OFF_TOKEN_STYLE_ID).toInt() and 0xFFFF
            val flags = tokensSeg.get(JAVA_SHORT, base + OFF_TOKEN_FLAGS).toInt() and 0xFFFF
            tokens += Token(start, length, styleId, flags)
        }
        return tokens
    }

    fun readLineEntries(linesSeg: MemorySegment, count: Int): List<LineEntry> {
        if (count <= 0 || linesSeg == MemorySegment.NULL) {
            return emptyList()
        }
        val entries = ArrayList<LineEntry>(count)
        val stride = SL_LINE_ENTRY.byteSize()
        for (i in 0 until count) {
            val base = i * stride
            val tokenOffset = linesSeg.get(JAVA_INT, base + OFF_LINE_ENTRY_TOKEN_OFFSET)
            val tokenCount = linesSeg.get(JAVA_INT, base + OFF_LINE_ENTRY_TOKEN_COUNT)
            val endState = linesSeg.get(JAVA_INT, base + OFF_LINE_ENTRY_END_STATE)
            val flags = linesSeg.get(JAVA_BYTE, base + OFF_LINE_ENTRY_FLAGS).toInt() and 0xFF
            entries += LineEntry(tokenOffset, tokenCount, endState, flags)
        }
        return entries
    }

    fun readHighlightResult(
        outSeg: MemorySegment,
        linesSeg: MemorySegment,
        tokensSeg: MemorySegment,
        columnUnit: ColumnUnit,
    ): HighlightResult {
        val linesCount = outSeg.get(JAVA_INT, OFF_HL_OUT_LINES_COUNT)
        val tokensCount = outSeg.get(JAVA_INT, OFF_HL_OUT_TOKENS_COUNT)
        val startLine = outSeg.get(JAVA_INT, OFF_HL_OUT_START_LINE)
        val totalLineCount = outSeg.get(JAVA_INT, OFF_HL_OUT_TOTAL_LINES)
        val exactFrontierLine = outSeg.get(JAVA_INT, OFF_HL_OUT_FRONTIER)
        val status = AdvanceStatus.fromValue(outSeg.get(JAVA_INT, OFF_HL_OUT_STATUS))
        val isApproximate = outSeg.get(JAVA_BOOLEAN, OFF_HL_OUT_APPROX)
        return HighlightResult(
            startLine = startLine,
            totalLineCount = totalLineCount,
            exactFrontierLine = exactFrontierLine,
            columnUnit = columnUnit,
            status = status,
            isApproximate = isApproximate,
            lines = readLineEntries(linesSeg, linesCount),
            tokens = readTokens(tokensSeg, tokensCount),
        )
    }

    fun readStyles(stylesSeg: MemorySegment, count: Int): List<Style> {
        if (count <= 0 || stylesSeg == MemorySegment.NULL) {
            return emptyList()
        }
        val styles = ArrayList<Style>(count)
        val stride = SL_STYLE.byteSize()
        for (i in 0 until count) {
            val base = i * stride
            val fg = stylesSeg.get(JAVA_INT, base + OFF_STYLE_FOREGROUND)
            val bg = stylesSeg.get(JAVA_INT, base + OFF_STYLE_BACKGROUND)
            val flags = stylesSeg.get(JAVA_SHORT, base + OFF_STYLE_FLAGS).toInt() and 0xFFFF
            styles += Style(fg, bg, flags)
        }
        return styles
    }

    fun readEditResult(seg: MemorySegment): EditResult {
        return EditResult(
            converged = seg.get(JAVA_BOOLEAN, OFF_EDIT_RES_CONVERGED),
            dirtyStartLine = seg.get(JAVA_INT, OFF_EDIT_RES_DIRTY_START),
            dirtyLineCount = seg.get(JAVA_INT, OFF_EDIT_RES_DIRTY_COUNT),
            exactFrontierLine = seg.get(JAVA_INT, OFF_EDIT_RES_FRONTIER),
        )
    }

    fun readAdvanceResult(seg: MemorySegment): AdvanceResult {
        return AdvanceResult(
            status = AdvanceStatus.fromValue(seg.get(JAVA_INT, OFF_ADV_STATUS)),
            exactFrontierLine = seg.get(JAVA_INT, OFF_ADV_FRONTIER),
            processedLines = seg.get(JAVA_INT, OFF_ADV_PROCESSED),
            hasStateChange = seg.get(JAVA_BOOLEAN, OFF_ADV_HAS_CHANGE),
            changedStartLine = seg.get(JAVA_INT, OFF_ADV_CHANGED_START),
            changedLineCount = seg.get(JAVA_INT, OFF_ADV_CHANGED_COUNT),
        )
    }

    fun readLineEdit(seg: MemorySegment): LineEdit {
        return LineEdit(
            startLine = seg.get(JAVA_INT, OFF_LINE_EDIT_START),
            oldEndLine = seg.get(JAVA_INT, OFF_LINE_EDIT_OLD_END),
            newEndLine = seg.get(JAVA_INT, OFF_LINE_EDIT_NEW_END),
        )
    }

    fun readBracketMatch(seg: MemorySegment): BracketMatch {
        val selfLine = seg.get(JAVA_INT, OFF_MATCH_SELF_LINE)
        val selfCol = seg.get(JAVA_INT, OFF_MATCH_SELF_COL)
        val selfLen = seg.get(JAVA_INT, OFF_MATCH_SELF_LEN)
        val partnerLine = seg.get(JAVA_INT, OFF_MATCH_PARTNER_LINE)
        val partnerCol = seg.get(JAVA_INT, OFF_MATCH_PARTNER_COL)
        val partnerLen = seg.get(JAVA_INT, OFF_MATCH_PARTNER_LEN)
        return BracketMatch(
            self = TextRange(selfLine, selfCol, selfLine, selfCol + selfLen),
            partner = TextRange(partnerLine, partnerCol, partnerLine, partnerCol + partnerLen),
        )
    }

    fun checkStatus(errCode: Int, operation: String) {
        when (errCode) {
            SL_OK -> return
            SL_ERR_INVALID_ARG -> throw IllegalArgumentException("$operation failed: invalid argument")
            SL_ERR_INVALID_HANDLE -> throw IllegalStateException("$operation failed: invalid native handle")
            SL_ERR_SYNTAX_NOT_FOUND -> throw IllegalArgumentException("$operation failed: syntax not found")
            else -> throw IllegalStateException("$operation failed with native error code $errCode")
        }
    }

    private fun downcall(name: String, descriptor: FunctionDescriptor): MethodHandle {
        val symbol = lookup.find(name).orElseThrow { UnsatisfiedLinkError("Symbol not found: $name") }
        return LINKER.downcallHandle(symbol, descriptor)
    }

    private fun loadLibraryLookup(): SymbolLookup {
        val libName = System.mapLibraryName("sweetline")
        tryExplicitLibrary(libName)?.let { return it }
        tryLoadFromJarResources()?.let { return it }
        return loadLibraryFromSystem()
    }

    private fun tryExplicitLibrary(libName: String): SymbolLookup? {
        val libPath = System.getProperty(LIB_PATH_KEY)
        if (libPath.isNullOrBlank()) {
            return null
        }
        val path = Path.of(libPath)
        if (Files.isRegularFile(path)) {
            return SymbolLookup.libraryLookup(path, Arena.global())
        }
        val candidate = path.resolve(libName)
        if (Files.isRegularFile(candidate)) {
            return SymbolLookup.libraryLookup(candidate, Arena.global())
        }
        return null
    }

    private fun tryLoadFromJarResources(): SymbolLookup? {
        return try {
            val libPath = NativeJvmLibraryExtractor.extractToDefaultDir()
            if (Files.isRegularFile(libPath)) {
                SymbolLookup.libraryLookup(libPath, Arena.global())
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun loadLibraryFromSystem(): SymbolLookup {
        try {
            System.loadLibrary("sweetline")
            return SymbolLookup.loaderLookup()
        } catch (_: UnsatisfiedLinkError) {
            throw UnsatisfiedLinkError(LOAD_LIBRARY_ERROR)
        }
    }

    private object NativeJvmLibraryExtractor {
        fun extractToDefaultDir(): Path = extract(defaultNativeDir())

        private fun extract(targetDir: Path): Path {
            val libName = System.mapLibraryName("sweetline")
            val platform = detectPlatform()
            val resourcePath = "$NATIVE_RESOURCE_ROOT$platform/$libName"

            Files.createDirectories(targetDir)
            val targetFile = targetDir.resolve(libName)
            if (!needsExtraction(targetFile, resourcePath)) {
                registerLibraryPath(targetDir)
                return targetFile
            }

            val input = NativeJvmLibraryExtractor::class.java.getResourceAsStream(resourcePath)
                ?: throw FileNotFoundException("Native library not found in resources: $resourcePath")
            input.use {
                Files.copy(it, targetFile, StandardCopyOption.REPLACE_EXISTING)
            }
            registerLibraryPath(targetDir)
            return targetFile
        }

        private fun defaultNativeDir(): Path {
            val os = System.getProperty("os.name", "").lowercase()
            val userHome = System.getProperty("user.home")
            return when {
                os.contains("win") -> {
                    val localAppData = System.getenv("LOCALAPPDATA")
                    if (!localAppData.isNullOrEmpty()) {
                        Path.of(localAppData, "SweetLine", "native")
                    } else {
                        Path.of(userHome, "AppData", "Local", "SweetLine", "native")
                    }
                }
                os.contains("mac") || os.contains("darwin") -> {
                    Path.of(userHome, "Library", "Application Support", "SweetLine", "native")
                }
                else -> {
                    val xdgDataHome = System.getenv("XDG_DATA_HOME")
                    if (!xdgDataHome.isNullOrEmpty()) {
                        Path.of(xdgDataHome, "sweetline", "native")
                    } else {
                        Path.of(userHome, ".local", "share", "sweetline", "native")
                    }
                }
            }
        }

        private fun needsExtraction(targetFile: Path, resourcePath: String): Boolean {
            if (!Files.exists(targetFile)) {
                return true
            }
            val resourceSize = resourceSize(resourcePath)
            if (resourceSize < 0) {
                return true
            }
            return Files.size(targetFile) != resourceSize
        }

        private fun resourceSize(resourcePath: String): Long {
            return try {
                NativeJvmLibraryExtractor::class.java.getResourceAsStream(resourcePath)?.use {
                    it.readAllBytes().size.toLong()
                } ?: -1
            } catch (_: IOException) {
                -1
            }
        }

        private fun registerLibraryPath(targetDir: Path) {
            System.setProperty(LIB_PATH_KEY, targetDir.toAbsolutePath().toString())
        }

        private fun detectPlatform(): String {
            val os = System.getProperty("os.name", "").lowercase()
            val arch = System.getProperty("os.arch", "").lowercase()
            val osName = when {
                os.contains("win") -> "windows"
                os.contains("mac") || os.contains("darwin") -> "macos"
                else -> "linux"
            }
            val archName = when {
                arch.contains("aarch64") || arch.contains("arm64") -> "aarch64"
                arch.contains("amd64") || arch.contains("x86_64") || arch.contains("x64") -> "x86_64"
                else -> arch
            }
            return "$osName-$archName"
        }
    }
}

private inline fun <T> confined(block: (Arena) -> T): T {
    val arena = Arena.ofConfined()
    return try {
        block(arena)
    } finally {
        arena.close()
    }
}
