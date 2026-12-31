package com.qiplat.sweetline;

import com.qiplat.sweetline.util.NativeBufferPack;

/**
 * Grammar compiler, shared style registry, analyzer factory, and one-shot analysis facade.
 * Once grammars are compiled, an {@link Engine} is read-only and safe to share concurrently across threads.
 */
public class Engine implements AutoCloseable {
    protected volatile long nativeHandle;

    /**
     * Construct a new SweetLine engine instance.
     */
    public Engine() {
        NativeLibrary.ensureLoaded();
        this.nativeHandle = nativeCreate();
    }

    /**
     * Define a compile-time macro evaluated by {@code #ifdef} directives in {@code importSyntax} rules.
     *
     * @param name Macro identifier.
     */
    public void defineMacro(String name) {
        long handle = nativeHandle;
        if (handle != 0L && name != null) {
            nativeDefineMacro(handle, name);
        }
    }

    /**
     * Remove a previously defined compile-time macro.
     *
     * @param name Macro identifier.
     */
    public void undefineMacro(String name) {
        long handle = nativeHandle;
        if (handle != 0L && name != null) {
            nativeUndefineMacro(handle, name);
        }
    }

    /**
     * Check whether a compile-time macro is currently defined.
     *
     * @param name Macro identifier.
     * @return {@code true} if the macro is defined.
     */
    public boolean isMacroDefined(String name) {
        long handle = nativeHandle;
        return handle != 0L && name != null && nativeIsMacroDefined(handle, name);
    }

    /**
     * Bind a style name (for example {@code "keyword"}) to a positive numeric style ID in the shared style table.
     *
     * @param name Style name referenced in syntax JSON rules.
     * @param styleId Positive numeric ID emitted in {@link Token#styleId}.
     */
    public void registerStyle(String name, int styleId) {
        long handle = nativeHandle;
        if (handle != 0L && name != null) {
            nativeRegisterStyle(handle, name, styleId);
        }
    }

    /**
     * Look up the style name registered for a numeric style ID.
     *
     * @param styleId Numeric style ID.
     * @return Registered style name, or {@code "default"} if unregistered.
     */
    public String styleName(int styleId) {
        long handle = nativeHandle;
        return handle != 0L ? nativeStyleName(handle, styleId) : "default";
    }

    /**
     * Compile and register a syntax definition from JSON text in standard style-ID mode.
     *
     * @param json UTF-8 JSON content of the syntax definition.
     * @return Compiled syntax name.
     * @throws SyntaxCompileError if the syntax JSON is invalid.
     */
    public String compileJson(String json) {
        return compileJson(json, false);
    }

    /**
     * Compile and register a syntax definition from JSON text.
     *
     * @param json UTF-8 JSON content of the syntax definition.
     * @param inlineStyle {@code true} to compile embedded {@code styles[]} into the syntax {@link StylePalette}.
     * @return Compiled syntax name.
     * @throws SyntaxCompileError if the syntax JSON is invalid.
     */
    public String compileJson(String json, boolean inlineStyle) {
        long handle = nativeHandle;
        if (handle == 0L || json == null) {
            return null;
        }
        return nativeCompileJson(handle, json, inlineStyle);
    }

    /**
     * Compile and register a syntax definition from a JSON file on disk in standard style-ID mode.
     *
     * @param path File system path to the JSON syntax file.
     * @return Compiled syntax name.
     * @throws SyntaxCompileError if reading or compiling the file fails.
     */
    public String compileFile(String path) {
        return compileFile(path, false);
    }

    /**
     * Compile and register a syntax definition from a JSON file on disk.
     *
     * @param path File system path to the JSON syntax file.
     * @param inlineStyle {@code true} to compile embedded {@code styles[]} into the syntax {@link StylePalette}.
     * @return Compiled syntax name.
     * @throws SyntaxCompileError if reading or compiling the file fails.
     */
    public String compileFile(String path, boolean inlineStyle) {
        long handle = nativeHandle;
        if (handle == 0L || path == null) {
            return null;
        }
        return nativeCompileFile(handle, path, inlineStyle);
    }

