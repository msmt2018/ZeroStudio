package com.qiplat.sweetline;

import java.util.Objects;

/**
 * Progress output from {@link Analyzer#advanceHighlight} and {@link Analyzer#advanceStructure}.
 *
 * @param status            completion status
 * @param exactFrontierLine updated exact frontier (exclusive line index)
 * @param processedLines    number of lines processed during this call
 * @param hasStateChange    {@code true} if any previously cached line state changed during advancement
 * @param changedStartLine  first changed line (valid when {@code hasStateChange} is {@code true})
 * @param changedLineCount  number of changed lines (valid when {@code hasStateChange} is {@code true})
 */
public record AdvanceResult(AdvanceStatus status, int exactFrontierLine, int processedLines,
                            boolean hasStateChange, int changedStartLine, int changedLineCount) {

    public AdvanceResult {
        Objects.requireNonNull(status, "status must not be null");
    }
}
