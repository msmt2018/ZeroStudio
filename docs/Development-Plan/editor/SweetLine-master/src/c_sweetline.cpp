#include <algorithm>
#include <cstring>
#include <exception>
#include "sweetline/c_sweetline.h"
#include "sweetline/engine.h"
#include "internal_analyzer.h"

using namespace NS_SWEETLINE;

// Concrete definitions for the opaque C handle structs declared in c_sweetline.h.
struct sl_engine_s {
  Engine engine;
};

struct sl_document_s {
  SharedPtr<Document> document;
};

struct sl_analyzer_s {
  UniquePtr<Analyzer> analyzer;
  // Reusable scratch containers eliminate per-frame heap allocations across repeated C ABI queries.
  HighlightResult highlight_scratch;
  IndentGuideResult indent_scratch;
  BracketResult bracket_scratch;
};

namespace {
  /// Adapter forwarding C callback vtable reads into C++ LineSource without copying contiguous lines.
  class CCallbackLineSource : public LineSource {
  public:
    explicit CCallbackLineSource(const sl_line_source_t& vtable) : m_vtable_(vtable) {}

    uint32_t lineCount() const override {
      if (m_vtable_.line_count == nullptr) return 0;
      return m_vtable_.line_count(m_vtable_.user_data);
    }

    bool readLine(uint32_t line, std::string_view& out_view, U8String&) const override {
      if (m_vtable_.read_line == nullptr) return false;
      const char* ptr = nullptr;
      size_t len = 0;
      if (!m_vtable_.read_line(m_vtable_.user_data, line, &ptr, &len)) {
        return false;
      }
      out_view = (ptr != nullptr && len > 0) ? std::string_view(ptr, len) : std::string_view();
      return true;
    }

  private:
    sl_line_source_t m_vtable_;
  };

  inline ColumnUnit toColumnUnit(sl_column_unit_t unit) {
    switch (unit) {
    case SL_COL_UTF8_CODEPOINTS: return ColumnUnit::UTF8_CODEPOINTS;
    case SL_COL_UTF16_CODE_UNITS: return ColumnUnit::UTF16_CODE_UNITS;
    case SL_COL_UTF8_BYTES:
    default: return ColumnUnit::UTF8_BYTES;
    }
  }

  inline HighlightMode toHighlightMode(sl_highlight_mode_t mode) {
    return mode == SL_HIGHLIGHT_EXACT ? HighlightMode::EXACT : HighlightMode::APPROXIMATE;
  }

  inline sl_advance_status_t fromAdvanceStatus(AdvanceStatus st) {
    switch (st) {
    case AdvanceStatus::BUDGET_EXCEEDED: return SL_ADVANCE_BUDGET_EXCEEDED;
    case AdvanceStatus::CANCELLED: return SL_ADVANCE_CANCELLED;
    case AdvanceStatus::COMPLETE:
    default: return SL_ADVANCE_COMPLETE;
    }
  }

  inline AnalyzerConfig toAnalyzerConfig(const sl_analyzer_config_t* cfg) {
    AnalyzerConfig out;
    if (cfg == nullptr) return out;
    out.tab_size = cfg->tab_size > 0 ? cfg->tab_size : 4;
    out.max_line_bytes = cfg->max_line_bytes;
    out.regex_retry_limit = cfg->regex_retry_limit;
    out.approximate_lookback = cfg->approximate_lookback;
    out.enable_indent_guides = cfg->enable_indent_guides;
    out.enable_bracket_pairs = cfg->enable_bracket_pairs;
    return out;
  }

  /// Convert an optional C sl_budget_t into InternalBudget, preserving the live volatile cancel_flag pointer.
  inline InternalBudget toInternalBudget(const sl_budget_t* b, const InternalBudget& default_budget = {}) {
    if (b == nullptr) return default_budget;
    InternalBudget out;
    out.max_lines = b->max_lines;
    out.max_bytes = b->max_bytes;
    out.max_microseconds = b->max_microseconds;
    out.c_cancel = b->cancel_flag;
    return out;
  }

  inline void writeErrorInfo(sl_error_info_t* out_error, sl_error_t code, std::string_view msg) {
    if (out_error == nullptr) return;
    out_error->code = code;
    const size_t copy_len = std::min(msg.size(), sizeof(out_error->message) - 1);
    if (copy_len > 0) {
      std::memcpy(out_error->message, msg.data(), copy_len);
    }
    out_error->message[copy_len] = '\0';
  }