    /**
     * Query the compiled {@link StylePalette} for a syntax name or routed file name.
     *
     * @param syntaxOrFile Syntax name (checked first) or file name for routing.
     * @return {@link StylePalette} of the resolved syntax, or {@code null} if not found.
     */
    public StylePalette getPalette(String syntaxOrFile) {
        long handle = nativeHandle;
        if (handle == 0L || syntaxOrFile == null) {
            return null;
        }
        int[] packed = nativeGetPalette(handle, syntaxOrFile);
        if (packed == null) {
            return null;
        }
        String[] names = nativeGetPaletteNames(handle, syntaxOrFile);
        return NativeBufferPack.readStylePalette(packed, names);
    }

    /**
     * Highlight raw text in a single call using {@link ColumnUnit#UTF16_CODE_UNITS} and default config.
     *
     * @param syntaxOrFile Syntax name (checked first) or file name for routing.
     * @param text Source text.
     * @return Highlight result covering all lines.
     */
    public HighlightResult highlightText(String syntaxOrFile, String text) {
        return highlightText(syntaxOrFile, text, ColumnUnit.UTF16_CODE_UNITS, AnalyzerConfig.DEFAULT);
    }

    /**
     * Highlight raw text in a single call.
     *
     * @param syntaxOrFile Syntax name (checked first) or file name for routing.
     * @param text Source text.
     * @param columnUnit Column encoding for emitted tokens.
     * @param config Optional runtime configuration ({@code null} uses defaults).
     * @return Highlight result covering all lines.
     */
    public HighlightResult highlightText(String syntaxOrFile, String text,
                                         ColumnUnit columnUnit, AnalyzerConfig config) {
        ColumnUnit unit = columnUnit != null ? columnUnit : ColumnUnit.UTF16_CODE_UNITS;
        long handle = nativeHandle;
        if (handle == 0L || syntaxOrFile == null) {
            return HighlightResult.empty(unit);
        }
        AnalyzerConfig cfg = config != null ? config : AnalyzerConfig.DEFAULT;
        int[] buffer = nativeHighlightText(handle, syntaxOrFile, text != null ? text : "", unit.value,
                cfg.tabSize, cfg.maxLineBytes, cfg.regexRetryLimit, cfg.approximateLookback,
                cfg.enableIndentGuides, cfg.enableBracketPairs);
        return NativeBufferPack.readHighlightResult(buffer);
    }

    /**
     * Analyze a single line starting from {@code startState} using {@link ColumnUnit#UTF16_CODE_UNITS}.
     *
     * @param syntaxOrFile Syntax name (checked first) or file name for routing.
     * @param lineText Single line content excluding line endings.
     * @param startState Entry lexical state ID (0 for default state).
     * @return Single-line analysis result containing tokens, end state, and truncation flag.
     */
    public LineAnalyzeResult analyzeLine(String syntaxOrFile, String lineText, int startState) {
        return analyzeLine(syntaxOrFile, lineText, startState, ColumnUnit.UTF16_CODE_UNITS, AnalyzerConfig.DEFAULT);
    }

    /**
     * Analyze a single line starting from {@code startState}.
     *
     * @param syntaxOrFile Syntax name (checked first) or file name for routing.
     * @param lineText Single line content excluding line endings.
     * @param startState Entry lexical state ID (0 for default state).
     * @param columnUnit Column encoding for emitted tokens.
     * @param config Optional runtime configuration ({@code null} uses defaults).
     * @return Single-line analysis result containing tokens, end state, and truncation flag.
     */
    public LineAnalyzeResult analyzeLine(String syntaxOrFile, String lineText, int startState,
                                         ColumnUnit columnUnit, AnalyzerConfig config) {
        long handle = nativeHandle;
        if (handle == 0L || syntaxOrFile == null) {
            return LineAnalyzeResult.empty();
        }
        ColumnUnit unit = columnUnit != null ? columnUnit : ColumnUnit.UTF16_CODE_UNITS;
        AnalyzerConfig cfg = config != null ? config : AnalyzerConfig.DEFAULT;
        int[] buffer = nativeAnalyzeLine(handle, syntaxOrFile, lineText != null ? lineText : "",
                startState, unit.value, cfg.tabSize, cfg.maxLineBytes, cfg.regexRetryLimit,
                cfg.approximateLookback, cfg.enableIndentGuides, cfg.enableBracketPairs);
        return NativeBufferPack.readLineAnalyzeResult(buffer);
    }

