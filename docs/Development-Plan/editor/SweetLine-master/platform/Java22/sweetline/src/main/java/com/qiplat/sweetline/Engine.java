package com.qiplat.sweetline;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BOOLEAN;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/**
 * SweetLine grammar engine responsible for style registration, macro configuration,
 * syntax compilation, stateless one-shot highlighting, and analyzer creation.
 * <p>
 * Implements {@link AutoCloseable} for deterministic native resource release. Existing
 * analyzers created by this engine retain shared ownership of their compiled syntaxes.
 */
public final class Engine implements AutoCloseable {

    private static final int INITIAL_LINES_CAPACITY = 64;
    private static final int INITIAL_TOKENS_CAPACITY = 256;
    private static final int INITIAL_LINE_TOKENS_CAPACITY = 64;
    private static final int INITIAL_INT_CAPACITY = 256;

    private final MemorySegment nativeHandle;
    private boolean closed = false;

    /**
     * Creates a new SweetLine engine instance.
     */
    public Engine() {
        try {
            MemorySegment created = (MemorySegment) SweetLineNative.sl_engine_create.invoke();
            if (created.equals(MemorySegment.NULL)) {
                throw new IllegalStateException("Failed to allocate native SweetLine engine");
            }
            this.nativeHandle = created;
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to create SweetLine engine", e);
        }
    }

