# SweetLine C API (C11 ABI)

This document describes the SweetLine pure C11 ABI (`c_sweetline.h`), designed for C hosts and cross-language FFI bindings (Swift, Java 22 Panama FFM, Dart/Flutter, C# P/Invoke, Rust, Go, Python, etc.).

---

## Design Principles

- **Pure C11 header**: `#include "sweetline/c_sweetline.h"` requires only `<stdbool.h>`, `<stddef.h>`, and `<stdint.h>` with zero C++ dependencies. All exported symbols are marked with `SL_API`.
- **Opaque handles**: `sl_engine_t`, `sl_analyzer_t`, and `sl_document_t` hide all internal C++ objects. Every `*_destroy` function safely accepts `NULL`. Existing analyzers retain shared ownership of compiled syntaxes (and bound documents), so destroying an `sl_engine_t` or `sl_document_t` early does not invalidate an active `sl_analyzer_t`.
- **Caller-owned reusable buffers (zero library-side allocations)**: SweetLine never returns heap-allocated result buffers for the caller to free. Instead, callers pass reusable buffers (`sl_highlight_out_t`, `sl_int_buffer_t`, `sl_token_t*`, `char*`, `sl_style_t*`). When capacity is too small, functions write the required element/byte counts into the output length fields and return `SL_ERR_BUFFER_TOO_SMALL`, enabling zero-allocation steady-state rendering across frames.
- **Caller-owned error detail (`sl_error_info_t`)**: Compilation functions write both the error code and a null-terminated diagnostic message (up to 255 bytes) into an optional caller-owned `sl_error_info_t*`, avoiding library-owned or thread-local error strings.
- **Thread safety**: Once grammars are compiled, `sl_engine_t` is immutable and safe to read concurrently across threads. Each `sl_analyzer_t` and `sl_document_t` is single-thread-owned. `sl_budget_t::cancel_flag` (`const volatile int32_t*`) may be written to a non-zero value from another thread to cooperatively cancel in-flight analysis.

---

## Header & Opaque Handles

```c
#include "sweetline/c_sweetline.h"

typedef struct sl_engine_s*   sl_engine_t;    // Grammar compiler, style registry & one-shot facade
typedef struct sl_analyzer_s* sl_analyzer_t;  // Incremental document analyzer
typedef struct sl_document_s* sl_document_t;  // Built-in 1024-line chunked document
```

---

## Enums & Bit Flags

### Error Codes (`sl_error_t`)

```c
typedef enum sl_error {
  SL_OK                             =   0, // Operation succeeded
  SL_ERR_INVALID_HANDLE             =   1, // Null or invalid opaque handle
  SL_ERR_INVALID_ARG                =   2, // Null or invalid input argument
  SL_ERR_SYNTAX_NOT_FOUND           =   3, // Requested syntax name or file route not found
  SL_ERR_BUFFER_TOO_SMALL           =   4, // Caller buffer too small; required size written to output count/length

  SL_ERR_JSON_PROPERTY_MISSED       =  -1, // Required JSON property missing during compilation
  SL_ERR_JSON_PROPERTY_INVALID      =  -2, // JSON property has invalid type or value
  SL_ERR_PATTERN_INVALID            =  -3, // Regular expression failed to compile
  SL_ERR_STATE_INVALID              =  -4, // State definition or import context is invalid
  SL_ERR_JSON_INVALID               =  -5, // Input text is not valid JSON
  SL_ERR_FILE_NOT_EXISTS            =  -6, // Syntax file path does not exist
  SL_ERR_FILE_INVALID               =  -7, // Syntax file is empty or unreadable
  SL_ERR_IMPORT_SYNTAX_NOT_FOUND    =  -8, // Imported syntax was not found in the engine
  SL_ERR_STATE_REFERENCE_NOT_FOUND  =  -9, // Referenced lexical state does not exist
  SL_ERR_INLINE_STYLE_REF_NOT_FOUND = -10  // Referenced inline style is missing from styles[]
} sl_error_t;
```

### Column Units, Advance Status & Highlight Mode

```c
typedef enum sl_column_unit {
  SL_COL_UTF8_BYTES       = 0, // UTF-8 byte offsets (zero-cost O(1))
  SL_COL_UTF8_CODEPOINTS  = 1, // Unicode code point offsets
  SL_COL_UTF16_CODE_UNITS = 2  // UTF-16 code unit offsets (BMP=1, supplementary/emoji=2)
} sl_column_unit_t;

typedef enum sl_advance_status {
  SL_ADVANCE_COMPLETE        = 0, // Target range completely analyzed
  SL_ADVANCE_BUDGET_EXCEEDED = 1, // Stopped due to line, byte, or time budget
  SL_ADVANCE_CANCELLED       = 2  // Stopped because cancel_flag became non-zero
} sl_advance_status_t;

typedef enum sl_highlight_mode {
  SL_HIGHLIGHT_EXACT       = 0, // Advance exact frontier through viewport end (within budget)
  SL_HIGHLIGHT_APPROXIMATE = 1  // Immediately approximate via local lookback if frontier is behind
} sl_highlight_mode_t;
```

### Bit Flag Macros

```c
#define SL_STYLE_BOLD          1U  // sl_style_t::flags bold bit
#define SL_STYLE_ITALIC        2U  // sl_style_t::flags italic bit
#define SL_STYLE_STRIKETHROUGH 4U  // sl_style_t::flags strikethrough bit

#define SL_LINE_FLAG_TRUNCATED 1U  // sl_line_entry_t::flags: line truncated by max_line_bytes
```

---

## Data Structures

```c
// Caller-owned compile error diagnostic buffer
typedef struct sl_error_info {
  sl_error_t code;
  char message[256];               // Null-terminated (truncated to 255 bytes if longer)
} sl_error_info_t;

// Static visual style entry (ARGB colors & font bitmask)
typedef struct sl_style {
  int32_t foreground;              // 0xAARRGGBB (0 if unspecified)
  int32_t background;              // 0xAARRGGBB (0 if unspecified)
  uint16_t flags;                  // SL_STYLE_BOLD | SL_STYLE_ITALIC | SL_STYLE_STRIKETHROUGH
  uint16_t reserved;
} sl_style_t;

// Compact 12-byte highlight token (identical binary layout to sweetline::Token)
typedef struct sl_token {
  uint32_t start;                  // Starting column in requested sl_column_unit_t
  uint32_t length;                 // Length in requested sl_column_unit_t
  uint16_t style_id;               // Numeric style ID (0 = unstyled / default)
  uint16_t flags;                  // Reserved flags
} sl_token_t;

// Per-line slice metadata indexing into sl_highlight_out_t::tokens
typedef struct sl_line_entry {
  uint32_t token_offset;           // Start index in sl_highlight_out_t::tokens
  uint32_t token_count;            // Number of tokens on this line
  uint32_t end_state;              // Interned lexical state/stack ID at line end
  uint8_t flags;                   // Bitmask of SL_LINE_FLAG_*
  uint8_t _pad[3];
} sl_line_entry_t;

// Zero-copy external line provider callback table implemented by host editors
typedef struct sl_line_source {
  void* user_data;                 // Opaque host context (must outlive the analyzer)
  uint32_t (*line_count)(void* user_data);
  bool (*read_line)(void* user_data, uint32_t line, const char** out_ptr, size_t* out_len);
} sl_line_source_t;

// Line-topology edit descriptor passed after host buffer mutation
typedef struct sl_line_edit {
  uint32_t start_line;             // Inclusive first affected line
  uint32_t old_end_line;           // Inclusive last affected line before edit
  uint32_t new_end_line;           // Inclusive last affected line after edit
} sl_line_edit_t;

// Half-open text range used by sl_document_patch
typedef struct sl_range {
  uint32_t start_line;
  uint32_t start_col;
  uint32_t end_line;
  uint32_t end_col;
} sl_range_t;

// Cooperative budget and cancellation token (pass NULL for unlimited, uncancellable execution)
typedef struct sl_budget {
  uint32_t max_lines;              // 0 = unlimited
  uint32_t max_bytes;              // 0 = unlimited
  uint64_t max_microseconds;       // 0 = unlimited
  const volatile int32_t* cancel_flag; // Non-zero cancels execution
} sl_budget_t;

// Analyzer configuration (pass NULL for defaults: tab_size=4, max_line_bytes=16384,
// regex_retry_limit=100000, approximate_lookback=64, indent/bracket enabled)
typedef struct sl_analyzer_config {
  int32_t tab_size;                // <= 0 defaults to 4
  uint32_t max_line_bytes;         // 0 = unlimited
  uint64_t regex_retry_limit;      // 0 = library default
  uint32_t approximate_lookback;
  bool enable_indent_guides;
  bool enable_bracket_pairs;
} sl_analyzer_config_t;

// Summary output from sl_analyzer_apply_edits
typedef struct sl_edit_result {
  bool converged;
  uint32_t dirty_start_line;
  uint32_t dirty_line_count;
  uint32_t exact_frontier_line;
} sl_edit_result_t;

// Progress output from sl_analyzer_advance_highlight / sl_analyzer_advance_structure
typedef struct sl_advance_result {
  sl_advance_status_t status;
  uint32_t exact_frontier_line;
  uint32_t processed_lines;
  bool has_state_change;
  uint32_t changed_start_line;
  uint32_t changed_line_count;
} sl_advance_result_t;

// Query options for sl_analyzer_query_highlight (pass NULL for UTF8_BYTES, APPROXIMATE, unlimited)
typedef struct sl_highlight_options {
  sl_column_unit_t column_unit;
  sl_highlight_mode_t mode;
  sl_budget_t budget;
} sl_highlight_options_t;

// Caller-owned reusable output buffers for highlight queries
typedef struct sl_highlight_out {
  sl_line_entry_t* lines;
  uint32_t lines_capacity;
  uint32_t lines_count;            // Written (or required on SL_ERR_BUFFER_TOO_SMALL)
  sl_token_t* tokens;
  uint32_t tokens_capacity;
  uint32_t tokens_count;           // Written (or required on SL_ERR_BUFFER_TOO_SMALL)
  uint32_t start_line;
  uint32_t total_line_count;
  uint32_t exact_frontier_line;
  sl_advance_status_t status;
  bool is_approximate;
} sl_highlight_out_t;

// Caller-owned reusable int32 buffer for indent guide and bracket pair queries
typedef struct sl_int_buffer {
  int32_t* data;                   // May be NULL when probing required length
  uint32_t capacity;               // Capacity in int32 elements
  uint32_t length;                 // Written (or required on SL_ERR_BUFFER_TOO_SMALL)
} sl_int_buffer_t;

// Matched bracket pair coordinates returned by sl_analyzer_find_matching_bracket
typedef struct sl_bracket_match {
  uint32_t self_line;
  uint32_t self_col;
  uint32_t self_len;
  uint32_t partner_line;
  uint32_t partner_col;
  uint32_t partner_len;
} sl_bracket_match_t;
```

---

## Function Reference (All 34 `sl_*` Functions)

### 1. Engine Management (9 functions)

```c
SL_API sl_engine_t sl_engine_create(void);
SL_API void        sl_engine_destroy(sl_engine_t engine);

SL_API sl_error_t  sl_engine_define_macro(sl_engine_t engine, const char* name);
SL_API sl_error_t  sl_engine_undefine_macro(sl_engine_t engine, const char* name);

SL_API sl_error_t  sl_engine_register_style(sl_engine_t engine, const char* name, int32_t style_id);
SL_API const char* sl_engine_style_name(sl_engine_t engine, int32_t style_id);

SL_API sl_error_t  sl_engine_compile_json(sl_engine_t engine, const char* json, bool inline_style,
                                          sl_error_info_t* out_error);
SL_API sl_error_t  sl_engine_compile_file(sl_engine_t engine, const char* path, bool inline_style,
                                          sl_error_info_t* out_error);

SL_API sl_error_t  sl_engine_get_palette(sl_engine_t engine, const char* syntax_name,
                                         sl_style_t* out_styles, uint32_t capacity,
                                         uint32_t* out_count, bool* out_has_inline);
```

Notes:
- `sl_engine_style_name` returns a pointer valid for the lifetime of `engine` (until `style_id` is re-registered), or `NULL` if `engine` is invalid.
- In `sl_engine_get_palette`, passing `out_styles == NULL` writes the palette size to `*out_count` (and inline flag to `*out_has_inline`) and returns `SL_OK`; passing a non-`NULL` `out_styles` with `capacity < *out_count` returns `SL_ERR_BUFFER_TOO_SMALL`.

### 2. One-Shot Stateless Analysis (4 functions)

All `syntax_or_file` arguments try an exact syntax name lookup first and fall back to file-name routing (`fileNames` > longest `fileSuffixes` > highest-specificity `fileNamePatterns`).

```c
SL_API sl_error_t sl_engine_highlight_text(sl_engine_t engine, const char* syntax_or_file,
                                           const char* text, size_t text_len,
                                           sl_column_unit_t column_unit,
                                           sl_highlight_out_t* out);

SL_API sl_error_t sl_engine_analyze_line(sl_engine_t engine, const char* syntax_or_file,
                                         const char* line_text, size_t line_len,
                                         uint32_t start_state, sl_column_unit_t column_unit,
                                         sl_token_t* out_tokens, uint32_t tokens_capacity,
                                         uint32_t* out_tokens_count,
                                         uint32_t* out_end_state, bool* out_truncated);

SL_API sl_error_t sl_engine_analyze_indent_guides(sl_engine_t engine, const char* syntax_or_file,
                                                  const char* text, size_t text_len,
                                                  int32_t tab_size, sl_int_buffer_t* out_buf);

SL_API sl_error_t sl_engine_analyze_bracket_pairs(sl_engine_t engine, const char* syntax_or_file,
                                                  const char* text, size_t text_len,
                                                  sl_column_unit_t column_unit,
                                                  sl_int_buffer_t* out_buf);
```

### 3. Incremental Analyzer (13 functions)

```c
// Creation & destruction
SL_API sl_analyzer_t sl_analyzer_create(sl_engine_t engine, const char* file_name,
                                        const sl_line_source_t* source,
                                        const sl_analyzer_config_t* config);

SL_API sl_analyzer_t sl_analyzer_create_by_syntax(sl_engine_t engine, const char* syntax_name,
                                                  const sl_line_source_t* source,
                                                  const sl_analyzer_config_t* config);

SL_API sl_analyzer_t sl_analyzer_create_for_document(sl_engine_t engine, const char* syntax_or_file,
                                                     sl_document_t document,
                                                     const sl_analyzer_config_t* config);

SL_API void          sl_analyzer_destroy(sl_analyzer_t analyzer);

// Edits & budgeted frontier advancement
SL_API sl_error_t sl_analyzer_apply_edits(sl_analyzer_t analyzer, const sl_line_edit_t* edits,
                                          size_t count, const sl_budget_t* local_budget,
                                          sl_edit_result_t* out_result);

SL_API sl_error_t sl_analyzer_advance_highlight(sl_analyzer_t analyzer, uint32_t target_line,
                                                const sl_budget_t* budget,
                                                sl_advance_result_t* out_result);

SL_API sl_error_t sl_analyzer_advance_structure(sl_analyzer_t analyzer, uint32_t target_line,
                                                const sl_budget_t* budget,
                                                sl_advance_result_t* out_result);

// Viewport queries & O(log N) bracket lookup
SL_API sl_error_t sl_analyzer_query_highlight(sl_analyzer_t analyzer, uint32_t start_line,
                                              uint32_t line_count,
                                              const sl_highlight_options_t* options,
                                              sl_highlight_out_t* out);

SL_API sl_error_t sl_analyzer_query_indent_guides(sl_analyzer_t analyzer, uint32_t start_line,
                                                  uint32_t line_count,
                                                  const sl_budget_t* budget,
                                                  sl_int_buffer_t* out_buf);

SL_API sl_error_t sl_analyzer_query_bracket_pairs(sl_analyzer_t analyzer, uint32_t start_line,
                                                  uint32_t line_count,
                                                  sl_column_unit_t column_unit,
                                                  const sl_budget_t* budget,
                                                  sl_int_buffer_t* out_buf);

SL_API bool       sl_analyzer_find_matching_bracket(sl_analyzer_t analyzer, uint32_t line,
                                                    uint32_t col, sl_column_unit_t column_unit,
                                                    const sl_budget_t* budget,
                                                    sl_bracket_match_t* out_match);

// Frontier inspection
SL_API uint32_t   sl_analyzer_highlight_frontier(sl_analyzer_t analyzer);
SL_API uint32_t   sl_analyzer_structure_frontier(sl_analyzer_t analyzer);
```

Notes:
- For `sl_analyzer_create` / `sl_analyzer_create_by_syntax`, the `sl_line_source_t` callback table is copied by value; the pointer inside `user_data` must outlive the analyzer. Returned pointers from `read_line` must remain valid until the next `read_line` call on the same thread.
- For `sl_analyzer_create_for_document`, pass `NULL` (or `""`) for `syntax_or_file` to route automatically via the document's URI.
- For `sl_analyzer_apply_edits`, passing `NULL` for `local_budget` uses the default local convergence budget `{16 lines, 0 bytes, 150 us, NULL}`. Pass a zero-initialized `sl_budget_t` (`{0, 0, 0, NULL}`) to defer all advancement.
- For `sl_analyzer_query_highlight`, passing `NULL` for `options` defaults to `SL_COL_UTF8_BYTES`, `SL_HIGHLIGHT_APPROXIMATE`, and an unlimited budget.

### 4. Built-in Document (8 functions)

```c
SL_API sl_document_t sl_document_create(const char* uri, const char* text, size_t text_len);
SL_API sl_error_t    sl_document_set_text(sl_document_t doc, const char* text, size_t text_len);
SL_API uint32_t      sl_document_line_count(sl_document_t doc);
SL_API const char*   sl_document_get_uri(sl_document_t doc);

SL_API sl_error_t    sl_document_get_text(sl_document_t doc, char* out_buf, size_t capacity,
                                          size_t* out_len);
SL_API sl_error_t    sl_document_get_line(sl_document_t doc, uint32_t line, char* out_buf,
                                          size_t capacity, size_t* out_len);

SL_API sl_error_t    sl_document_patch(sl_document_t doc, sl_range_t range,
                                       const char* new_text, size_t new_text_len,
                                       sl_column_unit_t column_unit,
                                       sl_line_edit_t* out_edit);

SL_API void          sl_document_destroy(sl_document_t doc);
```

Notes:
- `sl_document_get_text` and `sl_document_get_line` copy raw UTF-8 bytes **without** a null terminator and write the exact byte length to `*out_len`. Pass `out_buf = NULL, capacity = 0` to probe the required length (`SL_ERR_BUFFER_TOO_SMALL` when length > 0).
- After modifying a document via `sl_document_patch`, pass the returned `sl_line_edit_t` to `sl_analyzer_apply_edits`.

---

## `sl_int_buffer_t` Binary Layouts

Both indent guide and bracket pair APIs serialize results into a caller-owned `sl_int_buffer_t` (`int32_t* data`, `uint32_t capacity`, `uint32_t length`). If `data == NULL` or `capacity < length`, the call writes the exact required `int32_t` element count into `out_buf->length` and returns `SL_ERR_BUFFER_TOO_SMALL`.

### Indent Guides Layout

Produced by `sl_engine_analyze_indent_guides` and `sl_analyzer_query_indent_guides`:

```text
Header (4 int32):
  data[0] = guide_count
  data[1] = line_state_count
  data[2] = start_line
  data[3] = total_line_count

Guide records (repeated guide_count times; variable length = 8 + branch_count * 2):
  [0] column
  [1] start_line
  [2] end_line
  [3] nesting_level
  [4] scope_rule_id       (-1 for pure-indentation fallback guides)
  [5] continues_before    (0 or 1)
  [6] continues_after     (0 or 1)
  [7] branch_count
  [8 .. 8 + branch_count*2 - 1] repeated branch_count times: (branch_line, branch_col)

Visible line states (repeated line_state_count times; fixed length = 4):
  [0] nesting_level
  [1] scope_state         (0 = START, 1 = END, 2 = CONTENT)
  [2] scope_column
  [3] indent_level
```

### Bracket Pairs Layout

Produced by `sl_engine_analyze_bracket_pairs` and `sl_analyzer_query_bracket_pairs`:

```text
Header (4 int32):
  data[0] = start_line
  data[1] = total_line_count
  data[2] = visible_line_count
  data[3] = token_stride          (always 8)

Per visible line (repeated visible_line_count times):
  [0] token_count
  followed by token_count * 8 int32 values:

Per bracket token (8 int32):
  [0] start_col
  [1] end_col
  [2] depth               (zero-based nesting depth)
  [3] kind                (0 = OPEN, 1 = CLOSE)
  [4] state               (0 = MATCHED, 1 = UNMATCHED, 2 = UNKNOWN)
  [5] partner_line        (valid when state == 0)
  [6] partner_start_col   (valid when state == 0)
  [7] partner_end_col     (valid when state == 0)
```

---

## Compilable C11 Examples

### Example 1: One-Shot Highlighting with `SL_ERR_BUFFER_TOO_SMALL` Retry

```c
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "sweetline/c_sweetline.h"

int main(void) {
  sl_engine_t engine = sl_engine_create();
  if (!engine) return 1;

  sl_engine_register_style(engine, "keyword", 1);
  sl_engine_register_style(engine, "string", 2);
  sl_engine_register_style(engine, "comment", 3);

  sl_error_info_t err_info = {0};
  sl_error_t err = sl_engine_compile_file(engine, "syntaxes/cpp.json", false, &err_info);
  if (err != SL_OK) {
    fprintf(stderr, "Compile failed (%d): %s\n", (int)err_info.code, err_info.message);
    sl_engine_destroy(engine);
    return 1;
  }

  const char* code = "int main() {\n  return 0;\n}\n";
  size_t code_len = strlen(code);

  /* Caller-owned reusable buffers */
  uint32_t lines_cap = 16;
  uint32_t tokens_cap = 64;
  sl_line_entry_t* lines_buf = (sl_line_entry_t*)malloc(lines_cap * sizeof(sl_line_entry_t));
  sl_token_t* tokens_buf = (sl_token_t*)malloc(tokens_cap * sizeof(sl_token_t));

  sl_highlight_out_t out = {0};
  out.lines = lines_buf;
  out.lines_capacity = lines_cap;
  out.tokens = tokens_buf;
  out.tokens_capacity = tokens_cap;

  err = sl_engine_highlight_text(engine, "main.cpp", code, code_len, SL_COL_UTF8_CODEPOINTS, &out);
  if (err == SL_ERR_BUFFER_TOO_SMALL) {
    lines_cap = out.lines_count;
    tokens_cap = out.tokens_count;
    lines_buf = (sl_line_entry_t*)realloc(lines_buf, lines_cap * sizeof(sl_line_entry_t));
    tokens_buf = (sl_token_t*)realloc(tokens_buf, tokens_cap * sizeof(sl_token_t));
    out.lines = lines_buf;
    out.lines_capacity = lines_cap;
    out.tokens = tokens_buf;
    out.tokens_capacity = tokens_cap;
    err = sl_engine_highlight_text(engine, "main.cpp", code, code_len, SL_COL_UTF8_CODEPOINTS, &out);
  }

  if (err == SL_OK) {
    for (uint32_t i = 0; i < out.lines_count; ++i) {
      sl_line_entry_t le = out.lines[i];
      for (uint32_t j = 0; j < le.token_count; ++j) {
        sl_token_t tok = out.tokens[le.token_offset + j];
        printf("line=%u start=%u len=%u style=%s\n",
               out.start_line + i, tok.start, tok.length,
               sl_engine_style_name(engine, tok.style_id));
      }
    }
  }

  free(lines_buf);
  free(tokens_buf);
  sl_engine_destroy(engine);
  return err == SL_OK ? 0 : 1;
}
```

### Example 2: Built-in `sl_document_t` + Incremental `sl_analyzer_t`

```c
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "sweetline/c_sweetline.h"

int main(void) {
  sl_engine_t engine = sl_engine_create();
  sl_engine_register_style(engine, "keyword", 1);

  sl_error_info_t err_info = {0};
  if (sl_engine_compile_file(engine, "syntaxes/cpp.json", false, &err_info) != SL_OK) {
    fprintf(stderr, "Compile error: %s\n", err_info.message);
    sl_engine_destroy(engine);
    return 1;
  }

  const char* src = "void f() {\n  int x = 1;\n}\n";
  sl_document_t doc = sl_document_create("demo.cpp", src, strlen(src));

  /* Pass NULL for syntax_or_file to route automatically via document URI */
  sl_analyzer_t analyzer = sl_analyzer_create_for_document(engine, NULL, doc, NULL);
  if (!analyzer) {
    sl_document_destroy(doc);
    sl_engine_destroy(engine);
    return 1;
  }

  /* Patch line 1: "1" -> "42" and notify analyzer */
  sl_range_t patch_range = {1, 10, 1, 11};
  sl_line_edit_t edit = {0};
  sl_document_patch(doc, patch_range, "42", 2, SL_COL_UTF8_CODEPOINTS, &edit);

  sl_edit_result_t edit_res = {0};
  sl_analyzer_apply_edits(analyzer, &edit, 1, NULL, &edit_res);

  /* Query highlight for visible lines [0, 3) */
  sl_line_entry_t lines[8];
  sl_token_t tokens[64];
  sl_highlight_out_t out = {0};
  out.lines = lines;
  out.lines_capacity = 8;
  out.tokens = tokens;
  out.tokens_capacity = 64;

  sl_highlight_options_t opts = {0};
  opts.column_unit = SL_COL_UTF8_CODEPOINTS;
  opts.mode = SL_HIGHLIGHT_EXACT;
  sl_analyzer_query_highlight(analyzer, 0, 3, &opts, &out);

  /* Query indent guides using two-step probe & fill */
  sl_int_buffer_t ig_buf = {NULL, 0, 0};
  sl_error_t ig_err = sl_analyzer_query_indent_guides(analyzer, 0, 3, NULL, &ig_buf);
  if (ig_err == SL_ERR_BUFFER_TOO_SMALL) {
    ig_buf.data = (int32_t*)malloc(ig_buf.length * sizeof(int32_t));
    ig_buf.capacity = ig_buf.length;
    ig_err = sl_analyzer_query_indent_guides(analyzer, 0, 3, NULL, &ig_buf);
  }
  if (ig_err == SL_OK) {
    printf("guides=%d line_states=%d\n", ig_buf.data[0], ig_buf.data[1]);
  }
  free(ig_buf.data);

  /* O(log N) matching bracket lookup for '{' at (0, 9) */
  sl_bracket_match_t match = {0};
  if (sl_analyzer_find_matching_bracket(analyzer, 0, 9, SL_COL_UTF8_CODEPOINTS, NULL, &match)) {
    printf("Matched '{' with '}' at line=%u col=%u\n", match.partner_line, match.partner_col);
  }

  sl_analyzer_destroy(analyzer);
  sl_document_destroy(doc);
  sl_engine_destroy(engine);
  return 0;
}
```

### Example 3: Custom Zero-Copy `sl_line_source_t` + `SL_ERR_BUFFER_TOO_SMALL` Retry

```c
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "sweetline/c_sweetline.h"

typedef struct host_lines {
  const char** items;
  uint32_t count;
} host_lines_t;

static uint32_t host_line_count(void* user_data) {
  const host_lines_t* h = (const host_lines_t*)user_data;
  return h->count;
}

static bool host_read_line(void* user_data, uint32_t line, const char** out_ptr, size_t* out_len) {
  const host_lines_t* h = (const host_lines_t*)user_data;
  if (line >= h->count) return false;
  *out_ptr = h->items[line];
  *out_len = strlen(h->items[line]);
  return true;
}

int main(void) {
  sl_engine_t engine = sl_engine_create();
  sl_engine_register_style(engine, "keyword", 1);
  if (sl_engine_compile_file(engine, "syntaxes/cpp.json", false, NULL) != SL_OK) {
    sl_engine_destroy(engine);
    return 1;
  }

  const char* raw_lines[] = {
      "int add(int a, int b) {",
      "  return a + b;",
      "}"
  };
  host_lines_t host = {raw_lines, 3};

  sl_line_source_t source = {
      .user_data = &host,
      .line_count = host_line_count,
      .read_line = host_read_line
  };

  sl_analyzer_config_t cfg = {
      .tab_size = 4,
      .max_line_bytes = 16384,
      .regex_retry_limit = 100000,
      .approximate_lookback = 64,
      .enable_indent_guides = true,
      .enable_bracket_pairs = true
  };

  sl_analyzer_t analyzer = sl_analyzer_create(engine, "math.cpp", &source, &cfg);
  if (!analyzer) {
    sl_engine_destroy(engine);
    return 1;
  }

  /* Budgeted advancement with optional cross-thread cancel_flag */
  volatile int32_t cancel_flag = 0;
  sl_budget_t budget = {
      .max_lines = 512,
      .max_bytes = 0,
      .max_microseconds = 2000,
      .cancel_flag = &cancel_flag
  };
  sl_advance_result_t adv = {0};
  sl_analyzer_advance_highlight(analyzer, host.count - 1, &budget, &adv);

  /* Probe required sizes (0 capacity -> SL_ERR_BUFFER_TOO_SMALL), allocate, and retry */
  sl_highlight_out_t out = {0};
  sl_highlight_options_t opts = {
      .column_unit = SL_COL_UTF8_BYTES,
      .mode = SL_HIGHLIGHT_EXACT,
      .budget = {0, 0, 0, &cancel_flag}
  };

  sl_error_t err = sl_analyzer_query_highlight(analyzer, 0, host.count, &opts, &out);
  if (err == SL_ERR_BUFFER_TOO_SMALL) {
    out.lines = (sl_line_entry_t*)malloc(out.lines_count * sizeof(sl_line_entry_t));
    out.lines_capacity = out.lines_count;
    out.tokens = (sl_token_t*)malloc(out.tokens_count * sizeof(sl_token_t));
    out.tokens_capacity = out.tokens_count;
    err = sl_analyzer_query_highlight(analyzer, 0, host.count, &opts, &out);
  }

  if (err == SL_OK) {
    printf("Highlighted %u lines (%u tokens), frontier=%u\n",
           out.lines_count, out.tokens_count, out.exact_frontier_line);
  }

  free(out.lines);
  free(out.tokens);
  sl_analyzer_destroy(analyzer);
  sl_engine_destroy(engine);
  return err == SL_OK ? 0 : 1;
}
```
