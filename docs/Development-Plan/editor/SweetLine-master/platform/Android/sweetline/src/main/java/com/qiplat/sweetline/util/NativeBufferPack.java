package com.qiplat.sweetline.util;

import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.CharacterStyle;

import com.qiplat.sweetline.AdvanceResult;
import com.qiplat.sweetline.AdvanceStatus;
import com.qiplat.sweetline.BracketKind;
import com.qiplat.sweetline.BracketMatch;
import com.qiplat.sweetline.BracketMatchState;
import com.qiplat.sweetline.BracketResult;
import com.qiplat.sweetline.BracketToken;
import com.qiplat.sweetline.BranchPoint;
import com.qiplat.sweetline.ColumnUnit;
import com.qiplat.sweetline.EditResult;
import com.qiplat.sweetline.HighlightResult;
import com.qiplat.sweetline.IndentGuideLine;
import com.qiplat.sweetline.IndentGuideResult;
import com.qiplat.sweetline.LineAnalyzeResult;
import com.qiplat.sweetline.LineBrackets;
import com.qiplat.sweetline.LineEdit;
import com.qiplat.sweetline.LineEntry;
import com.qiplat.sweetline.LineScopeState;
import com.qiplat.sweetline.Position;
import com.qiplat.sweetline.Range;
import com.qiplat.sweetline.ScopeState;
import com.qiplat.sweetline.SpannableStyleFactory;
import com.qiplat.sweetline.Style;
import com.qiplat.sweetline.StylePalette;
import com.qiplat.sweetline.Token;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Serialization and deserialization utilities for flat JNI {@code int[]} buffers and UTF-16 {@link Spannable} rendering.
 */
public final class NativeBufferPack {
    private NativeBufferPack() {
    }

    /**
     * Pack a list of {@link LineEdit} records into a flat {@code int[]} of triples
     * {@code [startLine, oldEndLine, newEndLine, ...]}.
     *
     * @param edits List of line edits.
     * @return Flat packed array (empty array if {@code edits} is null or empty).
     */
    public static int[] packLineEdits(List<LineEdit> edits) {
        if (edits == null || edits.isEmpty()) {
            return new int[0];
        }
        int[] packed = new int[edits.size() * 3];
        for (int i = 0; i < edits.size(); i++) {
            LineEdit edit = edits.get(i);
            int base = i * 3;
            packed[base] = edit.startLine;
            packed[base + 1] = edit.oldEndLine;
            packed[base + 2] = edit.newEndLine;
        }
        return packed;
    }

    /**
     * Unpack a {@link LineEdit} from {@code int[3]}.
     *
     * @param buffer Flat {@code int[]} {@code [startLine, oldEndLine, newEndLine]}.
     * @return Unpacked {@link LineEdit}.
     */
    public static LineEdit readLineEdit(int[] buffer) {
        if (buffer == null || buffer.length < 3) {
            return new LineEdit(0, 0, 0);
        }
        return new LineEdit(buffer[0], buffer[1], buffer[2]);
    }

    /**
     * Unpack a {@link HighlightResult} from its flat JNI {@code int[]} buffer.
     *
     * @param buffer Packed highlight buffer.
     * @return Unpacked {@link HighlightResult}.
     */
    public static HighlightResult readHighlightResult(int[] buffer) {
        if (buffer == null || buffer.length < 8) {
            return HighlightResult.empty(ColumnUnit.UTF16_CODE_UNITS);
        }
        int startLine = buffer[0];
        int totalLineCount = buffer[1];
        int exactFrontierLine = buffer[2];
        ColumnUnit columnUnit = ColumnUnit.fromValue(buffer[3]);
        AdvanceStatus status = AdvanceStatus.fromValue(buffer[4]);
        boolean isApproximate = buffer[5] != 0;
        int lineCount = Math.max(0, buffer[6]);
        int tokenCount = Math.max(0, buffer[7]);
        long required = 8L + (long) lineCount * 4L + (long) tokenCount * 4L;
        if (required > buffer.length) {
            return HighlightResult.empty(columnUnit);
        }

        int idx = 8;
        LineEntry[] lines = new LineEntry[lineCount];
        for (int i = 0; i < lineCount; i++) {
            lines[i] = new LineEntry(buffer[idx], buffer[idx + 1], buffer[idx + 2], buffer[idx + 3]);
            idx += 4;
        }
        Token[] tokens = new Token[tokenCount];
        for (int i = 0; i < tokenCount; i++) {
            tokens[i] = new Token(buffer[idx], buffer[idx + 1], buffer[idx + 2], buffer[idx + 3]);
            idx += 4;
        }
        return new HighlightResult(startLine, totalLineCount, exactFrontierLine, columnUnit,
                status, isApproximate, lines, tokens);
    }

