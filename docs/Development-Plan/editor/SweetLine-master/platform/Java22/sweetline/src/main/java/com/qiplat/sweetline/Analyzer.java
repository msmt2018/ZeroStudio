package com.qiplat.sweetline;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/**
 * Core incremental document analyzer backed by SweetLine's compact state table and Dyck Monoid B-Tree.
 * <p>
 * Reuses native scratch buffers across repeated viewport queries and grows them automatically when needed.
 * Implements {@link AutoCloseable} for deterministic release of native handles, upcall stubs, and scratch buffers.
 */
public final class Analyzer implements AutoCloseable {

    private static final int INITIAL_LINES_CAPACITY = 128;
    private static final int INITIAL_TOKENS_CAPACITY = 1024;
    private static final int INITIAL_INT_CAPACITY = 512;

    private final MemorySegment nativeHandle;
    private final LineSourceBridge lineSourceBridge;

    private Arena linesArena;
    private MemorySegment linesBuffer = MemorySegment.NULL;
    private int linesCapacity = 0;

    private Arena tokensArena;
    private MemorySegment tokensBuffer = MemorySegment.NULL;
    private int tokensCapacity = 0;

    private Arena intArena;
    private MemorySegment intBuffer = MemorySegment.NULL;
    private int intCapacity = 0;

    private boolean closed = false;

    Analyzer(MemorySegment nativeHandle, LineSourceBridge lineSourceBridge) {
        this.nativeHandle = nativeHandle;
        this.lineSourceBridge = lineSourceBridge;
    }

    /**
     * Notifies the analyzer of a single line edit using the native default local convergence budget.
     */
    public EditResult applyEdit(LineEdit edit) {
        return applyEdit(edit, null);
    }

    /**
     * Notifies the analyzer of a single line edit with an optional local convergence budget.
     * Pass {@code null} to use the library default budget, or {@link Budget#UNLIMITED} to defer advancement.
     */
    public EditResult applyEdit(LineEdit edit, Budget localBudget) {
        Objects.requireNonNull(edit, "edit must not be null");
        return applyEdits(List.of(edit), localBudget);
    }

    /**
     * Notifies the analyzer of a batch of line edits using the native default local convergence budget.
     */
    public EditResult applyEdits(List<LineEdit> edits) {
        return applyEdits(edits, null);
    }

    /**
     * Notifies the analyzer of a batch of line edits after the host has mutated its line source.
     *
     * @param edits       ordered line-topology edits
     * @param localBudget optional local convergence budget ({@code null} uses the native default)
     * @return convergence summary and dirty line range
     */
    public synchronized EditResult applyEdits(List<LineEdit> edits, Budget localBudget) {
        ensureOpen();
        Objects.requireNonNull(edits, "edits must not be null");
        try (Arena arena = Arena.ofConfined()) {
            int count = edits.size();
            MemorySegment editsSeg = MemorySegment.NULL;
            if (count > 0) {
                editsSeg = arena.allocate(SweetLineNative.SL_LINE_EDIT, count);
                long stride = SweetLineNative.SL_LINE_EDIT.byteSize();
                for (int i = 0; i < count; i++) {
                    LineEdit edit = Objects.requireNonNull(edits.get(i), "edit element must not be null");
                    long base = i * stride;
                    editsSeg.set(JAVA_INT, base + SweetLineNative.OFF_LINE_EDIT_START, edit.startLine());
                    editsSeg.set(JAVA_INT, base + SweetLineNative.OFF_LINE_EDIT_OLD_END, edit.oldEndLine());
                    editsSeg.set(JAVA_INT, base + SweetLineNative.OFF_LINE_EDIT_NEW_END, edit.newEndLine());
                }
            }
            MemorySegment budgetSeg = SweetLineNative.allocateBudget(arena, localBudget);
            MemorySegment resultSeg = arena.allocate(SweetLineNative.SL_EDIT_RESULT);
            int err = (int) SweetLineNative.sl_analyzer_apply_edits
                    .invoke(nativeHandle, editsSeg, (long) count, budgetSeg, resultSeg);
            rethrowUpcallErrorIfAny();
            SweetLineNative.checkStatus(err, "Analyzer.applyEdits");
            return BufferParser.readEditResult(resultSeg);
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to apply edits", e);
        }
    }

