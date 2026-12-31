package com.qiplat.sweetline;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemoryLayout.PathElement;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BOOLEAN;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

/**
 * Panama FFM binding layer for the SweetLine C API ({@code c_sweetline.h}).
 */
final class SweetLineNative {

    private SweetLineNative() {
    }

    private static final String LIB_PATH_KEY = "sweetline.lib.path";
    private static final String LOAD_LIBRARY_ERROR =
            "Cannot load native library 'sweetline'. "
                    + "Set -Dsweetline.lib.path=<dir-or-file> or add the library to java.library.path.";

    static final int SL_OK = 0;
    static final int SL_ERR_INVALID_HANDLE = 1;
    static final int SL_ERR_INVALID_ARG = 2;
    static final int SL_ERR_SYNTAX_NOT_FOUND = 3;
    static final int SL_ERR_BUFFER_TOO_SMALL = 4;

    static final ValueLayout.OfLong SIZE_T = JAVA_LONG;

    static final Linker LINKER = Linker.nativeLinker();
    static final SymbolLookup LOOKUP = loadLibraryLookup();

    static final StructLayout SL_ERROR_INFO = MemoryLayout.structLayout(
            JAVA_INT.withName("code"),
            MemoryLayout.sequenceLayout(256, JAVA_BYTE).withName("message")
    ).withName("sl_error_info_t");
    static final long OFF_ERROR_CODE = SL_ERROR_INFO.byteOffset(PathElement.groupElement("code"));
    static final long OFF_ERROR_MESSAGE = SL_ERROR_INFO.byteOffset(PathElement.groupElement("message"));

    static final StructLayout SL_STYLE = MemoryLayout.structLayout(
            JAVA_INT.withName("foreground"),
            JAVA_INT.withName("background"),
            JAVA_SHORT.withName("flags"),
            JAVA_SHORT.withName("reserved")
    ).withName("sl_style_t");
    static final long OFF_STYLE_FOREGROUND = SL_STYLE.byteOffset(PathElement.groupElement("foreground"));
    static final long OFF_STYLE_BACKGROUND = SL_STYLE.byteOffset(PathElement.groupElement("background"));
    static final long OFF_STYLE_FLAGS = SL_STYLE.byteOffset(PathElement.groupElement("flags"));

    static final StructLayout SL_TOKEN = MemoryLayout.structLayout(
            JAVA_INT.withName("start"),
            JAVA_INT.withName("length"),
            JAVA_SHORT.withName("style_id"),
            JAVA_SHORT.withName("flags")
    ).withName("sl_token_t");
    static final long OFF_TOKEN_START = SL_TOKEN.byteOffset(PathElement.groupElement("start"));
    static final long OFF_TOKEN_LENGTH = SL_TOKEN.byteOffset(PathElement.groupElement("length"));
    static final long OFF_TOKEN_STYLE_ID = SL_TOKEN.byteOffset(PathElement.groupElement("style_id"));
    static final long OFF_TOKEN_FLAGS = SL_TOKEN.byteOffset(PathElement.groupElement("flags"));

    static final StructLayout SL_LINE_ENTRY = MemoryLayout.structLayout(
            JAVA_INT.withName("token_offset"),
            JAVA_INT.withName("token_count"),
            JAVA_INT.withName("end_state"),
            JAVA_BYTE.withName("flags"),
            MemoryLayout.paddingLayout(3)
    ).withName("sl_line_entry_t");
    static final long OFF_LINE_ENTRY_TOKEN_OFFSET = SL_LINE_ENTRY.byteOffset(PathElement.groupElement("token_offset"));
    static final long OFF_LINE_ENTRY_TOKEN_COUNT = SL_LINE_ENTRY.byteOffset(PathElement.groupElement("token_count"));
    static final long OFF_LINE_ENTRY_END_STATE = SL_LINE_ENTRY.byteOffset(PathElement.groupElement("end_state"));
    static final long OFF_LINE_ENTRY_FLAGS = SL_LINE_ENTRY.byteOffset(PathElement.groupElement("flags"));

    static final StructLayout SL_LINE_SOURCE = MemoryLayout.structLayout(
            ADDRESS.withName("user_data"),
            ADDRESS.withName("line_count"),
            ADDRESS.withName("read_line")
    ).withName("sl_line_source_t");
    static final long OFF_LINE_SOURCE_USER_DATA = SL_LINE_SOURCE.byteOffset(PathElement.groupElement("user_data"));
    static final long OFF_LINE_SOURCE_LINE_COUNT = SL_LINE_SOURCE.byteOffset(PathElement.groupElement("line_count"));
    static final long OFF_LINE_SOURCE_READ_LINE = SL_LINE_SOURCE.byteOffset(PathElement.groupElement("read_line"));