    /**
     * Unpack a {@link LineAnalyzeResult} from its flat JNI {@code int[]} buffer.
     *
     * @param buffer Packed single-line buffer.
     * @return Unpacked {@link LineAnalyzeResult}.
     */
    public static LineAnalyzeResult readLineAnalyzeResult(int[] buffer) {
        if (buffer == null || buffer.length < 3) {
            return LineAnalyzeResult.empty();
        }
        int endState = buffer[0];
        boolean isTruncated = buffer[1] != 0;
        int tokenCount = Math.max(0, buffer[2]);
        if (3L + (long) tokenCount * 4L > buffer.length) {
            return new LineAnalyzeResult(endState, isTruncated, Collections.<Token>emptyList());
        }
        List<Token> tokens = new ArrayList<>(tokenCount);
        int idx = 3;
        for (int i = 0; i < tokenCount; i++) {
            tokens.add(new Token(buffer[idx], buffer[idx + 1], buffer[idx + 2], buffer[idx + 3]));
            idx += 4;
        }
        return new LineAnalyzeResult(endState, isTruncated, tokens);
    }

    /**
     * Unpack an {@link IndentGuideResult} from its flat JNI {@code int[]} buffer.
     *
     * @param buffer Packed indent guide buffer matching {@code c_sweetline.h} layout.
     * @return Unpacked {@link IndentGuideResult}.
     */
    public static IndentGuideResult readIndentGuideResult(int[] buffer) {
        if (buffer == null || buffer.length < 4) {
            return IndentGuideResult.empty();
        }
        int guideCount = Math.max(0, buffer[0]);
        int lineStateCount = Math.max(0, buffer[1]);
        int startLine = buffer[2];
        int totalLineCount = buffer[3];

        int idx = 4;
        List<IndentGuideLine> guides = new ArrayList<>(guideCount);
        for (int i = 0; i < guideCount; i++) {
            if (idx + 8 > buffer.length) {
                break;
            }
            int column = buffer[idx++];
            int gStartLine = buffer[idx++];
            int gEndLine = buffer[idx++];
            int nestingLevel = buffer[idx++];
            int scopeRuleId = buffer[idx++];
            boolean continuesBefore = buffer[idx++] != 0;
            boolean continuesAfter = buffer[idx++] != 0;
            int branchCount = Math.max(0, buffer[idx++]);
            List<BranchPoint> branches = new ArrayList<>(branchCount);
            for (int j = 0; j < branchCount; j++) {
                if (idx + 2 > buffer.length) {
                    break;
                }
                branches.add(new BranchPoint(buffer[idx], buffer[idx + 1]));
                idx += 2;
            }
            guides.add(new IndentGuideLine(column, gStartLine, gEndLine, nestingLevel, scopeRuleId,
                    continuesBefore, continuesAfter, branches));
        }

        List<LineScopeState> states = new ArrayList<>(lineStateCount);
        for (int i = 0; i < lineStateCount; i++) {
            if (idx + 4 > buffer.length) {
                break;
            }
            int nestingLevel = buffer[idx++];
            ScopeState scopeState = ScopeState.fromValue(buffer[idx++]);
            int scopeColumn = buffer[idx++];
            int indentLevel = buffer[idx++];
            states.add(new LineScopeState(nestingLevel, scopeState, scopeColumn, indentLevel));
        }
        return new IndentGuideResult(startLine, totalLineCount, guides, states);
    }