  inline void writeAdvanceResult(const AdvanceResult& src, sl_advance_result_t* dst) {
    if (dst == nullptr) return;
    dst->status = fromAdvanceStatus(src.status);
    dst->exact_frontier_line = src.exact_frontier_line;
    dst->processed_lines = src.processed_lines;
    dst->has_state_change = src.has_state_change;
    dst->changed_start_line = src.changed_start_line;
    dst->changed_line_count = src.changed_line_count;
  }

  /// Copy HighlightResult into caller-owned sl_highlight_out_t buffers.
  /// Reports required counts and returns SL_ERR_BUFFER_TOO_SMALL if either buffer is undersized.
  inline sl_error_t copyHighlightOut(const HighlightResult& src, sl_highlight_out_t* out) {
    const uint32_t need_lines = static_cast<uint32_t>(src.lines.size());
    const uint32_t need_tokens = static_cast<uint32_t>(src.tokens.size());

    out->lines_count = need_lines;
    out->tokens_count = need_tokens;
    out->start_line = src.start_line;
    out->total_line_count = src.total_line_count;
    out->exact_frontier_line = src.exact_frontier_line;
    out->status = fromAdvanceStatus(src.status);
    out->is_approximate = src.is_approximate;

    if ((need_lines > 0 && (out->lines == nullptr || out->lines_capacity < need_lines))
        || (need_tokens > 0 && (out->tokens == nullptr || out->tokens_capacity < need_tokens))) {
      return SL_ERR_BUFFER_TOO_SMALL;
    }

    for (uint32_t i = 0; i < need_lines; ++i) {
      const LineEntry& le = src.lines[i];
      out->lines[i] = {le.token_offset, le.token_count, le.end_state, le.flags, {0, 0, 0}};
    }
    if (need_tokens > 0) {
      // Token and sl_token_t share identical 12-byte packed layout; copy directly.
      static_assert(sizeof(Token) == sizeof(sl_token_t), "Token and sl_token_t size mismatch");
      std::memcpy(out->tokens, src.tokens.data(), static_cast<size_t>(need_tokens) * sizeof(sl_token_t));
    }
    return SL_OK;
  }

  /// Serialize IndentGuideResult into caller's flat int32 buffer following the documented c_sweetline.h layout.
  inline sl_error_t writeIndentGuidesBuffer(const IndentGuideResult& res, sl_int_buffer_t* out_buf) {
    size_t needed = 4; // [guide_count, line_state_count, start_line, total_line_count]
    for (const IndentGuideLine& g : res.guide_lines) {
      needed += 8 + g.branches.size() * 2;
    }
    needed += res.line_states.size() * 4;

    out_buf->length = static_cast<uint32_t>(needed);
    if (out_buf->data == nullptr || out_buf->capacity < out_buf->length) {
      return SL_ERR_BUFFER_TOO_SMALL;
    }

    int32_t* p = out_buf->data;
    *p++ = static_cast<int32_t>(res.guide_lines.size());
    *p++ = static_cast<int32_t>(res.line_states.size());
    *p++ = static_cast<int32_t>(res.start_line);
    *p++ = static_cast<int32_t>(res.total_line_count);

    for (const IndentGuideLine& g : res.guide_lines) {
      *p++ = g.column;
      *p++ = g.start_line;
      *p++ = g.end_line;
      *p++ = g.nesting_level;
      *p++ = g.scope_rule_id;
      *p++ = g.continues_before ? 1 : 0;
      *p++ = g.continues_after ? 1 : 0;
      *p++ = static_cast<int32_t>(g.branches.size());
      for (const IndentGuideLine::BranchPoint& bp : g.branches) {
        *p++ = bp.line;
        *p++ = bp.column;
      }
    }
    for (const LineScopeState& ls : res.line_states) {
      *p++ = ls.nesting_level;
      *p++ = static_cast<int32_t>(ls.scope_state);
      *p++ = ls.scope_column;
      *p++ = ls.indent_level;
    }
    return SL_OK;
  }