    static final StructLayout SL_LINE_EDIT = MemoryLayout.structLayout(
            JAVA_INT.withName("start_line"),
            JAVA_INT.withName("old_end_line"),
            JAVA_INT.withName("new_end_line")
    ).withName("sl_line_edit_t");
    static final long OFF_LINE_EDIT_START = SL_LINE_EDIT.byteOffset(PathElement.groupElement("start_line"));
    static final long OFF_LINE_EDIT_OLD_END = SL_LINE_EDIT.byteOffset(PathElement.groupElement("old_end_line"));
    static final long OFF_LINE_EDIT_NEW_END = SL_LINE_EDIT.byteOffset(PathElement.groupElement("new_end_line"));

    static final StructLayout SL_RANGE = MemoryLayout.structLayout(
            JAVA_INT.withName("start_line"),
            JAVA_INT.withName("start_col"),
            JAVA_INT.withName("end_line"),
            JAVA_INT.withName("end_col")
    ).withName("sl_range_t");
    static final long OFF_RANGE_START_LINE = SL_RANGE.byteOffset(PathElement.groupElement("start_line"));
    static final long OFF_RANGE_START_COL = SL_RANGE.byteOffset(PathElement.groupElement("start_col"));
    static final long OFF_RANGE_END_LINE = SL_RANGE.byteOffset(PathElement.groupElement("end_line"));
    static final long OFF_RANGE_END_COL = SL_RANGE.byteOffset(PathElement.groupElement("end_col"));

    static final StructLayout SL_BUDGET = MemoryLayout.structLayout(
            JAVA_INT.withName("max_lines"),
            JAVA_INT.withName("max_bytes"),
            JAVA_LONG.withName("max_microseconds"),
            ADDRESS.withName("cancel_flag")
    ).withName("sl_budget_t");
    static final long OFF_BUDGET_MAX_LINES = SL_BUDGET.byteOffset(PathElement.groupElement("max_lines"));
    static final long OFF_BUDGET_MAX_BYTES = SL_BUDGET.byteOffset(PathElement.groupElement("max_bytes"));
    static final long OFF_BUDGET_MAX_US = SL_BUDGET.byteOffset(PathElement.groupElement("max_microseconds"));
    static final long OFF_BUDGET_CANCEL_FLAG = SL_BUDGET.byteOffset(PathElement.groupElement("cancel_flag"));

    static final StructLayout SL_ANALYZER_CONFIG = MemoryLayout.structLayout(
            JAVA_INT.withName("tab_size"),
            JAVA_INT.withName("max_line_bytes"),
            JAVA_LONG.withName("regex_retry_limit"),
            JAVA_INT.withName("approximate_lookback"),
            JAVA_BOOLEAN.withName("enable_indent_guides"),
            JAVA_BOOLEAN.withName("enable_bracket_pairs"),
            MemoryLayout.paddingLayout(2)
    ).withName("sl_analyzer_config_t");
    static final long OFF_CFG_TAB_SIZE = SL_ANALYZER_CONFIG.byteOffset(PathElement.groupElement("tab_size"));
    static final long OFF_CFG_MAX_LINE_BYTES = SL_ANALYZER_CONFIG.byteOffset(PathElement.groupElement("max_line_bytes"));
    static final long OFF_CFG_REGEX_RETRY = SL_ANALYZER_CONFIG.byteOffset(PathElement.groupElement("regex_retry_limit"));
    static final long OFF_CFG_APPROX_LOOKBACK = SL_ANALYZER_CONFIG.byteOffset(PathElement.groupElement("approximate_lookback"));
    static final long OFF_CFG_INDENT_GUIDES = SL_ANALYZER_CONFIG.byteOffset(PathElement.groupElement("enable_indent_guides"));
    static final long OFF_CFG_BRACKET_PAIRS = SL_ANALYZER_CONFIG.byteOffset(PathElement.groupElement("enable_bracket_pairs"));

