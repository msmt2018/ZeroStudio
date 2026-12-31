package com.qiplat.sweetline;

import java.util.Collections;
import java.util.List;

/**
 * Indent guide analysis output for a document or visible line slice.
 */
public final class IndentGuideResult {
    /** Zero-based starting line of the queried slice. */
    public final int startLine;
    /** Total line count of the document at query time. */
    public final int totalLineCount;
    /** Vertical indent guide segments intersecting the queried slice. */
    public final List<IndentGuideLine> guideLines;
    /** Per-line scope states covering {@code [startLine, startLine + lineStates.size())}. */
    public final List<LineScopeState> lineStates;

    /**
     * Construct an indent guide analysis result.
     *
     * @param startLine Zero-based starting line of the slice.
     * @param totalLineCount Total document line count.
     * @param guideLines Vertical indent guide segments.
     * @param lineStates Per-line scope states.
     */
    public IndentGuideResult(int startLine, int totalLineCount,
                             List<IndentGuideLine> guideLines, List<LineScopeState> lineStates) {
        this.startLine = startLine;
        this.totalLineCount = totalLineCount;
        this.guideLines = guideLines != null
                ? Collections.unmodifiableList(guideLines) : Collections.<IndentGuideLine>emptyList();
        this.lineStates = lineStates != null
                ? Collections.unmodifiableList(lineStates) : Collections.<LineScopeState>emptyList();
    }

    /**
     * @return Empty indent guide result.
     */
    public static IndentGuideResult empty() {
        return new IndentGuideResult(0, 0,
                Collections.<IndentGuideLine>emptyList(), Collections.<LineScopeState>emptyList());
    }
}
