#include <atomic>
#include <cstdint>
#include <memory>
#include <string>
#include <string_view>
#include <utility>
#include <vector>
#include "napi/native_api.h"
#include "napi_util.h"
#include "sweetline/sweetline.h"

using namespace NS_SWEETLINE;
using namespace sweetline_napi;

namespace {

  constexpr uint64_t kDocumentMagic = 0x534C5F444F43554DULL;
  constexpr uint64_t kEngineMagic = 0x534C5F454E47494EULL;
  constexpr uint64_t kAnalyzerMagic = 0x534C5F414E414C59ULL;
  constexpr uint64_t kDocumentAnalyzerMagic = 0x534C5F444F43414EULL;

  const std::atomic<bool> kAlwaysCancelled {true};

  struct ModuleState {
    napi_env env {nullptr};
    SharedPtr<bool> env_alive;
    napi_ref document_ctor {nullptr};
    napi_ref analyzer_ctor {nullptr};
    napi_ref doc_analyzer_ctor {nullptr};
  };

  struct NativeAnalyzerHolder {
    SharedPtr<Analyzer> analyzer;
    HighlightResult highlight_scratch;
    IndentGuideResult indent_scratch;
    BracketResult bracket_scratch;
  };

  void cleanupModuleState(void* arg) {
    auto* state = static_cast<ModuleState*>(arg);
    if (state == nullptr) {
      return;
    }
    if (state->env_alive) {
      *state->env_alive = false;
    }
    if (state->env != nullptr) {
      if (state->document_ctor != nullptr) {
        napi_delete_reference(state->env, state->document_ctor);
      }
      if (state->analyzer_ctor != nullptr) {
        napi_delete_reference(state->env, state->analyzer_ctor);
      }
      if (state->doc_analyzer_ctor != nullptr) {
        napi_delete_reference(state->env, state->doc_analyzer_ctor);
      }
    }
    delete state;
  }

  /// Adapter bridging an ArkTS { lineCount(): number, readLine(line: number): string | null }
  /// object into SweetLine's C++ LineSource interface using persistent napi_ref handles.
  class ArkLineSource : public LineSource {
  public:
    static SharedPtr<ArkLineSource> create(napi_env env, napi_value obj, SharedPtr<bool> env_alive) {
      if (env == nullptr || obj == nullptr) {
        return nullptr;
      }
      napi_valuetype obj_type = napi_undefined;
      if (napi_typeof(env, obj, &obj_type) != napi_ok || obj_type != napi_object) {
        return nullptr;
      }

      napi_value line_count_fn = nullptr;
      napi_value read_line_fn = nullptr;
      if (napi_get_named_property(env, obj, "lineCount", &line_count_fn) != napi_ok
          || napi_get_named_property(env, obj, "readLine", &read_line_fn) != napi_ok) {
        return nullptr;
      }
      napi_valuetype lc_type = napi_undefined;
      napi_valuetype rl_type = napi_undefined;
      if (napi_typeof(env, line_count_fn, &lc_type) != napi_ok || lc_type != napi_function
          || napi_typeof(env, read_line_fn, &rl_type) != napi_ok || rl_type != napi_function) {
        return nullptr;
      }

      napi_ref obj_ref = nullptr;
      napi_ref lc_ref = nullptr;
      napi_ref rl_ref = nullptr;
      if (napi_create_reference(env, obj, 1, &obj_ref) != napi_ok) {
        return nullptr;
      }
      if (napi_create_reference(env, line_count_fn, 1, &lc_ref) != napi_ok) {
        napi_delete_reference(env, obj_ref);
        return nullptr;
      }
      if (napi_create_reference(env, read_line_fn, 1, &rl_ref) != napi_ok) {
        napi_delete_reference(env, lc_ref);
        napi_delete_reference(env, obj_ref);
        return nullptr;
      }

      return SharedPtr<ArkLineSource>(
        new ArkLineSource(env, std::move(env_alive), obj_ref, lc_ref, rl_ref));
    }

    ~ArkLineSource() override {
      if (m_env_ != nullptr && m_env_alive_ && *m_env_alive_) {
        if (m_read_line_ref_ != nullptr) {
          napi_delete_reference(m_env_, m_read_line_ref_);
        }
        if (m_line_count_ref_ != nullptr) {
          napi_delete_reference(m_env_, m_line_count_ref_);
        }
        if (m_obj_ref_ != nullptr) {
          napi_delete_reference(m_env_, m_obj_ref_);
        }
      }
    }

    uint32_t lineCount() const override {
      if (m_env_ == nullptr || !m_env_alive_ || !*m_env_alive_) {
        return 0;
      }
      bool pending = false;
      if (napi_is_exception_pending(m_env_, &pending) == napi_ok && pending) {
        return 0;
      }

      NapiHandleScope scope(m_env_);
      napi_value obj = nullptr;
      napi_value fn = nullptr;
      if (napi_get_reference_value(m_env_, m_obj_ref_, &obj) != napi_ok
          || napi_get_reference_value(m_env_, m_line_count_ref_, &fn) != napi_ok
          || obj == nullptr || fn == nullptr) {
        return 0;
      }

      napi_value ret = nullptr;
      if (napi_call_function(m_env_, obj, fn, 0, nullptr, &ret) != napi_ok) {
        return 0;
      }
      return getNapiClampedUint32(m_env_, ret, 0);
    }

    bool readLine(uint32_t line, std::string_view& out_view, U8String& scratch) const override {
      if (m_env_ == nullptr || !m_env_alive_ || !*m_env_alive_) {
        return false;
      }
      bool pending = false;
      if (napi_is_exception_pending(m_env_, &pending) == napi_ok && pending) {
        return false;
      }

      NapiHandleScope scope(m_env_);
      napi_value obj = nullptr;
      napi_value fn = nullptr;
      if (napi_get_reference_value(m_env_, m_obj_ref_, &obj) != napi_ok
          || napi_get_reference_value(m_env_, m_read_line_ref_, &fn) != napi_ok
          || obj == nullptr || fn == nullptr) {
        return false;
      }

      napi_value arg = createNapiUint32(m_env_, line);
      napi_value ret = nullptr;
      if (napi_call_function(m_env_, obj, fn, 1, &arg, &ret) != napi_ok) {
        return false;
      }

      napi_valuetype ret_type = napi_undefined;
      if (napi_typeof(m_env_, ret, &ret_type) != napi_ok || ret_type != napi_string) {
        return false;
      }

      size_t len = 0;
      if (napi_get_value_string_utf8(m_env_, ret, nullptr, 0, &len) != napi_ok) {
        return false;
      }
      if (len == 0) {
        scratch.clear();
        out_view = std::string_view();
        return true;
      }

      scratch.resize(len + 1);
      size_t copied = 0;
      if (napi_get_value_string_utf8(m_env_, ret, scratch.data(), len + 1, &copied) != napi_ok) {
        scratch.clear();
        return false;
      }
      scratch.resize(copied);
      out_view = std::string_view(scratch.data(), scratch.size());
      return true;
    }

  private:
    ArkLineSource(napi_env env, SharedPtr<bool> env_alive, napi_ref obj_ref,
                  napi_ref line_count_ref, napi_ref read_line_ref)
      : m_env_(env), m_env_alive_(std::move(env_alive)), m_obj_ref_(obj_ref),
        m_line_count_ref_(line_count_ref), m_read_line_ref_(read_line_ref) {}

    napi_env m_env_ {nullptr};
    SharedPtr<bool> m_env_alive_;
    napi_ref m_obj_ref_ {nullptr};
    napi_ref m_line_count_ref_ {nullptr};
    napi_ref m_read_line_ref_ {nullptr};
  };

  bool isExceptionPending(napi_env env) {
    bool pending = false;
    return napi_is_exception_pending(env, &pending) == napi_ok && pending;
  }

  ColumnUnit toColumnUnit(int32_t raw) {
    switch (raw) {
    case 0: return ColumnUnit::UTF8_BYTES;
    case 1: return ColumnUnit::UTF8_CODEPOINTS;
    case 2:
    default: return ColumnUnit::UTF16_CODE_UNITS;
    }
  }

  HighlightMode toHighlightMode(int32_t raw) {
    return raw == 0 ? HighlightMode::EXACT : HighlightMode::APPROXIMATE;
  }