    static final StructLayout SL_EDIT_RESULT = MemoryLayout.structLayout(
            JAVA_BOOLEAN.withName("converged"),
            MemoryLayout.paddingLayout(3),
            JAVA_INT.withName("dirty_start_line"),
            JAVA_INT.withName("dirty_line_count"),
            JAVA_INT.withName("exact_frontier_line")
    ).withName("sl_edit_result_t");
    static final long OFF_EDIT_RES_CONVERGED = SL_EDIT_RESULT.byteOffset(PathElement.groupElement("converged"));
    static final long OFF_EDIT_RES_DIRTY_START = SL_EDIT_RESULT.byteOffset(PathElement.groupElement("dirty_start_line"));
    static final long OFF_EDIT_RES_DIRTY_COUNT = SL_EDIT_RESULT.byteOffset(PathElement.groupElement("dirty_line_count"));
    static final long OFF_EDIT_RES_FRONTIER = SL_EDIT_RESULT.byteOffset(PathElement.groupElement("exact_frontier_line"));

    static final StructLayout SL_ADVANCE_RESULT = MemoryLayout.structLayout(
            JAVA_INT.withName("status"),
            JAVA_INT.withName("exact_frontier_line"),
            JAVA_INT.withName("processed_lines"),
            JAVA_BOOLEAN.withName("has_state_change"),
            MemoryLayout.paddingLayout(3),
            JAVA_INT.withName("changed_start_line"),
            JAVA_INT.withName("changed_line_count")
    ).withName("sl_advance_result_t");
    static final long OFF_ADV_STATUS = SL_ADVANCE_RESULT.byteOffset(PathElement.groupElement("status"));
    static final long OFF_ADV_FRONTIER = SL_ADVANCE_RESULT.byteOffset(PathElement.groupElement("exact_frontier_line"));
    static final long OFF_ADV_PROCESSED = SL_ADVANCE_RESULT.byteOffset(PathElement.groupElement("processed_lines"));
    static final long OFF_ADV_HAS_CHANGE = SL_ADVANCE_RESULT.byteOffset(PathElement.groupElement("has_state_change"));
    static final long OFF_ADV_CHANGED_START = SL_ADVANCE_RESULT.byteOffset(PathElement.groupElement("changed_start_line"));
    static final long OFF_ADV_CHANGED_COUNT = SL_ADVANCE_RESULT.byteOffset(PathElement.groupElement("changed_line_count"));

    static final StructLayout SL_HIGHLIGHT_OPTIONS = MemoryLayout.structLayout(
            JAVA_INT.withName("column_unit"),
            JAVA_INT.withName("mode"),
            SL_BUDGET.withName("budget")
    ).withName("sl_highlight_options_t");
    static final long OFF_OPT_COLUMN_UNIT = SL_HIGHLIGHT_OPTIONS.byteOffset(PathElement.groupElement("column_unit"));
    static final long OFF_OPT_MODE = SL_HIGHLIGHT_OPTIONS.byteOffset(PathElement.groupElement("mode"));
    static final long OFF_OPT_BUDGET = SL_HIGHLIGHT_OPTIONS.byteOffset(PathElement.groupElement("budget"));