  /// Serialize BracketResult into caller's flat int32 buffer following the documented c_sweetline.h layout.
  inline sl_error_t writeBracketPairsBuffer(const BracketResult& res, sl_int_buffer_t* out_buf) {
    constexpr int32_t kTokenStride = 8;
    size_t needed = 4; // [start_line, total_line_count, visible_line_count, token_stride]
    for (const LineBrackets& lb : res.lines) {
      needed += 1 + lb.tokens.size() * static_cast<size_t>(kTokenStride);
    }

    out_buf->length = static_cast<uint32_t>(needed);
    if (out_buf->data == nullptr || out_buf->capacity < out_buf->length) {
      return SL_ERR_BUFFER_TOO_SMALL;
    }

    int32_t* p = out_buf->data;
    *p++ = static_cast<int32_t>(res.start_line);
    *p++ = static_cast<int32_t>(res.total_line_count);
    *p++ = static_cast<int32_t>(res.lines.size());
    *p++ = kTokenStride;

    for (const LineBrackets& lb : res.lines) {
      *p++ = static_cast<int32_t>(lb.tokens.size());
      for (const BracketToken& tok : lb.tokens) {
        *p++ = static_cast<int32_t>(tok.range.start.column);
        *p++ = static_cast<int32_t>(tok.range.end.column);
        *p++ = tok.depth;
        *p++ = static_cast<int32_t>(tok.kind);
        *p++ = static_cast<int32_t>(tok.state);
        *p++ = static_cast<int32_t>(tok.partner_range.start.line);
        *p++ = static_cast<int32_t>(tok.partner_range.start.column);
        *p++ = static_cast<int32_t>(tok.partner_range.end.column);
      }
    }
    return SL_OK;
  }

  inline sl_analyzer_t wrapAnalyzer(UniquePtr<Analyzer> analyzer) {
    if (analyzer == nullptr) return nullptr;
    auto* handle = new sl_analyzer_s();
    handle->analyzer = std::move(analyzer);
    return handle;
  }

  // Prevent C++ exceptions from escaping across the extern "C" / DLL ABI boundary.
  template <typename Fn>
  inline sl_error_t guardError(Fn&& fn) noexcept {
    try {
      return fn();
    } catch (...) {
      return SL_ERR_INVALID_ARG;
    }
  }

  template <typename T, typename Fn>
  inline T guardValue(T fallback, Fn&& fn) noexcept {
    try {
      return fn();
    } catch (...) {
      return fallback;
    }
  }

  template <typename Fn>
  inline void guardVoid(Fn&& fn) noexcept {
    try {
      fn();
    } catch (...) {
    }
  }
} // namespace

