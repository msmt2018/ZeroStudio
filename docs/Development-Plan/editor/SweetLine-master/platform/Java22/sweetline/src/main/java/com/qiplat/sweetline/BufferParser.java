package com.qiplat.sweetline;

import java.lang.foreign.MemorySegment;
import java.util.List;

import static java.lang.foreign.ValueLayout.JAVA_BOOLEAN;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

/**
 * Decodes SweetLine native structs and flat {@code int32_t} buffers into Java records.
 */
final class BufferParser {

    private BufferParser() {
    }

    static List<Token> readTokens(MemorySegment tokensSeg, int count) {
        if (count <= 0 || tokensSeg.equals(MemorySegment.NULL)) {
            return List.of();
        }
        Token[] tokens = new Token[count];
        long stride = SweetLineNative.SL_TOKEN.byteSize();
        for (int i = 0; i < count; i++) {
            long base = i * stride;
            int start = tokensSeg.get(JAVA_INT, base + SweetLineNative.OFF_TOKEN_START);
            int length = tokensSeg.get(JAVA_INT, base + SweetLineNative.OFF_TOKEN_LENGTH);
            int styleId = Short.toUnsignedInt(tokensSeg.get(JAVA_SHORT, base + SweetLineNative.OFF_TOKEN_STYLE_ID));
            int flags = Short.toUnsignedInt(tokensSeg.get(JAVA_SHORT, base + SweetLineNative.OFF_TOKEN_FLAGS));
            tokens[i] = new Token(start, length, styleId, flags);
        }
        return List.of(tokens);
    }

    static List<LineEntry> readLineEntries(MemorySegment linesSeg, int count) {
        if (count <= 0 || linesSeg.equals(MemorySegment.NULL)) {
            return List.of();
        }
        LineEntry[] entries = new LineEntry[count];
        long stride = SweetLineNative.SL_LINE_ENTRY.byteSize();
        for (int i = 0; i < count; i++) {
            long base = i * stride;
            int tokenOffset = linesSeg.get(JAVA_INT, base + SweetLineNative.OFF_LINE_ENTRY_TOKEN_OFFSET);
            int tokenCount = linesSeg.get(JAVA_INT, base + SweetLineNative.OFF_LINE_ENTRY_TOKEN_COUNT);
            int endState = linesSeg.get(JAVA_INT, base + SweetLineNative.OFF_LINE_ENTRY_END_STATE);
            int flags = Byte.toUnsignedInt(linesSeg.get(JAVA_BYTE, base + SweetLineNative.OFF_LINE_ENTRY_FLAGS));
            entries[i] = new LineEntry(tokenOffset, tokenCount, endState, flags);
        }
        return List.of(entries);
    }

    static HighlightResult readHighlightResult(MemorySegment outSeg, MemorySegment linesSeg,
                                               MemorySegment tokensSeg, ColumnUnit columnUnit) {
        int linesCount = outSeg.get(JAVA_INT, SweetLineNative.OFF_HL_OUT_LINES_COUNT);
        int tokensCount = outSeg.get(JAVA_INT, SweetLineNative.OFF_HL_OUT_TOKENS_COUNT);
        int startLine = outSeg.get(JAVA_INT, SweetLineNative.OFF_HL_OUT_START_LINE);
        int totalLineCount = outSeg.get(JAVA_INT, SweetLineNative.OFF_HL_OUT_TOTAL_LINES);
        int exactFrontierLine = outSeg.get(JAVA_INT, SweetLineNative.OFF_HL_OUT_FRONTIER);
        AdvanceStatus status = AdvanceStatus.fromValue(outSeg.get(JAVA_INT, SweetLineNative.OFF_HL_OUT_STATUS));
        boolean isApproximate = outSeg.get(JAVA_BOOLEAN, SweetLineNative.OFF_HL_OUT_APPROX);

        List<LineEntry> lines = readLineEntries(linesSeg, linesCount);
        List<Token> tokens = readTokens(tokensSeg, tokensCount);
        return new HighlightResult(startLine, totalLineCount, exactFrontierLine, columnUnit,
                status, isApproximate, lines, tokens);
    }

