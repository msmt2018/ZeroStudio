package com.qiplat.sweetline;

import java.util.List;

/**
 * Indent guide analysis output for a document or visible line slice.
 *
 * @param startLine      zero-based starting line of the queried slice
 * @param totalLineCount total line count of the document at query time
 * @param guideLines     vertical indent guide segments intersecting the queried slice
 * @param lineStates     per-line scope states covering {@code [startLine, startLine + lineStates.size())}
 */
public record IndentGuideResult(int startLine, int totalLineCount, List<IndentGuideLine> guideLines,
                                List<LineScopeState> lineStates) {

    public IndentGuideResult {
        guideLines = guideLines == null ? List.of() : List.copyOf(guideLines);
        lineStates = lineStates == null ? List.of() : List.copyOf(lineStates);
    }

    /**
     * Returns an empty {@link IndentGuideResult}.
     */
    public static IndentGuideResult empty() {
        return new IndentGuideResult(0, 0, List.of(), List.of());
    }
}