extern "C" {

sl_engine_t sl_engine_create(void) {
  return guardValue<sl_engine_t>(nullptr, []() {
    return new sl_engine_s();
  });
}

void sl_engine_destroy(sl_engine_t engine) {
  guardVoid([&]() {
    delete engine;
  });
}

sl_error_t sl_engine_define_macro(sl_engine_t engine, const char* name) {
  return guardError([&]() {
    if (engine == nullptr) return SL_ERR_INVALID_HANDLE;
    if (name == nullptr) return SL_ERR_INVALID_ARG;
    engine->engine.defineMacro(name);
    return SL_OK;
  });
}

sl_error_t sl_engine_undefine_macro(sl_engine_t engine, const char* name) {
  return guardError([&]() {
    if (engine == nullptr) return SL_ERR_INVALID_HANDLE;
    if (name == nullptr) return SL_ERR_INVALID_ARG;
    engine->engine.undefineMacro(name);
    return SL_OK;
  });
}

sl_error_t sl_engine_register_style(sl_engine_t engine, const char* name, int32_t style_id) {
  return guardError([&]() {
    if (engine == nullptr) return SL_ERR_INVALID_HANDLE;
    if (name == nullptr) return SL_ERR_INVALID_ARG;
    engine->engine.registerStyle(name, style_id);
    return SL_OK;
  });
}

const char* sl_engine_style_name(sl_engine_t engine, int32_t style_id) {
  return guardValue<const char*>(nullptr, [&]() -> const char* {
    if (engine == nullptr) return nullptr;
    return engine->engine.styleName(style_id).c_str();
  });
}

sl_error_t sl_engine_compile_json(sl_engine_t engine, const char* json, bool inline_style, sl_error_info_t* out_error) {
  if (engine == nullptr) {
    writeErrorInfo(out_error, SL_ERR_INVALID_HANDLE, "invalid engine handle");
    return SL_ERR_INVALID_HANDLE;
  }
  if (json == nullptr) {
    writeErrorInfo(out_error, SL_ERR_INVALID_ARG, "json is null");
    return SL_ERR_INVALID_ARG;
  }
  try {
    engine->engine.compileJson(json, inline_style);
    writeErrorInfo(out_error, SL_OK, {});
    return SL_OK;
  } catch (const SyntaxCompileError& err) {
    const sl_error_t code = static_cast<sl_error_t>(err.code());
    writeErrorInfo(out_error, code, err.message());
    return code;
  } catch (const std::exception& err) {
    writeErrorInfo(out_error, SL_ERR_INVALID_ARG, err.what());
    return SL_ERR_INVALID_ARG;
  } catch (...) {
    writeErrorInfo(out_error, SL_ERR_INVALID_ARG, "unexpected internal error");
    return SL_ERR_INVALID_ARG;
  }
}

sl_error_t sl_engine_compile_file(sl_engine_t engine, const char* path, bool inline_style, sl_error_info_t* out_error) {
  if (engine == nullptr) {
    writeErrorInfo(out_error, SL_ERR_INVALID_HANDLE, "invalid engine handle");
    return SL_ERR_INVALID_HANDLE;
  }
  if (path == nullptr) {
    writeErrorInfo(out_error, SL_ERR_INVALID_ARG, "path is null");
    return SL_ERR_INVALID_ARG;
  }
  try {
    engine->engine.compileFile(path, inline_style);
    writeErrorInfo(out_error, SL_OK, {});
    return SL_OK;
  } catch (const SyntaxCompileError& err) {
    const sl_error_t code = static_cast<sl_error_t>(err.code());
    writeErrorInfo(out_error, code, err.message());
    return code;
  } catch (const std::exception& err) {
    writeErrorInfo(out_error, SL_ERR_INVALID_ARG, err.what());
    return SL_ERR_INVALID_ARG;
  } catch (...) {
    writeErrorInfo(out_error, SL_ERR_INVALID_ARG, "unexpected internal error");
    return SL_ERR_INVALID_ARG;
  }
}

sl_error_t sl_engine_get_palette(sl_engine_t engine, const char* syntax_name, sl_style_t* out_styles,
                                 uint32_t capacity, uint32_t* out_count, bool* out_has_inline) {
  return guardError([&]() {
    if (engine == nullptr) return SL_ERR_INVALID_HANDLE;
    if (syntax_name == nullptr) return SL_ERR_INVALID_ARG;
    SharedPtr<const Syntax> syn = engine->engine.findSyntaxByName(syntax_name);
    if (syn == nullptr) return SL_ERR_SYNTAX_NOT_FOUND;

    const StylePalette& pal = syn->palette();
    const uint32_t count = static_cast<uint32_t>(pal.has_inline_styles ? pal.styles.size() : pal.names.size());
    if (out_has_inline != nullptr) *out_has_inline = pal.has_inline_styles;
    if (out_count != nullptr) *out_count = count;
    if (out_styles == nullptr) return SL_OK;
    if (capacity < count) return SL_ERR_BUFFER_TOO_SMALL;

    for (uint32_t i = 0; i < count; ++i) {
      if (pal.has_inline_styles && i < pal.styles.size()) {
        const Style& st = pal.styles[i];
        out_styles[i] = {st.foreground, st.background, st.flags, 0};
      } else {
        out_styles[i] = {0, 0, 0, 0};
      }
    }
    return SL_OK;
  });
}

sl_error_t sl_engine_highlight_text(sl_engine_t engine, const char* syntax_or_file, const char* text,
                                    size_t text_len, sl_column_unit_t column_unit, sl_highlight_out_t* out) {
  return guardError([&]() {
    if (engine == nullptr) return SL_ERR_INVALID_HANDLE;
    if (syntax_or_file == nullptr || out == nullptr || (text == nullptr && text_len > 0)) {
      return SL_ERR_INVALID_ARG;
    }
    if (engine->engine.findSyntaxByName(syntax_or_file) == nullptr
        && engine->engine.findSyntaxByFileName(syntax_or_file) == nullptr) {
      return SL_ERR_SYNTAX_NOT_FOUND;
    }
    std::string_view sv = (text != nullptr && text_len > 0) ? std::string_view(text, text_len) : std::string_view();
    HighlightResult res = engine->engine.highlightText(syntax_or_file, sv, toColumnUnit(column_unit));
    return copyHighlightOut(res, out);
  });
}

sl_error_t sl_engine_analyze_line(sl_engine_t engine, const char* syntax_or_file, const char* line_text,
                                  size_t line_len, uint32_t start_state, sl_column_unit_t column_unit,
                                  sl_token_t* out_tokens, uint32_t tokens_capacity, uint32_t* out_tokens_count,
                                  uint32_t* out_end_state, bool* out_truncated) {
  return guardError([&]() {
    if (engine == nullptr) return SL_ERR_INVALID_HANDLE;
    if (syntax_or_file == nullptr || out_tokens_count == nullptr || (line_text == nullptr && line_len > 0)) {
      return SL_ERR_INVALID_ARG;
    }
    if (engine->engine.findSyntaxByName(syntax_or_file) == nullptr
        && engine->engine.findSyntaxByFileName(syntax_or_file) == nullptr) {
      return SL_ERR_SYNTAX_NOT_FOUND;
    }
    std::string_view sv = (line_text != nullptr && line_len > 0) ? std::string_view(line_text, line_len) : std::string_view();
    List<Token> tokens;
    LineEntry entry = engine->engine.analyzeLine(syntax_or_file, sv, start_state, tokens, toColumnUnit(column_unit));
    *out_tokens_count = static_cast<uint32_t>(tokens.size());
    if (out_end_state != nullptr) *out_end_state = entry.end_state;
    if (out_truncated != nullptr) *out_truncated = entry.isTruncated();
    if (tokens.size() > tokens_capacity || (!tokens.empty() && out_tokens == nullptr)) {
      return SL_ERR_BUFFER_TOO_SMALL;
    }
    if (!tokens.empty()) {
      std::memcpy(out_tokens, tokens.data(), tokens.size() * sizeof(sl_token_t));
    }
    return SL_OK;
  });
}

sl_error_t sl_engine_analyze_indent_guides(sl_engine_t engine, const char* syntax_or_file, const char* text,
                                           size_t text_len, int32_t tab_size, sl_int_buffer_t* out_buf) {
  return guardError([&]() {
    if (engine == nullptr) return SL_ERR_INVALID_HANDLE;
    if (syntax_or_file == nullptr || out_buf == nullptr || (text == nullptr && text_len > 0)) {
      return SL_ERR_INVALID_ARG;
    }
    if (engine->engine.findSyntaxByName(syntax_or_file) == nullptr
        && engine->engine.findSyntaxByFileName(syntax_or_file) == nullptr) {
      return SL_ERR_SYNTAX_NOT_FOUND;
    }
    std::string_view sv = (text != nullptr && text_len > 0) ? std::string_view(text, text_len) : std::string_view();
    AnalyzerConfig cfg;
    cfg.tab_size = tab_size > 0 ? tab_size : 4;
    IndentGuideResult res = engine->engine.analyzeIndentGuides(syntax_or_file, sv, cfg);
    return writeIndentGuidesBuffer(res, out_buf);
  });
}

sl_error_t sl_engine_analyze_bracket_pairs(sl_engine_t engine, const char* syntax_or_file, const char* text,
                                           size_t text_len, sl_column_unit_t column_unit, sl_int_buffer_t* out_buf) {
  return guardError([&]() {
    if (engine == nullptr) return SL_ERR_INVALID_HANDLE;
    if (syntax_or_file == nullptr || out_buf == nullptr || (text == nullptr && text_len > 0)) {
      return SL_ERR_INVALID_ARG;
    }
    if (engine->engine.findSyntaxByName(syntax_or_file) == nullptr
        && engine->engine.findSyntaxByFileName(syntax_or_file) == nullptr) {
      return SL_ERR_SYNTAX_NOT_FOUND;
    }
    std::string_view sv = (text != nullptr && text_len > 0) ? std::string_view(text, text_len) : std::string_view();
    BracketResult res = engine->engine.analyzeBracketPairs(syntax_or_file, sv, toColumnUnit(column_unit));
    return writeBracketPairsBuffer(res, out_buf);
  });
}

sl_analyzer_t sl_analyzer_create(sl_engine_t engine, const char* file_name, const sl_line_source_t* source,
                                 const sl_analyzer_config_t* config) {
  return guardValue<sl_analyzer_t>(nullptr, [&]() -> sl_analyzer_t {
    if (engine == nullptr || file_name == nullptr || source == nullptr) return nullptr;
    auto src = makeSharedPtr<CCallbackLineSource>(*source);
    return wrapAnalyzer(engine->engine.createAnalyzerByFileName(file_name, std::move(src), toAnalyzerConfig(config)));
  });
}

sl_analyzer_t sl_analyzer_create_by_syntax(sl_engine_t engine, const char* syntax_name,
                                           const sl_line_source_t* source, const sl_analyzer_config_t* config) {
  return guardValue<sl_analyzer_t>(nullptr, [&]() -> sl_analyzer_t {
    if (engine == nullptr || syntax_name == nullptr || source == nullptr) return nullptr;
    auto src = makeSharedPtr<CCallbackLineSource>(*source);
    return wrapAnalyzer(engine->engine.createAnalyzerByName(syntax_name, std::move(src), toAnalyzerConfig(config)));
  });
}

sl_analyzer_t sl_analyzer_create_for_document(sl_engine_t engine, const char* syntax_or_file,
                                              sl_document_t document, const sl_analyzer_config_t* config) {
  return guardValue<sl_analyzer_t>(nullptr, [&]() -> sl_analyzer_t {
    if (engine == nullptr || document == nullptr || document->document == nullptr) return nullptr;
    SharedPtr<const Syntax> syn = nullptr;
    if (syntax_or_file != nullptr && syntax_or_file[0] != '\0') {
      syn = engine->engine.findSyntaxByName(syntax_or_file);
      if (syn == nullptr) syn = engine->engine.findSyntaxByFileName(syntax_or_file);
    } else {
      syn = engine->engine.findSyntaxByFileName(document->document->uri());
    }
    if (syn == nullptr) return nullptr;
    return wrapAnalyzer(engine->engine.createAnalyzer(std::move(syn), document->document, toAnalyzerConfig(config)));
  });
}

void sl_analyzer_destroy(sl_analyzer_t analyzer) {
  guardVoid([&]() {
    delete analyzer;
  });
}

sl_error_t sl_analyzer_apply_edits(sl_analyzer_t analyzer, const sl_line_edit_t* edits, size_t count,
                                   const sl_budget_t* local_budget, sl_edit_result_t* out_result) {
  return guardError([&]() {
    if (analyzer == nullptr || analyzer->analyzer == nullptr) return SL_ERR_INVALID_HANDLE;
    if (edits == nullptr && count > 0) return SL_ERR_INVALID_ARG;

    List<LineEdit> cpp_edits;
    cpp_edits.reserve(count);
    for (size_t i = 0; i < count; ++i) {
      cpp_edits.push_back({edits[i].start_line, edits[i].old_end_line, edits[i].new_end_line});
    }
    const InternalBudget default_local = {16, 0, 150, nullptr, nullptr};
    AnalyzerImpl* impl = AnalyzerAccessor::impl(analyzer->analyzer.get());
    EditResult res = impl->applyEdits(cpp_edits.data(), cpp_edits.size(), toInternalBudget(local_budget, default_local));
    if (out_result != nullptr) {
      out_result->converged = res.converged;
      out_result->dirty_start_line = res.dirty_start_line;
      out_result->dirty_line_count = res.dirty_line_count;
      out_result->exact_frontier_line = res.exact_frontier_line;
    }
    return SL_OK;
  });
}

sl_error_t sl_analyzer_advance_highlight(sl_analyzer_t analyzer, uint32_t target_line,
                                         const sl_budget_t* budget, sl_advance_result_t* out_result) {
  return guardError([&]() {
    if (analyzer == nullptr || analyzer->analyzer == nullptr) return SL_ERR_INVALID_HANDLE;
    AnalyzerImpl* impl = AnalyzerAccessor::impl(analyzer->analyzer.get());
    AdvanceResult res = impl->advanceHighlight(target_line, toInternalBudget(budget));
    writeAdvanceResult(res, out_result);
    return SL_OK;
  });
}

sl_error_t sl_analyzer_advance_structure(sl_analyzer_t analyzer, uint32_t target_line,
                                         const sl_budget_t* budget, sl_advance_result_t* out_result) {
  return guardError([&]() {
    if (analyzer == nullptr || analyzer->analyzer == nullptr) return SL_ERR_INVALID_HANDLE;
    AnalyzerImpl* impl = AnalyzerAccessor::impl(analyzer->analyzer.get());
    AdvanceResult res = impl->advanceStructure(target_line, toInternalBudget(budget));
    writeAdvanceResult(res, out_result);
    return SL_OK;
  });
}

sl_error_t sl_analyzer_query_highlight(sl_analyzer_t analyzer, uint32_t start_line, uint32_t line_count,
                                       const sl_highlight_options_t* options, sl_highlight_out_t* out) {
  return guardError([&]() {
    if (analyzer == nullptr || analyzer->analyzer == nullptr) return SL_ERR_INVALID_HANDLE;
    if (out == nullptr) return SL_ERR_INVALID_ARG;

    ColumnUnit unit = ColumnUnit::UTF8_BYTES;
    HighlightMode mode = HighlightMode::APPROXIMATE;
    InternalBudget budget;
    if (options != nullptr) {
      unit = toColumnUnit(options->column_unit);
      mode = toHighlightMode(options->mode);
      budget = toInternalBudget(&options->budget);
    }
    AnalyzerImpl* impl = AnalyzerAccessor::impl(analyzer->analyzer.get());
    impl->queryHighlight(start_line, line_count, analyzer->highlight_scratch, unit, mode, budget);
    return copyHighlightOut(analyzer->highlight_scratch, out);
  });
}

sl_error_t sl_analyzer_query_indent_guides(sl_analyzer_t analyzer, uint32_t start_line, uint32_t line_count,
                                           const sl_budget_t* budget, sl_int_buffer_t* out_buf) {
  return guardError([&]() {
    if (analyzer == nullptr || analyzer->analyzer == nullptr) return SL_ERR_INVALID_HANDLE;
    if (out_buf == nullptr) return SL_ERR_INVALID_ARG;

    AnalyzerImpl* impl = AnalyzerAccessor::impl(analyzer->analyzer.get());
    impl->queryIndentGuides(start_line, line_count, analyzer->indent_scratch, toInternalBudget(budget));
    return writeIndentGuidesBuffer(analyzer->indent_scratch, out_buf);
  });
}

sl_error_t sl_analyzer_query_bracket_pairs(sl_analyzer_t analyzer, uint32_t start_line, uint32_t line_count,
                                           sl_column_unit_t column_unit, const sl_budget_t* budget,
                                           sl_int_buffer_t* out_buf) {
  return guardError([&]() {
    if (analyzer == nullptr || analyzer->analyzer == nullptr) return SL_ERR_INVALID_HANDLE;
    if (out_buf == nullptr) return SL_ERR_INVALID_ARG;

    AnalyzerImpl* impl = AnalyzerAccessor::impl(analyzer->analyzer.get());
    impl->queryBracketPairs(start_line, line_count, analyzer->bracket_scratch,
                            toColumnUnit(column_unit), toInternalBudget(budget));
    return writeBracketPairsBuffer(analyzer->bracket_scratch, out_buf);
  });
}

bool sl_analyzer_find_matching_bracket(sl_analyzer_t analyzer, uint32_t line, uint32_t col,
                                       sl_column_unit_t column_unit, const sl_budget_t* budget,
                                       sl_bracket_match_t* out_match) {
  return guardValue<bool>(false, [&]() {
    if (analyzer == nullptr || analyzer->analyzer == nullptr) return false;
    AnalyzerImpl* impl = AnalyzerAccessor::impl(analyzer->analyzer.get());
    Range self_r, partner_r;
    if (!impl->findMatchingBracket(line, col, self_r, partner_r, toColumnUnit(column_unit), toInternalBudget(budget))) {
      return false;
    }
    if (out_match != nullptr) {
      out_match->self_line = self_r.start.line;
      out_match->self_col = self_r.start.column;
      out_match->self_len = self_r.end.column - self_r.start.column;
      out_match->partner_line = partner_r.start.line;
      out_match->partner_col = partner_r.start.column;
      out_match->partner_len = partner_r.end.column - partner_r.start.column;
    }
    return true;
  });
}

uint32_t sl_analyzer_highlight_frontier(sl_analyzer_t analyzer) {
  return guardValue<uint32_t>(0, [&]() -> uint32_t {
    if (analyzer == nullptr || analyzer->analyzer == nullptr) return 0;
    return analyzer->analyzer->highlightFrontier();
  });
}

uint32_t sl_analyzer_structure_frontier(sl_analyzer_t analyzer) {
  return guardValue<uint32_t>(0, [&]() -> uint32_t {
    if (analyzer == nullptr || analyzer->analyzer == nullptr) return 0;
    return analyzer->analyzer->structureFrontier();
  });
}

sl_document_t sl_document_create(const char* uri, const char* text, size_t text_len) {
  return guardValue<sl_document_t>(nullptr, [&]() -> sl_document_t {
    U8String uri_str = uri != nullptr ? uri : "";
    std::string_view sv = (text != nullptr && text_len > 0) ? std::string_view(text, text_len) : std::string_view();
    auto* doc = new sl_document_s();
    doc->document = makeSharedPtr<Document>(std::move(uri_str), sv);
    return doc;
  });
}

sl_error_t sl_document_set_text(sl_document_t doc, const char* text, size_t text_len) {
  return guardError([&]() {
    if (doc == nullptr || doc->document == nullptr) return SL_ERR_INVALID_HANDLE;
    if (text == nullptr && text_len > 0) return SL_ERR_INVALID_ARG;
    std::string_view sv = (text != nullptr && text_len > 0) ? std::string_view(text, text_len) : std::string_view();
    doc->document->setText(sv);
    return SL_OK;
  });
}

uint32_t sl_document_line_count(sl_document_t doc) {
  return guardValue<uint32_t>(0, [&]() -> uint32_t {
    if (doc == nullptr || doc->document == nullptr) return 0;
    return doc->document->lineCount();
  });
}

const char* sl_document_get_uri(sl_document_t doc) {
  return guardValue<const char*>(nullptr, [&]() -> const char* {
    if (doc == nullptr || doc->document == nullptr) return nullptr;
    return doc->document->uri().c_str();
  });
}

sl_error_t sl_document_get_text(sl_document_t doc, char* out_buf, size_t capacity, size_t* out_len) {
  return guardError([&]() {
    if (doc == nullptr || doc->document == nullptr) return SL_ERR_INVALID_HANDLE;
    if (out_len == nullptr) return SL_ERR_INVALID_ARG;
    U8String full = doc->document->getText();
    *out_len = full.size();
    if (full.size() > capacity || (full.size() > 0 && out_buf == nullptr)) {
      return SL_ERR_BUFFER_TOO_SMALL;
    }
    if (!full.empty()) {
      std::memcpy(out_buf, full.data(), full.size());
    }
    return SL_OK;
  });
}

sl_error_t sl_document_get_line(sl_document_t doc, uint32_t line, char* out_buf, size_t capacity, size_t* out_len) {
  return guardError([&]() {
    if (doc == nullptr || doc->document == nullptr) return SL_ERR_INVALID_HANDLE;
    if (out_len == nullptr) return SL_ERR_INVALID_ARG;
    if (line >= doc->document->lineCount()) return SL_ERR_INVALID_ARG;
    std::string_view sv = doc->document->lineText(line);
    *out_len = sv.size();
    if (sv.size() > capacity || (sv.size() > 0 && out_buf == nullptr)) {
      return SL_ERR_BUFFER_TOO_SMALL;
    }
    if (!sv.empty()) {
      std::memcpy(out_buf, sv.data(), sv.size());
    }
    return SL_OK;
  });
}

sl_error_t sl_document_patch(sl_document_t doc, sl_range_t range, const char* new_text, size_t new_text_len,
                             sl_column_unit_t column_unit, sl_line_edit_t* out_edit) {
  return guardError([&]() {
    if (doc == nullptr || doc->document == nullptr) return SL_ERR_INVALID_HANDLE;
    if (new_text == nullptr && new_text_len > 0) return SL_ERR_INVALID_ARG;
    std::string_view sv = (new_text != nullptr && new_text_len > 0)
      ? std::string_view(new_text, new_text_len)
      : std::string_view();
    Range r = {{range.start_line, range.start_col}, {range.end_line, range.end_col}};
    LineEdit edit = doc->document->patch(r, sv, toColumnUnit(column_unit));
    if (out_edit != nullptr) {
      out_edit->start_line = edit.start_line;
      out_edit->old_end_line = edit.old_end_line;
      out_edit->new_end_line = edit.new_end_line;
    }
    return SL_OK;
  });
}

void sl_document_destroy(sl_document_t doc) {
  guardVoid([&]() {
    delete doc;
  });
}

} // extern "C"