    /**
     * Unpack a {@link BracketResult} from its flat JNI {@code int[]} buffer.
     *
     * @param buffer Packed bracket buffer matching {@code c_sweetline.h} layout.
     * @return Unpacked {@link BracketResult}.
     */
    public static BracketResult readBracketResult(int[] buffer) {
        if (buffer == null || buffer.length < 4) {
            return BracketResult.empty();
        }
        int startLine = buffer[0];
        int totalLineCount = buffer[1];
        int visibleLineCount = Math.max(0, buffer[2]);
        int tokenStride = Math.max(8, buffer[3]);

        int idx = 4;
        List<LineBrackets> lines = new ArrayList<>(visibleLineCount);
        for (int i = 0; i < visibleLineCount; i++) {
            if (idx >= buffer.length) {
                break;
            }
            int tokenCount = Math.max(0, buffer[idx++]);
            int line = startLine + i;
            List<BracketToken> tokens = new ArrayList<>(tokenCount);
            for (int t = 0; t < tokenCount; t++) {
                if (idx + tokenStride > buffer.length) {
                    break;
                }
                int startCol = buffer[idx];
                int endCol = buffer[idx + 1];
                int depth = buffer[idx + 2];
                BracketKind kind = BracketKind.fromValue(buffer[idx + 3]);
                BracketMatchState state = BracketMatchState.fromValue(buffer[idx + 4]);
                int partnerLine = buffer[idx + 5];
                int partnerStartCol = buffer[idx + 6];
                int partnerEndCol = buffer[idx + 7];
                idx += tokenStride;

                Range range = new Range(line, startCol, line, endCol);
                Range partnerRange = state == BracketMatchState.MATCHED
                        ? new Range(partnerLine, partnerStartCol, partnerLine, partnerEndCol)
                        : null;
                tokens.add(new BracketToken(range, partnerRange, depth, kind, state));
            }
            lines.add(new LineBrackets(tokens));
        }
        return new BracketResult(startLine, totalLineCount, lines);
    }

    /**
     * Unpack an {@link EditResult} from {@code int[4]}.
     *
     * @param buffer Packed edit result buffer.
     * @return Unpacked {@link EditResult}.
     */
    public static EditResult readEditResult(int[] buffer) {
        if (buffer == null || buffer.length < 4) {
            return new EditResult(true, 0, 0, 0);
        }
        return new EditResult(buffer[0] != 0, buffer[1], buffer[2], buffer[3]);
    }

    /**
     * Unpack an {@link AdvanceResult} from {@code int[6]}.
     *
     * @param buffer Packed advance result buffer.
     * @return Unpacked {@link AdvanceResult}.
     */
    public static AdvanceResult readAdvanceResult(int[] buffer) {
        if (buffer == null || buffer.length < 6) {
            return new AdvanceResult(AdvanceStatus.COMPLETE, 0, 0, false, 0, 0);
        }
        return new AdvanceResult(AdvanceStatus.fromValue(buffer[0]), buffer[1], buffer[2],
                buffer[3] != 0, buffer[4], buffer[5]);
    }

    /**
     * Unpack a {@link BracketMatch} from {@code int[6]}, returning {@code null} if unmatched.
     *
     * @param buffer Packed match array or {@code null}.
     * @return Unpacked {@link BracketMatch}, or {@code null}.
     */
    public static BracketMatch readBracketMatch(int[] buffer) {
        if (buffer == null || buffer.length < 6) {
            return null;
        }
        return new BracketMatch(buffer[0], buffer[1], buffer[2], buffer[3], buffer[4], buffer[5]);
    }

    /**
     * Unpack a {@link StylePalette} from its packed {@code int[]} and optional name array.
     *
     * @param buffer Packed palette {@code [hasInlineStyles, count, (fg, bg, flags)*count]}.
     * @param names Optional style names array indexed by style ID.
     * @return Unpacked {@link StylePalette}, or {@code null} if {@code buffer} is null or malformed.
     */
    public static StylePalette readStylePalette(int[] buffer, String[] names) {
        if (buffer == null || buffer.length < 2) {
            return null;
        }
        boolean hasInlineStyles = buffer[0] != 0;
        int count = Math.max(0, buffer[1]);
        List<String> nameList = names != null ? Arrays.asList(names) : Collections.<String>emptyList();
        List<Style> styleList;
        if (hasInlineStyles && 2L + (long) count * 3L <= buffer.length) {
            styleList = new ArrayList<>(count);
            int idx = 2;
            for (int i = 0; i < count; i++) {
                styleList.add(new Style(buffer[idx], buffer[idx + 1], buffer[idx + 2]));
                idx += 3;
            }
        } else {
            styleList = Collections.emptyList();
        }
        return new StylePalette(nameList, styleList, hasInlineStyles);
    }