  AnalyzerConfig parseAnalyzerConfig(napi_env env, napi_value obj) {
    AnalyzerConfig cfg;
    if (isNullOrUndefined(env, obj)) {
      return cfg;
    }
    int32_t tab_size = getNamedInt32(env, obj, "tabSize", cfg.tab_size);
    cfg.tab_size = tab_size > 0 ? tab_size : 4;
    cfg.max_line_bytes = getNamedUint32(env, obj, "maxLineBytes", cfg.max_line_bytes);
    cfg.regex_retry_limit = getNamedUint64(env, obj, "regexRetryLimit", cfg.regex_retry_limit);
    cfg.approximate_lookback = getNamedUint32(env, obj, "approximateLookback", cfg.approximate_lookback);
    cfg.enable_indent_guides = getNamedBool(env, obj, "enableIndentGuides", cfg.enable_indent_guides);
    cfg.enable_bracket_pairs = getNamedBool(env, obj, "enableBracketPairs", cfg.enable_bracket_pairs);
    return cfg;
  }

  Budget parseBudget(napi_env env, napi_value obj, const Budget& default_budget = {}) {
    if (isNullOrUndefined(env, obj)) {
      return default_budget;
    }
    Budget budget;
    budget.max_lines = getNamedUint32(env, obj, "maxLines", 0);
    budget.max_bytes = getNamedUint32(env, obj, "maxBytes", 0);
    budget.max_microseconds = getNamedUint64(env, obj, "maxMicroseconds", 0);
    if (getNamedBool(env, obj, "cancelled", false)) {
      budget.cancel = &kAlwaysCancelled;
    }
    return budget;
  }

  void throwSyntaxCompileError(napi_env env, const SyntaxCompileError& error) {
    napi_value message = createNapiString(env, error.message());
    napi_value js_error = nullptr;
    napi_create_error(env, nullptr, message, &js_error);
    napi_set_named_property(env, js_error, "name", createNapiString(env, "SyntaxCompileError"));
    napi_set_named_property(env, js_error, "errorCode", createNapiInt32(env, error.code()));
    napi_throw(env, js_error);
  }

  /// Pack HighlightResult into a flat Int32Array:
  ///   Header (8): [start_line, total_line_count, exact_frontier_line, column_unit,
  ///                status, is_approximate, line_count, token_count]
  ///   Lines (line_count * 4): [token_offset, token_count, end_state, flags]
  ///   Tokens (token_count * 4): [start, length, style_id, flags]
  napi_value packHighlightResult(napi_env env, const HighlightResult& res) {
    const size_t line_count = res.lines.size();
    const size_t token_count = res.tokens.size();
    const size_t total_ints = 8 + line_count * 4 + token_count * 4;

    int32_t* p = nullptr;
    napi_value arr = nullptr;
    if (!createInt32TypedArray(env, total_ints, &p, &arr)) {
      return nullptr;
    }

    *p++ = static_cast<int32_t>(res.start_line);
    *p++ = static_cast<int32_t>(res.total_line_count);
    *p++ = static_cast<int32_t>(res.exact_frontier_line);
    *p++ = static_cast<int32_t>(res.column_unit);
    *p++ = static_cast<int32_t>(res.status);
    *p++ = res.is_approximate ? 1 : 0;
    *p++ = static_cast<int32_t>(line_count);
    *p++ = static_cast<int32_t>(token_count);

    for (const LineEntry& le : res.lines) {
      *p++ = static_cast<int32_t>(le.token_offset);
      *p++ = static_cast<int32_t>(le.token_count);
      *p++ = static_cast<int32_t>(le.end_state);
      *p++ = static_cast<int32_t>(le.flags);
    }
    for (const Token& tok : res.tokens) {
      *p++ = static_cast<int32_t>(tok.start);
      *p++ = static_cast<int32_t>(tok.length);
      *p++ = static_cast<int32_t>(tok.style_id);
      *p++ = static_cast<int32_t>(tok.flags);
    }
    return arr;
  }

  /// Pack single-line analysis result into an Int32Array:
  ///   Header (3): [end_state, flags, token_count]
  ///   Tokens (token_count * 4): [start, length, style_id, flags]
  napi_value packLineAnalyzeResult(napi_env env, const LineEntry& entry, const List<Token>& tokens) {
    const size_t token_count = tokens.size();
    const size_t total_ints = 3 + token_count * 4;

    int32_t* p = nullptr;
    napi_value arr = nullptr;
    if (!createInt32TypedArray(env, total_ints, &p, &arr)) {
      return nullptr;
    }

    *p++ = static_cast<int32_t>(entry.end_state);
    *p++ = static_cast<int32_t>(entry.flags);
    *p++ = static_cast<int32_t>(token_count);
    for (const Token& tok : tokens) {
      *p++ = static_cast<int32_t>(tok.start);
      *p++ = static_cast<int32_t>(tok.length);
      *p++ = static_cast<int32_t>(tok.style_id);
      *p++ = static_cast<int32_t>(tok.flags);
    }
    return arr;
  }

  /// Pack IndentGuideResult into an Int32Array following the c_sweetline.h binary layout:
  ///   Header (4): [guide_count, line_state_count, start_line, total_line_count]
  ///   Per guide: [column, start_line, end_line, nesting_level, scope_rule_id,
  ///               continues_before, continues_after, branch_count, (branch_line, branch_col) * branch_count]
  ///   Per line state (4): [nesting_level, scope_state, scope_column, indent_level]
  napi_value packIndentGuideResult(napi_env env, const IndentGuideResult& res) {
    size_t total_ints = 4;
    for (const IndentGuideLine& g : res.guide_lines) {
      total_ints += 8 + g.branches.size() * 2;
    }
    total_ints += res.line_states.size() * 4;

    int32_t* p = nullptr;
    napi_value arr = nullptr;
    if (!createInt32TypedArray(env, total_ints, &p, &arr)) {
      return nullptr;
    }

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
    return arr;
  }

  /// Pack BracketResult into an Int32Array following the c_sweetline.h binary layout:
  ///   Header (4): [start_line, total_line_count, visible_line_count, token_stride(8)]
  ///   Per visible line: [token_count, token_payload...]
  ///   Per token (8): [start_col, end_col, depth, kind, state, partner_line, partner_start_col, partner_end_col]
  napi_value packBracketResult(napi_env env, const BracketResult& res) {
    constexpr int32_t kTokenStride = 8;
    size_t total_ints = 4;
    for (const LineBrackets& lb : res.lines) {
      total_ints += 1 + lb.tokens.size() * static_cast<size_t>(kTokenStride);
    }

    int32_t* p = nullptr;
    napi_value arr = nullptr;
    if (!createInt32TypedArray(env, total_ints, &p, &arr)) {
      return nullptr;
    }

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
    return arr;
  }

  /// Pack a matched bracket pair as Int32Array(8):
  ///   [selfStartLine, selfStartCol, selfEndLine, selfEndCol,
  ///    partnerStartLine, partnerStartCol, partnerEndLine, partnerEndCol]
  napi_value packBracketMatch(napi_env env, const Range& self_range, const Range& partner_range) {
    int32_t* p = nullptr;
    napi_value arr = nullptr;
    if (!createInt32TypedArray(env, 8, &p, &arr)) {
      return nullptr;
    }
    *p++ = static_cast<int32_t>(self_range.start.line);
    *p++ = static_cast<int32_t>(self_range.start.column);
    *p++ = static_cast<int32_t>(self_range.end.line);
    *p++ = static_cast<int32_t>(self_range.end.column);
    *p++ = static_cast<int32_t>(partner_range.start.line);
    *p++ = static_cast<int32_t>(partner_range.start.column);
    *p++ = static_cast<int32_t>(partner_range.end.line);
    *p++ = static_cast<int32_t>(partner_range.end.column);
    return arr;
  }

  /// Pack EditResult as Int32Array(4): [converged, dirtyStartLine, dirtyLineCount, exactFrontierLine]
  napi_value packEditResult(napi_env env, const EditResult& res) {
    int32_t* p = nullptr;
    napi_value arr = nullptr;
    if (!createInt32TypedArray(env, 4, &p, &arr)) {
      return nullptr;
    }
    *p++ = res.converged ? 1 : 0;
    *p++ = static_cast<int32_t>(res.dirty_start_line);
    *p++ = static_cast<int32_t>(res.dirty_line_count);
    *p++ = static_cast<int32_t>(res.exact_frontier_line);
    return arr;
  }

  /// Pack AdvanceResult as Int32Array(6):
  ///   [status, exactFrontierLine, processedLines, hasStateChange, changedStartLine, changedLineCount]
  napi_value packAdvanceResult(napi_env env, const AdvanceResult& res) {
    int32_t* p = nullptr;
    napi_value arr = nullptr;
    if (!createInt32TypedArray(env, 6, &p, &arr)) {
      return nullptr;
    }
    *p++ = static_cast<int32_t>(res.status);
    *p++ = static_cast<int32_t>(res.exact_frontier_line);
    *p++ = static_cast<int32_t>(res.processed_lines);
    *p++ = res.has_state_change ? 1 : 0;
    *p++ = static_cast<int32_t>(res.changed_start_line);
    *p++ = static_cast<int32_t>(res.changed_line_count);
    return arr;
  }

