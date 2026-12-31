package com.qiplat.sweetline;

/**
 * Progress summary returned by {@link Analyzer#advanceHighlight} and {@link Analyzer#advanceStructure}.
 */
public final class AdvanceResult {
    /** Completion status ({@link AdvanceStatus#COMPLETE}, {@link AdvanceStatus#BUDGET_EXCEEDED}, or {@link AdvanceStatus#CANCELLED}). */
    public final AdvanceStatus status;
    /** Updated exact frontier (exclusive line index). */
    public final int exactFrontierLine;
    /** Number of lines processed during this call. */
    public final int processedLines;
    /** Whether any previously cached line state changed during advancement. */
    public final boolean hasStateChange;
    /** First line whose cached state changed (valid when {@link #hasStateChange} is {@code true}). */
    public final int changedStartLine;
    /** Number of lines in the changed state span (valid when {@link #hasStateChange} is {@code true}). */
    public final int changedLineCount;

    /**
     * Construct an advancement progress summary.
     *
     * @param status Completion status.
     * @param exactFrontierLine New exact frontier (exclusive).
     * @param processedLines Lines processed in this call.
     * @param hasStateChange True if cached state changed.
     * @param changedStartLine First changed line.
     * @param changedLineCount Count of changed lines.
     */
    public AdvanceResult(AdvanceStatus status, int exactFrontierLine, int processedLines,
                         boolean hasStateChange, int changedStartLine, int changedLineCount) {
        this.status = status != null ? status : AdvanceStatus.COMPLETE;
        this.exactFrontierLine = exactFrontierLine;
        this.processedLines = processedLines;
        this.hasStateChange = hasStateChange;
        this.changedStartLine = changedStartLine;
        this.changedLineCount = changedLineCount;
    }

    @Override
    public String toString() {
        return "AdvanceResult(status=" + status + ", exactFrontierLine=" + exactFrontierLine
                + ", processedLines=" + processedLines + ", hasStateChange=" + hasStateChange
                + ", changedStartLine=" + changedStartLine + ", changedLineCount=" + changedLineCount + ")";
    }
}
