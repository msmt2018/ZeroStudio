#ifndef SWEETLINE_C_SWEETLINE_H
#define SWEETLINE_C_SWEETLINE_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#ifdef SWEETLINE_STATIC
  #define SL_API
#elif defined(_WIN32)
  #ifdef SWEETLINE_EXPORT
    #define SL_API __declspec(dllexport)
  #else
    #define SL_API
  #endif
#else
  #define SL_API __attribute__((visibility("default")))
#endif

#ifdef __cplusplus
extern "C" {
#endif

/// Opaque handle to a SweetLine grammar engine.
typedef struct sl_engine_s* sl_engine_t;
/// Opaque handle to an incremental document analyzer.
typedef struct sl_analyzer_s* sl_analyzer_t;
/// Opaque handle to a built-in chunked document.
typedef struct sl_document_s* sl_document_t;

/// Unified status and error codes returned by C API functions.
typedef enum sl_error {
  /// Operation succeeded.
  SL_OK = 0,
  /// Null or invalid opaque handle.
  SL_ERR_INVALID_HANDLE = 1,
  /// Null or invalid input argument.
  SL_ERR_INVALID_ARG = 2,
  /// Requested syntax name or file route was not found in the engine.
  SL_ERR_SYNTAX_NOT_FOUND = 3,
  /// Caller-supplied output buffer is too small; required size has been written to output count/length.
  SL_ERR_BUFFER_TOO_SMALL = 4,

  /// Required JSON property is missing during syntax compilation.
  SL_ERR_JSON_PROPERTY_MISSED = -1,
  /// JSON property has an invalid type or value.
  SL_ERR_JSON_PROPERTY_INVALID = -2,
  /// Regular expression failed to compile.
  SL_ERR_PATTERN_INVALID = -3,
  /// State definition or import context is invalid.
  SL_ERR_STATE_INVALID = -4,
  /// Input text is not valid JSON.
  SL_ERR_JSON_INVALID = -5,
  /// Syntax file path does not exist.
  SL_ERR_FILE_NOT_EXISTS = -6,
  /// Syntax file is empty or unreadable.
  SL_ERR_FILE_INVALID = -7,
  /// Imported syntax was not found in the engine.
  SL_ERR_IMPORT_SYNTAX_NOT_FOUND = -8,
  /// Referenced lexical state does not exist.
  SL_ERR_STATE_REFERENCE_NOT_FOUND = -9,
  /// Referenced inline style is missing from `styles[]`.
  SL_ERR_INLINE_STYLE_REF_NOT_FOUND = -10
} sl_error_t;

/// Caller-owned error detail buffer (eliminates library-owned error string lifetimes).
typedef struct sl_error_info {
  /// Error code matching the function return value.
  sl_error_t code;
  /// Null-terminated diagnostic message (truncated to 255 bytes if longer).
  char message[256];
} sl_error_info_t;

/// Column coordinate encoding.
typedef enum sl_column_unit {
  /// UTF-8 byte offsets.
  SL_COL_UTF8_BYTES = 0,
  /// Unicode code point offsets.
  SL_COL_UTF8_CODEPOINTS = 1,
  /// UTF-16 code unit offsets.
  SL_COL_UTF16_CODE_UNITS = 2
} sl_column_unit_t;

/// Completion status of budgeted or cancellable advancement.
typedef enum sl_advance_status {
  /// Target range was completely analyzed.
  SL_ADVANCE_COMPLETE = 0,
  /// Stopped because line, byte, or time budget was exhausted.
  SL_ADVANCE_BUDGET_EXCEEDED = 1,
  /// Stopped because cancel_flag became non-zero.
  SL_ADVANCE_CANCELLED = 2
} sl_advance_status_t;

/// Highlight accuracy mode when querying ahead of the exact lexical frontier.
typedef enum sl_highlight_mode {
  /// Strictly advance exact state frontier through viewport end (subject to budget).
  SL_HIGHLIGHT_EXACT = 0,
  /// Immediately approximate via local lookback if exact frontier is behind.
  SL_HIGHLIGHT_APPROXIMATE = 1
} sl_highlight_mode_t;

/// Bold font bit flag for sl_style_t::flags.
#define SL_STYLE_BOLD 1U
/// Italic font bit flag for sl_style_t::flags.
#define SL_STYLE_ITALIC 2U
/// Strikethrough font bit flag for sl_style_t::flags.
#define SL_STYLE_STRIKETHROUGH 4U

/// Bit flag in sl_line_entry_t::flags indicating the line was truncated by max_line_bytes.
#define SL_LINE_FLAG_TRUNCATED 1U

/// Static visual style entry (ARGB colors and font flags).
typedef struct sl_style {
  /// Foreground ARGB color (0 if unspecified).
  int32_t foreground;
  /// Background ARGB color (0 if unspecified).
  int32_t background;
  /// Bitmask of SL_STYLE_BOLD, SL_STYLE_ITALIC, SL_STYLE_STRIKETHROUGH.
  uint16_t flags;
  /// Reserved padding.
  uint16_t reserved;
} sl_style_t;

/// Compact 12-byte highlight token matching C++ sweetline::Token layout.
typedef struct sl_token {
  /// Starting column in the requested column unit.
  uint32_t start;
  /// Length in the requested column unit.
  uint32_t length;
  /// Numeric style ID (0 = unstyled).
  uint16_t style_id;
  /// Reserved flags.
  uint16_t flags;
} sl_token_t;

/// Per-line slice descriptor indexing into sl_highlight_out_t::tokens.
typedef struct sl_line_entry {
  /// Start index in sl_highlight_out_t::tokens.
  uint32_t token_offset;
  /// Number of tokens on this line.
  uint32_t token_count;
  /// Interned lexical state/stack ID at line end.
  uint32_t end_state;
  /// Bitmask of SL_LINE_FLAG_* flags.
  uint8_t flags;
  /// Reserved alignment padding.
  uint8_t _pad[3];
} sl_line_entry_t;

/// Zero-copy external line provider callback table implemented by host editors.
typedef struct sl_line_source {
  /// Opaque host context passed to every callback.
  void* user_data;
  /// Return the current total number of lines in the host document.
  uint32_t (*line_count)(void* user_data);
  /// Populate *out_ptr and *out_len for zero-based `line` (excluding `\r` and `\n`).
  /// Returned pointer must stay valid until the next read_line() call on the same thread.
  /// Return false if `line` is out of range.
  bool (*read_line)(void* user_data, uint32_t line, const char** out_ptr, size_t* out_len);
} sl_line_source_t;

/// Line-topology edit descriptor notified after host buffer mutation.
typedef struct sl_line_edit {
  /// Inclusive zero-based first affected line.
  uint32_t start_line;
  /// Inclusive zero-based last affected line before the edit.
  uint32_t old_end_line;
  /// Inclusive zero-based last affected line after the edit.
  uint32_t new_end_line;
} sl_line_edit_t;

/// Half-open text range used by sl_document_patch.
typedef struct sl_range {
  /// Inclusive start line.
  uint32_t start_line;
  /// Inclusive start column.
  uint32_t start_col;
  /// End line.
  uint32_t end_line;
  /// Exclusive end column.
  uint32_t end_col;
} sl_range_t;

/// Cooperative budget and cancellation token (pass NULL for unlimited, uncancellable execution).
typedef struct sl_budget {
  /// Maximum lines to process (0 = unlimited).
  uint32_t max_lines;
  /// Maximum UTF-8 bytes to process (0 = unlimited).
  uint32_t max_bytes;
  /// Maximum wall-clock microseconds (0 = unlimited).
  uint64_t max_microseconds;
  /// Optional pointer to a host atomic/volatile int32 flag; non-zero cancels execution.
  const volatile int32_t* cancel_flag;
} sl_budget_t;

/// Analyzer configuration (pass NULL to use engine defaults).
typedef struct sl_analyzer_config {
  /// Visual tab width in columns (<= 0 defaults to 4).
  int32_t tab_size;
  /// Per-line truncation cap in UTF-8 bytes (0 = unlimited).
  uint32_t max_line_bytes;
  /// Oniguruma per-match backtracking retry cap (0 = library default).
  uint64_t regex_retry_limit;
  /// Lookback lines used for approximate viewport highlighting.
  uint32_t approximate_lookback;
  /// Enable indent guide analysis.
  bool enable_indent_guides;
  /// Enable bracket pair analysis.
  bool enable_bracket_pairs;
} sl_analyzer_config_t;

/// Summary output from sl_analyzer_apply_edits.
typedef struct sl_edit_result {
  /// True if lexical states converged into the cached tail or reached EOF.
  bool converged;
  /// Zero-based first dirty line.
  uint32_t dirty_start_line;
  /// Number of dirty lines.
  uint32_t dirty_line_count;
  /// Current exact lexical frontier (exclusive).
  uint32_t exact_frontier_line;
} sl_edit_result_t;

/// Progress output from sl_analyzer_advance_highlight and sl_analyzer_advance_structure.
typedef struct sl_advance_result {
  /// Completion status.
  sl_advance_status_t status;
  /// Updated exact frontier (exclusive).
  uint32_t exact_frontier_line;
  /// Number of lines processed during this call.
  uint32_t processed_lines;
  /// True if any cached state changed during advancement.
  bool has_state_change;
  /// First changed line (valid when has_state_change is true).
  uint32_t changed_start_line;
  /// Number of changed lines (valid when has_state_change is true).
  uint32_t changed_line_count;
} sl_advance_result_t;

/// Query options for sl_analyzer_query_highlight (pass NULL for defaults).
typedef struct sl_highlight_options {
  /// Column unit for emitted tokens.
  sl_column_unit_t column_unit;
  /// Exact vs. approximate viewport mode.
  sl_highlight_mode_t mode;
  /// Budget and cancellation constraints.
  sl_budget_t budget;
} sl_highlight_options_t;

/// Caller-owned reusable output buffers for highlight queries.
/// If lines_capacity or tokens_capacity is too small, the call returns SL_ERR_BUFFER_TOO_SMALL
/// and writes required sizes into lines_count and tokens_count.
typedef struct sl_highlight_out {
  /// Caller buffer receiving per-line entries.
  sl_line_entry_t* lines;
  /// Capacity of `lines` in elements.
  uint32_t lines_capacity;
  /// Written (or required on SL_ERR_BUFFER_TOO_SMALL) line entry count.
  uint32_t lines_count;
  /// Caller buffer receiving flat tokens.
  sl_token_t* tokens;
  /// Capacity of `tokens` in elements.
  uint32_t tokens_capacity;
  /// Written (or required on SL_ERR_BUFFER_TOO_SMALL) token count.
  uint32_t tokens_count;
  /// Zero-based starting line of the slice.
  uint32_t start_line;
  /// Total document line count.
  uint32_t total_line_count;
  /// Current exact lexical frontier (exclusive).
  uint32_t exact_frontier_line;
  /// Advance status encountered while fulfilling the query.
  sl_advance_status_t status;
  /// True if tokens were produced using approximate lookback.
  bool is_approximate;
} sl_highlight_out_t;

/// Caller-owned reusable int32 buffer for indent guide and bracket pair queries.
/// If capacity is insufficient, returns SL_ERR_BUFFER_TOO_SMALL and writes the required count to length.
///
/// IndentGuide binary layout:
///   Header (4 int32): [guide_count, line_state_count, start_line, total_line_count]
///   Per guide (repeated guide_count times):
///     [column, start_line, end_line, nesting_level, scope_rule_id,
///      continues_before(0/1), continues_after(0/1), branch_count, (branch_line, branch_col) * branch_count]
///   Per visible line state (repeated line_state_count times):
///     [nesting_level, scope_state(0=START,1=END,2=CONTENT), scope_column, indent_level]
///
/// BracketPairs binary layout:
///   Header (4 int32): [start_line, total_line_count, visible_line_count, token_stride(8)]
///   Per visible line (repeated visible_line_count times):
///     [token_count, token_payload...]
///   Per bracket token (8 int32):
///     [start_col, end_col, depth, kind(0=OPEN,1=CLOSE), state(0=MATCHED,1=UNMATCHED,2=UNKNOWN),
///      partner_line, partner_start_col, partner_end_col]
typedef struct sl_int_buffer {
  /// Caller-owned int32 array (may be NULL when probing required length).
  int32_t* data;
  /// Allocated capacity of `data` in int32 elements.
  uint32_t capacity;
  /// Written (or required on SL_ERR_BUFFER_TOO_SMALL) length in int32 elements.
  uint32_t length;
} sl_int_buffer_t;

/// Matched bracket pair coordinates returned by sl_analyzer_find_matching_bracket.
typedef struct sl_bracket_match {
  /// Line of the queried bracket.
  uint32_t self_line;
  /// Starting column of the queried bracket.
  uint32_t self_col;
  /// Length of the queried bracket in the requested column unit.
  uint32_t self_len;
  /// Line of the matching partner bracket.
  uint32_t partner_line;
  /// Starting column of the matching partner bracket.
  uint32_t partner_col;
  /// Length of the matching partner bracket in the requested column unit.
  uint32_t partner_len;
} sl_bracket_match_t;

/// Create a new SweetLine engine instance.
/// @return Opaque engine handle, or NULL on allocation failure.
SL_API sl_engine_t sl_engine_create(void);

/// Destroy an engine instance (safe to pass NULL).
/// Existing analyzers retain shared ownership of their compiled syntaxes.
/// @param engine Engine handle to destroy.
SL_API void sl_engine_destroy(sl_engine_t engine);

/// Define a compile-time macro for `#ifdef` filtering in `importSyntax`.
/// @param engine Engine handle.
/// @param name Null-terminated macro name.
/// @return SL_OK on success, or an error code.
SL_API sl_error_t sl_engine_define_macro(sl_engine_t engine, const char* name);

/// Undefine a compile-time macro.
/// @param engine Engine handle.
/// @param name Null-terminated macro name.
/// @return SL_OK on success, or an error code.
SL_API sl_error_t sl_engine_undefine_macro(sl_engine_t engine, const char* name);

/// Register a style name-to-ID mapping in the engine's shared style table.
/// @param engine Engine handle.
/// @param name Null-terminated style name (e.g. `"keyword"`).
/// @param style_id Positive numeric style ID.
/// @return SL_OK on success, or an error code.
SL_API sl_error_t sl_engine_register_style(sl_engine_t engine, const char* name, int32_t style_id);

/// Look up the style name registered for @p style_id.
/// Returned string pointer stays valid for the lifetime of @p engine (until style_id is re-registered).
/// @param engine Engine handle.
/// @param style_id Numeric style ID.
/// @return Null-terminated style name, or NULL if @p engine is invalid.
SL_API const char* sl_engine_style_name(sl_engine_t engine, int32_t style_id);

/// Compile and register a syntax definition from JSON text.
/// @param engine Engine handle.
/// @param json Null-terminated UTF-8 JSON content.
/// @param inline_style True to compile inline `styles[]` into the syntax palette.
/// @param out_error Optional caller-owned error info struct populated on failure (may be NULL).
/// @return SL_OK on success, or a negative compile error / positive API error code.
SL_API sl_error_t sl_engine_compile_json(sl_engine_t engine, const char* json, bool inline_style, sl_error_info_t* out_error);

/// Compile and register a syntax definition from a JSON file on disk.
/// @param engine Engine handle.
/// @param path Null-terminated file system path.
/// @param inline_style True to compile inline `styles[]` into the syntax palette.
/// @param out_error Optional caller-owned error info struct populated on failure (may be NULL).
/// @return SL_OK on success, or a negative compile error / positive API error code.
SL_API sl_error_t sl_engine_compile_file(sl_engine_t engine, const char* path, bool inline_style, sl_error_info_t* out_error);

/// Copy the static inline style palette of a compiled syntax into a caller buffer.
/// @param engine Engine handle.
/// @param syntax_name Null-terminated syntax name.
/// @param out_styles Caller array receiving styles (may be NULL to query required count).
/// @param capacity Capacity of @p out_styles in elements.
/// @param out_count Optional pointer receiving total palette size.
/// @param out_has_inline Optional pointer receiving whether the syntax has inline styles.
/// @return SL_OK, SL_ERR_BUFFER_TOO_SMALL, or an error code.
SL_API sl_error_t sl_engine_get_palette(sl_engine_t engine, const char* syntax_name, sl_style_t* out_styles,
                                        uint32_t capacity, uint32_t* out_count, bool* out_has_inline);

/// Highlight raw UTF-8 text in one call into a caller-owned sl_highlight_out_t buffer.
/// @param engine Engine handle.
/// @param syntax_or_file Null-terminated syntax name (checked first) or file name.
/// @param text Pointer to UTF-8 text (need not be null-terminated when @p text_len > 0).
/// @param text_len Length of @p text in bytes.
/// @param column_unit Column encoding for emitted tokens.
/// @param out Caller-owned highlight output buffers.
/// @return SL_OK, SL_ERR_BUFFER_TOO_SMALL, SL_ERR_SYNTAX_NOT_FOUND, or an error code.
SL_API sl_error_t sl_engine_highlight_text(sl_engine_t engine, const char* syntax_or_file, const char* text,
                                           size_t text_len, sl_column_unit_t column_unit, sl_highlight_out_t* out);

/// Analyze a single UTF-8 line starting from @p start_state into a caller-owned sl_token_t array.
/// @param engine Engine handle.
/// @param syntax_or_file Null-terminated syntax name (checked first) or file name.
/// @param line_text Pointer to UTF-8 line text (excluding line endings; may be NULL when @p line_len == 0).
/// @param line_len Length of @p line_text in bytes.
/// @param start_state Lexical state ID at line start (0 for default state).
/// @param column_unit Column encoding for emitted tokens.
/// @param out_tokens Caller-owned token array (may be NULL when probing required count).
/// @param tokens_capacity Capacity of @p out_tokens in elements.
/// @param out_tokens_count Required output pointer receiving written or required token count.
/// @param out_end_state Optional output pointer receiving lexical state ID at line end.
/// @param out_truncated Optional output pointer receiving whether line highlighting was truncated.
/// @return SL_OK, SL_ERR_BUFFER_TOO_SMALL, SL_ERR_SYNTAX_NOT_FOUND, or an error code.
SL_API sl_error_t sl_engine_analyze_line(sl_engine_t engine, const char* syntax_or_file, const char* line_text,
                                         size_t line_len, uint32_t start_state, sl_column_unit_t column_unit,
                                         sl_token_t* out_tokens, uint32_t tokens_capacity, uint32_t* out_tokens_count,
                                         uint32_t* out_end_state, bool* out_truncated);

/// Compute indent guides for raw UTF-8 text in one call into a caller-owned int32 buffer.
/// @param engine Engine handle.
/// @param syntax_or_file Null-terminated syntax name (checked first) or file name.
/// @param text Pointer to UTF-8 text (may be NULL when @p text_len == 0).
/// @param text_len Length of @p text in bytes.
/// @param tab_size Visual tab width in columns (<= 0 defaults to 4).
/// @param out_buf Caller-owned int32 buffer (see sl_int_buffer_t for binary layout).
/// @return SL_OK, SL_ERR_BUFFER_TOO_SMALL, SL_ERR_SYNTAX_NOT_FOUND, or an error code.
SL_API sl_error_t sl_engine_analyze_indent_guides(sl_engine_t engine, const char* syntax_or_file, const char* text,
                                                  size_t text_len, int32_t tab_size, sl_int_buffer_t* out_buf);

/// Compute bracket pairs for raw UTF-8 text in one call into a caller-owned int32 buffer.
/// @param engine Engine handle.
/// @param syntax_or_file Null-terminated syntax name (checked first) or file name.
/// @param text Pointer to UTF-8 text (may be NULL when @p text_len == 0).
/// @param text_len Length of @p text in bytes.
/// @param column_unit Column encoding for bracket coordinates.
/// @param out_buf Caller-owned int32 buffer (see sl_int_buffer_t for binary layout).
/// @return SL_OK, SL_ERR_BUFFER_TOO_SMALL, SL_ERR_SYNTAX_NOT_FOUND, or an error code.
SL_API sl_error_t sl_engine_analyze_bracket_pairs(sl_engine_t engine, const char* syntax_or_file, const char* text,
                                                  size_t text_len, sl_column_unit_t column_unit,
                                                  sl_int_buffer_t* out_buf);

/// Create an incremental analyzer by routing @p file_name and binding an external LineSource callback table.
/// @param engine Engine handle.
/// @param file_name Null-terminated file path or base name.
/// @param source Host line source callbacks (copied by value; `user_data` must outlive the analyzer).
/// @param config Optional analyzer config (NULL uses defaults).
/// @return Opaque analyzer handle, or NULL on invalid input or unmatched syntax.
SL_API sl_analyzer_t sl_analyzer_create(sl_engine_t engine, const char* file_name, const sl_line_source_t* source,
                                        const sl_analyzer_config_t* config);

/// Create an incremental analyzer using an explicit syntax name and external LineSource callback table.
/// @param engine Engine handle.
/// @param syntax_name Null-terminated compiled syntax name.
/// @param source Host line source callbacks (copied by value; `user_data` must outlive the analyzer).
/// @param config Optional analyzer config (NULL uses defaults).
/// @return Opaque analyzer handle, or NULL on invalid input or missing syntax.
SL_API sl_analyzer_t sl_analyzer_create_by_syntax(sl_engine_t engine, const char* syntax_name,
                                                  const sl_line_source_t* source, const sl_analyzer_config_t* config);

/// Create an incremental analyzer bound directly to a built-in sl_document_t.
/// @param engine Engine handle.
/// @param syntax_or_file Optional syntax name or file name (NULL routes via the document's URI).
/// @param document Built-in document handle (shared ownership retained by the analyzer).
/// @param config Optional analyzer config (NULL uses defaults).
/// @return Opaque analyzer handle, or NULL on invalid input or unmatched syntax.
SL_API sl_analyzer_t sl_analyzer_create_for_document(sl_engine_t engine, const char* syntax_or_file,
                                                     sl_document_t document, const sl_analyzer_config_t* config);

/// Destroy an analyzer instance (safe to pass NULL).
/// @param analyzer Analyzer handle to destroy.
SL_API void sl_analyzer_destroy(sl_analyzer_t analyzer);

/// Apply a batch of line edits after the host has updated its line source.
/// @param analyzer Analyzer handle.
/// @param edits Array of line edit descriptors.
/// @param count Number of elements in @p edits.
/// @param local_budget Optional budget for short local convergence checking (NULL uses default `{16, 0, 150}`).
/// @param out_result Optional output struct receiving convergence and dirty range (may be NULL).
/// @return SL_OK or an error code.
SL_API sl_error_t sl_analyzer_apply_edits(sl_analyzer_t analyzer, const sl_line_edit_t* edits, size_t count,
                                          const sl_budget_t* local_budget, sl_edit_result_t* out_result);

/// Incrementally advance the exact lexical frontier through @p target_line within @p budget.
/// @param analyzer Analyzer handle.
/// @param target_line Zero-based inclusive target line index.
/// @param budget Optional budget and cancellation constraints (NULL = unlimited).
/// @param out_result Optional progress summary output (may be NULL).
/// @return SL_OK or an error code.
SL_API sl_error_t sl_analyzer_advance_highlight(sl_analyzer_t analyzer, uint32_t target_line,
                                                const sl_budget_t* budget, sl_advance_result_t* out_result);

/// Incrementally advance the structural Dyck B-Tree through @p target_line within @p budget.
/// @param analyzer Analyzer handle.
/// @param target_line Zero-based inclusive target line index.
/// @param budget Optional budget and cancellation constraints (NULL = unlimited).
/// @param out_result Optional progress summary output (may be NULL).
/// @return SL_OK or an error code.
SL_API sl_error_t sl_analyzer_advance_structure(sl_analyzer_t analyzer, uint32_t target_line,
                                                const sl_budget_t* budget, sl_advance_result_t* out_result);

/// Query highlight tokens for `[start_line, start_line + line_count)` into caller-owned buffers.
/// @param analyzer Analyzer handle.
/// @param start_line Zero-based starting line of the viewport.
/// @param line_count Number of lines to highlight.
/// @param options Optional query options (NULL defaults to UTF-8 bytes, approximate mode, unlimited budget).
/// @param out Caller-owned highlight output buffers.
/// @return SL_OK, SL_ERR_BUFFER_TOO_SMALL, or an error code.
SL_API sl_error_t sl_analyzer_query_highlight(sl_analyzer_t analyzer, uint32_t start_line, uint32_t line_count,
                                              const sl_highlight_options_t* options, sl_highlight_out_t* out);

/// Query indent guides for `[start_line, start_line + line_count)` into a caller-owned int32 buffer.
/// @param analyzer Analyzer handle.
/// @param start_line Zero-based starting line.
/// @param line_count Number of lines in the slice.
/// @param budget Optional budget and cancellation constraints (NULL = unlimited).
/// @param out_buf Caller-owned int32 buffer (see sl_int_buffer_t for binary layout).
/// @return SL_OK, SL_ERR_BUFFER_TOO_SMALL, or an error code.
SL_API sl_error_t sl_analyzer_query_indent_guides(sl_analyzer_t analyzer, uint32_t start_line, uint32_t line_count,
                                                  const sl_budget_t* budget, sl_int_buffer_t* out_buf);

/// Query bracket pairs for `[start_line, start_line + line_count)` into a caller-owned int32 buffer.
/// @param analyzer Analyzer handle.
/// @param start_line Zero-based starting line.
/// @param line_count Number of lines in the slice.
/// @param column_unit Column encoding for bracket coordinates.
/// @param budget Optional budget and cancellation constraints (NULL = unlimited).
/// @param out_buf Caller-owned int32 buffer (see sl_int_buffer_t for binary layout).
/// @return SL_OK, SL_ERR_BUFFER_TOO_SMALL, or an error code.
SL_API sl_error_t sl_analyzer_query_bracket_pairs(sl_analyzer_t analyzer, uint32_t start_line, uint32_t line_count,
                                                  sl_column_unit_t column_unit, const sl_budget_t* budget,
                                                  sl_int_buffer_t* out_buf);

/// Find the matching partner for the bracket at `(line, col)` in O(log N).
/// @param analyzer Analyzer handle.
/// @param line Zero-based line index.
/// @param col Zero-based column in @p column_unit.
/// @param column_unit Column encoding of @p col and @p out_match.
/// @param budget Optional budget and cancellation constraints (NULL = unlimited).
/// @param out_match Optional output struct receiving self and partner bracket coordinates.
/// @return True if `(line, col)` sits on a matched bracket; false otherwise.
SL_API bool sl_analyzer_find_matching_bracket(sl_analyzer_t analyzer, uint32_t line, uint32_t col,
                                              sl_column_unit_t column_unit, const sl_budget_t* budget,
                                              sl_bracket_match_t* out_match);

/// Query the current exact lexical state frontier (exclusive line index).
/// @param analyzer Analyzer handle.
/// @return Exclusive exact lexical frontier line, or 0 if @p analyzer is NULL.
SL_API uint32_t sl_analyzer_highlight_frontier(sl_analyzer_t analyzer);

/// Query the current structural Dyck B-Tree frontier (exclusive line index).
/// @param analyzer Analyzer handle.
/// @return Exclusive structural frontier line, or 0 if @p analyzer is NULL.
SL_API uint32_t sl_analyzer_structure_frontier(sl_analyzer_t analyzer);

/// Create a built-in chunked document.
/// @param uri Optional null-terminated URI or file name used for syntax routing (may be NULL).
/// @param text Optional pointer to initial UTF-8 content (may be NULL when @p text_len == 0).
/// @param text_len Length of @p text in bytes.
/// @return Opaque document handle, or NULL on allocation failure.
SL_API sl_document_t sl_document_create(const char* uri, const char* text, size_t text_len);

/// Replace the full text of a built-in document.
/// @param doc Document handle.
/// @param text Pointer to UTF-8 text (may be NULL when @p text_len == 0).
/// @param text_len Length of @p text in bytes.
/// @return SL_OK or an error code.
SL_API sl_error_t sl_document_set_text(sl_document_t doc, const char* text, size_t text_len);

/// Query the total number of lines in a built-in document.
/// @param doc Document handle.
/// @return Line count, or 0 if @p doc is NULL.
SL_API uint32_t sl_document_line_count(sl_document_t doc);

/// Return the URI or file name of a built-in document (valid for the lifetime of @p doc).
/// @param doc Document handle.
/// @return Null-terminated UTF-8 URI string, or NULL if @p doc is NULL.
SL_API const char* sl_document_get_uri(sl_document_t doc);

/// Copy the full UTF-8 text of a built-in document into a caller-owned byte buffer.
/// @param doc Document handle.
/// @param out_buf Caller buffer receiving raw UTF-8 bytes without a null terminator (may be NULL to probe size).
/// @param capacity Capacity of @p out_buf in bytes.
/// @param out_len Required output pointer receiving the full UTF-8 byte length.
/// @return SL_OK, SL_ERR_BUFFER_TOO_SMALL, or an error code.
SL_API sl_error_t sl_document_get_text(sl_document_t doc, char* out_buf, size_t capacity, size_t* out_len);

/// Copy a single line's UTF-8 text (excluding line endings) into a caller-owned byte buffer.
/// @param doc Document handle.
/// @param line Zero-based line index.
/// @param out_buf Caller buffer receiving raw UTF-8 bytes without a null terminator (may be NULL to probe size).
/// @param capacity Capacity of @p out_buf in bytes.
/// @param out_len Required output pointer receiving the line's UTF-8 byte length.
/// @return SL_OK, SL_ERR_BUFFER_TOO_SMALL, or an error code.
SL_API sl_error_t sl_document_get_line(sl_document_t doc, uint32_t line, char* out_buf, size_t capacity,
                                       size_t* out_len);

/// Patch a range of a built-in document and optionally receive the resulting sl_line_edit_t.
/// @param doc Document handle.
/// @param range Half-open text range to replace.
/// @param new_text Replacement UTF-8 text (may be NULL when @p new_text_len == 0).
/// @param new_text_len Length of @p new_text in bytes.
/// @param column_unit Column encoding of @p range.
/// @param out_edit Optional output struct receiving the resulting LineEdit for sl_analyzer_apply_edits.
/// @return SL_OK or an error code.
SL_API sl_error_t sl_document_patch(sl_document_t doc, sl_range_t range, const char* new_text, size_t new_text_len,
                                    sl_column_unit_t column_unit, sl_line_edit_t* out_edit);

/// Destroy a built-in document handle (safe to pass NULL).
/// @param doc Document handle to destroy.
SL_API void sl_document_destroy(sl_document_t doc);

#ifdef __cplusplus
}
#endif

#endif // SWEETLINE_C_SWEETLINE_H