    /**
     * Advances the exact lexical state frontier through {@code targetLine} (inclusive) without a budget cap.
     */
    public AdvanceResult advanceHighlight(int targetLine) {
        return advanceHighlight(targetLine, null);
    }

    /**
     * Incrementally advances the exact lexical state frontier through {@code targetLine} (inclusive).
     *
     * @param targetLine zero-based inclusive target line index
     * @param budget     optional budget and cancellation token ({@code null} means unlimited)
     * @return progress summary including completion status and new frontier
     */
    public synchronized AdvanceResult advanceHighlight(int targetLine, Budget budget) {
        ensureOpen();
        if (targetLine < 0) {
            throw new IllegalArgumentException("targetLine must be non-negative: " + targetLine);
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment budgetSeg = SweetLineNative.allocateBudget(arena, budget);
            MemorySegment resultSeg = arena.allocate(SweetLineNative.SL_ADVANCE_RESULT);
            int err = (int) SweetLineNative.sl_analyzer_advance_highlight
                    .invoke(nativeHandle, targetLine, budgetSeg, resultSeg);
            rethrowUpcallErrorIfAny();
            SweetLineNative.checkStatus(err, "Analyzer.advanceHighlight");
            return BufferParser.readAdvanceResult(resultSeg);
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to advance highlight frontier", e);
        }
    }

    /**
     * Advances the structural Dyck B-Tree through {@code targetLine} (inclusive) without a budget cap.
     */
    public AdvanceResult advanceStructure(int targetLine) {
        return advanceStructure(targetLine, null);
    }

    /**
     * Incrementally advances the structural Dyck B-Tree (brackets and scopes) through {@code targetLine} (inclusive).
     *
     * @param targetLine zero-based inclusive target line index
     * @param budget     optional budget and cancellation token ({@code null} means unlimited)
     * @return progress summary including completion status and new structural frontier
     */
    public synchronized AdvanceResult advanceStructure(int targetLine, Budget budget) {
        ensureOpen();
        if (targetLine < 0) {
            throw new IllegalArgumentException("targetLine must be non-negative: " + targetLine);
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment budgetSeg = SweetLineNative.allocateBudget(arena, budget);
            MemorySegment resultSeg = arena.allocate(SweetLineNative.SL_ADVANCE_RESULT);
            int err = (int) SweetLineNative.sl_analyzer_advance_structure
                    .invoke(nativeHandle, targetLine, budgetSeg, resultSeg);
            rethrowUpcallErrorIfAny();
            SweetLineNative.checkStatus(err, "Analyzer.advanceStructure");
            return BufferParser.readAdvanceResult(resultSeg);
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to advance structure frontier", e);
        }
    }

    /**
     * Queries highlight tokens for {@code [startLine, startLine + lineCount)} using UTF-16 columns and
     * {@link HighlightMode#APPROXIMATE}.
     */
    public HighlightResult queryHighlight(int startLine, int lineCount) {
        return queryHighlight(startLine, lineCount, ColumnUnit.UTF16_CODE_UNITS, HighlightMode.APPROXIMATE, null);
    }

    /**
     * Queries highlight tokens for {@code [startLine, startLine + lineCount)} with explicit column unit and mode.
     */
    public HighlightResult queryHighlight(int startLine, int lineCount, ColumnUnit columnUnit, HighlightMode mode) {
        return queryHighlight(startLine, lineCount, columnUnit, mode, null);
    }

    /**
     * Queries highlight tokens for a {@link LineRange} with explicit column unit, mode, and optional budget.
     */
    public HighlightResult queryHighlight(LineRange range, ColumnUnit columnUnit, HighlightMode mode, Budget budget) {
        Objects.requireNonNull(range, "range must not be null");
        return queryHighlight(range.startLine(), range.lineCount(), columnUnit, mode, budget);
    }