    /**
     * Compute the UTF-16 starting character offset of every line in {@code text}, matching
     * SweetLine {@code Document} line splitting semantics for LF, CRLF, and CR endings.
     *
     * @param text Source text.
     * @return Array of starting UTF-16 offsets indexed by zero-based line number.
     */
    public static int[] computeLineOffsets(CharSequence text) {
        if (text == null || text.length() == 0) {
            return new int[0];
        }
        int len = text.length();
        int lineCount = 1;
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c == '\r') {
                if (i + 1 < len && text.charAt(i + 1) == '\n') {
                    i++;
                }
                lineCount++;
            } else if (c == '\n') {
                lineCount++;
            }
        }
        int[] offsets = new int[lineCount];
        offsets[0] = 0;
        int line = 1;
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c == '\r') {
                if (i + 1 < len && text.charAt(i + 1) == '\n') {
                    i++;
                }
                offsets[line++] = i + 1;
            } else if (c == '\n') {
                offsets[line++] = i + 1;
            }
        }
        return offsets;
    }

    /**
     * Convert a flat UTF-16 character index within {@code text} to a zero-based {@link Position}.
     *
     * @param text Source text.
     * @param offset Zero-based UTF-16 character index.
     * @return Zero-based {@link Position} in {@link ColumnUnit#UTF16_CODE_UNITS}.
     */
    public static Position offsetToPosition(CharSequence text, int offset) {
        if (text == null || offset <= 0) {
            return new Position(0, 0);
        }
        int clamped = Math.min(offset, text.length());
        int line = 0;
        int col = 0;
        for (int i = 0; i < clamped; i++) {
            char c = text.charAt(i);
            if (c == '\r') {
                if (i + 1 < clamped && text.charAt(i + 1) == '\n') {
                    i++;
                }
                line++;
                col = 0;
            } else if (c == '\n') {
                line++;
                col = 0;
            } else {
                col++;
            }
        }
        return new Position(line, col);
    }

    /**
     * Render a UTF-16 {@link HighlightResult} onto an Android {@link Spannable} using a style-ID factory.
     *
     * @param text Full document text.
     * @param result Highlight result produced with {@link ColumnUnit#UTF16_CODE_UNITS}.
     * @param styleFactory Factory creating Android {@link CharacterStyle} spans.
     * @return Styled {@link Spannable}.
     */
    public static Spannable readSpannable(String text, HighlightResult result, SpannableStyleFactory styleFactory) {
        return readSpannable(text, result, null, styleFactory);
    }

    /**
     * Render a UTF-16 {@link HighlightResult} onto an Android {@link Spannable}, resolving inline
     * styles from {@code palette} when {@link StylePalette#hasInlineStyles} is {@code true}.
     *
     * @param text Full document text.
     * @param result Highlight result produced with {@link ColumnUnit#UTF16_CODE_UNITS}.
     * @param palette Optional syntax {@link StylePalette} for inline-style resolution.
     * @param styleFactory Factory creating Android {@link CharacterStyle} spans.
     * @return Styled {@link Spannable}.
     */
    public static Spannable readSpannable(String text, HighlightResult result, StylePalette palette,
                                          SpannableStyleFactory styleFactory) {
        String safeText = text != null ? text : "";
        SpannableString spannable = new SpannableString(safeText);
        if (result == null || styleFactory == null || safeText.isEmpty() || result.lines.length == 0) {
            return spannable;
        }
        int[] lineOffsets = computeLineOffsets(safeText);
        int textLen = safeText.length();
        boolean useInline = palette != null && palette.hasInlineStyles;

        for (int i = 0; i < result.lines.length; i++) {
            int docLine = result.startLine + i;
            if (docLine < 0 || docLine >= lineOffsets.length) {
                continue;
            }
            LineEntry entry = result.lines[i];
            if (entry == null || entry.tokenCount <= 0) {
                continue;
            }
            int lineStart = lineOffsets[docLine];
            for (int t = 0; t < entry.tokenCount; t++) {
                int tokenIdx = entry.tokenOffset + t;
                if (tokenIdx < 0 || tokenIdx >= result.tokens.length) {
                    break;
                }
                Token token = result.tokens[tokenIdx];
                if (token == null || token.styleId == 0 || token.length <= 0) {
                    continue;
                }
                int spanStart = lineStart + token.start;
                int spanEnd = spanStart + token.length;
                if (spanStart < 0 || spanEnd <= spanStart || spanEnd > textLen) {
                    continue;
                }
                CharacterStyle style = useInline
                        ? styleFactory.createCharacterStyle(palette.style(token.styleId))
                        : styleFactory.createCharacterStyle(token.styleId);
                if (style != null) {
                    spannable.setSpan(style, spanStart, spanEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
        }
        return spannable;
    }
}