    static List<Style> readStyles(MemorySegment stylesSeg, int count) {
        if (count <= 0 || stylesSeg.equals(MemorySegment.NULL)) {
            return List.of();
        }
        Style[] styles = new Style[count];
        long stride = SweetLineNative.SL_STYLE.byteSize();
        for (int i = 0; i < count; i++) {
            long base = i * stride;
            int fg = stylesSeg.get(JAVA_INT, base + SweetLineNative.OFF_STYLE_FOREGROUND);
            int bg = stylesSeg.get(JAVA_INT, base + SweetLineNative.OFF_STYLE_BACKGROUND);
            int flags = Short.toUnsignedInt(stylesSeg.get(JAVA_SHORT, base + SweetLineNative.OFF_STYLE_FLAGS));
            styles[i] = new Style(fg, bg, flags);
        }
        return List.of(styles);
    }

    static EditResult readEditResult(MemorySegment seg) {
        boolean converged = seg.get(JAVA_BOOLEAN, SweetLineNative.OFF_EDIT_RES_CONVERGED);
        int dirtyStartLine = seg.get(JAVA_INT, SweetLineNative.OFF_EDIT_RES_DIRTY_START);
        int dirtyLineCount = seg.get(JAVA_INT, SweetLineNative.OFF_EDIT_RES_DIRTY_COUNT);
        int exactFrontierLine = seg.get(JAVA_INT, SweetLineNative.OFF_EDIT_RES_FRONTIER);
        return new EditResult(converged, dirtyStartLine, dirtyLineCount, exactFrontierLine);
    }

    static AdvanceResult readAdvanceResult(MemorySegment seg) {
        AdvanceStatus status = AdvanceStatus.fromValue(seg.get(JAVA_INT, SweetLineNative.OFF_ADV_STATUS));
        int exactFrontierLine = seg.get(JAVA_INT, SweetLineNative.OFF_ADV_FRONTIER);
        int processedLines = seg.get(JAVA_INT, SweetLineNative.OFF_ADV_PROCESSED);
        boolean hasStateChange = seg.get(JAVA_BOOLEAN, SweetLineNative.OFF_ADV_HAS_CHANGE);
        int changedStartLine = seg.get(JAVA_INT, SweetLineNative.OFF_ADV_CHANGED_START);
        int changedLineCount = seg.get(JAVA_INT, SweetLineNative.OFF_ADV_CHANGED_COUNT);
        return new AdvanceResult(status, exactFrontierLine, processedLines,
                hasStateChange, changedStartLine, changedLineCount);
    }

    static LineEdit readLineEdit(MemorySegment seg) {
        int startLine = seg.get(JAVA_INT, SweetLineNative.OFF_LINE_EDIT_START);
        int oldEndLine = seg.get(JAVA_INT, SweetLineNative.OFF_LINE_EDIT_OLD_END);
        int newEndLine = seg.get(JAVA_INT, SweetLineNative.OFF_LINE_EDIT_NEW_END);
        return new LineEdit(startLine, oldEndLine, newEndLine);
    }

    static BracketMatch readBracketMatch(MemorySegment seg) {
        int selfLine = seg.get(JAVA_INT, SweetLineNative.OFF_MATCH_SELF_LINE);
        int selfCol = seg.get(JAVA_INT, SweetLineNative.OFF_MATCH_SELF_COL);
        int selfLen = seg.get(JAVA_INT, SweetLineNative.OFF_MATCH_SELF_LEN);
        int partnerLine = seg.get(JAVA_INT, SweetLineNative.OFF_MATCH_PARTNER_LINE);
        int partnerCol = seg.get(JAVA_INT, SweetLineNative.OFF_MATCH_PARTNER_COL);
        int partnerLen = seg.get(JAVA_INT, SweetLineNative.OFF_MATCH_PARTNER_LEN);
        Range self = new Range(selfLine, selfCol, selfLine, selfCol + selfLen);
        Range partner = new Range(partnerLine, partnerCol, partnerLine, partnerCol + partnerLen);
        return new BracketMatch(self, partner);
    }

