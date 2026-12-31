package com.qiplat.sweetline;

/**
 * Runtime configuration for {@link Analyzer}, {@link DocumentAnalyzer}, and one-shot {@link Engine} queries.
 */
public final class AnalyzerConfig {
    /** Shared default configuration instance. */
    public static final AnalyzerConfig DEFAULT = new AnalyzerConfig();

    /** Visual tab width in columns for indent guide calculations. */
    public int tabSize = 4;
    /** Per-line safety truncation cap in UTF-8 bytes (0 disables truncation). */
    public int maxLineBytes = 16384;
    /** Oniguruma per-match backtracking retry limit (0 uses library default). */
    public long regexRetryLimit = 100000L;
    /** Preceding lines scanned when approximating unreached viewports. */
    public int approximateLookback = 64;
    /** Whether structural indent guide analysis is enabled. */
    public boolean enableIndentGuides = true;
    /** Whether structural bracket pair analysis is enabled. */
    public boolean enableBracketPairs = true;

    /**
     * Construct a configuration with default values.
     */
    public AnalyzerConfig() {
    }

    /**
     * Construct a configuration with explicit parameters.
     *
     * @param tabSize Visual tab width in columns.
     * @param maxLineBytes Per-line UTF-8 truncation cap (0 disables truncation).
     * @param regexRetryLimit Oniguruma per-match retry limit (0 uses library default).
     * @param approximateLookback Lookback lines for approximate viewport highlighting.
     * @param enableIndentGuides Enable indent guide analysis.
     * @param enableBracketPairs Enable bracket pair analysis.
     */
    public AnalyzerConfig(int tabSize, int maxLineBytes, long regexRetryLimit, int approximateLookback,
                          boolean enableIndentGuides, boolean enableBracketPairs) {
        this.tabSize = tabSize;
        this.maxLineBytes = maxLineBytes;
        this.regexRetryLimit = regexRetryLimit;
        this.approximateLookback = approximateLookback;
        this.enableIndentGuides = enableIndentGuides;
        this.enableBracketPairs = enableBracketPairs;
    }

    /**
     * Set the visual tab width in columns.
     *
     * @param tabSize Tab width in columns.
     * @return This configuration instance.
     */
    public AnalyzerConfig setTabSize(int tabSize) {
        this.tabSize = tabSize;
        return this;
    }

    /**
     * Set the per-line truncation threshold in UTF-8 bytes.
     *
     * @param maxLineBytes Truncation cap in UTF-8 bytes (0 disables truncation).
     * @return This configuration instance.
     */
    public AnalyzerConfig setMaxLineBytes(int maxLineBytes) {
        this.maxLineBytes = maxLineBytes;
        return this;
    }

    /**
     * Set the Oniguruma per-match backtracking retry limit.
     *
     * @param regexRetryLimit Retry cap (0 uses library default).
     * @return This configuration instance.
     */
    public AnalyzerConfig setRegexRetryLimit(long regexRetryLimit) {
        this.regexRetryLimit = regexRetryLimit;
        return this;
    }

    /**
     * Set the lookback line window for approximate viewport highlighting.
     *
     * @param approximateLookback Number of lookback lines.
     * @return This configuration instance.
     */
    public AnalyzerConfig setApproximateLookback(int approximateLookback) {
        this.approximateLookback = approximateLookback;
        return this;
    }

    /**
     * Enable or disable structural indent guide analysis.
     *
     * @param enableIndentGuides {@code true} to enable indent guides.
     * @return This configuration instance.
     */
    public AnalyzerConfig setEnableIndentGuides(boolean enableIndentGuides) {
        this.enableIndentGuides = enableIndentGuides;
        return this;
    }

    /**
     * Enable or disable structural bracket pair analysis.
     *
     * @param enableBracketPairs {@code true} to enable bracket pairs.
     * @return This configuration instance.
     */
    public AnalyzerConfig setEnableBracketPairs(boolean enableBracketPairs) {
        this.enableBracketPairs = enableBracketPairs;
        return this;
    }
}