    /**
     * Compute indent guides for raw text in a single call using default configuration.
     *
     * @param syntaxOrFile Syntax name (checked first) or file name for routing.
     * @param text Source text.
     * @return Indent guide result covering all lines.
     */
    public IndentGuideResult analyzeIndentGuides(String syntaxOrFile, String text) {
        return analyzeIndentGuides(syntaxOrFile, text, AnalyzerConfig.DEFAULT);
    }

    /**
     * Compute indent guides for raw text in a single call.
     *
     * @param syntaxOrFile Syntax name (checked first) or file name for routing.
     * @param text Source text.
     * @param config Optional runtime configuration ({@code null} uses defaults).
     * @return Indent guide result covering all lines.
     */
    public IndentGuideResult analyzeIndentGuides(String syntaxOrFile, String text, AnalyzerConfig config) {
        long handle = nativeHandle;
        if (handle == 0L || syntaxOrFile == null) {
            return IndentGuideResult.empty();
        }
        AnalyzerConfig cfg = config != null ? config : AnalyzerConfig.DEFAULT;
        int[] buffer = nativeAnalyzeIndentGuides(handle, syntaxOrFile, text != null ? text : "",
                cfg.tabSize, cfg.maxLineBytes, cfg.regexRetryLimit, cfg.approximateLookback,
                cfg.enableIndentGuides, cfg.enableBracketPairs);
        return NativeBufferPack.readIndentGuideResult(buffer);
    }

    /**
     * Compute bracket pairs for raw text in a single call using {@link ColumnUnit#UTF16_CODE_UNITS}.
     *
     * @param syntaxOrFile Syntax name (checked first) or file name for routing.
     * @param text Source text.
     * @return Bracket pair result covering all lines.
     */
    public BracketResult analyzeBracketPairs(String syntaxOrFile, String text) {
        return analyzeBracketPairs(syntaxOrFile, text, ColumnUnit.UTF16_CODE_UNITS, AnalyzerConfig.DEFAULT);
    }

    /**
     * Compute bracket pairs for raw text in a single call.
     *
     * @param syntaxOrFile Syntax name (checked first) or file name for routing.
     * @param text Source text.
     * @param columnUnit Column encoding for bracket ranges.
     * @param config Optional runtime configuration ({@code null} uses defaults).
     * @return Bracket pair result covering all lines.
     */
    public BracketResult analyzeBracketPairs(String syntaxOrFile, String text,
                                             ColumnUnit columnUnit, AnalyzerConfig config) {
        long handle = nativeHandle;
        if (handle == 0L || syntaxOrFile == null) {
            return BracketResult.empty();
        }
        ColumnUnit unit = columnUnit != null ? columnUnit : ColumnUnit.UTF16_CODE_UNITS;
        AnalyzerConfig cfg = config != null ? config : AnalyzerConfig.DEFAULT;
        int[] buffer = nativeAnalyzeBracketPairs(handle, syntaxOrFile, text != null ? text : "", unit.value,
                cfg.tabSize, cfg.maxLineBytes, cfg.regexRetryLimit, cfg.approximateLookback,
                cfg.enableIndentGuides, cfg.enableBracketPairs);
        return NativeBufferPack.readBracketResult(buffer);
    }

    /**
     * Create an incremental {@link Analyzer} by routing {@code fileName} to a compiled syntax.
     *
     * @param fileName File path or base name used for syntax routing.
     * @param source External {@link LineSource} providing document lines.
     * @return Newly created {@link Analyzer}, or {@code null} if no matching syntax was found.
     */
    public Analyzer createAnalyzer(String fileName, LineSource source) {
        return createAnalyzer(fileName, source, AnalyzerConfig.DEFAULT);
    }