    static IndentGuideResult readIndentGuideResult(MemorySegment dataSeg, int length) {
        if (length < 4 || dataSeg.equals(MemorySegment.NULL)) {
            return IndentGuideResult.empty();
        }
        int guideCount = Math.max(0, dataSeg.getAtIndex(JAVA_INT, 0));
        int lineStateCount = Math.max(0, dataSeg.getAtIndex(JAVA_INT, 1));
        int startLine = dataSeg.getAtIndex(JAVA_INT, 2);
        int totalLineCount = dataSeg.getAtIndex(JAVA_INT, 3);

        int idx = 4;
        IndentGuideLine[] guides = new IndentGuideLine[guideCount];
        for (int i = 0; i < guideCount; i++) {
            int column = dataSeg.getAtIndex(JAVA_INT, idx++);
            int guideStartLine = dataSeg.getAtIndex(JAVA_INT, idx++);
            int guideEndLine = dataSeg.getAtIndex(JAVA_INT, idx++);
            int nestingLevel = dataSeg.getAtIndex(JAVA_INT, idx++);
            int scopeRuleId = dataSeg.getAtIndex(JAVA_INT, idx++);
            boolean continuesBefore = dataSeg.getAtIndex(JAVA_INT, idx++) != 0;
            boolean continuesAfter = dataSeg.getAtIndex(JAVA_INT, idx++) != 0;
            int branchCount = Math.max(0, dataSeg.getAtIndex(JAVA_INT, idx++));

            BranchPoint[] branches = new BranchPoint[branchCount];
            for (int j = 0; j < branchCount; j++) {
                int branchLine = dataSeg.getAtIndex(JAVA_INT, idx++);
                int branchCol = dataSeg.getAtIndex(JAVA_INT, idx++);
                branches[j] = new BranchPoint(branchLine, branchCol);
            }
            guides[i] = new IndentGuideLine(column, guideStartLine, guideEndLine, nestingLevel,
                    scopeRuleId, continuesBefore, continuesAfter, List.of(branches));
        }

        LineScopeState[] lineStates = new LineScopeState[lineStateCount];
        for (int i = 0; i < lineStateCount; i++) {
            int nestingLevel = dataSeg.getAtIndex(JAVA_INT, idx++);
            ScopeState scopeState = ScopeState.fromValue(dataSeg.getAtIndex(JAVA_INT, idx++));
            int scopeColumn = dataSeg.getAtIndex(JAVA_INT, idx++);
            int indentLevel = dataSeg.getAtIndex(JAVA_INT, idx++);
            lineStates[i] = new LineScopeState(nestingLevel, scopeState, scopeColumn, indentLevel);
        }

        return new IndentGuideResult(startLine, totalLineCount, List.of(guides), List.of(lineStates));
    }

    static BracketResult readBracketResult(MemorySegment dataSeg, int length) {
        if (length < 4 || dataSeg.equals(MemorySegment.NULL)) {
            return BracketResult.empty();
        }
        int startLine = dataSeg.getAtIndex(JAVA_INT, 0);
        int totalLineCount = dataSeg.getAtIndex(JAVA_INT, 1);
        int visibleLineCount = Math.max(0, dataSeg.getAtIndex(JAVA_INT, 2));
        int tokenStride = dataSeg.getAtIndex(JAVA_INT, 3);
        if (tokenStride < 8) {
            return new BracketResult(startLine, totalLineCount, List.of());
        }

        int idx = 4;
        LineBrackets[] lines = new LineBrackets[visibleLineCount];
        for (int i = 0; i < visibleLineCount; i++) {
            int line = startLine + i;
            int tokenCount = Math.max(0, dataSeg.getAtIndex(JAVA_INT, idx++));
            BracketToken[] tokens = new BracketToken[tokenCount];
            for (int t = 0; t < tokenCount; t++) {
                int base = idx;
                int startCol = dataSeg.getAtIndex(JAVA_INT, base);
                int endCol = dataSeg.getAtIndex(JAVA_INT, base + 1);
                int depth = dataSeg.getAtIndex(JAVA_INT, base + 2);
                BracketKind kind = BracketKind.fromValue(dataSeg.getAtIndex(JAVA_INT, base + 3));
                BracketMatchState state = BracketMatchState.fromValue(dataSeg.getAtIndex(JAVA_INT, base + 4));
                int partnerLine = dataSeg.getAtIndex(JAVA_INT, base + 5);
                int partnerStartCol = dataSeg.getAtIndex(JAVA_INT, base + 6);
                int partnerEndCol = dataSeg.getAtIndex(JAVA_INT, base + 7);
                idx += tokenStride;

                Range range = new Range(line, startCol, line, endCol);
                Range partnerRange = state == BracketMatchState.MATCHED
                        ? new Range(partnerLine, partnerStartCol, partnerLine, partnerEndCol)
                        : null;
                tokens[t] = new BracketToken(range, depth, kind, state, partnerRange);
            }
            lines[i] = new LineBrackets(List.of(tokens));
        }
        return new BracketResult(startLine, totalLineCount, List.of(lines));
    }
}