    /**
     * Defines a compile-time macro for {@code #ifdef} filtering in {@code importSyntax}.
     */
    public synchronized void defineMacro(String name) {
        ensureOpen();
        Objects.requireNonNull(name, "name must not be null");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment nameSeg = arena.allocateFrom(name);
            int err = (int) SweetLineNative.sl_engine_define_macro.invoke(nativeHandle, nameSeg);
            SweetLineNative.checkStatus(err, "Engine.defineMacro");
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to define macro", e);
        }
    }

    /**
     * Undefines a previously defined compile-time macro.
     */
    public synchronized void undefineMacro(String name) {
        ensureOpen();
        Objects.requireNonNull(name, "name must not be null");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment nameSeg = arena.allocateFrom(name);
            int err = (int) SweetLineNative.sl_engine_undefine_macro.invoke(nativeHandle, nameSeg);
            SweetLineNative.checkStatus(err, "Engine.undefineMacro");
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to undefine macro", e);
        }
    }

    /**
     * Registers a style name-to-ID mapping in the engine's shared style table.
     *
     * @param name    style name (for example {@code "keyword"})
     * @param styleId positive numeric style ID
     */
    public synchronized void registerStyle(String name, int styleId) {
        ensureOpen();
        Objects.requireNonNull(name, "name must not be null");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment nameSeg = arena.allocateFrom(name);
            int err = (int) SweetLineNative.sl_engine_register_style.invoke(nativeHandle, nameSeg, styleId);
            SweetLineNative.checkStatus(err, "Engine.registerStyle");
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to register style", e);
        }
    }

    /**
     * Looks up the style name registered for {@code styleId}.
     *
     * @param styleId numeric style ID
     * @return registered style name, or {@code null} if unavailable
     */
    public synchronized String styleName(int styleId) {
        ensureOpen();
        try {
            MemorySegment ptr = (MemorySegment) SweetLineNative.sl_engine_style_name.invoke(nativeHandle, styleId);
            if (ptr.equals(MemorySegment.NULL)) {
                return null;
            }
            return ptr.reinterpret(Long.MAX_VALUE).getString(0, StandardCharsets.UTF_8);
        } catch (Throwable e) {
            throw new RuntimeException("Failed to look up style name", e);
        }
    }

    /**
     * Compiles and registers a syntax definition from JSON text with inline styles disabled.
     *
     * @param json UTF-8 syntax JSON content
     * @throws SyntaxCompileError if compilation fails
     */
    public void compileJson(String json) {
        compileJson(json, false);
    }

    /**
     * Compiles and registers a syntax definition from JSON text.
     *
     * @param json        UTF-8 syntax JSON content
     * @param inlineStyle {@code true} to compile inline {@code styles[]} into the syntax palette
     * @throws SyntaxCompileError if compilation fails
     */
    public synchronized void compileJson(String json, boolean inlineStyle) {
        ensureOpen();
        Objects.requireNonNull(json, "json must not be null");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment jsonSeg = arena.allocateFrom(json);
            MemorySegment errorSeg = arena.allocate(SweetLineNative.SL_ERROR_INFO);
            int err = (int) SweetLineNative.sl_engine_compile_json
                    .invoke(nativeHandle, jsonSeg, inlineStyle, errorSeg);
            if (err != SweetLineNative.SL_OK) {
                throw new SyntaxCompileError(err, SweetLineNative.readErrorMessage(errorSeg));
            }
        } catch (SyntaxCompileError e) {
            throw e;
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to compile syntax JSON", e);
        }
    }

    /**
     * Compiles and registers a syntax definition from a JSON file on disk with inline styles disabled.
     *
     * @param path file system path to the syntax JSON file
     * @throws SyntaxCompileError if compilation fails
     */
    public void compileFile(String path) {
        compileFile(path, false);
    }

    /**
     * Compiles and registers a syntax definition from a {@link Path} with inline styles disabled.
     */
    public void compileFile(Path path) {
        compileFile(Objects.requireNonNull(path, "path must not be null").toString(), false);
    }

    /**
     * Compiles and registers a syntax definition from a {@link Path}.
     */
    public void compileFile(Path path, boolean inlineStyle) {
        compileFile(Objects.requireNonNull(path, "path must not be null").toString(), inlineStyle);
    }

    /**
     * Compiles and registers a syntax definition from a JSON file on disk.
     *
     * @param path        file system path to the syntax JSON file
     * @param inlineStyle {@code true} to compile inline {@code styles[]} into the syntax palette
     * @throws SyntaxCompileError if compilation fails
     */
    public synchronized void compileFile(String path, boolean inlineStyle) {
        ensureOpen();
        Objects.requireNonNull(path, "path must not be null");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment pathSeg = arena.allocateFrom(path);
            MemorySegment errorSeg = arena.allocate(SweetLineNative.SL_ERROR_INFO);
            int err = (int) SweetLineNative.sl_engine_compile_file
                    .invoke(nativeHandle, pathSeg, inlineStyle, errorSeg);
            if (err != SweetLineNative.SL_OK) {
                throw new SyntaxCompileError(err, SweetLineNative.readErrorMessage(errorSeg));
            }
        } catch (SyntaxCompileError e) {
            throw e;
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to compile syntax file", e);
        }
    }

    /**
     * Returns the static style palette of a compiled syntax, or {@code null} if {@code syntaxName} is not registered.
     *
     * @param syntaxName registered syntax name
     * @return style palette, or {@code null} when not found
     */
    public synchronized StylePalette getPalette(String syntaxName) {
        ensureOpen();
        Objects.requireNonNull(syntaxName, "syntaxName must not be null");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment nameSeg = arena.allocateFrom(syntaxName);
            MemorySegment countSeg = arena.allocate(JAVA_INT);
            MemorySegment hasInlineSeg = arena.allocate(JAVA_BOOLEAN);
            int err = (int) SweetLineNative.sl_engine_get_palette
                    .invoke(nativeHandle, nameSeg, MemorySegment.NULL, 0, countSeg, hasInlineSeg);
            if (err == SweetLineNative.SL_ERR_SYNTAX_NOT_FOUND) {
                return null;
            }
            SweetLineNative.checkStatus(err, "Engine.getPalette");

            int count = countSeg.get(JAVA_INT, 0);
            boolean hasInline = hasInlineSeg.get(JAVA_BOOLEAN, 0);
            if (count <= 0) {
                return new StylePalette(List.of(), hasInline);
            }

            MemorySegment stylesSeg = arena.allocate(SweetLineNative.SL_STYLE, count);
            err = (int) SweetLineNative.sl_engine_get_palette
                    .invoke(nativeHandle, nameSeg, stylesSeg, count, countSeg, hasInlineSeg);
            SweetLineNative.checkStatus(err, "Engine.getPalette");
            int written = countSeg.get(JAVA_INT, 0);
            return new StylePalette(BufferParser.readStyles(stylesSeg, written), hasInline);
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to read syntax palette", e);
        }
    }

    /**
     * Highlights raw text in a single stateless call using UTF-16 code unit columns.
     */
    public HighlightResult highlightText(String syntaxOrFile, String text) {
        return highlightText(syntaxOrFile, text, ColumnUnit.UTF16_CODE_UNITS);
    }

    /**
     * Highlights raw text in a single stateless call.
     *
     * @param syntaxOrFile syntax name (checked first) or file name for routing
     * @param text         source text to highlight
     * @param columnUnit   column encoding for emitted tokens
     * @return highlight result covering all lines in {@code text}
     */
    public synchronized HighlightResult highlightText(String syntaxOrFile, String text, ColumnUnit columnUnit) {
        ensureOpen();
        Objects.requireNonNull(syntaxOrFile, "syntaxOrFile must not be null");
        Objects.requireNonNull(columnUnit, "columnUnit must not be null");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment syntaxSeg = arena.allocateFrom(syntaxOrFile);
            byte[] utf8 = text != null ? text.getBytes(StandardCharsets.UTF_8) : new byte[0];
            MemorySegment textSeg = SweetLineNative.allocateUtf8Slice(arena, utf8);

            int linesCap = INITIAL_LINES_CAPACITY;
            int tokensCap = INITIAL_TOKENS_CAPACITY;
            MemorySegment linesSeg = arena.allocate(SweetLineNative.SL_LINE_ENTRY, linesCap);
            MemorySegment tokensSeg = arena.allocate(SweetLineNative.SL_TOKEN, tokensCap);
            MemorySegment outSeg = arena.allocate(SweetLineNative.SL_HIGHLIGHT_OUT);

            while (true) {
                outSeg.set(ADDRESS, SweetLineNative.OFF_HL_OUT_LINES, linesSeg);
                outSeg.set(JAVA_INT, SweetLineNative.OFF_HL_OUT_LINES_CAP, linesCap);
                outSeg.set(JAVA_INT, SweetLineNative.OFF_HL_OUT_LINES_COUNT, 0);
                outSeg.set(ADDRESS, SweetLineNative.OFF_HL_OUT_TOKENS, tokensSeg);
                outSeg.set(JAVA_INT, SweetLineNative.OFF_HL_OUT_TOKENS_CAP, tokensCap);
                outSeg.set(JAVA_INT, SweetLineNative.OFF_HL_OUT_TOKENS_COUNT, 0);

                int err = (int) SweetLineNative.sl_engine_highlight_text
                        .invoke(nativeHandle, syntaxSeg, textSeg, (long) utf8.length, columnUnit.value(), outSeg);
                if (err == SweetLineNative.SL_ERR_BUFFER_TOO_SMALL) {
                    int needLines = outSeg.get(JAVA_INT, SweetLineNative.OFF_HL_OUT_LINES_COUNT);
                    int needTokens = outSeg.get(JAVA_INT, SweetLineNative.OFF_HL_OUT_TOKENS_COUNT);
                    if (needLines > linesCap) {
                        linesCap = needLines;
                        linesSeg = arena.allocate(SweetLineNative.SL_LINE_ENTRY, linesCap);
                    }
                    if (needTokens > tokensCap) {
                        tokensCap = needTokens;
                        tokensSeg = arena.allocate(SweetLineNative.SL_TOKEN, tokensCap);
                    }
                    continue;
                }
                SweetLineNative.checkStatus(err, "Engine.highlightText");
                return BufferParser.readHighlightResult(outSeg, linesSeg, tokensSeg, columnUnit);
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to highlight text", e);
        }
    }

    /**
     * Analyzes a single line starting from {@code startState} using UTF-16 code unit columns.
     */
    public LineAnalyzeResult analyzeLine(String syntaxOrFile, String lineText, int startState) {
        return analyzeLine(syntaxOrFile, lineText, startState, ColumnUnit.UTF16_CODE_UNITS);
    }

    /**
     * Analyzes a single line starting from {@code startState}.
     *
     * @param syntaxOrFile syntax name (checked first) or file name for routing
     * @param lineText     line text excluding line endings
     * @param startState   lexical state ID at line start (0 for default state)
     * @param columnUnit   column encoding for emitted tokens
     * @return single-line tokens, end state, and truncation flag
     */
    public synchronized LineAnalyzeResult analyzeLine(String syntaxOrFile, String lineText,
                                                      int startState, ColumnUnit columnUnit) {
        ensureOpen();
        Objects.requireNonNull(syntaxOrFile, "syntaxOrFile must not be null");
        Objects.requireNonNull(columnUnit, "columnUnit must not be null");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment syntaxSeg = arena.allocateFrom(syntaxOrFile);
            byte[] utf8 = lineText != null ? lineText.getBytes(StandardCharsets.UTF_8) : new byte[0];
            MemorySegment textSeg = SweetLineNative.allocateUtf8Slice(arena, utf8);

            int tokensCap = INITIAL_LINE_TOKENS_CAPACITY;
            MemorySegment tokensSeg = arena.allocate(SweetLineNative.SL_TOKEN, tokensCap);
            MemorySegment countSeg = arena.allocate(JAVA_INT);
            MemorySegment endStateSeg = arena.allocate(JAVA_INT);
            MemorySegment truncatedSeg = arena.allocate(JAVA_BOOLEAN);

            while (true) {
                int err = (int) SweetLineNative.sl_engine_analyze_line.invoke(
                        nativeHandle, syntaxSeg, textSeg, (long) utf8.length, startState, columnUnit.value(),
                        tokensSeg, tokensCap, countSeg, endStateSeg, truncatedSeg);
                if (err == SweetLineNative.SL_ERR_BUFFER_TOO_SMALL) {
                    tokensCap = countSeg.get(JAVA_INT, 0);
                    tokensSeg = arena.allocate(SweetLineNative.SL_TOKEN, tokensCap);
                    continue;
                }
                SweetLineNative.checkStatus(err, "Engine.analyzeLine");
                int count = countSeg.get(JAVA_INT, 0);
                int endState = endStateSeg.get(JAVA_INT, 0);
                boolean truncated = truncatedSeg.get(JAVA_BOOLEAN, 0);
                return new LineAnalyzeResult(BufferParser.readTokens(tokensSeg, count), endState, truncated);
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to analyze line", e);
        }
    }

    /**
     * Computes indent guides for raw text using a default tab size of 4 columns.
     */
    public IndentGuideResult analyzeIndentGuides(String syntaxOrFile, String text) {
        return analyzeIndentGuides(syntaxOrFile, text, 4);
    }

    /**
     * Computes indent guides for raw text in a single stateless call.
     *
     * @param syntaxOrFile syntax name (checked first) or file name for routing
     * @param text         source text to analyze
     * @param tabSize      visual tab width in columns (values &lt;= 0 default to 4)
     * @return indent guides and per-line scope states
     */
    public synchronized IndentGuideResult analyzeIndentGuides(String syntaxOrFile, String text, int tabSize) {
        ensureOpen();
        Objects.requireNonNull(syntaxOrFile, "syntaxOrFile must not be null");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment syntaxSeg = arena.allocateFrom(syntaxOrFile);
            byte[] utf8 = text != null ? text.getBytes(StandardCharsets.UTF_8) : new byte[0];
            MemorySegment textSeg = SweetLineNative.allocateUtf8Slice(arena, utf8);

            int cap = INITIAL_INT_CAPACITY;
            MemorySegment dataSeg = arena.allocate(JAVA_INT, cap);
            MemorySegment bufSeg = arena.allocate(SweetLineNative.SL_INT_BUFFER);

            while (true) {
                bufSeg.set(ADDRESS, SweetLineNative.OFF_INT_BUF_DATA, dataSeg);
                bufSeg.set(JAVA_INT, SweetLineNative.OFF_INT_BUF_CAP, cap);
                bufSeg.set(JAVA_INT, SweetLineNative.OFF_INT_BUF_LEN, 0);

                int err = (int) SweetLineNative.sl_engine_analyze_indent_guides
                        .invoke(nativeHandle, syntaxSeg, textSeg, (long) utf8.length, tabSize, bufSeg);
                if (err == SweetLineNative.SL_ERR_BUFFER_TOO_SMALL) {
                    cap = bufSeg.get(JAVA_INT, SweetLineNative.OFF_INT_BUF_LEN);
                    dataSeg = arena.allocate(JAVA_INT, cap);
                    continue;
                }
                SweetLineNative.checkStatus(err, "Engine.analyzeIndentGuides");
                int length = bufSeg.get(JAVA_INT, SweetLineNative.OFF_INT_BUF_LEN);
                return BufferParser.readIndentGuideResult(dataSeg, length);
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to analyze indent guides", e);
        }
    }

    /**
     * Computes bracket pairs for raw text in a single stateless call using UTF-16 code unit columns.
     */
    public BracketResult analyzeBracketPairs(String syntaxOrFile, String text) {
        return analyzeBracketPairs(syntaxOrFile, text, ColumnUnit.UTF16_CODE_UNITS);
    }

    /**
     * Computes bracket pairs for raw text in a single stateless call.
     *
     * @param syntaxOrFile syntax name (checked first) or file name for routing
     * @param text         source text to analyze
     * @param columnUnit   column encoding for bracket coordinates
     * @return per-line bracket pairs
     */
    public synchronized BracketResult analyzeBracketPairs(String syntaxOrFile, String text, ColumnUnit columnUnit) {
        ensureOpen();
        Objects.requireNonNull(syntaxOrFile, "syntaxOrFile must not be null");
        Objects.requireNonNull(columnUnit, "columnUnit must not be null");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment syntaxSeg = arena.allocateFrom(syntaxOrFile);
            byte[] utf8 = text != null ? text.getBytes(StandardCharsets.UTF_8) : new byte[0];
            MemorySegment textSeg = SweetLineNative.allocateUtf8Slice(arena, utf8);

            int cap = INITIAL_INT_CAPACITY;
            MemorySegment dataSeg = arena.allocate(JAVA_INT, cap);
            MemorySegment bufSeg = arena.allocate(SweetLineNative.SL_INT_BUFFER);

            while (true) {
                bufSeg.set(ADDRESS, SweetLineNative.OFF_INT_BUF_DATA, dataSeg);
                bufSeg.set(JAVA_INT, SweetLineNative.OFF_INT_BUF_CAP, cap);
                bufSeg.set(JAVA_INT, SweetLineNative.OFF_INT_BUF_LEN, 0);

                int err = (int) SweetLineNative.sl_engine_analyze_bracket_pairs
                        .invoke(nativeHandle, syntaxSeg, textSeg, (long) utf8.length, columnUnit.value(), bufSeg);
                if (err == SweetLineNative.SL_ERR_BUFFER_TOO_SMALL) {
                    cap = bufSeg.get(JAVA_INT, SweetLineNative.OFF_INT_BUF_LEN);
                    dataSeg = arena.allocate(JAVA_INT, cap);
                    continue;
                }
                SweetLineNative.checkStatus(err, "Engine.analyzeBracketPairs");
                int length = bufSeg.get(JAVA_INT, SweetLineNative.OFF_INT_BUF_LEN);
                return BufferParser.readBracketResult(dataSeg, length);
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to analyze bracket pairs", e);
        }
    }

    /**
     * Creates an incremental {@link Analyzer} routed by {@code fileName} using default configuration.
     */
    public Analyzer createAnalyzer(String fileName, LineSource source) {
        return createAnalyzer(fileName, source, null);
    }

    /**
     * Creates an incremental {@link Analyzer} routed by {@code fileName} and bound to a host {@link LineSource}.
     *
     * @param fileName file path or base name used for syntax routing
     * @param source   host line source callbacks
     * @param config   optional analyzer configuration ({@code null} uses engine defaults)
     * @return incremental analyzer, or {@code null} if no syntax matches {@code fileName}
     */
    public synchronized Analyzer createAnalyzer(String fileName, LineSource source, AnalyzerConfig config) {
        ensureOpen();
        Objects.requireNonNull(fileName, "fileName must not be null");
        Objects.requireNonNull(source, "source must not be null");
        Analyzer.LineSourceBridge bridge = new Analyzer.LineSourceBridge(source);
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment nameSeg = arena.allocateFrom(fileName);
            MemorySegment cfgSeg = SweetLineNative.allocateAnalyzerConfig(arena, config);
            MemorySegment analyzerHandle = (MemorySegment) SweetLineNative.sl_analyzer_create
                    .invoke(nativeHandle, nameSeg, bridge.structSegment(), cfgSeg);
            bridge.rethrowIfError();
            if (analyzerHandle.equals(MemorySegment.NULL)) {
                bridge.close();
                return null;
            }
            return new Analyzer(analyzerHandle, bridge);
        } catch (RuntimeException e) {
            bridge.close();
            throw e;
        } catch (Throwable e) {
            bridge.close();
            throw new RuntimeException("Failed to create analyzer", e);
        }
    }

    /**
     * Creates an incremental {@link Analyzer} for an explicit {@code syntaxName} using default configuration.
     */
    public Analyzer createAnalyzerBySyntax(String syntaxName, LineSource source) {
        return createAnalyzerBySyntax(syntaxName, source, null);
    }

    /**
     * Creates an incremental {@link Analyzer} using an explicit compiled syntax name and host {@link LineSource}.
     *
     * @param syntaxName registered syntax name
     * @param source     host line source callbacks
     * @param config     optional analyzer configuration ({@code null} uses engine defaults)
     * @return incremental analyzer, or {@code null} if {@code syntaxName} is not registered
     */
    public synchronized Analyzer createAnalyzerBySyntax(String syntaxName, LineSource source, AnalyzerConfig config) {
        ensureOpen();
        Objects.requireNonNull(syntaxName, "syntaxName must not be null");
        Objects.requireNonNull(source, "source must not be null");
        Analyzer.LineSourceBridge bridge = new Analyzer.LineSourceBridge(source);
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment nameSeg = arena.allocateFrom(syntaxName);
            MemorySegment cfgSeg = SweetLineNative.allocateAnalyzerConfig(arena, config);
            MemorySegment analyzerHandle = (MemorySegment) SweetLineNative.sl_analyzer_create_by_syntax
                    .invoke(nativeHandle, nameSeg, bridge.structSegment(), cfgSeg);
            bridge.rethrowIfError();
            if (analyzerHandle.equals(MemorySegment.NULL)) {
                bridge.close();
                return null;
            }
            return new Analyzer(analyzerHandle, bridge);
        } catch (RuntimeException e) {
            bridge.close();
            throw e;
        } catch (Throwable e) {
            bridge.close();
            throw new RuntimeException("Failed to create analyzer by syntax", e);
        }
    }

    /**
     * Creates a {@link DocumentAnalyzer} routed via {@code doc.uri()} with default configuration.
     */
    public DocumentAnalyzer createDocumentAnalyzer(Document doc) {
        return createDocumentAnalyzer(doc, null, null);
    }

    /**
     * Creates a {@link DocumentAnalyzer} routed via {@code doc.uri()} with custom configuration.
     */
    public DocumentAnalyzer createDocumentAnalyzer(Document doc, AnalyzerConfig config) {
        return createDocumentAnalyzer(doc, null, config);
    }

    /**
     * Creates a {@link DocumentAnalyzer} using an explicit syntax name or file name and default configuration.
     */
    public DocumentAnalyzer createDocumentAnalyzer(Document doc, String syntaxOrFile) {
        return createDocumentAnalyzer(doc, syntaxOrFile, null);
    }

    /**
     * Creates a {@link DocumentAnalyzer} bound directly to a built-in {@link Document}.
     *
     * @param doc          built-in document
     * @param syntaxOrFile optional syntax name or file name ({@code null} routes via {@code doc.uri()})
     * @param config       optional analyzer configuration ({@code null} uses engine defaults)
     * @return document analyzer, or {@code null} if no matching syntax is found
     */
    public synchronized DocumentAnalyzer createDocumentAnalyzer(Document doc, String syntaxOrFile,
                                                                AnalyzerConfig config) {
        ensureOpen();
        Objects.requireNonNull(doc, "doc must not be null");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment routeSeg = syntaxOrFile != null ? arena.allocateFrom(syntaxOrFile) : MemorySegment.NULL;
            MemorySegment cfgSeg = SweetLineNative.allocateAnalyzerConfig(arena, config);
            MemorySegment analyzerHandle = (MemorySegment) SweetLineNative.sl_analyzer_create_for_document
                    .invoke(nativeHandle, routeSeg, doc.handle(), cfgSeg);
            if (analyzerHandle.equals(MemorySegment.NULL)) {
                return null;
            }
            return new DocumentAnalyzer(doc, new Analyzer(analyzerHandle, null));
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to create document analyzer", e);
        }
    }

    /**
     * Returns {@code true} if this engine has been closed.
     */
    public synchronized boolean isClosed() {
        return closed;
    }

    @Override
    public synchronized void close() {
        if (!closed) {
            closed = true;
            try {
                SweetLineNative.sl_engine_destroy.invoke(nativeHandle);
            } catch (Throwable e) {
                throw new RuntimeException("Failed to destroy SweetLine engine", e);
            }
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Engine is already closed");
        }
    }
}