    /**
     * Create an incremental {@link Analyzer} by routing {@code fileName} to a compiled syntax.
     *
     * @param fileName File path or base name used for syntax routing.
     * @param source External {@link LineSource} providing document lines.
     * @param config Optional runtime configuration ({@code null} uses defaults).
     * @return Newly created {@link Analyzer}, or {@code null} if no matching syntax was found.
     */
    public Analyzer createAnalyzer(String fileName, LineSource source, AnalyzerConfig config) {
        long handle = nativeHandle;
        if (handle == 0L || fileName == null || source == null) {
            return null;
        }
        AnalyzerConfig cfg = config != null ? config : AnalyzerConfig.DEFAULT;
        long analyzerHandle = nativeCreateAnalyzerByFileName(handle, fileName, source,
                cfg.tabSize, cfg.maxLineBytes, cfg.regexRetryLimit, cfg.approximateLookback,
                cfg.enableIndentGuides, cfg.enableBracketPairs);
        return analyzerHandle != 0L ? new Analyzer(analyzerHandle, true) : null;
    }

    /**
     * Create an incremental {@link Analyzer} bound to an explicit compiled syntax name.
     *
     * @param syntaxName Compiled syntax name (for example {@code "java"}).
     * @param source External {@link LineSource} providing document lines.
     * @return Newly created {@link Analyzer}, or {@code null} if the syntax was not found.
     */
    public Analyzer createAnalyzerBySyntax(String syntaxName, LineSource source) {
        return createAnalyzerBySyntax(syntaxName, source, AnalyzerConfig.DEFAULT);
    }

    /**
     * Create an incremental {@link Analyzer} bound to an explicit compiled syntax name.
     *
     * @param syntaxName Compiled syntax name (for example {@code "java"}).
     * @param source External {@link LineSource} providing document lines.
     * @param config Optional runtime configuration ({@code null} uses defaults).
     * @return Newly created {@link Analyzer}, or {@code null} if the syntax was not found.
     */
    public Analyzer createAnalyzerBySyntax(String syntaxName, LineSource source, AnalyzerConfig config) {
        long handle = nativeHandle;
        if (handle == 0L || syntaxName == null || source == null) {
            return null;
        }
        AnalyzerConfig cfg = config != null ? config : AnalyzerConfig.DEFAULT;
        long analyzerHandle = nativeCreateAnalyzerBySyntax(handle, syntaxName, source,
                cfg.tabSize, cfg.maxLineBytes, cfg.regexRetryLimit, cfg.approximateLookback,
                cfg.enableIndentGuides, cfg.enableBracketPairs);
        return analyzerHandle != 0L ? new Analyzer(analyzerHandle, true) : null;
    }

    /**
     * Create a {@link DocumentAnalyzer} facade by routing {@link Document#uri()} with default configuration.
     *
     * @param document In-memory {@link Document}.
     * @return Newly created {@link DocumentAnalyzer}, or {@code null} if no matching syntax was found.
     */
    public DocumentAnalyzer createDocumentAnalyzer(Document document) {
        return createDocumentAnalyzer(document, null, AnalyzerConfig.DEFAULT);
    }

    /**
     * Create a {@link DocumentAnalyzer} facade by routing {@link Document#uri()}.
     *
     * @param document In-memory {@link Document}.
     * @param config Optional runtime configuration ({@code null} uses defaults).
     * @return Newly created {@link DocumentAnalyzer}, or {@code null} if no matching syntax was found.
     */
    public DocumentAnalyzer createDocumentAnalyzer(Document document, AnalyzerConfig config) {
        return createDocumentAnalyzer(document, null, config);
    }