    static final StructLayout SL_HIGHLIGHT_OUT = MemoryLayout.structLayout(
            ADDRESS.withName("lines"),
            JAVA_INT.withName("lines_capacity"),
            JAVA_INT.withName("lines_count"),
            ADDRESS.withName("tokens"),
            JAVA_INT.withName("tokens_capacity"),
            JAVA_INT.withName("tokens_count"),
            JAVA_INT.withName("start_line"),
            JAVA_INT.withName("total_line_count"),
            JAVA_INT.withName("exact_frontier_line"),
            JAVA_INT.withName("status"),
            JAVA_BOOLEAN.withName("is_approximate"),
            MemoryLayout.paddingLayout(7)
    ).withName("sl_highlight_out_t");
    static final long OFF_HL_OUT_LINES = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("lines"));
    static final long OFF_HL_OUT_LINES_CAP = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("lines_capacity"));
    static final long OFF_HL_OUT_LINES_COUNT = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("lines_count"));
    static final long OFF_HL_OUT_TOKENS = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("tokens"));
    static final long OFF_HL_OUT_TOKENS_CAP = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("tokens_capacity"));
    static final long OFF_HL_OUT_TOKENS_COUNT = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("tokens_count"));
    static final long OFF_HL_OUT_START_LINE = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("start_line"));
    static final long OFF_HL_OUT_TOTAL_LINES = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("total_line_count"));
    static final long OFF_HL_OUT_FRONTIER = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("exact_frontier_line"));
    static final long OFF_HL_OUT_STATUS = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("status"));
    static final long OFF_HL_OUT_APPROX = SL_HIGHLIGHT_OUT.byteOffset(PathElement.groupElement("is_approximate"));

    static final StructLayout SL_INT_BUFFER = MemoryLayout.structLayout(
            ADDRESS.withName("data"),
            JAVA_INT.withName("capacity"),
            JAVA_INT.withName("length")
    ).withName("sl_int_buffer_t");
    static final long OFF_INT_BUF_DATA = SL_INT_BUFFER.byteOffset(PathElement.groupElement("data"));
    static final long OFF_INT_BUF_CAP = SL_INT_BUFFER.byteOffset(PathElement.groupElement("capacity"));
    static final long OFF_INT_BUF_LEN = SL_INT_BUFFER.byteOffset(PathElement.groupElement("length"));

    static final StructLayout SL_BRACKET_MATCH = MemoryLayout.structLayout(
            JAVA_INT.withName("self_line"),
            JAVA_INT.withName("self_col"),
            JAVA_INT.withName("self_len"),
            JAVA_INT.withName("partner_line"),
            JAVA_INT.withName("partner_col"),
            JAVA_INT.withName("partner_len")
    ).withName("sl_bracket_match_t");
    static final long OFF_MATCH_SELF_LINE = SL_BRACKET_MATCH.byteOffset(PathElement.groupElement("self_line"));
    static final long OFF_MATCH_SELF_COL = SL_BRACKET_MATCH.byteOffset(PathElement.groupElement("self_col"));
    static final long OFF_MATCH_SELF_LEN = SL_BRACKET_MATCH.byteOffset(PathElement.groupElement("self_len"));
    static final long OFF_MATCH_PARTNER_LINE = SL_BRACKET_MATCH.byteOffset(PathElement.groupElement("partner_line"));
    static final long OFF_MATCH_PARTNER_COL = SL_BRACKET_MATCH.byteOffset(PathElement.groupElement("partner_col"));
    static final long OFF_MATCH_PARTNER_LEN = SL_BRACKET_MATCH.byteOffset(PathElement.groupElement("partner_len"));

    static final FunctionDescriptor LINE_COUNT_UPCALL_DESC = FunctionDescriptor.of(JAVA_INT, ADDRESS);
    static final FunctionDescriptor READ_LINE_UPCALL_DESC = FunctionDescriptor.of(
            JAVA_BOOLEAN, ADDRESS, JAVA_INT, ADDRESS, ADDRESS);

    static final MethodHandle sl_engine_create = downcall("sl_engine_create",
            FunctionDescriptor.of(ADDRESS));
    static final MethodHandle sl_engine_destroy = downcall("sl_engine_destroy",
            FunctionDescriptor.ofVoid(ADDRESS));
    static final MethodHandle sl_engine_define_macro = downcall("sl_engine_define_macro",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
    static final MethodHandle sl_engine_undefine_macro = downcall("sl_engine_undefine_macro",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
    static final MethodHandle sl_engine_register_style = downcall("sl_engine_register_style",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT));
    static final MethodHandle sl_engine_style_name = downcall("sl_engine_style_name",
            FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT));
    static final MethodHandle sl_engine_compile_json = downcall("sl_engine_compile_json",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_BOOLEAN, ADDRESS));
    static final MethodHandle sl_engine_compile_file = downcall("sl_engine_compile_file",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_BOOLEAN, ADDRESS));
    static final MethodHandle sl_engine_get_palette = downcall("sl_engine_get_palette",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS));
    static final MethodHandle sl_engine_highlight_text = downcall("sl_engine_highlight_text",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, SIZE_T, JAVA_INT, ADDRESS));
    static final MethodHandle sl_engine_analyze_line = downcall("sl_engine_analyze_line",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, SIZE_T, JAVA_INT, JAVA_INT,
                    ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS));
    static final MethodHandle sl_engine_analyze_indent_guides = downcall("sl_engine_analyze_indent_guides",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, SIZE_T, JAVA_INT, ADDRESS));
    static final MethodHandle sl_engine_analyze_bracket_pairs = downcall("sl_engine_analyze_bracket_pairs",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, SIZE_T, JAVA_INT, ADDRESS));

    static final MethodHandle sl_analyzer_create = downcall("sl_analyzer_create",
            FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
    static final MethodHandle sl_analyzer_create_by_syntax = downcall("sl_analyzer_create_by_syntax",
            FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
    static final MethodHandle sl_analyzer_create_for_document = downcall("sl_analyzer_create_for_document",
            FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
    static final MethodHandle sl_analyzer_destroy = downcall("sl_analyzer_destroy",
            FunctionDescriptor.ofVoid(ADDRESS));
    static final MethodHandle sl_analyzer_apply_edits = downcall("sl_analyzer_apply_edits",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, SIZE_T, ADDRESS, ADDRESS));
    static final MethodHandle sl_analyzer_advance_highlight = downcall("sl_analyzer_advance_highlight",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS));
    static final MethodHandle sl_analyzer_advance_structure = downcall("sl_analyzer_advance_structure",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS));
    static final MethodHandle sl_analyzer_query_highlight = downcall("sl_analyzer_query_highlight",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS));
    static final MethodHandle sl_analyzer_query_indent_guides = downcall("sl_analyzer_query_indent_guides",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS));
    static final MethodHandle sl_analyzer_query_bracket_pairs = downcall("sl_analyzer_query_bracket_pairs",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS));
    static final MethodHandle sl_analyzer_find_matching_bracket = downcall("sl_analyzer_find_matching_bracket",
            FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS));
    static final MethodHandle sl_analyzer_highlight_frontier = downcall("sl_analyzer_highlight_frontier",
            FunctionDescriptor.of(JAVA_INT, ADDRESS));
    static final MethodHandle sl_analyzer_structure_frontier = downcall("sl_analyzer_structure_frontier",
            FunctionDescriptor.of(JAVA_INT, ADDRESS));

    static final MethodHandle sl_document_create = downcall("sl_document_create",
            FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, SIZE_T));
    static final MethodHandle sl_document_set_text = downcall("sl_document_set_text",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, SIZE_T));
    static final MethodHandle sl_document_line_count = downcall("sl_document_line_count",
            FunctionDescriptor.of(JAVA_INT, ADDRESS));
    static final MethodHandle sl_document_get_uri = downcall("sl_document_get_uri",
            FunctionDescriptor.of(ADDRESS, ADDRESS));
    static final MethodHandle sl_document_get_text = downcall("sl_document_get_text",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, SIZE_T, ADDRESS));
    static final MethodHandle sl_document_get_line = downcall("sl_document_get_line",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, SIZE_T, ADDRESS));
    static final MethodHandle sl_document_patch = downcall("sl_document_patch",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, SL_RANGE, ADDRESS, SIZE_T, JAVA_INT, ADDRESS));
    static final MethodHandle sl_document_destroy = downcall("sl_document_destroy",
            FunctionDescriptor.ofVoid(ADDRESS));

    private static SymbolLookup loadLibraryLookup() {
        String libName = System.mapLibraryName("sweetline");

        SymbolLookup lookup = tryExplicitLibrary(libName);
        if (lookup != null) {
            return lookup;
        }

        lookup = tryLoadFromJarResources();
        if (lookup != null) {
            return lookup;
        }

        return loadLibraryFromSystem();
    }

    private static SymbolLookup tryExplicitLibrary(String libName) {
        String libPath = System.getProperty(LIB_PATH_KEY);
        if (libPath == null || libPath.isBlank()) {
            return null;
        }
        Path path = Path.of(libPath);
        if (Files.isRegularFile(path)) {
            return SymbolLookup.libraryLookup(path, Arena.global());
        }
        Path candidate = path.resolve(libName);
        if (Files.isRegularFile(candidate)) {
            return SymbolLookup.libraryLookup(candidate, Arena.global());
        }
        return null;
    }

    private static SymbolLookup tryLoadFromJarResources() {
        try {
            Path libPath = NativeLibraryExtractor.extractToDefaultDir();
            if (Files.isRegularFile(libPath)) {
                return SymbolLookup.libraryLookup(libPath, Arena.global());
            }
        } catch (Exception ignored) {
            // No bundled native library resources in classpath; continue to system lookup.
        }
        return null;
    }

    private static SymbolLookup loadLibraryFromSystem() {
        try {
            System.loadLibrary("sweetline");
            return SymbolLookup.loaderLookup();
        } catch (UnsatisfiedLinkError e) {
            throw new UnsatisfiedLinkError(LOAD_LIBRARY_ERROR);
        }
    }

    private static MethodHandle downcall(String name, FunctionDescriptor descriptor) {
        return LINKER.downcallHandle(
                LOOKUP.find(name).orElseThrow(() -> new UnsatisfiedLinkError("Symbol not found: " + name)),
                descriptor
        );
    }

    static MemorySegment allocateUtf8Slice(Arena arena, byte[] utf8) {
        if (utf8 == null || utf8.length == 0) {
            return MemorySegment.NULL;
        }
        MemorySegment seg = arena.allocate(utf8.length);
        MemorySegment.copy(utf8, 0, seg, JAVA_BYTE, 0, utf8.length);
        return seg;
    }

    static String readUtf8(MemorySegment buffer, int byteLength) {
        if (byteLength <= 0 || buffer.equals(MemorySegment.NULL)) {
            return "";
        }
        byte[] bytes = buffer.asSlice(0, byteLength).toArray(JAVA_BYTE);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    static String readErrorMessage(MemorySegment errorInfoSeg) {
        return errorInfoSeg.asSlice(OFF_ERROR_MESSAGE, 256).getString(0, StandardCharsets.UTF_8);
    }

    static void writeBudget(MemorySegment seg, Budget budget) {
        seg.set(JAVA_INT, OFF_BUDGET_MAX_LINES, budget.maxLines());
        seg.set(JAVA_INT, OFF_BUDGET_MAX_BYTES, budget.maxBytes());
        seg.set(JAVA_LONG, OFF_BUDGET_MAX_US, budget.maxMicroseconds());
        CancelToken token = budget.cancelToken();
        seg.set(ADDRESS, OFF_BUDGET_CANCEL_FLAG, token != null ? token.segment() : MemorySegment.NULL);
    }

    static MemorySegment allocateBudget(Arena arena, Budget budget) {
        if (budget == null) {
            return MemorySegment.NULL;
        }
        MemorySegment seg = arena.allocate(SL_BUDGET);
        writeBudget(seg, budget);
        return seg;
    }

    static MemorySegment allocateAnalyzerConfig(Arena arena, AnalyzerConfig config) {
        if (config == null) {
            return MemorySegment.NULL;
        }
        MemorySegment seg = arena.allocate(SL_ANALYZER_CONFIG);
        seg.set(JAVA_INT, OFF_CFG_TAB_SIZE, config.tabSize());
        seg.set(JAVA_INT, OFF_CFG_MAX_LINE_BYTES, config.maxLineBytes());
        seg.set(JAVA_LONG, OFF_CFG_REGEX_RETRY, config.regexRetryLimit());
        seg.set(JAVA_INT, OFF_CFG_APPROX_LOOKBACK, config.approximateLookback());
        seg.set(JAVA_BOOLEAN, OFF_CFG_INDENT_GUIDES, config.enableIndentGuides());
        seg.set(JAVA_BOOLEAN, OFF_CFG_BRACKET_PAIRS, config.enableBracketPairs());
        return seg;
    }

    static MemorySegment allocateRange(Arena arena, Range range) {
        MemorySegment seg = arena.allocate(SL_RANGE);
        seg.set(JAVA_INT, OFF_RANGE_START_LINE, range.start().line());
        seg.set(JAVA_INT, OFF_RANGE_START_COL, range.start().column());
        seg.set(JAVA_INT, OFF_RANGE_END_LINE, range.end().line());
        seg.set(JAVA_INT, OFF_RANGE_END_COL, range.end().column());
        return seg;
    }

    static MemorySegment allocateHighlightOptions(Arena arena, ColumnUnit columnUnit, HighlightMode mode,
                                                  Budget budget) {
        MemorySegment seg = arena.allocate(SL_HIGHLIGHT_OPTIONS);
        seg.set(JAVA_INT, OFF_OPT_COLUMN_UNIT, columnUnit.value());
        seg.set(JAVA_INT, OFF_OPT_MODE, mode.value());
        writeBudget(seg.asSlice(OFF_OPT_BUDGET, SL_BUDGET.byteSize()), budget != null ? budget : Budget.UNLIMITED);
        return seg;
    }

    static void checkStatus(int errCode, String operation) {
        if (errCode == SL_OK) {
            return;
        }
        if (errCode == SL_ERR_INVALID_ARG) {
            throw new IllegalArgumentException(operation + " failed: invalid argument");
        }
        if (errCode == SL_ERR_INVALID_HANDLE) {
            throw new IllegalStateException(operation + " failed: invalid native handle");
        }
        if (errCode == SL_ERR_SYNTAX_NOT_FOUND) {
            throw new IllegalArgumentException(operation + " failed: syntax not found");
        }
        throw new IllegalStateException(operation + " failed with native error code " + errCode);
    }
}