    /**
     * Queries highlight tokens for {@code [startLine, startLine + lineCount)}, reusing and auto-growing
     * internal native buffers as needed.
     *
     * @param startLine  zero-based starting line of the viewport
     * @param lineCount  number of lines to highlight
     * @param columnUnit column encoding for emitted tokens
     * @param mode       exact vs. approximate viewport mode
     * @param budget     optional advancement budget and cancellation token ({@code null} means unlimited)
     * @return immutable highlight result for the queried slice
     */
    public synchronized HighlightResult queryHighlight(int startLine, int lineCount, ColumnUnit columnUnit,
                                                       HighlightMode mode, Budget budget) {
        ensureOpen();
        Objects.requireNonNull(columnUnit, "columnUnit must not be null");
        Objects.requireNonNull(mode, "mode must not be null");
        if (startLine < 0 || lineCount < 0) {
            throw new IllegalArgumentException("startLine and lineCount must be non-negative");
        }
        ensureLinesCapacity(Math.max(INITIAL_LINES_CAPACITY, lineCount));
        ensureTokensCapacity(INITIAL_TOKENS_CAPACITY);

        try (Arena arena = Arena.ofConfined()) {
            MemorySegment optSeg = SweetLineNative.allocateHighlightOptions(arena, columnUnit, mode, budget);
            MemorySegment outSeg = arena.allocate(SweetLineNative.SL_HIGHLIGHT_OUT);

            while (true) {
                outSeg.set(ADDRESS, SweetLineNative.OFF_HL_OUT_LINES, linesBuffer);
                outSeg.set(JAVA_INT, SweetLineNative.OFF_HL_OUT_LINES_CAP, linesCapacity);
                outSeg.set(JAVA_INT, SweetLineNative.OFF_HL_OUT_LINES_COUNT, 0);
                outSeg.set(ADDRESS, SweetLineNative.OFF_HL_OUT_TOKENS, tokensBuffer);
                outSeg.set(JAVA_INT, SweetLineNative.OFF_HL_OUT_TOKENS_CAP, tokensCapacity);
                outSeg.set(JAVA_INT, SweetLineNative.OFF_HL_OUT_TOKENS_COUNT, 0);

                int err = (int) SweetLineNative.sl_analyzer_query_highlight
                        .invoke(nativeHandle, startLine, lineCount, optSeg, outSeg);
                rethrowUpcallErrorIfAny();
                if (err == SweetLineNative.SL_ERR_BUFFER_TOO_SMALL) {
                    int needLines = outSeg.get(JAVA_INT, SweetLineNative.OFF_HL_OUT_LINES_COUNT);
                    int needTokens = outSeg.get(JAVA_INT, SweetLineNative.OFF_HL_OUT_TOKENS_COUNT);
                    ensureLinesCapacity(needLines);
                    ensureTokensCapacity(needTokens);
                    continue;
                }
                SweetLineNative.checkStatus(err, "Analyzer.queryHighlight");
                return BufferParser.readHighlightResult(outSeg, linesBuffer, tokensBuffer, columnUnit);
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to query highlight", e);
        }
    }

    /**
     * Queries indent guides for {@code [startLine, startLine + lineCount)} without a budget cap.
     */
    public IndentGuideResult queryIndentGuides(int startLine, int lineCount) {
        return queryIndentGuides(startLine, lineCount, null);
    }

    /**
     * Queries indent guides for a {@link LineRange} with an optional budget.
     */
    public IndentGuideResult queryIndentGuides(LineRange range, Budget budget) {
        Objects.requireNonNull(range, "range must not be null");
        return queryIndentGuides(range.startLine(), range.lineCount(), budget);
    }

    /**
     * Queries indent guides for {@code [startLine, startLine + lineCount)}.
     *
     * @param startLine zero-based starting line
     * @param lineCount number of lines in the slice
     * @param budget    optional advancement budget ({@code null} means unlimited)
     * @return indent guides and per-line scope states
     */
    public synchronized IndentGuideResult queryIndentGuides(int startLine, int lineCount, Budget budget) {
        ensureOpen();
        if (startLine < 0 || lineCount < 0) {
            throw new IllegalArgumentException("startLine and lineCount must be non-negative");
        }
        ensureIntCapacity(INITIAL_INT_CAPACITY);

        try (Arena arena = Arena.ofConfined()) {
            MemorySegment budgetSeg = SweetLineNative.allocateBudget(arena, budget);
            MemorySegment bufSeg = arena.allocate(SweetLineNative.SL_INT_BUFFER);

            while (true) {
                bufSeg.set(ADDRESS, SweetLineNative.OFF_INT_BUF_DATA, intBuffer);
                bufSeg.set(JAVA_INT, SweetLineNative.OFF_INT_BUF_CAP, intCapacity);
                bufSeg.set(JAVA_INT, SweetLineNative.OFF_INT_BUF_LEN, 0);

                int err = (int) SweetLineNative.sl_analyzer_query_indent_guides
                        .invoke(nativeHandle, startLine, lineCount, budgetSeg, bufSeg);
                rethrowUpcallErrorIfAny();
                if (err == SweetLineNative.SL_ERR_BUFFER_TOO_SMALL) {
                    int needed = bufSeg.get(JAVA_INT, SweetLineNative.OFF_INT_BUF_LEN);
                    ensureIntCapacity(needed);
                    continue;
                }
                SweetLineNative.checkStatus(err, "Analyzer.queryIndentGuides");
                int length = bufSeg.get(JAVA_INT, SweetLineNative.OFF_INT_BUF_LEN);
                return BufferParser.readIndentGuideResult(intBuffer, length);
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to query indent guides", e);
        }
    }

    /**
     * Queries bracket pairs for {@code [startLine, startLine + lineCount)} using UTF-16 columns.
     */
    public BracketResult queryBracketPairs(int startLine, int lineCount) {
        return queryBracketPairs(startLine, lineCount, ColumnUnit.UTF16_CODE_UNITS, null);
    }

    /**
     * Queries bracket pairs for {@code [startLine, startLine + lineCount)} with explicit column unit.
     */
    public BracketResult queryBracketPairs(int startLine, int lineCount, ColumnUnit columnUnit) {
        return queryBracketPairs(startLine, lineCount, columnUnit, null);
    }

    /**
     * Queries bracket pairs for a {@link LineRange} with explicit column unit and optional budget.
     */
    public BracketResult queryBracketPairs(LineRange range, ColumnUnit columnUnit, Budget budget) {
        Objects.requireNonNull(range, "range must not be null");
        return queryBracketPairs(range.startLine(), range.lineCount(), columnUnit, budget);
    }

    /**
     * Queries bracket pairs for {@code [startLine, startLine + lineCount)}.
     *
     * @param startLine  zero-based starting line
     * @param lineCount  number of lines in the slice
     * @param columnUnit column encoding for bracket coordinates
     * @param budget     optional advancement budget ({@code null} means unlimited)
     * @return per-line resolved bracket tokens
     */
    public synchronized BracketResult queryBracketPairs(int startLine, int lineCount,
                                                        ColumnUnit columnUnit, Budget budget) {
        ensureOpen();
        Objects.requireNonNull(columnUnit, "columnUnit must not be null");
        if (startLine < 0 || lineCount < 0) {
            throw new IllegalArgumentException("startLine and lineCount must be non-negative");
        }
        ensureIntCapacity(INITIAL_INT_CAPACITY);

        try (Arena arena = Arena.ofConfined()) {
            MemorySegment budgetSeg = SweetLineNative.allocateBudget(arena, budget);
            MemorySegment bufSeg = arena.allocate(SweetLineNative.SL_INT_BUFFER);

            while (true) {
                bufSeg.set(ADDRESS, SweetLineNative.OFF_INT_BUF_DATA, intBuffer);
                bufSeg.set(JAVA_INT, SweetLineNative.OFF_INT_BUF_CAP, intCapacity);
                bufSeg.set(JAVA_INT, SweetLineNative.OFF_INT_BUF_LEN, 0);

                int err = (int) SweetLineNative.sl_analyzer_query_bracket_pairs
                        .invoke(nativeHandle, startLine, lineCount, columnUnit.value(), budgetSeg, bufSeg);
                rethrowUpcallErrorIfAny();
                if (err == SweetLineNative.SL_ERR_BUFFER_TOO_SMALL) {
                    int needed = bufSeg.get(JAVA_INT, SweetLineNative.OFF_INT_BUF_LEN);
                    ensureIntCapacity(needed);
                    continue;
                }
                SweetLineNative.checkStatus(err, "Analyzer.queryBracketPairs");
                int length = bufSeg.get(JAVA_INT, SweetLineNative.OFF_INT_BUF_LEN);
                return BufferParser.readBracketResult(intBuffer, length);
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to query bracket pairs", e);
        }
    }

    /**
     * Finds the matching partner bracket at {@code (line, column)} using UTF-16 columns, or returns {@code null}.
     */
    public BracketMatch findMatchingBracket(int line, int column) {
        return findMatchingBracket(line, column, ColumnUnit.UTF16_CODE_UNITS, null);
    }

    /**
     * Finds the matching partner bracket at {@code (line, column)} in the given {@link ColumnUnit}, or returns {@code null}.
     */
    public BracketMatch findMatchingBracket(int line, int column, ColumnUnit columnUnit) {
        return findMatchingBracket(line, column, columnUnit, null);
    }

    /**
     * Finds the matching partner for the bracket at {@code (line, column)} in O(log N) time.
     *
     * @param line       zero-based line index
     * @param column     zero-based column offset in {@code columnUnit}
     * @param columnUnit column encoding of {@code column} and returned ranges
     * @param budget     optional advancement budget ({@code null} means unlimited)
     * @return matched bracket pair coordinates, or {@code null} if no matched bracket sits at {@code (line, column)}
     */
    public synchronized BracketMatch findMatchingBracket(int line, int column, ColumnUnit columnUnit, Budget budget) {
        ensureOpen();
        Objects.requireNonNull(columnUnit, "columnUnit must not be null");
        if (line < 0 || column < 0) {
            return null;
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment budgetSeg = SweetLineNative.allocateBudget(arena, budget);
            MemorySegment matchSeg = arena.allocate(SweetLineNative.SL_BRACKET_MATCH);
            boolean found = (boolean) SweetLineNative.sl_analyzer_find_matching_bracket
                    .invoke(nativeHandle, line, column, columnUnit.value(), budgetSeg, matchSeg);
            rethrowUpcallErrorIfAny();
            return found ? BufferParser.readBracketMatch(matchSeg) : null;
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new RuntimeException("Failed to find matching bracket", e);
        }
    }

    /**
     * Returns the current exact lexical state frontier (exclusive line index).
     */
    public synchronized int highlightFrontier() {
        ensureOpen();
        try {
            return (int) SweetLineNative.sl_analyzer_highlight_frontier.invoke(nativeHandle);
        } catch (Throwable e) {
            throw new RuntimeException("Failed to read highlight frontier", e);
        }
    }

    /**
     * Returns the current structural Dyck B-Tree frontier (exclusive line index).
     */
    public synchronized int structureFrontier() {
        ensureOpen();
        try {
            return (int) SweetLineNative.sl_analyzer_structure_frontier.invoke(nativeHandle);
        } catch (Throwable e) {
            throw new RuntimeException("Failed to read structure frontier", e);
        }
    }

    /**
     * Returns {@code true} if this analyzer has been closed.
     */
    public synchronized boolean isClosed() {
        return closed;
    }

    @Override
    public synchronized void close() {
        if (!closed) {
            closed = true;
            try {
                SweetLineNative.sl_analyzer_destroy.invoke(nativeHandle);
            } catch (Throwable e) {
                throw new RuntimeException("Failed to destroy analyzer", e);
            } finally {
                if (lineSourceBridge != null) {
                    lineSourceBridge.close();
                }
                if (linesArena != null) {
                    linesArena.close();
                    linesArena = null;
                    linesBuffer = MemorySegment.NULL;
                    linesCapacity = 0;
                }
                if (tokensArena != null) {
                    tokensArena.close();
                    tokensArena = null;
                    tokensBuffer = MemorySegment.NULL;
                    tokensCapacity = 0;
                }
                if (intArena != null) {
                    intArena.close();
                    intArena = null;
                    intBuffer = MemorySegment.NULL;
                    intCapacity = 0;
                }
            }
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Analyzer is already closed");
        }
    }

    private void ensureLinesCapacity(int required) {
        if (required <= linesCapacity) {
            return;
        }
        int newCap = Math.max(required, Math.max(INITIAL_LINES_CAPACITY, linesCapacity * 2));
        Arena newArena = Arena.ofShared();
        MemorySegment newBuf = newArena.allocate(SweetLineNative.SL_LINE_ENTRY, newCap);
        Arena oldArena = this.linesArena;
        this.linesArena = newArena;
        this.linesBuffer = newBuf;
        this.linesCapacity = newCap;
        if (oldArena != null) {
            oldArena.close();
        }
    }

    private void ensureTokensCapacity(int required) {
        if (required <= tokensCapacity) {
            return;
        }
        int newCap = Math.max(required, Math.max(INITIAL_TOKENS_CAPACITY, tokensCapacity * 2));
        Arena newArena = Arena.ofShared();
        MemorySegment newBuf = newArena.allocate(SweetLineNative.SL_TOKEN, newCap);
        Arena oldArena = this.tokensArena;
        this.tokensArena = newArena;
        this.tokensBuffer = newBuf;
        this.tokensCapacity = newCap;
        if (oldArena != null) {
            oldArena.close();
        }
    }

    private void ensureIntCapacity(int required) {
        if (required <= intCapacity) {
            return;
        }
        int newCap = Math.max(required, Math.max(INITIAL_INT_CAPACITY, intCapacity * 2));
        Arena newArena = Arena.ofShared();
        MemorySegment newBuf = newArena.allocate(JAVA_INT, newCap);
        Arena oldArena = this.intArena;
        this.intArena = newArena;
        this.intBuffer = newBuf;
        this.intCapacity = newCap;
        if (oldArena != null) {
            oldArena.close();
        }
    }

    private void rethrowUpcallErrorIfAny() {
        if (lineSourceBridge != null) {
            lineSourceBridge.rethrowIfError();
        }
    }

    /**
     * Bridges a Java {@link LineSource} to a native {@code sl_line_source_t} callback table via Panama upcalls.
     */
    static final class LineSourceBridge implements AutoCloseable {

        private static final int INITIAL_LINE_BUFFER_BYTES = 4096;

        private final LineSource source;
        private final Arena upcallArena;
        private final MemorySegment lineSourceStruct;
        private Arena lineBufferArena;
        private MemorySegment lineBuffer;
        private int lineBufferCapacity;
        private volatile Throwable lastError;
        private final AtomicBoolean closed = new AtomicBoolean(false);

        LineSourceBridge(LineSource source) {
            this.source = Objects.requireNonNull(source, "source must not be null");
            this.upcallArena = Arena.ofShared();
            this.lineBufferArena = Arena.ofShared();
            this.lineBuffer = lineBufferArena.allocate(INITIAL_LINE_BUFFER_BYTES);
            this.lineBufferCapacity = INITIAL_LINE_BUFFER_BYTES;

            try {
                MethodHandles.Lookup lookup = MethodHandles.lookup();
                MethodHandle lineCountTarget = lookup.findVirtual(
                        LineSourceBridge.class, "onLineCount",
                        MethodType.methodType(int.class, MemorySegment.class)).bindTo(this);
                MethodHandle readLineTarget = lookup.findVirtual(
                        LineSourceBridge.class, "onReadLine",
                        MethodType.methodType(boolean.class, MemorySegment.class, int.class,
                                MemorySegment.class, MemorySegment.class)).bindTo(this);

                MemorySegment lineCountStub = SweetLineNative.LINKER.upcallStub(
                        lineCountTarget, SweetLineNative.LINE_COUNT_UPCALL_DESC, upcallArena);
                MemorySegment readLineStub = SweetLineNative.LINKER.upcallStub(
                        readLineTarget, SweetLineNative.READ_LINE_UPCALL_DESC, upcallArena);

                this.lineSourceStruct = upcallArena.allocate(SweetLineNative.SL_LINE_SOURCE);
                lineSourceStruct.set(ADDRESS, SweetLineNative.OFF_LINE_SOURCE_USER_DATA, MemorySegment.NULL);
                lineSourceStruct.set(ADDRESS, SweetLineNative.OFF_LINE_SOURCE_LINE_COUNT, lineCountStub);
                lineSourceStruct.set(ADDRESS, SweetLineNative.OFF_LINE_SOURCE_READ_LINE, readLineStub);
            } catch (Throwable e) {
                close();
                throw new RuntimeException("Failed to initialize LineSource upcall bridge", e);
            }
        }

        MemorySegment structSegment() {
            return lineSourceStruct;
        }

        void rethrowIfError() {
            Throwable error = this.lastError;
            if (error != null) {
                this.lastError = null;
                if (error instanceof RuntimeException re) {
                    throw re;
                }
                if (error instanceof Error err) {
                    throw err;
                }
                throw new RuntimeException("LineSource callback failed", error);
            }
        }

        private int onLineCount(MemorySegment userData) {
            try {
                return Math.max(0, source.lineCount());
            } catch (Throwable t) {
                lastError = t;
                return 0;
            }
        }

        private boolean onReadLine(MemorySegment userData, int line, MemorySegment outPtr, MemorySegment outLen) {
            try {
                String text = source.readLine(line);
                if (text == null) {
                    return false;
                }
                MemorySegment ptrSlot = outPtr.reinterpret(ADDRESS.byteSize());
                MemorySegment lenSlot = outLen.reinterpret(SweetLineNative.SIZE_T.byteSize());
                if (text.isEmpty()) {
                    ptrSlot.set(ADDRESS, 0, MemorySegment.NULL);
                    lenSlot.set(SweetLineNative.SIZE_T, 0, 0L);
                    return true;
                }
                byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
                ensureLineBufferCapacity(utf8.length);
                MemorySegment.copy(utf8, 0, lineBuffer, JAVA_BYTE, 0, utf8.length);
                ptrSlot.set(ADDRESS, 0, lineBuffer);
                lenSlot.set(SweetLineNative.SIZE_T, 0, (long) utf8.length);
                return true;
            } catch (Throwable t) {
                lastError = t;
                return false;
            }
        }

        private void ensureLineBufferCapacity(int required) {
            if (required <= lineBufferCapacity) {
                return;
            }
            int newCap = Math.max(required, lineBufferCapacity * 2);
            Arena newArena = Arena.ofShared();
            MemorySegment newBuf = newArena.allocate(newCap);
            Arena oldArena = this.lineBufferArena;
            this.lineBufferArena = newArena;
            this.lineBuffer = newBuf;
            this.lineBufferCapacity = newCap;
            if (oldArena != null) {
                oldArena.close();
            }
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                if (lineBufferArena != null) {
                    lineBufferArena.close();
                    lineBufferArena = null;
                    lineBuffer = MemorySegment.NULL;
                    lineBufferCapacity = 0;
                }
                upcallArena.close();
            }
        }
    }
}