    /**
     * Create a {@link DocumentAnalyzer} facade with an explicit syntax name or file name override.
     *
     * @param document In-memory {@link Document}.
     * @param syntaxOrFile Optional syntax name or file name; pass {@code null} or empty string to route by {@link Document#uri()}.
     * @param config Optional runtime configuration ({@code null} uses defaults).
     * @return Newly created {@link DocumentAnalyzer}, or {@code null} if no matching syntax was found.
     */
    public DocumentAnalyzer createDocumentAnalyzer(Document document, String syntaxOrFile, AnalyzerConfig config) {
        long handle = nativeHandle;
        if (handle == 0L || document == null || document.getNativeHandle() == 0L) {
            return null;
        }
        AnalyzerConfig cfg = config != null ? config : AnalyzerConfig.DEFAULT;
        long analyzerHandle = nativeCreateDocumentAnalyzer(handle, document.getNativeHandle(),
                syntaxOrFile != null ? syntaxOrFile : "",
                cfg.tabSize, cfg.maxLineBytes, cfg.regexRetryLimit, cfg.approximateLookback,
                cfg.enableIndentGuides, cfg.enableBracketPairs);
        return analyzerHandle != 0L ? new DocumentAnalyzer(analyzerHandle, document) : null;
    }

    /**
     * Release the native engine handle. Existing analyzers retain shared ownership of their compiled syntaxes.
     * Safe to call more than once.
     */
    @Override
    public synchronized void close() {
        long handle = nativeHandle;
        if (handle != 0L) {
            nativeHandle = 0L;
            nativeDestroy(handle);
        }
    }

    @Override
    protected void finalize() throws Throwable {
        try {
            close();
        } finally {
            super.finalize();
        }
    }

    private static native long nativeCreate();

    private static native void nativeDestroy(long handle);

    private static native void nativeDefineMacro(long handle, String name);

    private static native void nativeUndefineMacro(long handle, String name);

    private static native boolean nativeIsMacroDefined(long handle, String name);

    private static native void nativeRegisterStyle(long handle, String name, int styleId);

    private static native String nativeStyleName(long handle, int styleId);

    private static native String nativeCompileJson(long handle, String json, boolean inlineStyle);

    private static native String nativeCompileFile(long handle, String path, boolean inlineStyle);

    private static native int[] nativeGetPalette(long handle, String syntaxOrFile);

    private static native String[] nativeGetPaletteNames(long handle, String syntaxOrFile);

    private static native int[] nativeHighlightText(long handle, String syntaxOrFile, String text,
                                                    int columnUnit, int tabSize, int maxLineBytes,
                                                    long regexRetryLimit, int approximateLookback,
                                                    boolean enableIndentGuides, boolean enableBracketPairs);

    private static native int[] nativeAnalyzeLine(long handle, String syntaxOrFile, String lineText,
                                                  int startState, int columnUnit, int tabSize, int maxLineBytes,
                                                  long regexRetryLimit, int approximateLookback,
                                                  boolean enableIndentGuides, boolean enableBracketPairs);

    private static native int[] nativeAnalyzeIndentGuides(long handle, String syntaxOrFile, String text,
                                                          int tabSize, int maxLineBytes, long regexRetryLimit,
                                                          int approximateLookback, boolean enableIndentGuides,
                                                          boolean enableBracketPairs);

    private static native int[] nativeAnalyzeBracketPairs(long handle, String syntaxOrFile, String text,
                                                          int columnUnit, int tabSize, int maxLineBytes,
                                                          long regexRetryLimit, int approximateLookback,
                                                          boolean enableIndentGuides, boolean enableBracketPairs);

    private static native long nativeCreateAnalyzerByFileName(long handle, String fileName, LineSource source,
                                                              int tabSize, int maxLineBytes, long regexRetryLimit,
                                                              int approximateLookback, boolean enableIndentGuides,
                                                              boolean enableBracketPairs);

    private static native long nativeCreateAnalyzerBySyntax(long handle, String syntaxName, LineSource source,
                                                            int tabSize, int maxLineBytes, long regexRetryLimit,
                                                            int approximateLookback, boolean enableIndentGuides,
                                                            boolean enableBracketPairs);

    private static native long nativeCreateDocumentAnalyzer(long handle, long docHandle, String syntaxOrFile,
                                                            int tabSize, int maxLineBytes, long regexRetryLimit,
                                                            int approximateLookback, boolean enableIndentGuides,
                                                            boolean enableBracketPairs);
}
