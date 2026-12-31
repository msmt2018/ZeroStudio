module;

#include <typeinfo>
#include "sweetline/sweetline.h"
#include "sweetline/util.h"
#include "sweetline/c_sweetline.h"

export module sweetline;

// C++ API (namespace sweetline)
export namespace sweetline {
  // macro.h
  using sweetline::SharedPtr;
  using sweetline::UniquePtr;
  using sweetline::WeakPtr;
  using sweetline::makeSharedPtr;
  using sweetline::makeUniquePtr;
  using sweetline::U16String;
  using sweetline::U8String;
  using sweetline::List;
  using sweetline::HashMap;
  using sweetline::HashSet;

  // types.h
  using sweetline::ColumnUnit;
  using sweetline::LineEnding;
  using sweetline::Position;
  using sweetline::Range;
  using sweetline::LineRange;
  using sweetline::LineEdit;
  using sweetline::kStyleBold;
  using sweetline::kStyleItalic;
  using sweetline::kStyleStrikeThrough;
  using sweetline::Style;
  using sweetline::StylePalette;
  using sweetline::Token;
  using sweetline::kLineFlagTruncated;
  using sweetline::LineEntry;
  using sweetline::AdvanceStatus;
  using sweetline::HighlightMode;
  using sweetline::Budget;
  using sweetline::AnalyzerConfig;
  using sweetline::HighlightQueryOptions;
  using sweetline::EditResult;
  using sweetline::AdvanceResult;
  using sweetline::HighlightResult;
  using sweetline::ScopeState;
  using sweetline::LineScopeState;
  using sweetline::IndentGuideLine;
  using sweetline::IndentGuideResult;
  using sweetline::BracketKind;
  using sweetline::BracketMatchState;
  using sweetline::BracketToken;
  using sweetline::LineBrackets;
  using sweetline::BracketResult;

  // document.h
  using sweetline::LineSource;
  using sweetline::Document;

  // syntax.h
  using sweetline::SyntaxCompileError;
  using sweetline::Syntax;

  // analyzer.h
  using sweetline::Analyzer;
  using sweetline::DocumentAnalyzer;

  // engine.h
  using sweetline::Engine;

  // util.h
  using sweetline::Utf8Util;
  using sweetline::StrUtil;
  using sweetline::PatternUtil;
  using sweetline::FileUtil;
}

// C API (c_sweetline.h)
export {
  // Opaque handles
  using ::sl_engine_t;
  using ::sl_analyzer_t;
  using ::sl_document_t;

  // Enums and enumerators
  using ::sl_error;
  using ::sl_error_t;
  using ::SL_OK;
  using ::SL_ERR_INVALID_HANDLE;
  using ::SL_ERR_INVALID_ARG;
  using ::SL_ERR_SYNTAX_NOT_FOUND;
  using ::SL_ERR_BUFFER_TOO_SMALL;
  using ::SL_ERR_JSON_PROPERTY_MISSED;
  using ::SL_ERR_JSON_PROPERTY_INVALID;
  using ::SL_ERR_PATTERN_INVALID;
  using ::SL_ERR_STATE_INVALID;
  using ::SL_ERR_JSON_INVALID;
  using ::SL_ERR_FILE_NOT_EXISTS;
  using ::SL_ERR_FILE_INVALID;
  using ::SL_ERR_IMPORT_SYNTAX_NOT_FOUND;
  using ::SL_ERR_STATE_REFERENCE_NOT_FOUND;
  using ::SL_ERR_INLINE_STYLE_REF_NOT_FOUND;

  using ::sl_column_unit;
  using ::sl_column_unit_t;
  using ::SL_COL_UTF8_BYTES;
  using ::SL_COL_UTF8_CODEPOINTS;
  using ::SL_COL_UTF16_CODE_UNITS;

  using ::sl_advance_status;
  using ::sl_advance_status_t;
  using ::SL_ADVANCE_COMPLETE;
  using ::SL_ADVANCE_BUDGET_EXCEEDED;
  using ::SL_ADVANCE_CANCELLED;

  using ::sl_highlight_mode;
  using ::sl_highlight_mode_t;
  using ::SL_HIGHLIGHT_EXACT;
  using ::SL_HIGHLIGHT_APPROXIMATE;

  // Data structures
  using ::sl_error_info;
  using ::sl_error_info_t;
  using ::sl_style;
  using ::sl_style_t;
  using ::sl_token;
  using ::sl_token_t;
  using ::sl_line_entry;
  using ::sl_line_entry_t;
  using ::sl_line_source;
  using ::sl_line_source_t;
  using ::sl_line_edit;
  using ::sl_line_edit_t;
  using ::sl_range;
  using ::sl_range_t;
  using ::sl_budget;
  using ::sl_budget_t;
  using ::sl_analyzer_config;
  using ::sl_analyzer_config_t;
  using ::sl_edit_result;
  using ::sl_edit_result_t;
  using ::sl_advance_result;
  using ::sl_advance_result_t;
  using ::sl_highlight_options;
  using ::sl_highlight_options_t;
  using ::sl_highlight_out;
  using ::sl_highlight_out_t;
  using ::sl_int_buffer;
  using ::sl_int_buffer_t;
  using ::sl_bracket_match;
  using ::sl_bracket_match_t;

  // Engine functions
  using ::sl_engine_create;
  using ::sl_engine_destroy;
  using ::sl_engine_define_macro;
  using ::sl_engine_undefine_macro;
  using ::sl_engine_register_style;
  using ::sl_engine_style_name;
  using ::sl_engine_compile_json;
  using ::sl_engine_compile_file;
  using ::sl_engine_get_palette;
  using ::sl_engine_highlight_text;
  using ::sl_engine_analyze_line;
  using ::sl_engine_analyze_indent_guides;
  using ::sl_engine_analyze_bracket_pairs;

  // Analyzer functions
  using ::sl_analyzer_create;
  using ::sl_analyzer_create_by_syntax;
  using ::sl_analyzer_create_for_document;
  using ::sl_analyzer_destroy;
  using ::sl_analyzer_apply_edits;
  using ::sl_analyzer_advance_highlight;
  using ::sl_analyzer_advance_structure;
  using ::sl_analyzer_query_highlight;
  using ::sl_analyzer_query_indent_guides;
  using ::sl_analyzer_query_bracket_pairs;
  using ::sl_analyzer_find_matching_bracket;
  using ::sl_analyzer_highlight_frontier;
  using ::sl_analyzer_structure_frontier;

  // Document functions
  using ::sl_document_create;
  using ::sl_document_set_text;
  using ::sl_document_line_count;
  using ::sl_document_get_uri;
  using ::sl_document_get_text;
  using ::sl_document_get_line;
  using ::sl_document_patch;
  using ::sl_document_destroy;
}