  /// Pack StylePalette as { names: string[], styles: Int32Array([fg, bg, flags, ...]), hasInlineStyles: boolean }.
  napi_value packStylePalette(napi_env env, const StylePalette& pal) {
    napi_value obj = nullptr;
    napi_create_object(env, &obj);

    napi_value names = nullptr;
    napi_create_array_with_length(env, pal.names.size(), &names);
    for (size_t i = 0; i < pal.names.size(); ++i) {
      napi_set_element(env, names, static_cast<uint32_t>(i), createNapiString(env, pal.names[i]));
    }

    int32_t* style_data = nullptr;
    napi_value styles = nullptr;
    if (!createInt32TypedArray(env, pal.styles.size() * 3, &style_data, &styles)) {
      return nullptr;
    }
    for (const Style& st : pal.styles) {
      *style_data++ = st.foreground;
      *style_data++ = st.background;
      *style_data++ = static_cast<int32_t>(st.flags);
    }

    napi_set_named_property(env, obj, "names", names);
    napi_set_named_property(env, obj, "styles", styles);
    napi_set_named_property(env, obj, "hasInlineStyles", createNapiBool(env, pal.has_inline_styles));
    return obj;
  }

  template <typename T>
  napi_value createJsWrappedInstance(napi_env env, napi_ref ctor_ref, uint64_t magic, SharedPtr<T> ptr) {
    if (ctor_ref == nullptr || !ptr) {
      return getNapiNull(env);
    }
    napi_value ctor = nullptr;
    if (napi_get_reference_value(env, ctor_ref, &ctor) != napi_ok || ctor == nullptr) {
      return getNapiNull(env);
    }
    InternalWrapArg<T> arg {magic, std::move(ptr)};
    napi_value ext = nullptr;
    if (napi_create_external(env, &arg, nullptr, nullptr, &ext) != napi_ok) {
      return getNapiNull(env);
    }
    napi_value instance = nullptr;
    napi_status status = napi_new_instance(env, ctor, 1, &ext, &instance);
    arg.magic = 0;
    if (status != napi_ok) {
      return getNapiNull(env);
    }
    return instance;
  }

  napi_value createJsDocument(napi_env env, ModuleState* state, SharedPtr<Document> doc) {
    if (state == nullptr || !doc) {
      return getNapiNull(env);
    }
    return createJsWrappedInstance<Document>(env, state->document_ctor, kDocumentMagic, std::move(doc));
  }

  napi_value createJsAnalyzer(napi_env env, ModuleState* state, SharedPtr<Analyzer> analyzer) {
    if (state == nullptr || !analyzer) {
      return getNapiNull(env);
    }
    auto holder = makeSharedPtr<NativeAnalyzerHolder>();
    holder->analyzer = std::move(analyzer);
    return createJsWrappedInstance<NativeAnalyzerHolder>(env, state->analyzer_ctor, kAnalyzerMagic, std::move(holder));
  }

  napi_value createJsDocumentAnalyzer(napi_env env, ModuleState* state, SharedPtr<DocumentAnalyzer> doc_analyzer) {
    if (state == nullptr || !doc_analyzer) {
      return getNapiNull(env);
    }
    return createJsWrappedInstance<DocumentAnalyzer>(
      env, state->doc_analyzer_ctor, kDocumentAnalyzerMagic, std::move(doc_analyzer));
  }

  // Document N-API class bindings

  napi_value Document_Constructor(napi_env env, napi_callback_info info) {
    size_t argc = 2;
    napi_value args[2] = {nullptr, nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<Document> doc;
    if (argc == 1) {
      napi_valuetype type = napi_undefined;
      if (napi_typeof(env, args[0], &type) == napi_ok && type == napi_external) {
        void* raw = nullptr;
        if (napi_get_value_external(env, args[0], &raw) == napi_ok && raw != nullptr) {
          auto* wrap_arg = static_cast<InternalWrapArg<Document>*>(raw);
          if (wrap_arg->magic == kDocumentMagic && wrap_arg->ptr) {
            doc = std::move(wrap_arg->ptr);
          }
        }
      }
    }
    if (!doc) {
      U8String uri;
      U8String text;
      if (argc >= 1) {
        getNapiString(env, args[0], uri);
      }
      if (argc >= 2) {
        getNapiString(env, args[1], text);
      }
      doc = makeSharedPtr<Document>(std::move(uri), text);
    }

    auto* wrapper = new NativeWrapper<Document> {kDocumentMagic, std::move(doc)};
    if (napi_wrap(env, this_arg, wrapper, finalizeNativeWrapper<Document>, nullptr, nullptr) != napi_ok) {
      delete wrapper;
      napi_throw_error(env, nullptr, "Failed to wrap Document instance");
      return nullptr;
    }
    return this_arg;
  }

  napi_value Document_Uri(napi_env env, napi_callback_info info) {
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, nullptr, nullptr, &this_arg, nullptr);
    SharedPtr<Document> doc = unwrapNative<Document>(env, this_arg, kDocumentMagic);
    if (!doc) {
      return createNapiString(env, "");
    }
    return createNapiString(env, doc->uri());
  }

