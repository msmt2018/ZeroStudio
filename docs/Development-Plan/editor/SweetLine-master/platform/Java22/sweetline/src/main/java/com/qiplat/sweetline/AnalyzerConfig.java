package com.qiplat.sweetline;

/**
 * Runtime configuration for {@link Analyzer} and {@link DocumentAnalyzer}.
 *
 * @param tabSize             visual tab width in columns (values &lt;= 0 default to 4)
 * @param maxLineBytes        per-line truncation cap in UTF-8 bytes (0 disables truncation)
 * @param regexRetryLimit     Oniguruma per-match backtracking retry cap (0 uses library default)
 * @param approximateLookback lookback lines scanned for approximate viewport highlighting
 * @param enableIndentGuides  whether to enable structural indent guide analysis
 * @param enableBracketPairs  whether to enable structural bracket pair analysis
 */
public record AnalyzerConfig(int tabSize, int maxLineBytes, long regexRetryLimit, int approximateLookback,
                             boolean enableIndentGuides, boolean enableBracketPairs) {

    /** Default analyzer configuration matching SweetLine core defaults. */
    public static final AnalyzerConfig DEFAULT = new AnalyzerConfig(4, 16384, 100_000L, 64, true, true);

    /**
     * Creates a configuration with SweetLine's default settings.
     */
    public AnalyzerConfig() {
        this(4, 16384, 100_000L, 64, true, true);
    }

    /**
     * Returns the default analyzer configuration.
     */
    public static AnalyzerConfig defaults() {
        return DEFAULT;
    }

    /** Returns a copy with an updated {@code tabSize}. */
    public AnalyzerConfig withTabSize(int tabSize) {
        return new AnalyzerConfig(tabSize, maxLineBytes, regexRetryLimit, approximateLookback,
                enableIndentGuides, enableBracketPairs);
    }

    /** Returns a copy with an updated {@code maxLineBytes}. */
    public AnalyzerConfig withMaxLineBytes(int maxLineBytes) {
        return new AnalyzerConfig(tabSize, maxLineBytes, regexRetryLimit, approximateLookback,
                enableIndentGuides, enableBracketPairs);
    }

    /** Returns a copy with an updated {@code regexRetryLimit}. */
    public AnalyzerConfig withRegexRetryLimit(long regexRetryLimit) {
        return new AnalyzerConfig(tabSize, maxLineBytes, regexRetryLimit, approximateLookback,
                enableIndentGuides, enableBracketPairs);
    }

    /** Returns a copy with an updated {@code approximateLookback}. */
    public AnalyzerConfig withApproximateLookback(int approximateLookback) {
        return new AnalyzerConfig(tabSize, maxLineBytes, regexRetryLimit, approximateLookback,
                enableIndentGuides, enableBracketPairs);
    }

    /** Returns a copy with indent guide analysis toggled. */
    public AnalyzerConfig withIndentGuides(boolean enableIndentGuides) {
        return new AnalyzerConfig(tabSize, maxLineBytes, regexRetryLimit, approximateLookback,
                enableIndentGuides, enableBracketPairs);
    }

    /** Returns a copy with bracket pair analysis toggled. */
    public AnalyzerConfig withBracketPairs(boolean enableBracketPairs) {
        return new AnalyzerConfig(tabSize, maxLineBytes, regexRetryLimit, approximateLookback,
                enableIndentGuides, enableBracketPairs);
    }
}