  napi_value Document_LineCount(napi_env env, napi_callback_info info) {
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, nullptr, nullptr, &this_arg, nullptr);
    SharedPtr<Document> doc = unwrapNative<Document>(env, this_arg, kDocumentMagic);
    return createNapiUint32(env, doc ? doc->lineCount() : 0);
  }

  napi_value Document_SetText(napi_env env, napi_callback_info info) {
    size_t argc = 1;
    napi_value args[1] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);
    SharedPtr<Document> doc = unwrapNative<Document>(env, this_arg, kDocumentMagic);
    if (doc && argc >= 1) {
      U8String text;
      if (getNapiString(env, args[0], text)) {
        doc->setText(text);
      }
    }
    return getNapiUndefined(env);
  }

  napi_value Document_GetText(napi_env env, napi_callback_info info) {
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, nullptr, nullptr, &this_arg, nullptr);
    SharedPtr<Document> doc = unwrapNative<Document>(env, this_arg, kDocumentMagic);
    if (!doc) {
      return createNapiString(env, "");
    }
    return createNapiString(env, doc->getText());
  }

  napi_value Document_LineText(napi_env env, napi_callback_info info) {
    size_t argc = 1;
    napi_value args[1] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);
    SharedPtr<Document> doc = unwrapNative<Document>(env, this_arg, kDocumentMagic);
    if (!doc || argc < 1) {
      return createNapiString(env, "");
    }
    uint32_t line = getNapiClampedUint32(env, args[0], 0);
    return createNapiString(env, doc->lineText(line));
  }

  napi_value Document_Patch(napi_env env, napi_callback_info info) {
    size_t argc = 6;
    napi_value args[6] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    int32_t* out_data = nullptr;
    napi_value result = nullptr;
    if (!createInt32TypedArray(env, 3, &out_data, &result)) {
      return nullptr;
    }
    out_data[0] = 0;
    out_data[1] = 0;
    out_data[2] = 0;

    SharedPtr<Document> doc = unwrapNative<Document>(env, this_arg, kDocumentMagic);
    if (!doc || argc < 5) {
      return result;
    }
    Range range;
    range.start.line = getNapiClampedUint32(env, args[0], 0);
    range.start.column = getNapiClampedUint32(env, args[1], 0);
    range.end.line = getNapiClampedUint32(env, args[2], 0);
    range.end.column = getNapiClampedUint32(env, args[3], 0);
    U8String new_text;
    getNapiString(env, args[4], new_text);
    ColumnUnit unit = argc >= 6
      ? toColumnUnit(getNapiInt32(env, args[5], static_cast<int32_t>(ColumnUnit::UTF16_CODE_UNITS)))
      : ColumnUnit::UTF16_CODE_UNITS;

    LineEdit edit = doc->patch(range, new_text, unit);
    out_data[0] = static_cast<int32_t>(edit.start_line);
    out_data[1] = static_cast<int32_t>(edit.old_end_line);
    out_data[2] = static_cast<int32_t>(edit.new_end_line);
    return result;
  }

  napi_value Document_Close(napi_env env, napi_callback_info info) {
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, nullptr, nullptr, &this_arg, nullptr);
    if (auto* wrapper = unwrapNativeWrapper<Document>(env, this_arg, kDocumentMagic)) {
      wrapper->ptr.reset();
    }
    return getNapiUndefined(env);
  }

  // Analyzer N-API class bindings

  napi_value Analyzer_Constructor(napi_env env, napi_callback_info info) {
    size_t argc = 1;
    napi_value args[1] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<NativeAnalyzerHolder> holder;
    if (argc == 1) {
      napi_valuetype type = napi_undefined;
      if (napi_typeof(env, args[0], &type) == napi_ok && type == napi_external) {
        void* raw = nullptr;
        if (napi_get_value_external(env, args[0], &raw) == napi_ok && raw != nullptr) {
          auto* wrap_arg = static_cast<InternalWrapArg<NativeAnalyzerHolder>*>(raw);
          if (wrap_arg->magic == kAnalyzerMagic && wrap_arg->ptr) {
            holder = std::move(wrap_arg->ptr);
          }
        }
      }
    }
    if (!holder) {
      napi_throw_type_error(env, nullptr, "Analyzer cannot be constructed directly; use Engine.createAnalyzer()");
      return nullptr;
    }

    auto* wrapper = new NativeWrapper<NativeAnalyzerHolder> {kAnalyzerMagic, std::move(holder)};
    if (napi_wrap(env, this_arg, wrapper, finalizeNativeWrapper<NativeAnalyzerHolder>, nullptr, nullptr) != napi_ok) {
      delete wrapper;
      napi_throw_error(env, nullptr, "Failed to wrap Analyzer instance");
      return nullptr;
    }
    return this_arg;
  }

  napi_value Analyzer_ApplyEdits(napi_env env, napi_callback_info info) {
    size_t argc = 2;
    napi_value args[2] = {nullptr, nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<NativeAnalyzerHolder> holder = unwrapNative<NativeAnalyzerHolder>(env, this_arg, kAnalyzerMagic);
    if (!holder || !holder->analyzer) {
      return packEditResult(env, EditResult {});
    }

    List<LineEdit> edits;
    if (argc >= 1 && !isNullOrUndefined(env, args[0])) {
      bool is_typed = false;
      bool is_arr = false;
      if (napi_is_typedarray(env, args[0], &is_typed) == napi_ok && is_typed) {
        napi_typedarray_type ta_type = napi_int32_array;
        size_t ta_len = 0;
        void* ta_data = nullptr;
        napi_value ta_ab = nullptr;
        size_t ta_offset = 0;
        if (napi_get_typedarray_info(env, args[0], &ta_type, &ta_len, &ta_data, &ta_ab, &ta_offset) == napi_ok
            && ta_type == napi_int32_array && ta_data != nullptr && ta_len >= 3) {
          const auto* ints = static_cast<const int32_t*>(ta_data);
          const size_t count = ta_len / 3;
          edits.reserve(count);
          for (size_t i = 0; i < count; ++i) {
            LineEdit e;
            e.start_line = ints[i * 3] > 0 ? static_cast<uint32_t>(ints[i * 3]) : 0;
            e.old_end_line = ints[i * 3 + 1] > 0 ? static_cast<uint32_t>(ints[i * 3 + 1]) : 0;
            e.new_end_line = ints[i * 3 + 2] > 0 ? static_cast<uint32_t>(ints[i * 3 + 2]) : 0;
            edits.push_back(e);
          }
        }
      } else if (napi_is_array(env, args[0], &is_arr) == napi_ok && is_arr) {
        uint32_t arr_len = 0;
        if (napi_get_array_length(env, args[0], &arr_len) == napi_ok && arr_len > 0) {
          edits.reserve(arr_len);
          for (uint32_t i = 0; i < arr_len; ++i) {
            napi_value elem = nullptr;
            if (napi_get_element(env, args[0], i, &elem) == napi_ok && !isNullOrUndefined(env, elem)) {
              LineEdit e;
              e.start_line = getNamedUint32(env, elem, "startLine", 0);
              e.old_end_line = getNamedUint32(env, elem, "oldEndLine", 0);
              e.new_end_line = getNamedUint32(env, elem, "newEndLine", 0);
              edits.push_back(e);
            }
          }
        }
      }
    }

    const Budget default_local_budget {16, 0, 150, nullptr};
    Budget local_budget = argc >= 2 ? parseBudget(env, args[1], default_local_budget) : default_local_budget;

    EditResult res = holder->analyzer->applyEdits(edits.data(), edits.size(), local_budget);
    if (isExceptionPending(env)) {
      return nullptr;
    }
    return packEditResult(env, res);
  }

  napi_value Analyzer_AdvanceHighlight(napi_env env, napi_callback_info info) {
    size_t argc = 2;
    napi_value args[2] = {nullptr, nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<NativeAnalyzerHolder> holder = unwrapNative<NativeAnalyzerHolder>(env, this_arg, kAnalyzerMagic);
    if (!holder || !holder->analyzer) {
      return packAdvanceResult(env, AdvanceResult {});
    }
    uint32_t target_line = argc >= 1 ? getNapiClampedUint32(env, args[0], 0) : 0;
    Budget budget = argc >= 2 ? parseBudget(env, args[1]) : Budget {};

    AdvanceResult res = holder->analyzer->advanceHighlight(target_line, budget);
    if (isExceptionPending(env)) {
      return nullptr;
    }
    return packAdvanceResult(env, res);
  }

  napi_value Analyzer_AdvanceStructure(napi_env env, napi_callback_info info) {
    size_t argc = 2;
    napi_value args[2] = {nullptr, nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<NativeAnalyzerHolder> holder = unwrapNative<NativeAnalyzerHolder>(env, this_arg, kAnalyzerMagic);
    if (!holder || !holder->analyzer) {
      return packAdvanceResult(env, AdvanceResult {});
    }
    uint32_t target_line = argc >= 1 ? getNapiClampedUint32(env, args[0], 0) : 0;
    Budget budget = argc >= 2 ? parseBudget(env, args[1]) : Budget {};

    AdvanceResult res = holder->analyzer->advanceStructure(target_line, budget);
    if (isExceptionPending(env)) {
      return nullptr;
    }
    return packAdvanceResult(env, res);
  }

  napi_value Analyzer_QueryHighlight(napi_env env, napi_callback_info info) {
    size_t argc = 5;
    napi_value args[5] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<NativeAnalyzerHolder> holder = unwrapNative<NativeAnalyzerHolder>(env, this_arg, kAnalyzerMagic);
    if (!holder || !holder->analyzer) {
      return packHighlightResult(env, HighlightResult {});
    }
    uint32_t start_line = argc >= 1 ? getNapiClampedUint32(env, args[0], 0) : 0;
    uint32_t line_count = argc >= 2 ? getNapiClampedUint32(env, args[1], 0) : 0;
    HighlightQueryOptions opts;
    opts.column_unit = argc >= 3
      ? toColumnUnit(getNapiInt32(env, args[2], static_cast<int32_t>(ColumnUnit::UTF16_CODE_UNITS)))
      : ColumnUnit::UTF16_CODE_UNITS;
    opts.mode = argc >= 4
      ? toHighlightMode(getNapiInt32(env, args[3], static_cast<int32_t>(HighlightMode::APPROXIMATE)))
      : HighlightMode::APPROXIMATE;
    if (argc >= 5) {
      opts.budget = parseBudget(env, args[4]);
    }

    holder->analyzer->queryHighlight(start_line, line_count, holder->highlight_scratch, opts);
    if (isExceptionPending(env)) {
      return nullptr;
    }
    return packHighlightResult(env, holder->highlight_scratch);
  }

  napi_value Analyzer_QueryIndentGuides(napi_env env, napi_callback_info info) {
    size_t argc = 3;
    napi_value args[3] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<NativeAnalyzerHolder> holder = unwrapNative<NativeAnalyzerHolder>(env, this_arg, kAnalyzerMagic);
    if (!holder || !holder->analyzer) {
      return packIndentGuideResult(env, IndentGuideResult {});
    }
    uint32_t start_line = argc >= 1 ? getNapiClampedUint32(env, args[0], 0) : 0;
    uint32_t line_count = argc >= 2 ? getNapiClampedUint32(env, args[1], 0) : 0;
    Budget budget = argc >= 3 ? parseBudget(env, args[2]) : Budget {};

    holder->analyzer->queryIndentGuides(start_line, line_count, holder->indent_scratch, budget);
    if (isExceptionPending(env)) {
      return nullptr;
    }
    return packIndentGuideResult(env, holder->indent_scratch);
  }

  napi_value Analyzer_QueryBracketPairs(napi_env env, napi_callback_info info) {
    size_t argc = 4;
    napi_value args[4] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<NativeAnalyzerHolder> holder = unwrapNative<NativeAnalyzerHolder>(env, this_arg, kAnalyzerMagic);
    if (!holder || !holder->analyzer) {
      return packBracketResult(env, BracketResult {});
    }
    uint32_t start_line = argc >= 1 ? getNapiClampedUint32(env, args[0], 0) : 0;
    uint32_t line_count = argc >= 2 ? getNapiClampedUint32(env, args[1], 0) : 0;
    ColumnUnit unit = argc >= 3
      ? toColumnUnit(getNapiInt32(env, args[2], static_cast<int32_t>(ColumnUnit::UTF16_CODE_UNITS)))
      : ColumnUnit::UTF16_CODE_UNITS;
    Budget budget = argc >= 4 ? parseBudget(env, args[3]) : Budget {};

    holder->analyzer->queryBracketPairs(start_line, line_count, holder->bracket_scratch, unit, budget);
    if (isExceptionPending(env)) {
      return nullptr;
    }
    return packBracketResult(env, holder->bracket_scratch);
  }

  napi_value Analyzer_FindMatchingBracket(napi_env env, napi_callback_info info) {
    size_t argc = 4;
    napi_value args[4] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<NativeAnalyzerHolder> holder = unwrapNative<NativeAnalyzerHolder>(env, this_arg, kAnalyzerMagic);
    if (!holder || !holder->analyzer || argc < 2) {
      return getNapiNull(env);
    }
    uint32_t line = getNapiClampedUint32(env, args[0], 0);
    uint32_t col = getNapiClampedUint32(env, args[1], 0);
    ColumnUnit unit = argc >= 3
      ? toColumnUnit(getNapiInt32(env, args[2], static_cast<int32_t>(ColumnUnit::UTF16_CODE_UNITS)))
      : ColumnUnit::UTF16_CODE_UNITS;
    Budget budget = argc >= 4 ? parseBudget(env, args[3]) : Budget {};

    Range self_range;
    Range partner_range;
    bool found = holder->analyzer->findMatchingBracket(line, col, self_range, partner_range, unit, budget);
    if (isExceptionPending(env)) {
      return nullptr;
    }
    if (!found) {
      return getNapiNull(env);
    }
    return packBracketMatch(env, self_range, partner_range);
  }

  napi_value Analyzer_HighlightFrontier(napi_env env, napi_callback_info info) {
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, nullptr, nullptr, &this_arg, nullptr);
    SharedPtr<NativeAnalyzerHolder> holder = unwrapNative<NativeAnalyzerHolder>(env, this_arg, kAnalyzerMagic);
    return createNapiUint32(env, (holder && holder->analyzer) ? holder->analyzer->highlightFrontier() : 0);
  }

  napi_value Analyzer_StructureFrontier(napi_env env, napi_callback_info info) {
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, nullptr, nullptr, &this_arg, nullptr);
    SharedPtr<NativeAnalyzerHolder> holder = unwrapNative<NativeAnalyzerHolder>(env, this_arg, kAnalyzerMagic);
    return createNapiUint32(env, (holder && holder->analyzer) ? holder->analyzer->structureFrontier() : 0);
  }

  napi_value Analyzer_Close(napi_env env, napi_callback_info info) {
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, nullptr, nullptr, &this_arg, nullptr);
    if (auto* wrapper = unwrapNativeWrapper<NativeAnalyzerHolder>(env, this_arg, kAnalyzerMagic)) {
      wrapper->ptr.reset();
    }
    return getNapiUndefined(env);
  }

  // DocumentAnalyzer N-API class bindings

  napi_value DocumentAnalyzer_Constructor(napi_env env, napi_callback_info info) {
    size_t argc = 1;
    napi_value args[1] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<DocumentAnalyzer> doc_analyzer;
    if (argc == 1) {
      napi_valuetype type = napi_undefined;
      if (napi_typeof(env, args[0], &type) == napi_ok && type == napi_external) {
        void* raw = nullptr;
        if (napi_get_value_external(env, args[0], &raw) == napi_ok && raw != nullptr) {
          auto* wrap_arg = static_cast<InternalWrapArg<DocumentAnalyzer>*>(raw);
          if (wrap_arg->magic == kDocumentAnalyzerMagic && wrap_arg->ptr) {
            doc_analyzer = std::move(wrap_arg->ptr);
          }
        }
      }
    }
    if (!doc_analyzer) {
      napi_throw_type_error(
        env, nullptr, "DocumentAnalyzer cannot be constructed directly; use Engine.createDocumentAnalyzer()");
      return nullptr;
    }

    auto* wrapper = new NativeWrapper<DocumentAnalyzer> {kDocumentAnalyzerMagic, std::move(doc_analyzer)};
    if (napi_wrap(env, this_arg, wrapper, finalizeNativeWrapper<DocumentAnalyzer>, nullptr, nullptr) != napi_ok) {
      delete wrapper;
      napi_throw_error(env, nullptr, "Failed to wrap DocumentAnalyzer instance");
      return nullptr;
    }
    return this_arg;
  }

  napi_value DocumentAnalyzer_Analyze(napi_env env, napi_callback_info info) {
    size_t argc = 1;
    napi_value args[1] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<DocumentAnalyzer> da = unwrapNative<DocumentAnalyzer>(env, this_arg, kDocumentAnalyzerMagic);
    if (!da) {
      return packHighlightResult(env, HighlightResult {});
    }
    ColumnUnit unit = argc >= 1
      ? toColumnUnit(getNapiInt32(env, args[0], static_cast<int32_t>(ColumnUnit::UTF16_CODE_UNITS)))
      : ColumnUnit::UTF16_CODE_UNITS;
    HighlightResult res = da->analyze(unit);
    return packHighlightResult(env, res);
  }

  napi_value DocumentAnalyzer_AnalyzeRange(napi_env env, napi_callback_info info) {
    size_t argc = 4;
    napi_value args[4] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<DocumentAnalyzer> da = unwrapNative<DocumentAnalyzer>(env, this_arg, kDocumentAnalyzerMagic);
    if (!da) {
      return packHighlightResult(env, HighlightResult {});
    }
    LineRange range;
    range.start_line = argc >= 1 ? getNapiClampedUint32(env, args[0], 0) : 0;
    range.line_count = argc >= 2 ? getNapiClampedUint32(env, args[1], 0) : 0;
    ColumnUnit unit = argc >= 3
      ? toColumnUnit(getNapiInt32(env, args[2], static_cast<int32_t>(ColumnUnit::UTF16_CODE_UNITS)))
      : ColumnUnit::UTF16_CODE_UNITS;
    HighlightMode mode = argc >= 4
      ? toHighlightMode(getNapiInt32(env, args[3], static_cast<int32_t>(HighlightMode::EXACT)))
      : HighlightMode::EXACT;
    HighlightResult res = da->analyzeRange(range, unit, mode);
    return packHighlightResult(env, res);
  }

  napi_value DocumentAnalyzer_PatchAndAnalyze(napi_env env, napi_callback_info info) {
    size_t argc = 6;
    napi_value args[6] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<DocumentAnalyzer> da = unwrapNative<DocumentAnalyzer>(env, this_arg, kDocumentAnalyzerMagic);
    if (!da || argc < 5) {
      return packHighlightResult(env, HighlightResult {});
    }
    Range range;
    range.start.line = getNapiClampedUint32(env, args[0], 0);
    range.start.column = getNapiClampedUint32(env, args[1], 0);
    range.end.line = getNapiClampedUint32(env, args[2], 0);
    range.end.column = getNapiClampedUint32(env, args[3], 0);
    U8String new_text;
    getNapiString(env, args[4], new_text);
    ColumnUnit unit = argc >= 6
      ? toColumnUnit(getNapiInt32(env, args[5], static_cast<int32_t>(ColumnUnit::UTF16_CODE_UNITS)))
      : ColumnUnit::UTF16_CODE_UNITS;

    HighlightResult res = da->patchAndAnalyze(range, new_text, unit);
    return packHighlightResult(env, res);
  }

  napi_value DocumentAnalyzer_PatchAndAnalyzeRange(napi_env env, napi_callback_info info) {
    size_t argc = 8;
    napi_value args[8] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<DocumentAnalyzer> da = unwrapNative<DocumentAnalyzer>(env, this_arg, kDocumentAnalyzerMagic);
    if (!da || argc < 7) {
      return packHighlightResult(env, HighlightResult {});
    }
    Range range;
    range.start.line = getNapiClampedUint32(env, args[0], 0);
    range.start.column = getNapiClampedUint32(env, args[1], 0);
    range.end.line = getNapiClampedUint32(env, args[2], 0);
    range.end.column = getNapiClampedUint32(env, args[3], 0);
    U8String new_text;
    getNapiString(env, args[4], new_text);
    LineRange visible_range;
    visible_range.start_line = getNapiClampedUint32(env, args[5], 0);
    visible_range.line_count = getNapiClampedUint32(env, args[6], 0);
    ColumnUnit unit = argc >= 8
      ? toColumnUnit(getNapiInt32(env, args[7], static_cast<int32_t>(ColumnUnit::UTF16_CODE_UNITS)))
      : ColumnUnit::UTF16_CODE_UNITS;

    HighlightResult res = da->patchAndAnalyzeRange(range, new_text, visible_range, unit);
    return packHighlightResult(env, res);
  }

  napi_value DocumentAnalyzer_AnalyzeIndentGuides(napi_env env, napi_callback_info info) {
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, nullptr, nullptr, &this_arg, nullptr);
    SharedPtr<DocumentAnalyzer> da = unwrapNative<DocumentAnalyzer>(env, this_arg, kDocumentAnalyzerMagic);
    if (!da) {
      return packIndentGuideResult(env, IndentGuideResult {});
    }
    return packIndentGuideResult(env, da->analyzeIndentGuides());
  }

  napi_value DocumentAnalyzer_AnalyzeIndentGuidesRange(napi_env env, napi_callback_info info) {
    size_t argc = 2;
    napi_value args[2] = {nullptr, nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<DocumentAnalyzer> da = unwrapNative<DocumentAnalyzer>(env, this_arg, kDocumentAnalyzerMagic);
    if (!da) {
      return packIndentGuideResult(env, IndentGuideResult {});
    }
    LineRange range;
    range.start_line = argc >= 1 ? getNapiClampedUint32(env, args[0], 0) : 0;
    range.line_count = argc >= 2 ? getNapiClampedUint32(env, args[1], 0) : 0;
    return packIndentGuideResult(env, da->analyzeIndentGuides(range));
  }

  napi_value DocumentAnalyzer_AnalyzeBracketPairs(napi_env env, napi_callback_info info) {
    size_t argc = 1;
    napi_value args[1] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<DocumentAnalyzer> da = unwrapNative<DocumentAnalyzer>(env, this_arg, kDocumentAnalyzerMagic);
    if (!da) {
      return packBracketResult(env, BracketResult {});
    }
    ColumnUnit unit = argc >= 1
      ? toColumnUnit(getNapiInt32(env, args[0], static_cast<int32_t>(ColumnUnit::UTF16_CODE_UNITS)))
      : ColumnUnit::UTF16_CODE_UNITS;
    return packBracketResult(env, da->analyzeBracketPairs(unit));
  }

  napi_value DocumentAnalyzer_AnalyzeBracketPairsRange(napi_env env, napi_callback_info info) {
    size_t argc = 4;
    napi_value args[4] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<DocumentAnalyzer> da = unwrapNative<DocumentAnalyzer>(env, this_arg, kDocumentAnalyzerMagic);
    if (!da) {
      return packBracketResult(env, BracketResult {});
    }
    LineRange range;
    range.start_line = argc >= 1 ? getNapiClampedUint32(env, args[0], 0) : 0;
    range.line_count = argc >= 2 ? getNapiClampedUint32(env, args[1], 0) : 0;
    ColumnUnit unit = argc >= 3
      ? toColumnUnit(getNapiInt32(env, args[2], static_cast<int32_t>(ColumnUnit::UTF16_CODE_UNITS)))
      : ColumnUnit::UTF16_CODE_UNITS;
    Budget budget = argc >= 4 ? parseBudget(env, args[3]) : Budget {};
    return packBracketResult(env, da->analyzeBracketPairs(range, unit, budget));
  }

  napi_value DocumentAnalyzer_FindMatchingBracket(napi_env env, napi_callback_info info) {
    size_t argc = 3;
    napi_value args[3] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<DocumentAnalyzer> da = unwrapNative<DocumentAnalyzer>(env, this_arg, kDocumentAnalyzerMagic);
    if (!da || argc < 2) {
      return getNapiNull(env);
    }
    uint32_t line = getNapiClampedUint32(env, args[0], 0);
    uint32_t col = getNapiClampedUint32(env, args[1], 0);
    ColumnUnit unit = argc >= 3
      ? toColumnUnit(getNapiInt32(env, args[2], static_cast<int32_t>(ColumnUnit::UTF16_CODE_UNITS)))
      : ColumnUnit::UTF16_CODE_UNITS;

    Range self_range;
    Range partner_range;
    if (!da->findMatchingBracket(line, col, self_range, partner_range, unit)) {
      return getNapiNull(env);
    }
    return packBracketMatch(env, self_range, partner_range);
  }

  napi_value DocumentAnalyzer_Document(napi_env env, napi_callback_info info) {
    napi_value this_arg = nullptr;
    void* data = nullptr;
    napi_get_cb_info(env, info, nullptr, nullptr, &this_arg, &data);
    SharedPtr<DocumentAnalyzer> da = unwrapNative<DocumentAnalyzer>(env, this_arg, kDocumentAnalyzerMagic);
    auto* state = static_cast<ModuleState*>(data);
    if (!da || state == nullptr) {
      return getNapiNull(env);
    }
    return createJsDocument(env, state, da->documentPtr());
  }

  napi_value DocumentAnalyzer_Core(napi_env env, napi_callback_info info) {
    napi_value this_arg = nullptr;
    void* data = nullptr;
    napi_get_cb_info(env, info, nullptr, nullptr, &this_arg, &data);
    SharedPtr<DocumentAnalyzer> da = unwrapNative<DocumentAnalyzer>(env, this_arg, kDocumentAnalyzerMagic);
    auto* state = static_cast<ModuleState*>(data);
    if (!da || state == nullptr) {
      return getNapiNull(env);
    }
    // Aliasing SharedPtr keeps DocumentAnalyzer alive for as long as the core Analyzer handle lives.
    SharedPtr<Analyzer> core_ptr(da, &da->core());
    return createJsAnalyzer(env, state, std::move(core_ptr));
  }

  napi_value DocumentAnalyzer_Close(napi_env env, napi_callback_info info) {
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, nullptr, nullptr, &this_arg, nullptr);
    if (auto* wrapper = unwrapNativeWrapper<DocumentAnalyzer>(env, this_arg, kDocumentAnalyzerMagic)) {
      wrapper->ptr.reset();
    }
    return getNapiUndefined(env);
  }

  // Engine N-API class bindings

  napi_value Engine_Constructor(napi_env env, napi_callback_info info) {
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, nullptr, nullptr, &this_arg, nullptr);

    auto* wrapper = new NativeWrapper<Engine> {kEngineMagic, makeSharedPtr<Engine>()};
    if (napi_wrap(env, this_arg, wrapper, finalizeNativeWrapper<Engine>, nullptr, nullptr) != napi_ok) {
      delete wrapper;
      napi_throw_error(env, nullptr, "Failed to wrap Engine instance");
      return nullptr;
    }
    return this_arg;
  }

  napi_value Engine_DefineMacro(napi_env env, napi_callback_info info) {
    size_t argc = 1;
    napi_value args[1] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<Engine> engine = unwrapNative<Engine>(env, this_arg, kEngineMagic);
    U8String name;
    if (engine && argc >= 1 && getNapiString(env, args[0], name)) {
      engine->defineMacro(name);
    }
    return getNapiUndefined(env);
  }

  napi_value Engine_UndefineMacro(napi_env env, napi_callback_info info) {
    size_t argc = 1;
    napi_value args[1] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<Engine> engine = unwrapNative<Engine>(env, this_arg, kEngineMagic);
    U8String name;
    if (engine && argc >= 1 && getNapiString(env, args[0], name)) {
      engine->undefineMacro(name);
    }
    return getNapiUndefined(env);
  }

  napi_value Engine_IsMacroDefined(napi_env env, napi_callback_info info) {
    size_t argc = 1;
    napi_value args[1] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<Engine> engine = unwrapNative<Engine>(env, this_arg, kEngineMagic);
    U8String name;
    if (!engine || argc < 1 || !getNapiString(env, args[0], name)) {
      return createNapiBool(env, false);
    }
    return createNapiBool(env, engine->isMacroDefined(name));
  }

  napi_value Engine_RegisterStyle(napi_env env, napi_callback_info info) {
    size_t argc = 2;
    napi_value args[2] = {nullptr, nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<Engine> engine = unwrapNative<Engine>(env, this_arg, kEngineMagic);
    U8String name;
    if (engine && argc >= 2 && getNapiString(env, args[0], name)) {
      int32_t style_id = getNapiInt32(env, args[1], 0);
      engine->registerStyle(name, style_id);
    }
    return getNapiUndefined(env);
  }

  napi_value Engine_StyleName(napi_env env, napi_callback_info info) {
    size_t argc = 1;
    napi_value args[1] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<Engine> engine = unwrapNative<Engine>(env, this_arg, kEngineMagic);
    if (!engine || argc < 1) {
      return createNapiString(env, "default");
    }
    int32_t style_id = getNapiInt32(env, args[0], 0);
    return createNapiString(env, engine->styleName(style_id));
  }

  napi_value Engine_CompileJson(napi_env env, napi_callback_info info) {
    size_t argc = 2;
    napi_value args[2] = {nullptr, nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<Engine> engine = unwrapNative<Engine>(env, this_arg, kEngineMagic);
    U8String json;
    if (!engine || argc < 1 || !getNapiString(env, args[0], json)) {
      return createNapiString(env, "");
    }
    bool inline_style = argc >= 2 ? getNapiBool(env, args[1], false) : false;
    try {
      SharedPtr<const Syntax> syn = engine->compileJson(json, inline_style);
      return createNapiString(env, syn ? syn->name() : "");
    } catch (const SyntaxCompileError& error) {
      throwSyntaxCompileError(env, error);
      return nullptr;
    }
  }

  napi_value Engine_CompileFile(napi_env env, napi_callback_info info) {
    size_t argc = 2;
    napi_value args[2] = {nullptr, nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<Engine> engine = unwrapNative<Engine>(env, this_arg, kEngineMagic);
    U8String path;
    if (!engine || argc < 1 || !getNapiString(env, args[0], path)) {
      return createNapiString(env, "");
    }
    bool inline_style = argc >= 2 ? getNapiBool(env, args[1], false) : false;
    try {
      SharedPtr<const Syntax> syn = engine->compileFile(path, inline_style);
      return createNapiString(env, syn ? syn->name() : "");
    } catch (const SyntaxCompileError& error) {
      throwSyntaxCompileError(env, error);
      return nullptr;
    }
  }

  napi_value Engine_GetPalette(napi_env env, napi_callback_info info) {
    size_t argc = 1;
    napi_value args[1] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<Engine> engine = unwrapNative<Engine>(env, this_arg, kEngineMagic);
    U8String syntax_name;
    if (!engine || argc < 1 || !getNapiString(env, args[0], syntax_name)) {
      return getNapiNull(env);
    }
    SharedPtr<const Syntax> syn = engine->findSyntaxByName(syntax_name);
    if (!syn) {
      return getNapiNull(env);
    }
    return packStylePalette(env, syn->palette());
  }

  napi_value Engine_HighlightText(napi_env env, napi_callback_info info) {
    size_t argc = 3;
    napi_value args[3] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<Engine> engine = unwrapNative<Engine>(env, this_arg, kEngineMagic);
    U8String syntax_or_file;
    U8String text;
    if (!engine || argc < 2 || !getNapiString(env, args[0], syntax_or_file) || !getNapiString(env, args[1], text)) {
      return packHighlightResult(env, HighlightResult {});
    }
    ColumnUnit unit = argc >= 3
      ? toColumnUnit(getNapiInt32(env, args[2], static_cast<int32_t>(ColumnUnit::UTF16_CODE_UNITS)))
      : ColumnUnit::UTF16_CODE_UNITS;
    HighlightResult res = engine->highlightText(syntax_or_file, text, unit);
    return packHighlightResult(env, res);
  }

  napi_value Engine_AnalyzeLine(napi_env env, napi_callback_info info) {
    size_t argc = 4;
    napi_value args[4] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<Engine> engine = unwrapNative<Engine>(env, this_arg, kEngineMagic);
    U8String syntax_or_file;
    U8String line_text;
    List<Token> tokens;
    if (!engine || argc < 2 || !getNapiString(env, args[0], syntax_or_file) || !getNapiString(env, args[1], line_text)) {
      return packLineAnalyzeResult(env, LineEntry {}, tokens);
    }
    uint32_t start_state = argc >= 3 ? getNapiClampedUint32(env, args[2], 0) : 0;
    ColumnUnit unit = argc >= 4
      ? toColumnUnit(getNapiInt32(env, args[3], static_cast<int32_t>(ColumnUnit::UTF16_CODE_UNITS)))
      : ColumnUnit::UTF16_CODE_UNITS;

    LineEntry entry = engine->analyzeLine(syntax_or_file, line_text, start_state, tokens, unit);
    return packLineAnalyzeResult(env, entry, tokens);
  }

  napi_value Engine_AnalyzeIndentGuides(napi_env env, napi_callback_info info) {
    size_t argc = 3;
    napi_value args[3] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<Engine> engine = unwrapNative<Engine>(env, this_arg, kEngineMagic);
    U8String syntax_or_file;
    U8String text;
    if (!engine || argc < 2 || !getNapiString(env, args[0], syntax_or_file) || !getNapiString(env, args[1], text)) {
      return packIndentGuideResult(env, IndentGuideResult {});
    }
    AnalyzerConfig cfg;
    if (argc >= 3) {
      int32_t tab_size = getNapiInt32(env, args[2], 4);
      cfg.tab_size = tab_size > 0 ? tab_size : 4;
    }
    return packIndentGuideResult(env, engine->analyzeIndentGuides(syntax_or_file, text, cfg));
  }

  napi_value Engine_AnalyzeBracketPairs(napi_env env, napi_callback_info info) {
    size_t argc = 3;
    napi_value args[3] = {nullptr};
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, nullptr);

    SharedPtr<Engine> engine = unwrapNative<Engine>(env, this_arg, kEngineMagic);
    U8String syntax_or_file;
    U8String text;
    if (!engine || argc < 2 || !getNapiString(env, args[0], syntax_or_file) || !getNapiString(env, args[1], text)) {
      return packBracketResult(env, BracketResult {});
    }
    ColumnUnit unit = argc >= 3
      ? toColumnUnit(getNapiInt32(env, args[2], static_cast<int32_t>(ColumnUnit::UTF16_CODE_UNITS)))
      : ColumnUnit::UTF16_CODE_UNITS;
    return packBracketResult(env, engine->analyzeBracketPairs(syntax_or_file, text, unit));
  }

  napi_value createAnalyzerImpl(napi_env env, napi_callback_info info, bool by_syntax_name) {
    size_t argc = 3;
    napi_value args[3] = {nullptr};
    napi_value this_arg = nullptr;
    void* data = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, &data);

    SharedPtr<Engine> engine = unwrapNative<Engine>(env, this_arg, kEngineMagic);
    auto* state = static_cast<ModuleState*>(data);
    U8String route_key;
    if (!engine || state == nullptr || argc < 2 || !getNapiString(env, args[0], route_key)) {
      return getNapiNull(env);
    }

    SharedPtr<ArkLineSource> source = ArkLineSource::create(env, args[1], state->env_alive);
    if (!source) {
      napi_throw_type_error(env, nullptr, "lineSource must implement lineCount() and readLine(line)");
      return nullptr;
    }

    AnalyzerConfig cfg = argc >= 3 ? parseAnalyzerConfig(env, args[2]) : AnalyzerConfig {};
    UniquePtr<Analyzer> analyzer = by_syntax_name
      ? engine->createAnalyzerByName(route_key, std::move(source), cfg)
      : engine->createAnalyzerByFileName(route_key, std::move(source), cfg);
    if (isExceptionPending(env)) {
      return nullptr;
    }
    if (!analyzer) {
      return getNapiNull(env);
    }
    return createJsAnalyzer(env, state, SharedPtr<Analyzer>(std::move(analyzer)));
  }

  napi_value Engine_CreateAnalyzer(napi_env env, napi_callback_info info) {
    return createAnalyzerImpl(env, info, false);
  }

  napi_value Engine_CreateAnalyzerBySyntax(napi_env env, napi_callback_info info) {
    return createAnalyzerImpl(env, info, true);
  }

  napi_value Engine_CreateDocumentAnalyzer(napi_env env, napi_callback_info info) {
    size_t argc = 3;
    napi_value args[3] = {nullptr};
    napi_value this_arg = nullptr;
    void* data = nullptr;
    napi_get_cb_info(env, info, &argc, args, &this_arg, &data);

    SharedPtr<Engine> engine = unwrapNative<Engine>(env, this_arg, kEngineMagic);
    auto* state = static_cast<ModuleState*>(data);
    if (!engine || state == nullptr || argc < 1) {
      return getNapiNull(env);
    }
    SharedPtr<Document> doc = unwrapNative<Document>(env, args[0], kDocumentMagic);
    if (!doc) {
      return getNapiNull(env);
    }

    U8String syntax_or_file;
    bool has_syntax_arg = false;
    napi_value config_val = nullptr;
    if (argc >= 2 && !isNullOrUndefined(env, args[1])) {
      napi_valuetype arg1_type = napi_undefined;
      if (napi_typeof(env, args[1], &arg1_type) == napi_ok && arg1_type == napi_string) {
        has_syntax_arg = getNapiString(env, args[1], syntax_or_file) && !syntax_or_file.empty();
        if (argc >= 3) {
          config_val = args[2];
        }
      } else if (argc == 2 && arg1_type == napi_object) {
        config_val = args[1];
      } else if (argc >= 3) {
        config_val = args[2];
      }
    } else if (argc >= 3) {
      config_val = args[2];
    }

    AnalyzerConfig cfg = parseAnalyzerConfig(env, config_val);
    SharedPtr<DocumentAnalyzer> doc_analyzer;
    if (has_syntax_arg) {
      SharedPtr<const Syntax> syn = engine->findSyntaxByName(syntax_or_file);
      if (!syn) {
        syn = engine->findSyntaxByFileName(syntax_or_file);
      }
      if (syn) {
        doc_analyzer = makeSharedPtr<DocumentAnalyzer>(std::move(syn), std::move(doc), cfg);
      }
    } else {
      UniquePtr<DocumentAnalyzer> created = engine->createDocumentAnalyzer(std::move(doc), cfg);
      if (created) {
        doc_analyzer = SharedPtr<DocumentAnalyzer>(std::move(created));
      }
    }

    if (!doc_analyzer) {
      return getNapiNull(env);
    }
    return createJsDocumentAnalyzer(env, state, std::move(doc_analyzer));
  }

  napi_value Engine_Close(napi_env env, napi_callback_info info) {
    napi_value this_arg = nullptr;
    napi_get_cb_info(env, info, nullptr, nullptr, &this_arg, nullptr);
    if (auto* wrapper = unwrapNativeWrapper<Engine>(env, this_arg, kEngineMagic)) {
      wrapper->ptr.reset();
    }
    return getNapiUndefined(env);
  }

  napi_value Init(napi_env env, napi_value exports) {
    auto* state = new ModuleState();
    state->env = env;
    state->env_alive = makeSharedPtr<bool>(true);
    napi_add_env_cleanup_hook(env, cleanupModuleState, state);

    napi_property_descriptor doc_props[] = {
      {"uri", nullptr, Document_Uri, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"lineCount", nullptr, Document_LineCount, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"setText", nullptr, Document_SetText, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"getText", nullptr, Document_GetText, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"lineText", nullptr, Document_LineText, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"patch", nullptr, Document_Patch, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"close", nullptr, Document_Close, nullptr, nullptr, nullptr, napi_default, nullptr},
    };
    napi_value doc_ctor = nullptr;
    napi_define_class(env, "Document", NAPI_AUTO_LENGTH, Document_Constructor, nullptr,
                      sizeof(doc_props) / sizeof(doc_props[0]), doc_props, &doc_ctor);
    napi_create_reference(env, doc_ctor, 1, &state->document_ctor);

    napi_property_descriptor analyzer_props[] = {
      {"applyEdits", nullptr, Analyzer_ApplyEdits, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"advanceHighlight", nullptr, Analyzer_AdvanceHighlight, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"advanceStructure", nullptr, Analyzer_AdvanceStructure, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"queryHighlight", nullptr, Analyzer_QueryHighlight, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"queryIndentGuides", nullptr, Analyzer_QueryIndentGuides, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"queryBracketPairs", nullptr, Analyzer_QueryBracketPairs, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"findMatchingBracket", nullptr, Analyzer_FindMatchingBracket, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"highlightFrontier", nullptr, Analyzer_HighlightFrontier, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"structureFrontier", nullptr, Analyzer_StructureFrontier, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"close", nullptr, Analyzer_Close, nullptr, nullptr, nullptr, napi_default, nullptr},
    };
    napi_value analyzer_ctor = nullptr;
    napi_define_class(env, "Analyzer", NAPI_AUTO_LENGTH, Analyzer_Constructor, nullptr,
                      sizeof(analyzer_props) / sizeof(analyzer_props[0]), analyzer_props, &analyzer_ctor);
    napi_create_reference(env, analyzer_ctor, 1, &state->analyzer_ctor);

    napi_property_descriptor doc_analyzer_props[] = {
      {"analyze", nullptr, DocumentAnalyzer_Analyze, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"analyzeRange", nullptr, DocumentAnalyzer_AnalyzeRange, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"patchAndAnalyze", nullptr, DocumentAnalyzer_PatchAndAnalyze, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"patchAndAnalyzeRange", nullptr, DocumentAnalyzer_PatchAndAnalyzeRange, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"analyzeIndentGuides", nullptr, DocumentAnalyzer_AnalyzeIndentGuides, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"analyzeIndentGuidesRange", nullptr, DocumentAnalyzer_AnalyzeIndentGuidesRange, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"analyzeBracketPairs", nullptr, DocumentAnalyzer_AnalyzeBracketPairs, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"analyzeBracketPairsRange", nullptr, DocumentAnalyzer_AnalyzeBracketPairsRange, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"findMatchingBracket", nullptr, DocumentAnalyzer_FindMatchingBracket, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"document", nullptr, DocumentAnalyzer_Document, nullptr, nullptr, nullptr, napi_default, state},
      {"core", nullptr, DocumentAnalyzer_Core, nullptr, nullptr, nullptr, napi_default, state},
      {"close", nullptr, DocumentAnalyzer_Close, nullptr, nullptr, nullptr, napi_default, nullptr},
    };
    napi_value doc_analyzer_ctor = nullptr;
    napi_define_class(env, "DocumentAnalyzer", NAPI_AUTO_LENGTH, DocumentAnalyzer_Constructor, nullptr,
                      sizeof(doc_analyzer_props) / sizeof(doc_analyzer_props[0]), doc_analyzer_props,
                      &doc_analyzer_ctor);
    napi_create_reference(env, doc_analyzer_ctor, 1, &state->doc_analyzer_ctor);

    napi_property_descriptor engine_props[] = {
      {"defineMacro", nullptr, Engine_DefineMacro, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"undefineMacro", nullptr, Engine_UndefineMacro, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"isMacroDefined", nullptr, Engine_IsMacroDefined, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"registerStyle", nullptr, Engine_RegisterStyle, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"styleName", nullptr, Engine_StyleName, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"compileJson", nullptr, Engine_CompileJson, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"compileFile", nullptr, Engine_CompileFile, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"getPalette", nullptr, Engine_GetPalette, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"highlightText", nullptr, Engine_HighlightText, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"analyzeLine", nullptr, Engine_AnalyzeLine, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"analyzeIndentGuides", nullptr, Engine_AnalyzeIndentGuides, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"analyzeBracketPairs", nullptr, Engine_AnalyzeBracketPairs, nullptr, nullptr, nullptr, napi_default, nullptr},
      {"createAnalyzer", nullptr, Engine_CreateAnalyzer, nullptr, nullptr, nullptr, napi_default, state},
      {"createAnalyzerBySyntax", nullptr, Engine_CreateAnalyzerBySyntax, nullptr, nullptr, nullptr, napi_default, state},
      {"createDocumentAnalyzer", nullptr, Engine_CreateDocumentAnalyzer, nullptr, nullptr, nullptr, napi_default, state},
      {"close", nullptr, Engine_Close, nullptr, nullptr, nullptr, napi_default, nullptr},
    };
    napi_value engine_ctor = nullptr;
    napi_define_class(env, "Engine", NAPI_AUTO_LENGTH, Engine_Constructor, nullptr,
                      sizeof(engine_props) / sizeof(engine_props[0]), engine_props, &engine_ctor);

    napi_property_descriptor module_exports[] = {
      {"Document", nullptr, nullptr, nullptr, nullptr, doc_ctor, napi_default, nullptr},
      {"Engine", nullptr, nullptr, nullptr, nullptr, engine_ctor, napi_default, nullptr},
      {"Analyzer", nullptr, nullptr, nullptr, nullptr, analyzer_ctor, napi_default, nullptr},
      {"DocumentAnalyzer", nullptr, nullptr, nullptr, nullptr, doc_analyzer_ctor, napi_default, nullptr},
    };
    napi_define_properties(env, exports, sizeof(module_exports) / sizeof(module_exports[0]), module_exports);
    return exports;
  }

} // namespace

static napi_module libModule = {
  1,
  0,
  nullptr,
  Init,
  "sweetline",
  nullptr,
  {nullptr},
};

extern "C" __attribute__((constructor)) void RegisterSweetlineModule(void) {
  napi_module_register(&libModule);
}
